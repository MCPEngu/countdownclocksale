"""Write the vector icon resources into app/src/main/res/drawable:
ic_splash_animated (Android 12+ splash), ic_splash (static, < 12),
ic_launcher_background and ic_launcher_monochrome (themed icon).

    python3 tools/icon/build.py [--preview DIR]   # DIR gets PNG frames
"""
import math, os, sys
sys.path.insert(0, os.path.dirname(__file__))
from icon import *

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'res', 'drawable')

VP = 108.0
K = 0.49 * VP / 1010           # same footprint as the old splash squircle
ROOT = dict(scale=K, tx=VP / 2 - SQ[0] * K, ty=VP / 2 - SQ[1] * K)

# --- interpolators (mirrors android's) --------------------------------------
I = {
    'overshoot': '@android:anim/overshoot_interpolator',
    'decelerate': '@android:anim/decelerate_interpolator',
    'accel_decel': '@android:anim/accelerate_decelerate_interpolator',
    'linear': '@android:anim/linear_interpolator',
    'bounce': '@android:anim/bounce_interpolator',
    'fosi': '@android:interpolator/fast_out_slow_in',
}


def _cubic_bezier(x1, y1, x2, y2):
    def f(t):
        lo, hi = 0.0, 1.0
        for _ in range(40):
            m = (lo + hi) / 2
            x = 3 * (1 - m) ** 2 * m * x1 + 3 * (1 - m) * m * m * x2 + m ** 3
            lo, hi = (m, hi) if x < t else (lo, m)
        m = (lo + hi) / 2
        return 3 * (1 - m) ** 2 * m * y1 + 3 * (1 - m) * m * m * y2 + m ** 3
    return f


def _bounce(t):
    b = lambda s: s * s * 8.0
    t *= 1.1226
    if t < 0.3535: return b(t)
    if t < 0.7408: return b(t - 0.54719) + 0.7
    if t < 0.9644: return b(t - 0.8526) + 0.9
    return b(t - 1.0435) + 0.95


F = {
    'overshoot': lambda t: (t - 1) ** 2 * (3 * (t - 1) + 2) + 1,
    'decelerate': lambda t: 1 - (1 - t) ** 2,
    'accel_decel': lambda t: math.cos((t + 1) * math.pi) / 2 + 0.5,
    'linear': lambda t: t,
    'bounce': _bounce,
    'fosi': _cubic_bezier(0.4, 0, 0.2, 1),
}


class Anim:
    """one objectAnimator on a group property: from a to b, or keyframes
    [(fraction, value[, interpolator of the segment ending there])]"""
    def __init__(self, prop, start, dur, interp, a=None, b=None, keys=None, key_interp='accel_decel'):
        self.prop, self.start, self.dur, self.interp = prop, start, dur, interp
        self.keys = [k if len(k) == 3 else (*k, key_interp) for k in keys] if keys else None
        self.ab = (a, b)

    @property
    def initial(self): return self.keys[0][1] if self.keys else self.ab[0]

    @property
    def final(self): return self.keys[-1][1] if self.keys else self.ab[1]

    def value(self, t):
        f = F[self.interp](min(1, max(0, (t - self.start) / self.dur)))
        if not self.keys:
            return self.ab[0] + (self.ab[1] - self.ab[0]) * f
        for (f0, v0, _), (f1, v1, ip) in zip(self.keys, self.keys[1:]):
            if f <= f1 or f1 == 1:
                u = 0 if f1 == f0 else min(1, max(0, (f - f0) / (f1 - f0)))
                return v0 + (v1 - v0) * F[ip](u)

    def xml(self, ind):
        head = (f'{ind}<objectAnimator\n{ind}    android:duration="{self.dur}"\n'
                f'{ind}    android:interpolator="{I[self.interp]}"\n')
        if self.start: head += f'{ind}    android:startOffset="{self.start}"\n'
        if not self.keys:
            return [head + f'{ind}    android:propertyName="{self.prop}"\n'
                           f'{ind}    android:valueFrom="{fmt(self.ab[0])}"\n'
                           f'{ind}    android:valueTo="{fmt(self.ab[1])}" />']
        out = [head.rstrip('\n') + '>',
               f'{ind}    <propertyValuesHolder\n{ind}        android:propertyName="{self.prop}"\n'
               f'{ind}        android:valueType="floatType">']
        for i, (fr, v, ip) in enumerate(self.keys):
            ip = f' android:interpolator="{I[ip]}"' if i else ''
            out.append(f'{ind}        <keyframe android:fraction="{fmt(fr)}" android:value="{fmt(v)}"{ip} />')
        return out + [f'{ind}    </propertyValuesHolder>', f'{ind}</objectAnimator>']


