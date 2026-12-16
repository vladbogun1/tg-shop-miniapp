"""New Year 2027: redraw the mascot pictures as the goat (ChatGPT via the gpt-image skill) and fit them
into the exact size/layout of the originals, so the middleware can serve them under the same URL.

    py -I tools/season/art/build.py gen  [name ...]   # generate raw art into _tmp/season-art/raw (skips existing)
    py -I tools/season/art/build.py fit  [name ...]   # raw → site/public/mascot-ny/... (same size as the original)

Run from the repo root. Specs: tools/season/art/specs.json. Raw outputs and logs stay in _tmp (not in git).
"""
import json
import os
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path.cwd()
ART = ROOT / "tools/season/art"
RAW = ROOT / "_tmp/season-art/raw"
IMG = Path.home() / ".claude/skills/gpt-image/scripts/img.py"
CHAR = ROOT / "_tmp/season-art/ref/goat_char_2.png"
SPECS = json.loads((ART / "specs.json").read_text(encoding="utf-8"))


def gen(name, spec):
    out = RAW / f"{name}.png"
    if out.exists():
        return f"{name}: exists"
    cmd = [sys.executable, "-I", str(IMG), "gen", spec["prompt"] + " Flat pure green #00FF00 background, nothing else.",
           "--bible", str(ART / spec.get("bible", "style_bible.txt")), "--key", "00ff00", "--pixel",
           "--aspect", spec.get("aspect", "square"), "-o", str(out)]
    for r in spec.get("refs", []):
        cmd += ["--ref", f"{ROOT / r['path']}={r['label']}"]
    if spec.get("goat", True):
        cmd += ["--ref", f"{CHAR}=the goat character to draw: exact look, fur colour, horns, hooves, outfit"]
    log = RAW / f"{name}.log"
    with open(log, "w", encoding="utf-8") as f:
        code = subprocess.call(cmd, stdout=f, stderr=subprocess.STDOUT, cwd=ROOT)
    return f"{name}: {'ok' if code == 0 and out.exists() else 'FAILED, see ' + str(log)}"


def unkey(im):
    a = np.array(im.convert("RGBA"))
    g = (a[:, :, 1] > 180) & (a[:, :, 0] < 120) & (a[:, :, 2] < 120)
    a[g, 3] = 0
    a[:, :, 3] = np.where(a[:, :, 3] > 127, 255, 0)
    return Image.fromarray(a)


def segments(im, n):
    """Split a strip into n frames at the widest transparent column gaps."""
    alpha = np.array(im)[:, :, 3].max(axis=0) > 0
    runs, start = [], None
    for x, on in enumerate(alpha):
        if on and start is None:
            start = x
        if not on and start is not None:
            runs.append([start, x])
            start = None
    if start is not None:
        runs.append([start, len(alpha)])
    while len(runs) > n:  # merge the pair with the smallest gap
        gaps = [runs[i + 1][0] - runs[i][1] for i in range(len(runs) - 1)]
        i = int(np.argmin(gaps))
        runs[i:i + 2] = [[runs[i][0], runs[i + 1][1]]]
    if len(runs) != n:
        raise ValueError(f"found {len(runs)} frames, expected {n}")
    return [im.crop((a, 0, b, im.height)) for a, b in runs]


def place(art, cell, ref_cell, anchor):
    """Scale `art` (cropped to its content) to the height of the original content, put it where it was."""
    art = art.crop(art.getbbox())
    box = ref_cell.getbbox() or (0, 0, cell[0], cell[1])
    bw, bh = box[2] - box[0], box[3] - box[1]
    k = min(bh / art.height, cell[0] / art.width, cell[1] / art.height)
    w, h = max(1, round(art.width * k)), max(1, round(art.height * k))
    art = art.resize((w, h), Image.LANCZOS)
    art = unkey(art)
    out = Image.new("RGBA", cell, (0, 0, 0, 0))
    cx = (box[0] + box[2]) / 2
    x = {"right": cell[0] - w, "left": 0}.get(anchor, round(cx - w / 2))
    x = min(max(0, x), cell[0] - w)
    y = box[3] - h if anchor != "fill" else 0
    out.alpha_composite(art, (x, max(0, y)))
    return out


def fit(name, spec):
    src = ROOT / spec["orig"]
    dst = ROOT / spec["orig"].replace("/mascot/", "/mascot-ny/").replace("/case/", "/case-ny/")
    orig = Image.open(src).convert("RGBA")
    raw = unkey(Image.open(RAW / f"{name}.png"))
    frames = spec.get("frames", 1)
    if spec.get("mode") == "full":  # the art IS the canvas (peeks cut by the edges)
        out = raw.resize(orig.size, Image.LANCZOS)
        out = unkey(out)
    else:
        fw = orig.width // frames
        parts = segments(raw, frames) if frames > 1 else [raw]
        out = Image.new("RGBA", orig.size, (0, 0, 0, 0))
        for i, p in enumerate(parts):
            ref = orig.crop((i * fw, 0, (i + 1) * fw, orig.height))
            out.alpha_composite(place(p, (fw, orig.height), ref, spec.get("anchor", "center")), (i * fw, 0))
    dst.parent.mkdir(parents=True, exist_ok=True)
    if dst.suffix == ".webp":
        out.save(dst, "WEBP", lossless=False, quality=90, method=6)
    else:
        out.save(dst, optimize=True)
    return f"{name}: {dst.relative_to(ROOT)} {out.size}"


def main():
    cmd, names = sys.argv[1], sys.argv[2:] or list(SPECS)
    RAW.mkdir(parents=True, exist_ok=True)
    if cmd == "gen":
        with ThreadPoolExecutor(int(os.environ.get("JOBS", "3"))) as ex:
            for line in ex.map(lambda n: gen(n, SPECS[n]), names):
                print(line, flush=True)
    elif cmd == "fit":
        for n in names:
            try:
                print(fit(n, SPECS[n]))
            except Exception as e:  # noqa: BLE001 — report and go on with the rest
                print(f"{n}: FIT FAILED {e}")


if __name__ == "__main__":
    main()
