#!/usr/bin/env python3
"""Build the bundled 320x240 Swiss/pixel SSTVpoem test card.

Run from the repo root:
    python3 tools/make_test_card.py assets/test_card.png
Requires Pillow and the bundled fonts (res/font): Silkscreen + Fusion Pixel.
"""
from pathlib import Path
import sys
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
FONTS = ROOT / "android/app/src/main/res/font"
W, H = 320, 240

INK = (17, 17, 17)
PAPER = (255, 255, 255)
SIGNAL = (229, 50, 45)
RULE = (217, 217, 213)

def font(name, size):
    return ImageFont.truetype(str(FONTS / name), size)

silkscreen_bold = lambda s: font("silkscreen_bold.ttf", s)
silkscreen = lambda s: font("silkscreen_regular.ttf", s)
fusion = lambda s: font("fusion_pixel.ttf", s)

def text(draw, xy, s, f, fill=INK, anchor="la"):
    draw.text(xy, s, font=f, fill=fill, anchor=anchor)

def main(out_path):
    im = Image.new("RGB", (W, H), PAPER)
    d = ImageDraw.Draw(im)

    # Black masthead bar with wordmark and issue/red registration mark.
    d.rectangle((0, 0, W, 28), fill=INK)
    text(d, (10, 7), "SSTVPOEM", silkscreen_bold(14), PAPER)
    text(d, (W - 28, 9), "001", silkscreen(8), PAPER, anchor="ra")
    d.rectangle((W - 20, 9, W - 10, 19), fill=SIGNAL)

    # Meta line.
    text(d, (10, 37), "CQ CQ CQ DE SSTVPOEM", silkscreen(9), INK)
    text(d, (W - 10, 37), "ROBOT 36", silkscreen(9), INK, anchor="ra")
    d.line((10, 51, W - 10, 51), fill=RULE, width=1)

    # Huge word POEM, measured so it sits between the rules without clipping.
    big = fusion(76)
    bbox = d.textbbox((0, 0), "POEM", font=big, anchor="la")
    text_w = bbox[2] - bbox[0]
    x = (W - text_w) // 2 - bbox[0]
    # Vertically centre the glyph box in the 56..126 band.
    bbox2 = d.textbbox((0, 0), "POEM", font=big, anchor="la")
    glyph_h = bbox2[3] - bbox2[1]
    y = 56 + (70 - glyph_h) // 2 - bbox2[1]
    text(d, (x, y), "POEM", big, INK)
    # Red pixel full-stop after the word: the one signal-red mark in the poster.
    if x + text_w + 8 + 12 <= W - 10:
        d.rectangle((x + text_w + 8, y + bbox2[3] - 14, x + text_w + 8 + 12, y + bbox2[3] - 2), fill=SIGNAL)

    # Calibration strip: grey steps then colour blocks.
    y0, h = 136, 21
    greys = [0, 32, 64, 96, 128, 160, 192, 224, 255]
    gw = (W - 20) // len(greys)
    for i, g in enumerate(greys):
        d.rectangle((10 + i * gw, y0, 10 + (i + 1) * gw - 1, y0 + h), fill=(g, g, g))
    colors = [(229, 50, 45), (255, 178, 42), (255, 230, 90), (46, 148, 92),
              (45, 107, 190), (110, 70, 160), (255, 255, 255), (17, 17, 17)]
    cw = (W - 20) // len(colors)
    for i, c in enumerate(colors):
        d.rectangle((10 + i * cw, y0 + h + 2, 10 + (i + 1) * cw - 1, y0 + h + 2 + h), fill=c)
    # 1px separators keep the test chart honest about sampling edges.
    for i in range(1, len(greys)):
        d.line((10 + i * gw, y0, 10 + i * gw, y0 + h), fill=PAPER, width=1)
    for i in range(1, len(colors)):
        d.line((10 + i * cw, y0 + h + 2, 10 + i * cw, y0 + h + 2 + h), fill=PAPER, width=1)

    # Lower editorial block.
    text(d, (10, 185), "慢扫描电视", fusion(16), INK)
    text(d, (10, 206), "SLOW SCAN TELEVISION", silkscreen(8), INK)
    text(d, (W - 10, 185), "RECEIVE / ENCODE", silkscreen(8), INK, anchor="ra")
    text(d, (W - 10, 199), "CQ DE SSTVPOEM", silkscreen(8), INK, anchor="ra")

    # Inverse footer bar.
    d.rectangle((0, H - 18, W, H), fill=INK)
    text(d, (10, H - 14), "SSTVPOEM / TEST CARD 2026", silkscreen(8), PAPER)
    text(d, (W - 10, H - 14), "320 x 240", silkscreen(8), PAPER, anchor="ra")

    out = Path(out_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    im.save(out)
    im.resize((W * 3, H * 3), Image.Resampling.NEAREST).save(out.with_name(out.stem + "@3x.png"))
    print(f"wrote {out} ({out.stat().st_size} bytes)")

if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "assets/test_card.png")
