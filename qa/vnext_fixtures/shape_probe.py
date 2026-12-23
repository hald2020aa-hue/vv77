"""Original, synthetic segmentation stress cases. No source artwork or OCR required."""
import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont



def scene(kind):
    image = Image.new("RGB", (480, 640), "#8090A0")
    draw = ImageDraw.Draw(image)
    for y in range(0, 640, 30):
        draw.line((0, y, 480, y + 120), fill="#536680", width=3)
    target = Image.new("1", image.size)
    mask = ImageDraw.Draw(target)
    box = (75, 215, 405, 425)
    paper = {"dark": "#221933", "color": "#f3db89"}.get(kind, "white")
    if kind == "spiky":
        points = []
        for i in range(64):
            angle = math.pi * i / 32
            scale = 1 if i % 2 else 1.2
            points.append((240 + 165 * scale * math.cos(angle), 320 + 105 * scale * math.sin(angle)))
        draw.polygon(points, fill=paper, outline="black", width=3)
        mask.polygon(points, fill=1)
    elif kind == "narration":
        draw.rectangle(box, fill=paper, outline="black", width=4)
        mask.rectangle(box, fill=1)
    else:
        draw.ellipse(box, fill=paper, outline="black", width=4)
        mask.ellipse(box, fill=1)
        if kind == "translucent":
            for y in range(0, 640, 30):
                draw.line((0, y, 480, y + 120), fill="#aab3c3", width=3)
    font = ImageFont.truetype("DejaVuSans.ttf", 25)
    draw.multiline_text((240, 320), "WE SHOULD\nLEAVE NOW.", font=font, anchor="mm",
                        align="center", fill="white" if kind == "dark" else "black")
    draw.text((16, 530), "EXAMPLE.ORG", font=font, fill="white")
    return image, np.asarray(target)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    for kind in ("oval", "spiky", "narration", "color", "dark", "translucent"):
        page, truth = scene(kind)
        page.save(args.output / f"{kind}.png")
        truth.tofile(args.output / f"{kind}.mask")


if __name__ == "__main__":
    main()
