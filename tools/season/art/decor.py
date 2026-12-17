"""New Year decor (v2, after the owner liked the ChatGPT mockups): aurora sky, ice crystals, snow cap, header garland.

Raw pictures come from gpt-image (prompts: _tmp/ny2/gen.sh, style reference = the ChatGPT mockup);
this script crops them and writes the webp files both apps serve. Run from the repo root:
    python -I tools/season/art/decor.py _tmp/ny2/raw
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

RAW = Path(sys.argv[1] if len(sys.argv) > 1 else "_tmp/ny2/raw")
OUTS = [Path("site/public/season/ny"), Path("frontend/public/season/ny")]


def trim(im: Image.Image) -> Image.Image:
    box = im.getchannel("A").point(lambda a: 255 if a > 8 else 0).getbbox()
    return im.crop(box) if box else im


def fit(im: Image.Image, width: int) -> Image.Image:
    return im.resize((width, max(1, round(im.height * width / im.width))), Image.LANCZOS)


def save(im: Image.Image, name: str, quality: int) -> None:
    for out in OUTS:
        out.mkdir(parents=True, exist_ok=True)
        im.save(out / name, "WEBP", quality=quality, method=6)
    print(name, im.size)


def main() -> None:
    sky = Image.open(RAW / "aurora_1.png").convert("RGB")
    sky = sky.crop((0, 0, sky.width, round(sky.height * 0.66)))
    save(fit(sky, 1600), "aurora.webp", 72)
    # crystals: ChatGPT's own idea for where ice goes (mockups in _tmp/ny3), keyed on magenta
    save(fit(trim(Image.open(RAW / "cluster.png").convert("RGBA")), 260), "ice-cluster.webp", 84)
    save(fit(trim(Image.open(RAW / "sprig.png").convert("RGBA")), 120), "ice-sprig.webp", 84)
    snow_cap(trim(Image.open(RAW / "snowcap_3.png").convert("RGBA")))
    garland(Image.open(RAW / "garland.png").convert("RGBA"))


def snow_cap(strip: Image.Image, h: int = 96) -> None:
    """Snow cap in three pieces so it never stretches: CSS draws the left end, repeats the middle
    (`round`) and draws the right end. The middle is a piece plus its mirror, and the right end is
    the mirrored left end, so every joint meets the same pixel column and no seam shows."""
    strip = strip.resize((round(strip.width * h / strip.height), h), Image.LANCZOS)
    end = round(h * 1.25)
    piece = strip.crop((end, 0, end + h * 5, h))
    left = strip.crop((0, 0, end, h))
    mid = Image.new("RGBA", (piece.width * 2, h))
    mid.paste(piece, (0, 0))
    mid.paste(piece.transpose(Image.FLIP_LEFT_RIGHT), (piece.width, 0))
    save(left, "cap-l.webp", 85)
    save(mid, "cap-m.webp", 85)
    save(left.transpose(Image.FLIP_LEFT_RIGHT), "cap-r.webp", 85)


def garland(raw: Image.Image, h: int = 64) -> None:
    """Header garland. ChatGPT drew two swags whose wire leaves both edges at the same height, so the
    full width is one seamless repeat unit. Besides the wire with bulbs, two glow layers (odd and even
    bulbs) are written so CSS can make the bulbs breathe in turn without touching the bulbs themselves."""
    box = raw.getbbox()
    unit = raw.crop((0, box[1] - 4, raw.width - 1, box[3] + 4))  # last column = first one again
    unit = unit.resize((round(unit.width * h / unit.height), h), Image.LANCZOS)
    save(unit, "garland.webp", 86)
    px = np.asarray(unit).astype(np.float32)
    rgb, alpha = px[..., :3], px[..., 3]
    bright = (rgb.max(axis=2) > 150) & (rgb.max(axis=2) - rgb.min(axis=2) > 60) & (alpha > 200)
    cols = np.nonzero(bright.any(axis=0))[0]
    # bulbs = runs of bright columns, numbered left to right
    runs, start = [], cols[0]
    for a, b in zip(cols, cols[1:]):
        if b - a > 3:
            runs.append((start, a))
            start = b
    runs.append((start, cols[-1]))
    for parity, name in ((0, "garland-glow-a.webp"), (1, "garland-glow-b.webp")):
        mask = np.zeros_like(bright)
        for x0, x1 in runs[parity::2]:
            mask[:, x0:x1 + 1] = bright[:, x0:x1 + 1]
        glow = np.zeros_like(px)
        glow[..., :3] = rgb
        glow[..., 3] = mask * 255
        im = Image.fromarray(glow.astype(np.uint8), "RGBA").filter(ImageFilter.GaussianBlur(h / 8))
        a = np.asarray(im).astype(np.float32)
        a[..., 3] = np.clip(a[..., 3] * 2.4, 0, 255)
        save(Image.fromarray(a.astype(np.uint8), "RGBA"), name, 80)


if __name__ == "__main__":
    main()