def keys(prop, start, dur, k):
    return Anim(prop, start, dur, 'linear', keys=k)


def pulse(start, dur, peak):
    k = [(0, 1), (0.4, peak, 'decelerate'), (1, 1, 'accel_decel')]
    return [keys('scaleX', start, dur, k), keys('scaleY', start, dur, k)]


def hop(start, height):
    """coin jumps up and falls back with a bounce"""
    return [keys('translateY', start, 600, [(0, 0), (0.32, -height, 'decelerate'), (1, 0, 'bounce')])]


# Played by the app (configureSplashScreen) on top of the system splash, which
# shows the static artwork: every animator starts AND ends at the artwork.
# Timeline (ms): the clock bumps and rings, minute/second hands race round,
# the tag swings on its hole, the bill wiggles, the coins hop and bounce.
ANIMS = {
    'clock': pulse(0, 300, 1.07),
    'ring': [keys('rotation', 60, 840, [
        (0, 0), (0.08, -7), (0.2, 7), (0.32, -6), (0.44, 6), (0.56, -4),
        (0.68, 4), (0.8, -2), (0.9, 1), (1, 0)])],
    'minute': [Anim('rotation', 0, 850, 'fosi', -360, 0)],
    'second': [Anim('rotation', 0, 950, 'decelerate', -720, 0)],
    'tag': [keys('rotation', 100, 850, [(0, 0), (0.22, 18), (0.45, -12), (0.66, 7), (0.84, -3), (1, 0)])],
    'bill': pulse(250, 450, 1.08) + [keys('rotation', 250, 450, [(0, 0), (0.3, -9), (0.6, 5), (0.82, -2), (1, 0)])],
    'coin_a': hop(320, 120),
    'coin_b': hop(400, 120),
}
TOTAL = max(a.start + a.dur for v in ANIMS.values() for a in v)

INITIAL = {n: {a.prop: a.initial for a in v} for n, v in ANIMS.items()}
assert all(a.initial == a.final == (1 if a.prop.startswith('scale') else 0) % 360 or
           (a.prop == 'rotation' and a.initial % 360 == a.final % 360)
           for v in ANIMS.values() for a in v), 'animators must start and end at the artwork'


def state_at(t):
    return {n: {a.prop: a.value(t) for a in v} for n, v in ANIMS.items()}


def root():
    return art_group(ROOT['scale'], ROOT['tx'], ROOT['ty'])


HEADER_ANIM = '''<?xml version="1.0" encoding="utf-8"?>
<!-- GENERATED by tools/icon/build.py (see AGENTS.md); do not edit by hand.
     Played by the app over the splash icon (configureSplashScreen): the clock
     bumps and rings, the hands race round, the tag swings on its hole, the bill
     wiggles and the coins hop. Starts and ends on the static ic_splash artwork. -->
'''
HEADER_STATIC = '''<?xml version="1.0" encoding="utf-8"?>
<!-- GENERATED by tools/icon/build.py: splash icon shown by the system (static:
     One UI Home's preloaded splash cannot draw animated icons). -->
'''


def write_animated(path):
    lines = [HEADER_ANIM.rstrip('\n'),
             '<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"',
             '    xmlns:aapt="http://schemas.android.com/aapt">',
             '    <aapt:attr name="android:drawable">']
    vx = vector_xml(root(), 108, VP, INITIAL, ind='        ', ns=False)
    lines += vx
    lines.append('    </aapt:attr>')
    for name, anims in ANIMS.items():
        lines += ['', f'    <target android:name="{name}">', '        <aapt:attr name="android:animation">']
        if len(anims) == 1:
            lines += anims[0].xml('            ')
        else:
            lines.append('            <set>')
            for a in anims: lines += a.xml('                ')
            lines.append('            </set>')
        lines += ['        </aapt:attr>', '    </target>']
    lines.append('</animated-vector>')
    open(path, 'w').write('\n'.join(lines) + '\n')


