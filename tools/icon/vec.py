"""Tiny scene graph that emits Android VectorDrawable XML and renders the same
scene with cairo (for previews). Paths use absolute M/L/C/Z only."""
import math
import cairo

KAPPA = 0.5522847498


def fmt(v, nd=2):
    s = f"{v:.{nd}f}".rstrip('0').rstrip('.')
    return '0' if s in ('-0', '') else s


class Path:
    def __init__(self):
        self.cmds = []

    def M(self, x, y): self.cmds.append(('M', (x, y))); return self
    def L(self, x, y): self.cmds.append(('L', (x, y))); return self
    def C(self, x1, y1, x2, y2, x, y): self.cmds.append(('C', (x1, y1, x2, y2, x, y))); return self
    def Z(self): self.cmds.append(('Z', ())); return self

    def add(self, other):
        self.cmds += other.cmds
        return self

    def mapped(self, fn):
        p = Path()
        for c, a in self.cmds:
            pts = [fn(a[i], a[i + 1]) for i in range(0, len(a), 2)]
            p.cmds.append((c, tuple(v for q in pts for v in q)))
        return p

    def affine(self, m):
        a, b, c, d, e, f = m
        return self.mapped(lambda x, y: (a * x + c * y + e, b * x + d * y + f))

    def d(self):
        out = []
        for c, a in self.cmds:
            out.append(c + ' '.join(','.join(fmt(v) for v in a[i:i + 2]) for i in range(0, len(a), 2)))
        return ''.join(out)

    def draw(self, ctx):
        for c, a in self.cmds:
            if c == 'M': ctx.move_to(*a)
            elif c == 'L': ctx.line_to(*a)
            elif c == 'C': ctx.curve_to(*a)
            else: ctx.close_path()


# ---- affine helpers -------------------------------------------------------

def rot_about(deg, cx, cy):
    t = math.radians(deg); co, si = math.cos(t), math.sin(t)
    return (co, si, -si, co, cx - co * cx + si * cy, cy - si * cx - co * cy)


def frame(ox, oy, deg):
    """local (x along deg, y perpendicular) -> world"""
    t = math.radians(deg); co, si = math.cos(t), math.sin(t)
    return (co, si, -si, co, ox, oy)


def mirror_x(axis):
    return (-1, 0, 0, 1, 2 * axis, 0)


# ---- shapes ---------------------------------------------------------------

def arc(p, cx, cy, r, a0, a1, move=False):
    """append arc from angle a0 to a1 (degrees, screen coords) as cubics"""
    n = max(1, int(math.ceil(abs(a1 - a0) / 90 - 1e-9)))
    step = (a1 - a0) / n
    for i in range(n):
        s = math.radians(a0 + i * step); e = math.radians(a0 + (i + 1) * step)
        h = 4 / 3 * math.tan((e - s) / 4) * r
        x0, y0 = cx + r * math.cos(s), cy + r * math.sin(s)
        x3, y3 = cx + r * math.cos(e), cy + r * math.sin(e)
        if i == 0:
            (p.M if move else p.L)(x0, y0)
        p.C(x0 - h * math.sin(s), y0 + h * math.cos(s),
            x3 + h * math.sin(e), y3 - h * math.cos(e), x3, y3)
    return p


def circle(cx, cy, r, reverse=False):
    p = Path()
    if reverse:
        arc(p, cx, cy, r, 360, 0, move=True)
    else:
        arc(p, cx, cy, r, 0, 360, move=True)
    return p.Z()


