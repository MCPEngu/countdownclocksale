"""Sale-clock icon recreated as vectors, in the source image's squircle pixel
space ("S": 1010 x 1006, squircle centre 505,503)."""
import math
from vec import *

C = (504.5, 516.5)          # clock centre
SQ = (504.5, 502.5)         # squircle centre


def polar(r, deg, c=C):
    t = math.radians(deg)
    return c[0] + r * math.cos(t), c[1] + r * math.sin(t)


def squircle_oneui(size=1010.0, center=SQ):
    """One UI adaptive-icon mask (what the Samsung launcher shows)"""
    k = size / 98.0
    ox, oy = center[0] - 50 * k, center[1] - 50 * k
    f = lambda x, y: (ox + x * k, oy + y * k)
    p = Path().M(*f(99, 50))
    p.C(*f(99, 6.935), *f(77.063, 1), *f(50, 1))
    p.C(*f(22.935, 1), *f(1, 6.935), *f(1, 50))
    p.C(*f(1, 93.063), *f(22.935, 99), *f(50, 99))
    p.C(*f(77.063, 99), *f(99, 93.063), *f(99, 50))
    return p.Z()


def squircle(a=504.4, b=502.3, center=SQ):
    """superellipse (n~4.2) fitted to the source icon's outline, 8 cubics"""
    A_, B_, C_, D_ = 0.4449, 1.0173, 0.6693, 0.8433
    q = [(1, 0), (1, A_), (B_, C_), (D_, D_), (C_, B_), (A_, 1), (0, 1)]
    quads = [q] + [[(-x, y) for x, y in reversed(q)]] + [[(-x, -y) for x, y in q]] + \
            [[(x, -y) for x, y in reversed(q)]]
    f = lambda x, y: (center[0] + x * a, center[1] + y * b)
    p = Path().M(*f(1, 0))
    for qd in quads:
        for i in range(0, 6, 3):
            p.C(*f(*qd[i + 1]), *f(*qd[i + 2]), *f(*qd[i + 3]))
    return p.Z()


def soft_shadow(path, dy, alpha_hex='12', steps=3, spread=4):
    """fake blur: a few offset copies with low alpha"""
    out = []
    for i in range(steps):
        d = dy + i * spread
        out.append(Shape(path.affine((1, 0, 0, 1, 0, d)), fill=f'#{alpha_hex}5A0A00'))
    return out


# ---- clock ----------------------------------------------------------------

def bell(mirror=False):
    D = (318.8, 285.9); R = 106.7; f = 9.0
    phi = math.degrees(math.atan2(D[1] - C[1], D[0] - C[0]))   # apex direction
    # local frame: x along chord, y towards apex (= -y in "frame" convention)
    m = frame(D[0], D[1], phi + 90)        # local +x = chord dir, local -y = apex
    xf = math.sqrt((R - f) ** 2 - f ** 2)
    tr = math.degrees(math.atan2(f, xf))
    dome = Path()
    # chord from left tangent point to right tangent point (local y=0)
    dome.M(-xf, 0).L(xf, 0)
    # fillet right: centre (xf, -f), from 90deg (point (xf,0)) to -tr
    arc(dome, xf, -f, f, 90, -tr)
    # big arc from -tr to -(180-tr) through -90 (apex at local (0,-R))
    arc(dome, 0, 0, R, -tr, -(180 - tr))
    # fillet left: centre (-xf,-f) from -(180-tr) to -270 (= 90)
    arc(dome, -xf, -f, f, -(180 - tr), -270)
    dome.Z()
    dome = dome.affine(m)
    apex = polar(R, phi, D)
    knob = circle(*apex, 21)
    stem_end = polar(245, phi)
    stem = line(D[0], D[1], *stem_end)
    lt, dk = (360, 222), (240, 335)
    shapes = [
        Shape(knob.affine((1, 0, 0, 1, 0, 7)), fill='#145A0A00'),
        Shape(dome.affine((1, 0, 0, 1, 4, 10)), fill='#145A0A00'),
        Shape(stem, stroke='#BDBCC8', width=25),
        Shape(knob, fill=Linear(apex[0] - 15, apex[1] - 15, apex[0] + 15, apex[1] + 15,
                                [(0, '#E9E8EF'), (1, '#CFCED9')])),
        Shape(dome, fill=Linear(*lt, *dk, [(0, '#F4F3F7'), (0.55, '#E6E5ED'), (1, '#D7D6E1')])),
    ]
    if mirror:
        mm = mirror_x(C[0])
        shapes = [Shape(s.path.affine(mm), fill=_mirror_paint(s.fill), stroke=_mirror_paint(s.stroke),
                        width=s.width, cap=s.cap) for s in shapes]
    return shapes


def _mirror_paint(p):
    if p is None or isinstance(p, str): return p
    if isinstance(p, Linear):
        x0, y0, x1, y1 = p.a
        return Linear(2 * C[0] - x0, y0, 2 * C[0] - x1, y1, p.stops)
    cx, cy, r = p.a
    return Radial(2 * C[0] - cx, cy, r, p.stops)