def write_static(path):
    lines = [HEADER_STATIC.rstrip('\n')] + vector_xml(root(), 108, VP)
    open(path, 'w').write('\n'.join(lines) + '\n')




# --- launcher: background gradient + themed-icon (monochrome) silhouette -----

def write_launcher_background(path):
    # same rows as the raster's fitted gradient; 108dp layer, squircle = inner 72dp
    k = 72 / 1010
    y0 = 54 - SQ[1] * k
    bg = Shape(rrect(0, 0, 108, 108, 0), fill=Linear(0, y0, 0, y0 + 1006 * k,
                                                     [(0, '#FF8A26'), (0.5, '#FF6450'), (1, '#FE356E')]))
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<!-- GENERATED: adaptive icon background (only shows if the raster',
             '     foreground fails to cover the mask). -->']
    lines += vector_xml(Group(None, children=[bg]), 108, 108)
    open(path, 'w').write('\n'.join(lines) + '\n')


def monochrome_group():
    s = '#FF000000'
    parts = []
    ring = Path().add(circle(C[0], C[1], 267)).add(circle(C[0], C[1], 222, reverse=True))
    parts.append(Shape(ring, fill=s, evenodd=True))
    for mirror in (False, True):
        for sh in bell(mirror)[2:]:          # stem, knob, dome (skip shadows)
            parts.append(Shape(sh.path, fill=None if sh.stroke else s, stroke=s if sh.stroke else None,
                               width=sh.width))
        lg = leg(mirror)[1]
        parts.append(Shape(lg.path, fill=s))
    parts.append(Shape(rrect(492, 222, 518, 262, 0), fill=s))
    parts.append(Shape(rrect(465, 203, 544, 229, 11), fill=s))
    for deg in (-90, 0, 90, 180):
        parts.append(Shape(line(*polar(158.5, deg), *polar(184, deg)), stroke=s, width=17, cap='round'))
    parts.append(Shape(line(*C, *polar(116, -144.1)), stroke=s, width=22, cap='round'))
    parts.append(Shape(line(*C, *polar(162, -42.3)), stroke=s, width=21, cap='round'))
    parts.append(Shape(line(*polar(-14, 126.4), *polar(150, 126.4)), stroke=s, width=9, cap='round'))
    parts.append(Shape(circle(C[0], C[1], 30), fill=s))
    k = 72 / 1010
    cy = (182 + 815) / 2                     # centre the clock itself (bells..feet)
    return Group(None, children=parts, scaleX=k, scaleY=k, translateX=54 - C[0] * k, translateY=54 - cy * k)


def write_monochrome(path):
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<!-- GENERATED: themed-icon (Android 13+) silhouette of the alarm clock. -->']
    lines += vector_xml(monochrome_group(), 108, 108)
    open(path, 'w').write('\n'.join(lines) + '\n')


if __name__ == '__main__':
    write_animated(f'{RES}/ic_splash_animated.xml')
    write_static(f'{RES}/ic_splash.xml')
    write_launcher_background(f'{RES}/ic_launcher_background.xml')
    write_monochrome(f'{RES}/ic_launcher_monochrome.xml')
    print('splash animation', TOTAL, 'ms')
    if '--preview' in sys.argv:
        d = sys.argv[sys.argv.index('--preview') + 1]
        os.makedirs(d, exist_ok=True)
        for t in range(0, TOTAL + 1, 25):
            render_png(root(), VP, 216, f'{d}/f{t:04d}.png', state=state_at(t), bg='#FFFFFF')
        render_png(art_group(1, 0, 0), 1010, 1010, f'{d}/final.png')
        render_png(monochrome_group(), 108, 432, f'{d}/monochrome.png', bg='#D9E3FF')
