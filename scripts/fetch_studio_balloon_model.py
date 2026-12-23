#!/usr/bin/env python3
"""Fetch the licensed, pinned BubblePop FP32 model into the APK assets before build."""
import hashlib
from pathlib import Path
from urllib.request import urlopen, Request
import tempfile

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / "app/src/main/assets/studio-balloon/model_fp32.onnx"
URL = "https://raw.githubusercontent.com/xulihang/speech-balloon-segmentation/a6a5abae641891e80ef6eaf28d307c808ad5657d/models/model_fp32.onnx"
SHA256 = "6a3973677f55b4cac1618714e0565af5f41c9a2158068353abd98e115de4e319"
def digest(data):
    return hashlib.sha256(data).hexdigest()

def main():
    if DEST.is_file() and digest(DEST.read_bytes()) == SHA256:
        print("Verified existing BubblePop model")
        return
    DEST.parent.mkdir(parents=True, exist_ok=True)
    with urlopen(Request(URL, headers={"User-Agent": "Manga-Virus-Model-Build/1"}), timeout=45) as response:
        data = response.read(6_000_001)
    if len(data) > 6_000_000 or digest(data) != SHA256:
        raise RuntimeError("Unexpected BubblePop model size or checksum; refusing package")
    with tempfile.NamedTemporaryFile(dir=DEST.parent, delete=False) as part:
        part.write(data)
        path = Path(part.name)
    path.replace(DEST)
    print("Verified pinned BubblePop model")

if __name__ == "__main__":
    main()