def rounded_poly(pts, radii):
    """closed polygon with per-vertex fillet radii"""
    if not isinstance(radii, (list, tuple)):
        radii = [radii] * len(pts)
    n = len(pts)
    p = Path()
    segs = []
    for i in range(n):
        P = pts[i]; A = pts[i - 1]; B = pts[(i + 1) % n]; r = radii[i]
        ua = (A[0] - P[0], A[1] - P[1]); la = math.hypot(*ua); ua = (ua[0] / la, ua[1] / la)
        ub = (B[0] - P[0], B[1] - P[1]); lb = math.hypot(*ub); ub = (ub[0] / lb, ub[1] / lb)
        cosang = max(-1, min(1, ua[0] * ub[0] + ua[1] * ub[1]))
        theta = math.acos(cosang)  # interior angle
        if r <= 0 or theta > math.pi - 1e-3:
            segs.append((P, None, None, P)); continue
        t = r / math.tan(theta / 2)
        Pa = (P[0] + ua[0] * t, P[1] + ua[1] * t)
        Pb = (P[0] + ub[0] * t, P[1] + ub[1] * t)
        phi = math.pi - theta
        h = 4 / 3 * math.tan(phi / 4) * r
        c1 = (Pa[0] - ua[0] * h, Pa[1] - ua[1] * h)
        c2 = (Pb[0] - ub[0] * h, Pb[1] - ub[1] * h)
        segs.append((Pa, c1, c2, Pb))
    for i, (Pa, c1, c2, Pb) in enumerate(segs):
        (p.M if i == 0 else p.L)(*Pa)
        if c1 is not None:
            p.C(*c1, *c2, *Pb)
    return p.Z()


def rrect(x0, y0, x1, y1, r):
    return rounded_poly([(x0, y0), (x1, y0), (x1, y1), (x0, y1)], r)


def line(x0, y0, x1, y1):
    return Path().M(x0, y0).L(x1, y1)


# ---- paint ----------------------------------------------------------------

def parse_color(c):
    c = c.lstrip('#')
    if len(c) == 6: c = 'FF' + c
    v = int(c, 16)
    return ((v >> 16) & 255) / 255, ((v >> 8) & 255) / 255, (v & 255) / 255, ((v >> 24) & 255) / 255


class Linear:
    def __init__(self, x0, y0, x1, y1, stops):
        self.a = (x0, y0, x1, y1); self.stops = stops

    def xml(self, ind):
        x0, y0, x1, y1 = self.a
        s = [f'{ind}<gradient android:type="linear" android:startX="{fmt(x0)}" android:startY="{fmt(y0)}" '
             f'android:endX="{fmt(x1)}" android:endY="{fmt(y1)}">']
        s += [f'{ind}    <item android:offset="{fmt(o)}" android:color="{c}" />' for o, c in self.stops]
        return s + [f'{ind}</gradient>']

    def cairo(self):
        g = cairo.LinearGradient(*self.a)
        for o, c in self.stops: g.add_color_stop_rgba(o, *parse_color(c))
        return g


class Radial:
    def __init__(self, cx, cy, r, stops):
        self.a = (cx, cy, r); self.stops = stops

    def xml(self, ind):
        cx, cy, r = self.a
        s = [f'{ind}<gradient android:type="radial" android:centerX="{fmt(cx)}" android:centerY="{fmt(cy)}" '
             f'android:gradientRadius="{fmt(r)}">']
        s += [f'{ind}    <item android:offset="{fmt(o)}" android:color="{c}" />' for o, c in self.stops]
        return s + [f'{ind}</gradient>']

    def cairo(self):
        cx, cy, r = self.a
        g = cairo.RadialGradient(cx, cy, 0, cx, cy, r)
        for o, c in self.stops: g.add_color_stop_rgba(o, *parse_color(c))
        return g


