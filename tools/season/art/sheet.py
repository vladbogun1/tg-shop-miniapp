"""Contact sheet: every redrawn picture under site/public/mascot-ny next to its original, on the site background.
Run from the repo root: python tools/season/art/sheet.py [out.png]  (default _tmp/season-art/sheet.png)."""
import sys
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path("site/public")
OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "_tmp/season-art/sheet.png")
W, PAD = 1600, 12

rows = []
for ny in sorted((ROOT / "mascot-ny").rglob("*.webp")):
    orig = ROOT / "mascot" / ny.relative_to(ROOT / "mascot-ny")
    pair = [Image.open(p).convert("RGBA") for p in (orig, ny) if p.exists()]
    rows.append((str(ny.relative_to(ROOT)), pair))

def scaled(im, maxw):
    s = min(1.0, maxw / im.width)
    return im.resize((max(1, int(im.width * s)), max(1, int(im.height * s))), Image.NEAREST)

layout, y = [], PAD
for name, pair in rows:
    ims = [scaled(im, (W - 3 * PAD) // 2) for im in pair]
    h = max(im.height for im in ims) + 18
    layout.append((name, ims, y))
    y += h + PAD

sheet = Image.new("RGBA", (W, y), (10, 15, 25, 255))
d = ImageDraw.Draw(sheet)
for name, ims, y0 in layout:
    d.text((PAD, y0), name, fill=(200, 220, 255, 255))
    x = PAD
    for im in ims:
        sheet.alpha_composite(im, (x, y0 + 16))
        x += (W - 3 * PAD) // 2 + PAD
OUT.parent.mkdir(parents=True, exist_ok=True)
sheet.convert("RGB").save(OUT)
print(OUT, sheet.size)
