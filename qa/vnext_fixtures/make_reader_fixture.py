#!/usr/bin/env python3
"""Render original QA pages and an importable local CBZ; never include in the Android app."""
from argparse import ArgumentParser
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

from PIL import Image, ImageDraw, ImageFont, features

WORK = "VNEXT QA - Original test pages"
SIZE = (720, 1000)

PAGES = (
    {
        "id": "ja-vertical-single", "language": "ja", "orientation": "vertical",
        "columns": ("今は大丈夫？",),
        "arabic": "هل أنت بخير الآن؟",
        "note": "Preserve the question and the meaning of now; use neutral Arabic.",
    },
    {
        "id": "ja-vertical-two-columns", "language": "ja", "orientation": "vertical",
        "columns": ("雨が強くなった。", "ここで待とう。"),
        "arabic": "اشتدّ المطر. لننتظر هنا.",
        "note": "Read the right column first. Preserve the invitation, not a command.",
    },
    {
        "id": "ja-horizontal-control", "language": "ja", "orientation": "horizontal",
        "lines": ("駅まで一緒に行こう。",),
        "arabic": "لنذهب إلى المحطة معًا.",
        "note": "Horizontal control; preserve the destination and together.",
    },
    {
        "id": "en-complex-background", "language": "en", "orientation": "horizontal",
        "lines": ("Keep your voice down.", "They might hear us."),
        "arabic": "اخفض صوتك. قد يسمعوننا.",
        "note": "Two sentences on textured art; preserve curves and offer readable fallback.",
        "art": True,
    },
)


def render(case, jp, latin):
    image = Image.new("RGB", SIZE, (246, 246, 246))
    draw = ImageDraw.Draw(image)
    draw.rectangle((48, 50, 672, 950), fill=(228, 228, 228), outline=(22, 22, 22), width=4)
    if case.get("art"):
        for y in range(52, 948):
            shade = 116 + y * 110 // 1000
            draw.line((51, y, 669, y), fill=(shade, shade, shade), width=1)
        for x in range(-380, 680, 36):
            # Deliberate fine artwork extends through and beyond the text area.
            draw.line((max(51, x), max(60, 60 + (51 - x)), min(669, x + 460),
                       min(940, 520 + min(0, 669 - x - 460))), fill=(165, 165, 165), width=2)
        for size in (95, 130, 176, 220):
            draw.arc((360-size, 500-size, 360+size, 500+size), 10, 347, fill=(108, 108, 108), width=3)
        for y, line in zip((416, 470), case["lines"]):
            draw.text((360, y), line, font=latin, fill=(13, 13, 13), anchor="mt", stroke_width=1)
    else:
        draw.ellipse((103, 112, 617, 850), fill=(255, 255, 255), outline=(25, 25, 25), width=5)
        draw.polygon(((300, 812), (345, 909), (388, 835)), fill=(255, 255, 255))
        if "columns" in case:
            cols = case["columns"]
            for x, line in zip((407, 313) if len(cols) == 2 else (360,), cols):
                draw.text((x, 214), line, font=jp, direction="ttb", language="ja",
                          fill=(16, 16, 16), anchor="mt")
        else:
            draw.text((360, 406), case["lines"][0], font=jp, direction="ltr",
                      language="ja", fill=(16, 16, 16), anchor="mm")
    buf = BytesIO()
    image.save(buf, format="PNG", optimize=True)
    return buf.getvalue()


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--jp-font", type=Path, required=True, help="Noto Sans CJK JP file (.ttc or .otf)")
    parser.add_argument("--jp-index", type=int, default=0)
    parser.add_argument("--latin-font", type=Path, required=True)
    args = parser.parse_args()
    if not features.check_feature("raqm"):
        parser.error("Pillow must have libraqm support for proper Japanese vertical typesetting")
    args.out.mkdir(parents=True, exist_ok=True)
    work = args.out / "local" / WORK
    work.mkdir(parents=True, exist_ok=True)
    jp = ImageFont.truetype(str(args.jp_font), 40, index=args.jp_index)
    latin = ImageFont.truetype(str(args.latin_font), 33)
    records = []
    with ZipFile(work / "Chapter 01.cbz", "w") as cbz:
        for idx, case in enumerate(PAGES, 1):
            payload = render(case, jp, latin)
            name = f"{idx:03d}.png"
            member = ZipInfo(name)
            member.compress_type = ZIP_DEFLATED
            cbz.writestr(member, payload)
            text = "".join(case["columns"]) if "columns" in case else " ".join(case["lines"])
            records.append({
                "id": case["id"], "image": name, "language": case["language"],
                "orientation": case["orientation"], "sha256": sha256(payload).hexdigest(),
                "expected_ocr": text, "arabic_reference": case["arabic"], "note": case["note"],
            })
    (args.out / "references.json").write_text(
        json.dumps({"kind": "authored_smoke_fixture_not_benchmark", "pages": records},
                   ensure_ascii=False, indent=2) + "\n", encoding="utf-8",
    )
    with (args.out / "reference.jsonl").open("w", encoding="utf-8") as stream:
        for record in records:
            row = {
                "id": record["id"],
                "script": f'ja-{record["orientation"]}' if record["language"] == "ja" else record["language"],
                "source": record["expected_ocr"],
                "arabic_reference": record["arabic_reference"],
            }
            stream.write(json.dumps(row, ensure_ascii=False) + "\n")
    print(f"Rendered {len(records)} original local pages in {work / 'Chapter 01.cbz'}")
    print("No OCR or translation has been run by this generator.")


if __name__ == "__main__":
    main()
