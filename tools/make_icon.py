#!/usr/bin/env python3
"""Generate the SITV Poem adaptive-icon foreground and a preview icon.

Design: a black 6x7 pixel 'S' on white, with one signal-red pixel full stop.
"""
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
INK = (17, 17, 17, 255)
SIGNAL = (229, 50, 45, 255)
CLEAR = (0, 0, 0, 0)

# 6 x 7 S, blocky and unambiguous at 48dp.
S = [
    "011110",
    "110000",
    "110000",
    "011110",
    "000011",
    "000011",
    "111110",
]

def draw_mark(size=432, safe=288, grid_block=None):
    """Transparent foreground with the mark inside a centered safe square."""
    im = Image.new("RGBA", (size, size), CLEAR)
    d = ImageDraw.Draw(im)
    cols, rows = 6, 7
    block = grid_block or (safe // 8)
    w, h = cols * block, rows * block
    x0 = (size - w) // 2
    y0 = (size - h) // 2
    for ry, row in enumerate(S):
        for cx, ch in enumerate(row):
            if ch == "1":
                d.rectangle((x0 + cx * block, y0 + ry * block,
                             x0 + (cx + 1) * block - 1, y0 + (ry + 1) * block - 1), fill=INK)
    # Red full stop, two 'pixels' wide, sitting on the baseline.
    dot = block
    dx = x0 + w + block // 2
    dy = y0 + h - dot
    d.rectangle((dx, dy, dx + dot - 1, dy + dot - 1), fill=SIGNAL)
    return im

def main():
    res = ROOT / "android/app/src/main/res"
    (res / "drawable-nodpi").mkdir(parents=True, exist_ok=True)
    (res / "mipmap-anydpi-v26").mkdir(parents=True, exist_ok=True)
    icon = draw_mark(432, 288)
    icon.save(res / "drawable-nodpi/ic_launcher_foreground.png")
    adaptive = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/paper" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
"""
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        (res / "mipmap-anydpi-v26" / name).write_text(adaptive)
    # 512px preview on a squircle-ish white tile for README / release.
    preview = Image.new("RGBA", (640, 640), (244, 244, 241, 255))
    mark = Image.new("RGBA", (512, 512), (255, 255, 255, 255))
    mark.alpha_composite(draw_mark(432, 288).resize((512, 512), Image.Resampling.LANCZOS))
    mask = Image.new("L", (512, 512), 0)
    md = ImageDraw.Draw(mask)
    md.rounded_rectangle((0, 0, 511, 511), radius=112, fill=255)
    preview.paste(mark, (64, 64), mask)
    (ROOT / "assets").mkdir(exist_ok=True)
    preview.convert("RGB").save(ROOT / "assets/icon.png")
    print("wrote icon foreground + adaptive xml + assets/icon.png")

if __name__ == "__main__":
    main()