def leg(mirror=False):
    ang = 122.0
    m = frame(C[0], C[1], ang)              # local +x radial outward
    p = rounded_poly([(225, -25), (346, -21), (346, 21), (225, 25)], [0, 20.5, 20.5, 0]).affine(m)
    fill = Linear(*polar(250, ang), *polar(346, ang), [(0, '#D2D2DE'), (1, '#C3C3D0')])
    shapes = [Shape(p.affine((1, 0, 0, 1, 3, 8)), fill='#185A0A00'), Shape(p, fill=fill)]
    if mirror:
        mm = mirror_x(C[0])
        shapes = [Shape(s.path.affine(mm), fill=_mirror_paint(s.fill)) for s in shapes]
    return shapes


def hand(length, width, deg, color, name):
    x1, y1 = polar(length, deg)
    return Group(name, pivot=C, children=[
        Shape(line(C[0], C[1], x1, y1), stroke=color, width=width, cap='round')])


def clock_parts():
    """returns (shadow+legs+bells+crown+body ..., hands group list)"""
    parts = []
    # drop shadow of the body
    parts.append(Shape(circle(C[0], C[1] + 14, 292),
                       fill=Radial(C[0], C[1] + 14, 292, [(0.86, '#305A0A00'), (1, '#005A0A00')])))
    parts += leg() + leg(mirror=True)
    parts += bell() + bell(mirror=True)
    # crown
    parts.append(Shape(rrect(492, 222, 518, 262, 0), fill='#BFBECB'))
    parts.append(Shape(rrect(465, 203, 544, 229, 11),
                       fill=Linear(0, 203, 0, 229, [(0, '#ECEBF1'), (1, '#D6D5DF')])))
    # body (bezel) + face
    parts.append(Shape(circle(C[0], C[1], 267),
                       fill=Linear(0, 250, 0, 784, [(0, '#F6F6F9'), (0.5, '#E3E1EB'), (1, '#CBCAD8')])))
    parts.append(Shape(circle(C[0], C[1], 216),
                       fill=Linear(0, 300, 0, 733, [(0, '#DEDDE4'), (0.06, '#F9F9FC'),
                                                    (0.5, '#F7F6FB'), (1, '#F2F1F6')])))
    # ticks
    for deg in (-90, 0, 90, 180):
        x0, y0 = polar(158.5, deg); x1, y1 = polar(184, deg)
        parts.append(Shape(line(x0, y0, x1, y1), stroke='#76757F', width=17, cap='round'))
    return parts


def hands():
    hub_shadow = Shape(circle(C[0], C[1] + 3, 34),
                       fill=Radial(C[0], C[1] + 3, 34, [(0.75, '#22000000'), (1, '#00000000')]))
    return [
        hub_shadow,
        hand(116, 21, -144.1, '#66666F', 'hour'),
        hand(162, 20, -42.3, '#66666F', 'minute'),
        Group('second', pivot=C, children=[
            Shape(line(*polar(-14, 126.4), *polar(162.5, 126.4)), stroke='#FB641F', width=7.5, cap='round'),
        ]),
        Shape(circle(C[0], C[1], 29), fill='#5C5D66'),
        Shape(circle(C[0], C[1], 18), fill=Radial(C[0] - 4, C[1] - 4, 22, [(0, '#FF7A30'), (1, '#FC6A20')])),
    ]


# ---- tag ------------------------------------------------------------------

TAG_O = (291.0, 650.25); TAG_A = -48.16; TAG_W = 149.4; TAG_TIP = 61.0; TAG_BODY = 184.0
TAG_HOLE = (TAG_O[0] + 4.5 * math.cos(math.radians(TAG_A)), TAG_O[1] + 4.5 * math.sin(math.radians(TAG_A)))


def tag_parts():
    m = frame(*TAG_O, TAG_A)
    w = TAG_W / 2; sh = TAG_TIP - w
    outline = rounded_poly([(TAG_TIP, 0), (sh, w), (-TAG_BODY, w), (-TAG_BODY, -w), (sh, -w)],
                           [16, 15, 15, 15, 15]).affine(m)
    hole = circle(4.5, 0, 12.5, reverse=True).affine(m)
    body = Path().add(outline).add(hole)
    shapes = soft_shadow(outline, 6, '10', 3, 4)
    # grad across the tag: lighter at the upper edge
    g0 = (TAG_O[0] - 60, TAG_O[1] - 60); g1 = (TAG_O[0] + 60, TAG_O[1] + 140)
    shapes.append(Shape(body, fill=Linear(*g0, *g1, [(0, '#EF3A3A'), (1, '#D8242A')]), evenodd=True))
    # percent sign, local coords (tag frame)
    cx, cy = -96.0, -2.6
    pct = []
    for (rx, ry) in ((23.5, -27.1), (-22.7, 27.1)):
        pct.append(Shape(circle(cx + rx, cy + ry, 16.4).affine(m), stroke='#FFFFFF', width=11))
    dx, dy = 0.865 * 47, 0.501 * 47
    pct.append(Shape(line(cx - dx, cy - dy, cx + dx, cy + dy).affine(m), stroke='#FFFFFF', width=11.5, cap='round'))
    return shapes + pct


