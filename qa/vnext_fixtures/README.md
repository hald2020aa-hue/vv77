# Original local-reader smoke fixture

These four original pages exercise the app through its existing Local Source. They are engineering fixtures, not manga content for distribution, a blinded benchmark, or evidence that ML Kit recognized anything. The generator never reads a user's downloads or sends anything to a server.

## Build and load the fixture

Run with Python, Pillow built with libraqm, and locally installed Japanese and Latin fonts. Example on a Linux machine with Noto Sans CJK JP and DejaVu Sans:

```sh
python3 qa/vnext_fixtures/make_reader_fixture.py --out /tmp/vnext-fixture \
  --jp-font /usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc \
  --latin-font /usr/share/fonts/truetype/dejavu/DejaVuSans.ttf
unzip -t "/tmp/vnext-fixture/local/VNEXT QA - Original test pages/Chapter 01.cbz"
```

Copy the generated **work folder** `VNEXT QA - Original test pages` into the test device's existing local-manga folder (the app also looks under `Tachiyomi/local` in shared storage). Open it via **Local Source**, not via an online source. Keep the reference files on the evaluation machine. Do not import them as additional pages. Use the permanent-signed build over a separate or backed-up installation; do not delete an old installation just to run this fixture.

## What to check in the reader

1. Select Japanese manually for pages 1–3 and English for page 4. Repeat separately with automatic language detection; record model selection, a blank result, or a failure instead of excluding difficult pages. Copy the actual OCR and Arabic from the Translation Panel. In page 2, record text in the displayed order and compare the right-hand column followed by the left. Page 3 is a horizontal control.
2. On page 4, verify that thin lines and arcs remain intact, the original text is not erased over uncertain artwork, and a nearby outlined translation is legible without colliding with OCR regions. If space is insufficient, switch to the Translation Panel and record that outcome. Repeat zoom, scroll, orientation changes, and both Fold screens.
3. Keep separate records for the old and new builds, with app version, device and Android, language/model selection, page ID and the actual observations. `reference.jsonl` is input for offline scoring and `references.json` has the expected page order, image hashes, and review notes. Alternative Arabic wording is valid when the meaning is preserved.
4. Treat these as smoke cases only; add a separate held-out set of authorized pages for accuracy, fidelity, fluency and before/after claims. Record UI, offline, and migration results separately using [device acceptance](../../docs/VNEXT_DEVICE_ACCEPTANCE.md).
