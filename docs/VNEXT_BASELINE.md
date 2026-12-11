# Ultimate Plus VNEXT: baseline and first change
Baseline: `291a88e3a1b3649b849818a021b1a2d22e0b3c41` on `design/neon-reference-refined`.
That ref already contains `main`, `fix/materialbutton-crash` and `feature/storage-phase2`.
The isolated VNEXT branch does not change those refs.

| Area | What the checked-out source establishes | Not established |
| --- | --- | --- |
| Build and identity | One Android :app module (Kotlin/Java, Android views and Compose); dev neon application ID is `eu.kanade.tachiyomi.enhanced.debugJ2K`, version code 117 (113 + 4); compile/target SDK 37. | Certificate of the previously installed APK, upgrade compatibility, and Android 16 runtime. |
| Sources and search | SourceManager, built-in source implementations, extension discovery/loading and browse/search controllers present. No source code or IDs modified in this commit. | Installed extension inventory and end-to-end source/search/detail/chapter/image/download outcomes. |
| Library and data | DatabaseHelper, migrations, library/reader-history controls, backup/restore packages and separate stored preferences; none modified. | Migration and restoration outcomes on real pre-existing data. |
| Reader and foldables | ReaderActivity uses pager and Webtoon viewers, ReaderPageImageView and AndroidX WindowInfoTracker. | Actual cover/inner-screen fold behavior, deep-link transitions, gesture stability and memory/scroll metrics. |
| Downloads and notifications | DownloadManager, downloader, status observers and notification infrastructure exist; none modified. | Pause/restart behavior, retention and recovery under connectivity loss or process death. |
| OCR and Arabic | Existing ML Kit Latin/Japanese/Korean/Chinese recognizers, page prioritization, on-device English-to-Arabic translation with an English pivot for CJK, bounded text cache, and normalized overlay geometry. | Actual OCR accuracy by script (especially vertical Japanese), contextual quality, image-safe text removal, and 4-mode UX. |
| Shared element crash | The reference already removed SafeContainerTransformCallback; NeonGradientButton draws its gradient without replacing MaterialButton's managed background. Static guards found no violation. | Reproducing and verifying the original Reader transition on-device with the supplied crash and the updated binary. |

## First correctness change
A chapter translation session used page index alone in multiple reader UI consumers, even though pages from different chapters share indexes. Lookups now require a matching chapter ID and page index, including sheet, diagnostics, banner taps, editing, and spread overlays. Clear overlays for holders that no longer belong to the active chapter. Existing translators, source files, stored data, and schema are unchanged. Added a JVM regression for same-index chapters, errors and missing pages. The existing CI is scoped to one ARM64 APK on this VNEXT branch, with a package check; the workflow for trusted-main stable signing is unchanged.

## Evidence and limits
- Local (static only): V22 resource and MaterialButton risk audits; V6 translation wiring; V12 translation recovery; 39/39 Ultimate Plus integration checks. Resource audit reports the expected MaterialButton-to-subclass warning.
- Local Android build attempt: Gradle wrapper download was blocked by unreachable network. No Android SDK/device configured here. New JVM test is committed for CI, not reported as passed locally.
- First baseline push on the isolated branch reached the GitHub compilation step but failed resolving the Kotlin plugin BOM with HTTP 429 from Maven Central (run 48839826719). Retry once via the next real commit before changing toolchain versions. Do not use a historical baseline APK as a VNEXT result.
- Still needed from the brief: crash log and interface/translation references, authorized multilingual test pages, and certificate evidence before asserting an in-place update. Never attach a signing key or password in chat.

## Visible-page translation and control
- Adds a native reader-only control in Ultimate Plus (no system overlay permission). Tap to process the visible page; if cached, toggle original/translation without calling the engine. Long-press opens panel, position reset and stop. The existing Appearance dialog also exposes visibility and reset. Dragging past Android touch slop cancels the standard click, and the saved position is relative to the available window.
- Automatic mode is opt-in and debounces page changes (300 ms). Superseded page jobs are cancelled and joined, with a bound on repeated model/detection failures. Chapter translation remains an explicit menu action. These paths use the existing on-device ML engine and text cache, not a new context model or inpainting.
- A nullable database chapter ID must never match an unbound translation session. Fixed the Kotlin argument mismatch from run 48840242421 and extended the chapter identity regression.
- JVM position and chapter identity tests are included; physical rotation, folding, tap/drag and accuracy tests remain unverified. The screenshot and raw crash-log requirement is withdrawn; authorized test pages and device measurements are still necessary to substantiate quality, not to start development.