# ---- bill -----------------------------------------------------------------

BILL_C = (715.0, 659.2); BILL_A = -35.12


def bill_parts():
    m = frame(*BILL_C, BILL_A)
    outer = rrect(-180.5, -93.3, 180.5, 93.3, 12)
    panel = Path().M(-130, -73).L(130, -73)
    arc(panel, 160, -73, 30, 180, 90)
    panel.L(160, 43)
    arc(panel, 160, 73, 30, 270, 180)
    panel.L(-130, 73)
    arc(panel, -160, 73, 30, 0, -90)
    panel.L(-160, -43)
    arc(panel, -160, -73, 30, 90, 0)
    panel.Z()
    shapes = soft_shadow(outer.affine(m), 6, '12', 3, 4)
    shapes += [
        Shape(outer.affine(m), fill=Linear(*_lp(m, -180, 0), *_lp(m, 180, 0),
                                           [(0, '#3F8C4E'), (1, '#4C9E5A')])),
        Shape(panel.affine(m), fill=Linear(*_lp(m, 0, -73), *_lp(m, 0, 73),
                                           [(0, '#80CD86'), (1, '#77C47D')])),
        Shape(circle(0, -1, 52.5).affine(m), fill='#469654'),
        Shape(circle(-106, -1, 16.5).affine(m), fill='#469654'),
        Shape(circle(108, 0, 16).affine(m), fill='#469654'),
    ]
    return shapes


def _lp(m, x, y):
    a, b, c, d, e, f = m
    return a * x + c * y + e, b * x + d * y + f


# ---- coins ----------------------------------------------------------------

COIN_A = (816.0, 702.5); COIN_B = (737.0, 781.0); COIN_R = 68.5


def dollar(cx, cy):
    s = Path().M(13, -15).C(11, -20.5, 6, -23, 0, -23).C(-7.5, -23, -13.5, -19, -13.5, -12) \
        .C(-13.5, -5, -7, -2.5, 0, 0).C(7, 2.5, 13.5, 5, 13.5, 12).C(13.5, 19, 7.5, 23, 0, 23) \
        .C(-6, 23, -11, 20.5, -13, 15)
    s = s.affine((1, 0, 0, 1, cx, cy))
    bars = Path().M(cx, cy - 33).L(cx, cy - 22).M(cx, cy + 22).L(cx, cy + 33)
    return s, bars


def coin_parts(c):
    x, y = c; r = COIN_R
    s, bars = dollar(x, y)
    face_line = '#DE9612'
    shapes = [
        Shape(circle(x + 2, y + 9, r + 10), fill=Radial(x + 2, y + 9, r + 10, [(0.8, '#285A0A00'), (1, '#005A0A00')])),
        Shape(circle(x, y, r), fill=Linear(x, y - r, x, y + r, [(0, '#FFDD5E'), (1, '#FBBE33')])),
        Shape(circle(x, y, r - 1.5), stroke=Linear(x, y - r, x, y, [(0, '#C0FFF6B0'), (1, '#00FFF6B0')]), width=3),
        Shape(circle(x, y, 54), fill=face_line),
        Shape(circle(x, y, 52), fill=Linear(x, y - 52, x, y + 52, [(0, '#F6B928'), (1, '#EFA112')])),
    ]
    shadow_s = s.affine((1, 0, 0, 1, 0, 3)); shadow_b = bars.affine((1, 0, 0, 1, 0, 3))
    shapes += [
        Shape(shadow_s, stroke='#80C98208', width=11, cap='round'),
        Shape(shadow_b, stroke='#80C98208', width=10, cap='round'),
        Shape(bars, stroke=Linear(x, y - 33, x, y + 33, [(0, '#FFE577'), (1, '#FFD457')]), width=10, cap='round'),
        Shape(s, stroke=Linear(x, y - 28, x, y + 28, [(0, '#FFE577'), (1, '#FFD457')]), width=11, cap='round'),
    ]
    return shapes


# ---- scene ----------------------------------------------------------------

def scene():
    bg = Shape(squircle_oneui(), fill=Linear(0, 0, 0, 1006, [(0, '#FF8D27'), (0.5, '#FF6450'), (1, '#FD346E')]))
    clock = Group('clock', pivot=C, children=[
        Group('ring', pivot=C, children=clock_parts() + hands())])
    tag = Group('tag', pivot=TAG_HOLE, children=tag_parts())
    bill = Group('bill', pivot=BILL_C, children=bill_parts())
    coin_b = Group('coin_b', pivot=COIN_B, children=coin_parts(COIN_B))
    coin_a = Group('coin_a', pivot=COIN_A, children=coin_parts(COIN_A))
    return bg, clock, tag, bill, coin_a, coin_b


def art_group(scale, tx, ty, with_bg=True):
    bg, clock, tag, bill, coin_a, coin_b = scene()
    kids = ([bg] if with_bg else []) + [clock, tag, bill, coin_a, coin_b]
    return Group(None, pivot=(0, 0), children=kids, scaleX=scale, scaleY=scale, translateX=tx, translateY=ty)
