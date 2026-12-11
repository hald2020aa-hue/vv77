# VNEXT translation quality evaluation

The automated scorer does not run ML Kit or assess Arabic meaning. Run it only on
observed device output. The committed fixtures and policy tests are not scores
for real manga or old-versus-new builds. The [local reader smoke fixture](../qa/vnext_fixtures/README.md) includes an importable CBZ and a scorer-compatible reference JSONL.

1. Select the same permission-cleared held-out panels for the baseline and
   candidate. Balance vertical Japanese, horizontal Japanese, English and
   other supported scripts. Include small text, multi-column bubbles and
   nontrivial artwork. Keep the source transcription independent from either APK.
2. On each phone/build, use the same OCR language, model installation,
   display mode and page image. Note the build SHA, Android version, device,
   local model state, and timings separately. Run with clean result caches or
   explicitly recheck OCR. Use the Translation Panel to copy the recognized
   source and Arabic output, not a manual correction or glossary override.
3. Create a private UTF-8 JSONL reference file. Give each bubble an unambiguous
   fixture ID such as `vertical_01/bubble_02`; compare the same bubble in both
   APKs. Preserve observed text order if multiple OCR blocks belong to one
   reference bubble; record unassigned output separately as a detection error.
   A reference line has `id`, `script`, and `source`. Use `ja-vertical` and
   `ja-horizontal` to separate the layouts. An optional `arabic_reference` can
   help a reviewer, but is not scored as the only valid wording.
4. Predictions use `id`, `ocr`, and `arabic`; leave strings empty or omit the
   row if the app produced no result. Never replace a failed sample with a
   different one. Measure detection misses/extra blocks and review critical
   visual problems separately; the scorer tracks missing OCR/Arabic and CER.
5. For each build, ask a reviewer who is fluent in both languages to rate
   the Arabic without build labels. Use `fidelity` and `fluency` on a 0–4
   integer scale: 0 unusable, 1 major faults, 2 partial success, 3 minor faults,
   4 fully faithful/natural. Mark `critical_error` for polarity reversal,
   invented meaning, wrong speaker/character, or omitted key meaning.
   Reviews use `id`, `fidelity`, `fluency`, and `critical_error`. Blank Arabic
   results are tracked separately, not rated. Always report review coverage
   alongside scores and compare paired cases; a score based on fewer results
   can hide regression.
6. Run the scorer separately for baseline and candidate (no uploads):

   ```sh
   python3 qa/vnext/evaluate_translation_quality.py --reference reference.jsonl \
     --predictions candidate.jsonl --reviews candidate-blind-review.jsonl
   ```

CER is the sum of Unicode edit distances divided by reference length; it can
exceed 100% for heavy insertion. Japanese line breaks are ignored but order
and punctuation matter. Arabic semantic fidelity is a human rating, not
string similarity. A null rating means no human review was supplied. Keep
untested scripts and unverified device results out of release claims.