## Translation presentation modes
- Reader settings and the floating button menu select Smart Replace, Dual Language, Bubble Subtitle, or Translation Panel; the legacy overlay remains selectable. Changing the mode uses the same chapter-scoped translation data and does not invoke OCR. The panel shows both languages or either language, and supports text selection, clipboard copy, correction via the existing editor and hiding without closing the reader.
- The conservative Smart Replace path only accepts detected bubbles with a uniform light border around an OCR region, limited neutral dark pixels and a bounded mask. It paints the sampled color over localized ink pixels, then draws fully fitting Arabic. Unverified regions and old cached entries without masks use a compact subtitle when space allows, leaving the art untouched. The panel remains available for text that cannot safely fit. No stored manga image is modified.
- Mask geometry is normalized, included in eligible cache entries and projected onto merged spreads. Geometry and mode safety have deterministic JVM fixtures. This is not proof of accuracy on production pages; complex color inpainting, human Arabic evaluation, and device QA remain open.

## Local glossary, corrections, and typography
- The reader stores explicit corrections in durable private app preferences separate from the disposable OCR cache. Keys bind the correction to source/manga/chapter/page and normalized text and approximate region. A correction overrides the glossary and can be removed to recover the saved machine output without rerunning OCR. Edits are not applied or written in private reading.
- Each source has its own editable glossary. Exact text is matched directly; within a sentence, a rule may replace only the user-specified Arabic form when the original contains the corresponding term. Conflicting forms in one sentence are left untouched. This is terminology control, not a claim of improved general model reasoning.
- Arabic settings now adjust Android type family, weight, alignment and line spacing, preserving existing font-size/opacity controls. The older overlay is unchanged. No font, dialogue, or image is sent outside the device.
- Added deterministic JVM tests for rule scoping, ambiguous output, edit identity and typography bounds. Android compilation and device QA for this commit must be checked separately.

## OCR recovery and dialogue reading order
- Add a single bounded contrast-stretch retry for an OCR tile with little meaningful output or unusually noisy text. Only faded, nonflat luminance ranges qualify. The retry must score better before it is used. Coordinates are unchanged and original pixels, cached image files and downloads are never written.
- Normalization removes isolated zero-width OCR debris and redundant whitespace without stripping punctuation or joining separate bubbles. The text panel and correction picker use right-to-left, left-to-right, or vertical reading order from the current viewer. Only substantially overlapping duplicates with identical source text are suppressed from these lists.
- Long-press the translation button to explicitly rescan the current page with one of the existing OCR languages; this bypasses that page's cached result without purging other chapter data. Legacy reading and the chapter translation action remain available.
- Regression fixtures cover supported scripts as text, contrast decisions, reading direction and duplicate retention. Real OCR accuracy, arbitrary angled art and vertical Japanese quality still need evaluation on real authorized sample pages. The contrast/readability score is a heuristic, not a calibrated OCR confidence value.

