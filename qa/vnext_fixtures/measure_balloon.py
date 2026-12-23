"""Run pinned BubblePop on the original smoke CBZ. Raw segmentation only."""
import argparse
import hashlib
import io
from pathlib import Path
import zipfile

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageDraw

MODEL = Path(__file__).resolve().parents[2] / "app/src/main/assets/studio-balloon/model_fp32.onnx"


def predict(session, image):
    gray = image.convert("L")
    ratio = min(768 / gray.width, 1024 / gray.height)
    w, h = round(gray.width * ratio), round(gray.height * ratio)
    x, y = (768 - w) // 2, (1024 - h) // 2
    data = np.ones((1, 1024, 768, 1), dtype=np.float32)
    data[0, y:y+h, x:x+w, 0] = np.asarray(gray.resize((w, h), Image.Resampling.NEAREST)) / 255
    logits = session.run(["logits"], {"image": (data - .449) / .226})[0]
    mask = logits.reshape(1024, 768, 3)[y:y+h, x:x+w, 0] >= 0
    return np.asarray(Image.fromarray(mask).resize(gray.size, Image.Resampling.NEAREST))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("cbz")
    args = parser.parse_args()
    if hashlib.sha256(MODEL.read_bytes()).hexdigest() != "6a3973677f55b4cac1618714e0565af5f41c9a2158068353abd98e115de4e319":
        raise ValueError("Run scripts/fetch_studio_balloon_model.py")
    session = ort.InferenceSession(str(MODEL), providers=["CPUExecutionProvider"])
    with zipfile.ZipFile(args.cbz) as pages:
        for number in range(1, 5):
            image = Image.open(io.BytesIO(pages.read(f"{number:03}.png")))
            mask = predict(session, image)
            if number == 4:
                print("Free text page mask coverage", float(mask.mean()))
                continue
            target = Image.new("1", image.size)
            ImageDraw.Draw(target).ellipse((103, 112, 617, 850), fill=1)
            region = np.asarray(target)
            print(number, "IoU", (region & mask).sum() / (region | mask).sum())


if __name__ == "__main__":
    main()
