#!/usr/bin/env python3
"""Score actual device OCR against a held-out transcript and summarize blind Arabic review."""
import argparse
from collections import defaultdict
import json
from pathlib import Path
import unicodedata


def read_index(path):
    rows = {}
    with path.open(encoding="utf-8") as stream:
        for line_no, line in enumerate(stream, 1):
            if not line.strip():
                continue
            row = json.loads(line)
            if not isinstance(row, dict):
                raise ValueError(f"{path}:{line_no}: expected an object")
            key = row.get("id")
            if not isinstance(key, str) or not key.strip() or key != key.strip() or key in rows:
                raise ValueError(f"{path}:{line_no}: empty, padded or duplicate id")
            rows[key] = row
    return rows


def normalize(text, script):
    # NFC keeps different words, kanji and punctuation distinct. Ignore artificial
    # OCR line breaks for Japanese and collapse inter-word spacing elsewhere.
    text = unicodedata.normalize("NFC", text)
    if script in {"ja-vertical", "ja-horizontal"}:
        return "".join(text.split())
    return " ".join(text.split())


def distance(reference, predicted):
    # A bounded pair length avoids unexpectedly quadratic work on entire books.
    if max(len(reference), len(predicted)) > 4000:
        raise ValueError("keep each OCR example under 4001 characters")
    prior = list(range(len(predicted) + 1))
    for i, a in enumerate(reference, 1):
        cur = [i]
        for j, b in enumerate(predicted, 1):
            cur.append(min(cur[-1] + 1, prior[j] + 1, prior[j - 1] + (a != b)))
        prior = cur
    return prior[-1]


def score(references, predictions, reviews=None):
    if not references:
        raise ValueError("reference manifest is empty")
    reviews = reviews or {}
    for label, rows in [("prediction", predictions), ("review", reviews)]:
        if unknown := rows.keys() - references.keys():
            raise ValueError(f"unknown {label} id: {min(unknown)}")
    groups = defaultdict(lambda: {"examples": 0, "missing_ocr": 0, "missing_arabic": 0,
                                   "source_characters": 0, "edits": 0, "reviews": 0,
                                   "fidelity_total": 0, "fluency_total": 0, "critical_errors": 0})
    for key, ref in references.items():
        script = ref.get("script")
        source = ref.get("source")
        if not isinstance(script, str) or not script.strip() or not isinstance(source, str):
            raise ValueError(f"{key}: reference requires script and source strings")
        if script == "overall":
            raise ValueError(f"{key}: reserved script name")
        source = normalize(source, script)
        if not source:
            raise ValueError(f"{key}: empty reference text")
        pred = predictions.get(key, {"ocr": "", "arabic": ""})
        if not all(isinstance(pred.get(field), str) for field in ("ocr", "arabic")):
            raise ValueError(f"{key}: prediction requires ocr and arabic strings")
        ocr = normalize(pred["ocr"], script)
        arabic_present = bool(pred["arabic"].strip())
        edits = distance(source, ocr)
        review = reviews.get(key)
        if review is not None:
            if not arabic_present:
                raise ValueError(f"{key}: cannot review a missing Arabic result")
            for field in ("fidelity", "fluency"):
                grade = review.get(field)
                if type(grade) is not int or not 0 <= grade <= 4:
                    raise ValueError(f"{key}: {field} must be an integer 0–4")
            if type(review.get("critical_error")) is not bool:
                raise ValueError(f"{key}: critical_error must be true or false")
        for group in (groups[script], groups["overall"]):
            group["examples"] += 1
            group["missing_ocr"] += not ocr
            group["missing_arabic"] += not arabic_present
            group["source_characters"] += len(source)
            group["edits"] += edits
            if review is not None:
                group["reviews"] += 1
                group["fidelity_total"] += review["fidelity"]
                group["fluency_total"] += review["fluency"]
                group["critical_errors"] += review["critical_error"]

    for group in groups.values():
        group["ocr_character_error_rate"] = group["edits"] / group["source_characters"]
        count = group["reviews"]
        group["arabic_fidelity_mean"] = group.pop("fidelity_total") / count if count else None
        group["arabic_fluency_mean"] = group.pop("fluency_total") / count if count else None
        group["critical_errors"] = group["critical_errors"] if count else None
    return dict(groups)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference", type=Path, required=True)
    parser.add_argument("--predictions", type=Path, required=True)
    parser.add_argument("--reviews", type=Path)
    args = parser.parse_args()
    try:
        report = score(read_index(args.reference), read_index(args.predictions),
                       read_index(args.reviews) if args.reviews else None)
    except (OSError, ValueError) as exc:
        parser.error(str(exc))
    print(json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