class Shape:
    def __init__(self, path, fill=None, stroke=None, width=0, cap='butt', evenodd=False, name=None):
        self.path = path; self.fill = fill; self.stroke = stroke; self.width = width
        self.cap = cap; self.evenodd = evenodd; self.name = name

    def xml(self, ind):
        attrs = []
        if self.name: attrs.append(f'android:name="{self.name}"')
        attrs.append(f'android:pathData="{self.path.d()}"')
        kids = []
        for key, paint in (('fillColor', self.fill), ('strokeColor', self.stroke)):
            if paint is None: continue
            if isinstance(paint, str):
                attrs.append(f'android:{key}="{paint}"')
            else:
                kids.append(f'{ind}    <aapt:attr name="android:{key}">')
                kids += paint.xml(ind + '        ')
                kids.append(f'{ind}    </aapt:attr>')
        if self.stroke is not None:
            attrs.append(f'android:strokeWidth="{fmt(self.width)}"')
            if self.cap != 'butt': attrs.append(f'android:strokeLineCap="{self.cap}"')
        if self.evenodd: attrs.append('android:fillType="evenOdd"')
        head = f'{ind}<path\n' + '\n'.join(f'{ind}    {a}' for a in attrs)
        if kids:
            return [head + '>'] + kids + [f'{ind}</path>']
        return [head + ' />']

    def render(self, ctx, state):
        for paint, is_fill in ((self.fill, True), (self.stroke, False)):
            if paint is None: continue
            ctx.new_path(); self.path.draw(ctx)
            if isinstance(paint, str): ctx.set_source_rgba(*parse_color(paint))
            else: ctx.set_source(paint.cairo())
            if is_fill:
                ctx.set_fill_rule(cairo.FILL_RULE_EVEN_ODD if self.evenodd else cairo.FILL_RULE_WINDING)
                ctx.fill()
            else:
                ctx.set_line_width(self.width)
                ctx.set_line_cap({'butt': cairo.LINE_CAP_BUTT, 'round': cairo.LINE_CAP_ROUND,
                                  'square': cairo.LINE_CAP_SQUARE}[self.cap])
                ctx.stroke()


GROUP_PROPS = ('rotation', 'scaleX', 'scaleY', 'translateX', 'translateY')


class Group:
    def __init__(self, name=None, pivot=(0, 0), children=None, **props):
        self.name = name; self.pivot = pivot; self.children = children or []
        self.props = {'rotation': 0, 'scaleX': 1, 'scaleY': 1, 'translateX': 0, 'translateY': 0}
        self.props.update(props)

    def add(self, *kids):
        self.children += kids
        return self

    def xml(self, ind, initial):
        attrs = []
        if self.name: attrs.append(f'android:name="{self.name}"')
        vals = dict(self.props)
        if self.name and initial:
            vals.update(initial.get(self.name, {}))
        if self.pivot != (0, 0):
            attrs.append(f'android:pivotX="{fmt(self.pivot[0])}"')
            attrs.append(f'android:pivotY="{fmt(self.pivot[1])}"')
        for k in GROUP_PROPS:
            dv = 1 if k.startswith('scale') else 0
            if vals[k] != dv: attrs.append(f'android:{k}="{fmt(vals[k], 6)}"')
        out = [f'{ind}<group' + ('' if not attrs else '\n' + '\n'.join(f'{ind}    {a}' for a in attrs)) + '>']
        for c in self.children:
            out += c.xml(ind + '    ', initial) if isinstance(c, Group) else c.xml(ind + '    ')
        return out + [f'{ind}</group>']

    def render(self, ctx, state):
        vals = dict(self.props)
        if self.name and self.name in state: vals.update(state[self.name])
        ctx.save()
        px, py = self.pivot
        ctx.translate(vals['translateX'] + px, vals['translateY'] + py)
        ctx.rotate(math.radians(vals['rotation']))
        sx, sy = vals['scaleX'], vals['scaleY']
        if abs(sx) < 1e-6 or abs(sy) < 1e-6:
            ctx.restore(); return
        ctx.scale(sx, sy)
        ctx.translate(-px, -py)
        for c in self.children: c.render(ctx, state)
        ctx.restore()


def vector_xml(root, size_dp, viewport, initial=None, ind='', ns=True):
    head = f'{ind}<vector'
    if ns: head += ' xmlns:android="http://schemas.android.com/apk/res/android"\n' \
                   f'{ind}    xmlns:aapt="http://schemas.android.com/aapt"'
    lines = [head + f'\n{ind}    android:width="{size_dp}dp"\n{ind}    android:height="{size_dp}dp"\n'
             f'{ind}    android:viewportWidth="{fmt(viewport)}"\n{ind}    android:viewportHeight="{fmt(viewport)}">']
    lines += root.xml(ind + '    ', initial or {})
    return lines + [f'{ind}</vector>']


def render_png(root, viewport, px, out, state=None, bg=None):
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px)
    ctx = cairo.Context(surf)
    if bg:
        ctx.set_source_rgba(*parse_color(bg)); ctx.paint()
    ctx.scale(px / viewport, px / viewport)
    root.render(ctx, state or {})
    surf.write_to_png(out)