## Smart Translation settings and model storage
- Ultimate Plus Settings now opens a separate Smart Translation section with default OCR language, Wi-Fi-only (default), any network, or downloaded-model-only policies. These policies govern model downloads, not manga-source networking. Download, status and delete use the official ML Kit RemoteModelManager for Arabic, Japanese, Korean and Chinese. English is built in; no downloadable English entry. Translation still runs on device; no network translation provider has been added. [ML Kit model management](https://developers.google.com/ml-kit/language/translation/android#explicitly_manage_translation_models)
- The settings panel shows the temporary OCR/translation disk size and can clear only validated translation-cache file names. An in-flight job from before the clear cannot repopulate that cache. Downloaded chapters, installed models, glossary and corrections are unaffected. Private reading bypasses disk cache reads and writes; open translation results may remain in memory until the reader closes.
- A compact slider preference keeps navigation at the bottom without disabling seeking or modifying existing vertical-mode settings.
- The V13 static contract still pins every original settings route; it now allows exactly one additional dev-only Smart Translation route. Unit coverage checks on-device model selection and conservative settings defaults. Real model download, offline pages, and Z Fold behavior require Android device validation.

## Download queue and file integrity
- Failed or missing pages now leave a chapter in ERROR rather than leaving a source stuck in DOWNLOADING. Finalization requires one nonempty base image for each expected page number; extra split segments do not count as additional pages. A failed directory rename cannot mark a chapter as downloaded.
- Retried chapters reuse valid completed staging files. An invalid copied reader-cache image falls back to the ordinary authorized source request. Existing completed locations are protected. Response byte counts are checked against Content-Length when available; zero-byte and unsupported partial HTTP responses are rejected. No unsafe byte-level resume or credential bypass is introduced. Authentication, not-found and rate-limit responses are not retried in the immediate loop.
- A split encode failure leaves the original page intact. Unit tests cover page-number integrity, split files, transfer completeness and retry eligibility; real network interruption/resume and physical storage tests remain open.

## Conservative reconstruction on light gradients
- In already detected bubbles, Smooth Gradient recovery estimates the light tinted background from the perimeter of the OCR region, then paints the estimated color only in bounded glyph runs. Masks with inconsistent edges, ambiguous chromatic differences, dark areas, or excessive coverage are rejected. The subtitle/panel fallback remains for arbitrary artwork; this is not general inpainting. Original manga pixels are never written back.
- Cached masks optionally store one color per run and keep old single-color cache entries readable. Added synthetic tests for recovering smooth gradients and declining edge/artwork cases. Real manga samples and on-device visual inspection remain outstanding.


## Reader position when reflowing or reopening
- Paged and Webtoon readers share a defensive resume policy for stale progress after a source changes page counts. An unloaded or empty chapter cannot be indexed. Spread shifting also tolerates an adapter with no current item.
- Switching into two-page mode now anchors on the selected page of the active chapter, not the slider value (which can refer to the trailing half). No progress fields, migrations, or incognito policy changed.
- Regression fixtures exercise valid, negative, shortened and empty chapters. Verify real fold/unfold while moving between single and double spreads, and separately measure Webtoon intra-page scroll offset and zoom restoration; these are not covered by the new JVM tests.

## Development CI and upgrade safety
- Run 48854596564 ran out of Java heap in D8 external dex merging. The VNEXT quality gate gives Gradle 4 GiB and caps it at two workers on VNEXT only, leaving local defaults and the test/APK tasks unchanged. Check the new run before calling this resolved.
- Successful development runs 48847888340 and 48851667124 both used temporary debug signing with different certificate SHA-256 digests. These APKs are not interchangeable updates. Before offering an in-place update, match the installed package and signing certificate, verify the candidate version code, and test against a backed-up non-production installation. Do not uninstall to work around a signature mismatch.

## Local dialogue continuity
- New English OCR runs can join two unambiguous, tightly stacked fragments that form one unfinished sentence only when a shared enclosed contour is detected. This sends the complete input to the existing on-device model rather than translating the halves independently. Other languages, uncertain cases and tiles owned by a different region keep their preceding behavior.
- Existing human corrections keep their individual source text/geometry key; the corresponding fragments are not joined. Existing cached results remain usable. The explicit rescan menu can apply the new grouping without clearing the complete chapter cache.
- Smart Replace uses each fragment's own ink mask and never paints the space between them. If either mask is unsafe or their combined span budget is exceeded, use fallback. No network provider or chapter-level language model is introduced. Tests verify grouping/guard/fallback behavior, not measured Arabic accuracy or the example's actual model output.

## Smart Translation control settings
- The Smart Translation section exposes the reader's existing display modes (including legacy), floating button visibility and position reset, optional scroll translation, system fonts, weight, alignment, text size, line spacing and background opacity. Both controls use the same persisted keys and defaults; no migration or new shadow preferences.
- Controls are localized in Arabic and English. Original/translation selection, corrections and the per-source glossary remain in context inside the reader; this change does not add an external provider or a separate glossary editor in Settings.

## Global Search reliability and state
- A single source error now appears on that source row with a retry action, rather than being reported as an empty catalogue. Results-only mode distinguishes a real empty result, no enabled sources, and an unsuccessful search. Retrying carries forward the original query and saved filter snapshot.
- Source requests retain their existing count cap and enabled sources. The submitted Arabic/mixed-script query goes to extensions unchanged; this does not add Arabic matching to an external source that lacks it. Cancellation propagates; the generation gate rejects late results from older searches. Source searches and result database mapping execute off the UI dispatcher; list publication is serialized on the UI dispatcher.
- Added JVM fixtures for request order and visible states. Live network/source and visual phone behavior require a device run.

## Subtitle backgrounds without modifying artwork
- Reader appearance and Smart Translation settings now share Smart, white, ivory, dark or transparent subtitle presets. Smart uses verified light paper where a bounded ink mask already supplied it, otherwise a high-contrast dark card. Transparent text uses a small outline rather than covering the picture.
- These options apply to Bubble Subtitle, Dual Language and unsafe replacement fallback. A successful in-bubble replacement keeps its verified ink-mask background; neither legacy mode nor original page storage changes. Changing backgrounds redraws existing results without repeating OCR or translation.
- The subtitle height budget now includes card padding and dual-language spacing. Unit tests cover persisted defaults, opacity limits, light-paper sampling and transparent fallback; check real Arabic rendering and foldable layout on device.

## Download speed and size reporting
- The real HTTP payload counter keeps its measurement window when short pages finish, and removes a stale speed after 2.5 seconds without data (checked once per second while active). Paused jobs retain the measured bytes but no longer display a running speed.
- The queue separates received network bytes from local image size. It does not estimate time remaining by subtracting retry traffic from image-file sizes. The notification retains existing controls and updates when a stale rate is cleared; no notifications are issued simply because a timer ticked.
- JVM fixtures cover short-page flushing, stall expiry and resuming measurement after a stall. Real network interruption, multi-source and notification behavior remain device checks.
