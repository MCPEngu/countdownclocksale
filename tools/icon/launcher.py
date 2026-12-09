"""Adaptive launcher icon from the source artwork: 108dp full-bleed layer whose
inner 72dp is the source squircle; outside the squircle the background
gradient is continued (fitted per row from the source).

    python3 tools/icon/launcher.py [source.webp] [--preview DIR]
writes app/src/main/res/mipmap-*/ic_launcher_foreground.webp
"""
import os, sys
import numpy as np
import cairo
from PIL import Image, ImageFilter
sys.path.insert(0, os.path.dirname(__file__))
from icon import squircle, SQ

HERE = os.path.dirname(os.path.abspath(__file__))
args = sys.argv[1:]
PREVIEW = None
if '--preview' in args:
    i = args.index('--preview'); PREVIEW = args[i + 1]; del args[i:i + 2]
SRC = args[0] if args else os.path.join(HERE, 'source.webp')
RES = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'res')
im = np.asarray(Image.open(SRC).convert('RGB')).astype(np.float64)

# source squircle centre (1199.5, 883.5), 1010 px == 72dp -> 1515 px == 108dp
N = 1515
X0, Y0 = 442, 126                      # canvas origin in source pixels
crop = im[Y0:Y0 + N, X0:X0 + N]
SX, SY = 695 - X0, 381 - Y0            # S-space origin inside the canvas

# squircle mask in canvas space, slightly inset to drop the rim highlight
def mask(inset):
    surf = cairo.ImageSurface(cairo.FORMAT_A8, N, N)
    ctx = cairo.Context(surf)
    ctx.translate(SX, SY)
    squircle(504.4 - inset, 502.3 - inset).draw(ctx)
    ctx.set_source_rgba(0, 0, 0, 1); ctx.fill()
    buf = np.frombuffer(surf.get_data(), np.uint8).reshape(N, surf.get_stride())[:, :N]
    return buf.astype(np.float64) / 255

inner = mask(14)
# background colour per row: median of saturated, non-object pixels inside
mx, mn = crop.max(2), crop.min(2)
r, g, b = crop[..., 0], crop[..., 1], crop[..., 2]
bgpix = (inner > 0.99) & (mx - mn > 120) & (r > 240) & (g < 150) & (b < 130) & (g > 40)
rows = np.full((N, 3), np.nan)
for y in range(N):
    sel = bgpix[y]
    if sel.sum() > 40:
        rows[y] = np.median(crop[y][sel], axis=0)
ys = np.where(~np.isnan(rows[:, 0]))[0]
# smooth fit (quadratic per channel) over the valid rows, clamped outside
model = np.zeros((N, 3))
for c in range(3):
    p = np.polyfit(ys, rows[ys, c], 3)
    yy = np.clip(np.arange(N), ys.min(), ys.max())
    model[:, c] = np.polyval(p, yy)
resid = np.abs(rows[ys] - model[ys]).max(0)
print('rows', ys.min(), ys.max(), 'max residual', resid.round(2))
bgimg = np.repeat(model[:, None, :], N, axis=1)

alpha = np.asarray(Image.fromarray((mask(26) * 255).astype(np.uint8))
                   .filter(ImageFilter.GaussianBlur(6))).astype(np.float64)[..., None] / 255
comp = crop * alpha + bgimg * (1 - alpha)
full = Image.fromarray(np.clip(comp + 0.5, 0, 255).astype(np.uint8))

for dpi, px in (('mdpi', 108), ('hdpi', 162), ('xhdpi', 216), ('xxhdpi', 324), ('xxxhdpi', 432)):
    d = f'{RES}/mipmap-{dpi}'
    os.makedirs(d, exist_ok=True)
    full.resize((px, px), Image.LANCZOS).save(f'{d}/ic_launcher_foreground.webp', lossless=True, method=6)

if PREVIEW:
    os.makedirs(PREVIEW, exist_ok=True)
    full.save(f'{PREVIEW}/launcher_full.png')
