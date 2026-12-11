# VNEXT acceptance on a test copy

**Status: not run on a phone.** A build, static checks and synthetic fixtures do not pass this checklist. Record the commit SHA, app version, phone model, Android version and evidence for each result. Use authorized manga pages; record metrics locally, without sending page images or dialogue to external translation services.

## Before installing over any copy
- Keep the user's working install. Export a backup and rehearse its restore with a disposable test installation. Independently verify a known downloaded chapter offline; a database backup does not prove its page files were copied.
- Obtain the APK for the **exact** installed original and use Android SDK Build Tools:
  `python3 qa/vnext/check_upgrade_pair.py old-base.apk candidate.apk --aapt /path/to/aapt --apksigner /path/to/apksigner`
  The helper verifies both signatures then checks application ID, version code and certificate fingerprints. It does not install, grant permissions or prove data preservation. Differing certificates are blocked even if a lineage might be valid; that case needs a verified signing review, not an uninstall. A temporary CI debug APK is not an update to an existing production app.
- After the metadata check, upgrade a backed-up test copy with the same identity; compare library/category totals, one representative saved item and reading position, bookmarked chapters, settings, and offline downloaded folders before and after. Record both successful and failed checks, without original private data in CI.

## Foldable reader and interaction
1. Samsung Galaxy Z Fold 4 SM-F936U1; record Android and screen mode. Repeat key flows on Android 16 when a device image is available. Start on an interior page, zoom and scroll, translate, switch between one- and two-page spreads, rotate, fold, and unfold. Record chapter/page, scroll and zoom separately: passing page restore does not pass zoom or offset. No stale translation from a different page or chapter.
2. On outer and inner screens, drag the floating button without triggering translation; verify saved position then reset it. One tap starts translation; later taps toggle original and cached translation. Toggle all four modes without leaving the chapter. Observe narrow Arabic wrapping, mixed numbers and punctuation, and contrast over artwork.
3. Test automatic page translation during fast scroll, while changing chapter and after turning automatic mode off. Explicitly test retry, cancel and model-missing flows. Repeat with the page already downloaded and internet disabled.
4. Open the ten original UI areas. Use real records and at least one empty/error state where relevant. Inspect theme contrast, cutout, RTL, focus, large text, screen changes and nonblocking loading. In sources, distinguish listing from successful browsing, searching, opening images and downloading; record inaccessible sources with reason.

## Quality comparison and downloads
- In automatic language detection, verify that a timed-out OCR model does not prevent another model from recognizing the page. Cancel a scan by rapidly changing chapters while OCR is active; check Logcat for use of a recycled bitmap and confirm no stale overlay appears. The JVM tests exercise resource ownership, not actual ML Kit execution.
- Start with the [original local-reader fixture](../qa/vnext_fixtures/README.md) for a repeatable smoke run. The fixture is not held-out and its generation does not run OCR.
- Use the same authorized held-out pages before and after: English, Japanese horizontal/vertical, Chinese and Korean, plus complex art, small text and long Webtoon strips. Transcribe reference lines independently and record character error rate; report failures and script-specific counts separately. Compare Arabic blindly for fidelity, naturalness, names, omissions and invented text. Record where meaning was ambiguous.
- Compare safe ink replacement to fallback, original image integrity, first-page latency, translation latency and memory under the same hardware and cache state; don't estimate improvement without measurement.
- Interrupt one download, retry or resume, then verify the exact page set and an earlier completed chapter. Check queue progress and honest notifications after permission changes and network loss. Only claim byte-range resume on verified server support.

## Matching the 27 November 2026 reference build
- The reference [run 46078496430](https://github.com/hald2020aa-hue/vv77/actions/runs/46078496430/job/140771737725), commit `291a88e`, recorded application ID `eu.kanade.tachiyomi.enhanced.debugJ2K`, version code `117`, and a **temporary GitHub CI** signing certificate. Its public SHA-256 fingerprint was `f2f052b435fa921444c1c0ad2eea7b0121d9f241ae0e74499573f6d7b5204deb`. Confirm the installed copy came from this exact artifact; other builds on that date can have a different signer. The APK and public certificate cannot recreate the original private key.
- Only if the original matching keystore is available through the existing restricted CI signing configuration: manually run the Quality gate on the VNEXT branch with the confirmed installed APK's fingerprint and version code. A matching ID, certificate, and equal-or-higher version code are required before the artifact is labeled checked-signing. A missing key or mismatching signer stops that run. A different new permanent certificate cannot update that old installation. Once a first permanent-signed build is installed on a backed-up test copy, use its exact APK as the baseline for subsequent updates. Do not share signing keys or passwords in chat or commit them to Git.

## Before calling a build final

- Link the exact candidate commit, successful tests, ARM64 artifact, and verification of the permanent certificate, application ID, and version code. A successful build is a candidate, not a device result.
- Test the candidate through the existing reader: compare Japanese vertical and horizontal OCR and blinded Arabic quality against the baseline on the same authorized pages; record source and display failures. Preserve original artwork when erasure is not safe.
- Record the ten screen checks, both Z Fold screens, the backed-up update or restore rehearsal, and any unsupported claims. Leave this release a candidate if required device or quality evidence is missing. Do not equate a smoke fixture, structural check, or unit test with these end-to-end results.
