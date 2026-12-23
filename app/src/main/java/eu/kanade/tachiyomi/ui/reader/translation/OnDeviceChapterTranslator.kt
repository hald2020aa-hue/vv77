package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import com.google.android.gms.tasks.Task
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/** Unlike the reader's bitmap cache, this stores only text and normalized OCR rectangles. */
enum class SourceTextLanguage(val tag: String, val arabicName: String) {
    AUTO("auto", "تلقائي — اكتشاف لغة النص"),
    ENGLISH(TranslateLanguage.ENGLISH, "الإنجليزية"),
    JAPANESE(TranslateLanguage.JAPANESE, "اليابانية"),
    KOREAN(TranslateLanguage.KOREAN, "الكورية"),
    CHINESE(TranslateLanguage.CHINESE, "الصينية"),
    ;

    fun recognizer(): TextRecognizer = when (this) {
        AUTO -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        ENGLISH -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
}

data class TranslatedTextBlock(
    val original: String,
    val arabic: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val bubbleDetected: Boolean = false,
    val inkMask: TranslationInkMask? = null,
    val studioTextColor: Int? = null,
    val studioFontScale: Float? = null,
    val studioSerif: Boolean? = null,
    val studioRightAligned: Boolean? = null,
)

data class TranslationDiagnostics(
    val tiles: Int, val unavailableTiles: Int, val proposals: Int, val confidence: Int?,
    val cropAttempts: Int, val groups: Int, val reused: Int,
)

data class TranslatedReaderPage(
    val pageIndex: Int,
    val blocks: List<TranslatedTextBlock>,
    val error: String? = null,
    val contextReviewed: Boolean = false,
    val reviewedCount: Int = 0,
    val diagnostics: TranslationDiagnostics? = null,
) {
    val text: String get() = blocks.joinToString("\n") { it.arabic }
}

data class ChapterTranslationProgress(
    val chapterId: Long? = null,
    val totalPages: Int = 0,
    val processedPages: Int = 0,
    val failedPages: Int = 0,
    val running: Boolean = false,
    val message: String = "",
    val translated: Map<Int, TranslatedReaderPage> = emptyMap(),
) {
    /** Page indexes repeat across chapters. Do not read this session using an index alone. */
    internal fun pageFor(chapterId: Long?, pageIndex: Int): TranslatedReaderPage? =
        if (chapterId != null && this.chapterId == chapterId) translated[pageIndex] else null
}

/**
 * V6 stage 1 translator: all pages are processed sequentially in a cancellable reader session.
 * Existing chapter files and page bitmaps are NEVER written back or replaced. Text only in RAM.
 * Translation is opt-in because the first use may download a language model and consume data.
 */
class OnDeviceChapterTranslator(
    context: Context,
    private val contextTranslator: StudioContextTranslator? = null,
    private val hasSavedFragmentEdit: (ReaderPage, String, NormalizedBubbleRect) -> Boolean = { _, _, _ -> false },
) {
    private val cache = V9ChapterTranslationCache(context.applicationContext)
    private val assets = context.applicationContext.assets
    private val studioModel = StudioBalloonModel {
        assets.open("studio-balloon/model_fp32.onnx").use { it.readBytes() }
    }
    private var activeLanguage: SourceTextLanguage = SourceTextLanguage.ENGLISH
    private val _progress = MutableStateFlow(ChapterTranslationProgress())
    val progress: StateFlow<ChapterTranslationProgress> = _progress.asStateFlow()

    suspend fun translateChapter(
        chapter: ReaderChapter,
        language: SourceTextLanguage,
        currentPageIndex: Int = 0,
        retryFailedOnly: Boolean = false,
        onlyVisiblePage: Boolean = false,
        forceVisibleOcr: Boolean = false,
        modelDownload: ReaderModelDownload = ReaderModelDownload.ANY_NETWORK,
        allowDiskCache: Boolean = true,
    ) {
        val pages = chapter.pages ?: error("صفحات الفصل غير جاهزة")
        check(pages.isNotEmpty()) { "لا توجد صفحات للترجمة" }
        require(!onlyVisiblePage || currentPageIndex in pages.indices) { "الصفحة لم تجهز بعد" }
        require(!onlyVisiblePage || !retryFailedOnly)
        require(!forceVisibleOcr || onlyVisiblePage)
        val previous = _progress.value.takeIf {
            (onlyVisiblePage || retryFailedOnly) && it.chapterId == chapter.chapter.id
        }
        val previousLanguage = activeLanguage
        val diskGeneration = cache.generation()
        val retryIndices = previous?.translated?.filterValues { it.error != null }?.keys.orEmpty()
        if (retryFailedOnly && retryIndices.isEmpty()) return
        _progress.value = (previous ?: ChapterTranslationProgress()).copy(
            chapterId = chapter.chapter.id, totalPages = pages.size, running = true,
            message = "جارٍ تحديد اللغة وتجهيز الترجمة…",
        )
        var recognizer: TextRecognizer? = null
        var intermediate: Translator? = null
        var toArabic: Translator? = null
        try {
            // A chapter can begin with a cover, credits or a wordless panel. Do not
            // mark auto-translation as broken just because the first page has no text.
            val source = if (language == SourceTextLanguage.AUTO) {
                if (onlyVisiblePage && previous?.translated?.values?.any(::hasReadableTranslation) == true) {
                    previousLanguage
                } else {
                    detectLanguageFromVisiblePages(pages, currentPageIndex)
                }
            } else language
            activeLanguage = source
            val disk = if (allowDiskCache && contextTranslator?.isEnabled() != true) cache.read(chapter, source) else emptyMap()
            // V9 could cache an empty OCR page as a successful translation. Do not
            // reuse those entries: the user must be able to retry the actual text.
            // Prefer in-memory edits over older values from disk, never mix resolved languages.
            val existing = disk + previous.takeIf { previousLanguage == source }
                ?.translated?.filterValues { hasReadableTranslation(it) || it.error != null && it.blocks.any { b -> b.arabic.isNotBlank() } }.orEmpty()
            val retained = if (forceVisibleOcr) existing - currentPageIndex else existing
            val ordered = when {
                onlyVisiblePage -> listOf(currentPageIndex).filterNot { retained[it]?.let(::hasReadableTranslation) == true }
                retryFailedOnly -> failedPageRetryOrder(pages.size, currentPageIndex, retryIndices)
                else -> translationPageOrder(pages.size, currentPageIndex).filterNot { retained[it]?.let(::hasReadableTranslation) == true }
            }
            _progress.value = _progress.value.copy(
                translated = retained,
                processedPages = retained.size,
                failedPages = retained.values.count { it.error != null },
                message = "اللغة المكتشفة: ${source.arabicName}؛ استُعيدت ${retained.size} صفحة محفوظة",
            )
            if (ordered.isEmpty()) {
                _progress.value = _progress.value.copy(running = false, message = "الترجمة المحفوظة جاهزة")
                return
            }
            recognizer = source.recognizer()
            // Explicit two-hop translation requested by the user: ja/ko/zh -> en -> ar.
            if (requiresEnglishPivot(source)) {
                intermediate = makeTranslator(source.tag, TranslateLanguage.ENGLISH)
            }
            val translator = makeTranslator(TranslateLanguage.ENGLISH, TranslateLanguage.ARABIC)
            toArabic = translator
            if (modelDownload == ReaderModelDownload.DOWNLOADED_ONLY) {
                _progress.value = _progress.value.copy(message = "جارٍ التحقق من نماذج اللغة المحلية…")
                val missing = withTimeoutOrNull(15_000L) { ReaderLocalModelManager.missing(source.tag) }
                    ?: error("انتهت مهلة فحص النماذج المحلية")
                if (missing.isNotEmpty()) error("النماذج المطلوبة غير مثبّتة: ${missing.joinToString()}؛ أدرها من إعدادات الترجمة")
            } else {
                val conditions = modelDownload.conditions()
                _progress.value = _progress.value.copy(message = if (modelDownload == ReaderModelDownload.WIFI_ONLY) {
                    "يُنزّل نموذج اللغة عند الحاجة عبر Wi‑Fi فقط…"
                } else "تنزيل نماذج اللغة عند الحاجة؛ قد يتطلب الاتصال بالإنترنت…")
                withTimeoutOrNull(180_000L) {
                    intermediate?.downloadModelIfNeeded(conditions)?.awaitTask()
                    translator.downloadModelIfNeeded(conditions).awaitTask()
                    true
                } ?: error("انتهت مهلة تنزيل نموذج اللغة؛ تحقق من إعدادات اتصال النماذج وأعد المحاولة")
            }
            val reader = requireNotNull(recognizer)
            val arabicTranslator = translator
            val englishTranslator = intermediate
            for (pageIndex in ordered) {
                coroutineContext.ensureActive()
                val page = pages[pageIndex]
                _progress.value = _progress.value.copy(
                    message = "قراءة النص والترجمة: الصفحة ${pageIndex + 1} من ${pages.size}",
                )
                val translated = try {
                    withTimeoutOrNull(155_000L) {
                        val prior = retained[page.index]?.takeIf { it.error != null }
                        val local = translatePage(page, reader, englishTranslator, arabicTranslator, allowDiskCache, Recovery(prior))
                        contextualize(local, existing = _progress.value.translated)
                    }
                        ?: TranslatedReaderPage(page.index, emptyList(), "انتهت مهلة OCR أو الترجمة للصفحة")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    TranslatedReaderPage(page.index, emptyList(), classifyTranslationError(e))
                }
                val current = _progress.value
                val recovered = keepPartialTranslation(existing[page.index], translated)
                val results = current.translated + (page.index to recovered)
                _progress.value = current.copy(
                    translated = results,
                    processedPages = results.size,
                    failedPages = results.values.count { it.error != null },
                    message = translated.error ?: "تمت ترجمة ${results.size} من ${pages.size} صفحة",
                )
                if (allowDiskCache && contextTranslator?.isEnabled() != true && recovered.blocks.isNotEmpty()) {
                    // Incomplete pages retain their retry flag in the cache.
                    try {
                        cache.write(chapter, source, results, diskGeneration)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A cache-write failure must not stop in-memory reading.
                    }
                }
            }
            val failures = _progress.value.failedPages
            val withoutText = _progress.value.translated.values.count { it.error == null && it.blocks.isEmpty() }
            _progress.value = _progress.value.copy(
                running = false,
                message = when {
                    onlyVisiblePage && failures == 0 -> "انتهت معالجة الصفحة"
                    failures == 0 && withoutText > 0 -> "اكتملت المعالجة؛ $withoutText صفحات دون نص مكتشف"
                    failures == 0 -> "اكتملت ترجمة الفصل"
                    else -> "انتهت المعالجة؛ تعذرت أو لم تكتمل ترجمة $failures صفحات، اضغط لإعادة المحاولة"
                },
            )
        } catch (e: CancellationException) {
            _progress.value = _progress.value.copy(running = false, message = "توقفت الترجمة")
            throw e
        } catch (e: Throwable) {
            _progress.value = _progress.value.copy(running = false, message = classifyTranslationError(e))
        } finally {
            recognizer?.close()
            intermediate?.close()
            toArabic?.close()
            studioModel.close()
        }
    }

    /** An explicit correction is saved into the bounded page-text cache. */
    suspend fun editTranslatedBlock(chapter: ReaderChapter, pageIndex: Int, blockIndex: Int, arabic: String, allowDiskCache: Boolean = true) {
        val value = arabic.trim()
        require(value.isNotEmpty() && value.length <= 8_000) { "نص الترجمة غير صالح" }
        val current = _progress.value
        check(current.chapterId == chapter.chapter.id) { "انتقل القارئ إلى فصل آخر" }
        val page = current.pageFor(chapter.chapter.id, pageIndex) ?: error("الصفحة لم تُترجم بعد")
        check(blockIndex in page.blocks.indices) { "موضع الفقاعة غير صحيح" }
        val blocks = page.blocks.toMutableList()
        blocks[blockIndex] = blocks[blockIndex].copy(arabic = value)
        val updated = current.translated + (pageIndex to page.copy(blocks = blocks))
        _progress.value = current.copy(translated = updated)
        if (allowDiskCache) cache.write(chapter, activeLanguage, updated)
    }

    private fun makeTranslator(from: String, to: String): Translator = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build(),
    )

    /** Probe a bounded set of nearby pages instead of treating a text-free cover
     * as a permanent failure of the entire manhwa. Never scan the full chapter. */
    private suspend fun detectLanguageFromVisiblePages(
        pages: List<ReaderPage>, currentPageIndex: Int,
    ): SourceTextLanguage {
        var lastError: Throwable? = null
        val timedOutCandidates = mutableSetOf<SourceTextLanguage>()
        for (index in languageDetectionSampleOrder(pages.size, currentPageIndex)) {
            coroutineContext.ensureActive()
            try {
                return detectLanguage(pages[index], timedOutCandidates)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
            }
            if (timedOutCandidates.size == SourceTextLanguage.entries.size - 1) break
        }
        val detail = lastError?.message?.take(100)?.let { " ($it)" }.orEmpty()
        error("لم يُعثر على لغة واضحة في الصفحات القريبة$detail؛ اختر لغة النص يدويًا")
    }

    /** Detect text using a bounded number of OCR tiles, so extra-tall Webtoon
     * pages are never reduced to unreadable thumbnail-width strips. */
    private suspend fun detectLanguage(
        page: ReaderPage,
        timedOutCandidates: MutableSet<SourceTextLanguage>,
    ): SourceTextLanguage {
        var best: SourceTextLanguage? = null
        var bestScore = 0
        scanOcrFrames(page, maxFrames = 3) { bitmap, _, lifetime ->
            for (candidate in SourceTextLanguage.entries.filter { it != SourceTextLanguage.AUTO }) {
                coroutineContext.ensureActive()
                if (candidate in timedOutCandidates) continue
                try {
                    val output = withTimeoutOrNull(20_000L) {
                        processOcr(candidate.recognizer(), bitmap, lifetime, closeRecognizer = true)
                    }
                    if (output == null) {
                        timedOutCandidates += candidate
                        continue
                    }
                    val detected = recognizeTextScript(output.text)
                    val score = if (detected == candidate) {
                        output.text.length.coerceAtMost(1_000) + 100
                    } else 0
                    if (score > bestScore) { best = candidate; bestScore = score }
                } catch (e: CancellationException) {
                    // A cancelled Google Task is not cancellation of the reader session.
                    coroutineContext.ensureActive()
                } catch (_: Exception) {
                    // A missing OCR language model must not abort the other scripts.
                }
            }
            // Enough readable text to choose a model; skip unnecessary OCR tiles.
            bestScore < 120 && timedOutCandidates.size < SourceTextLanguage.entries.size - 1
        }
        return best ?: error("تعذر تحديد لغة النص في هذه الصفحة")
    }

    private suspend fun translatePage(
        page: ReaderPage,
        recognizer: TextRecognizer,
        toEnglish: Translator?,
        toArabic: Translator,
        respectSavedEdits: Boolean,
        recovery: Recovery,
    ): TranslatedReaderPage {
        val blocks = mutableListOf<TranslatedTextBlock>()
        var issue: String? = null
        var anyOcrText = false
        var scannedFrames = 0
        var unavailable = 0
        var proposals = 0
        var confidenceSum = 0.0
        var crops = 0
        var dialogues = 0
        var reused = 0
        val completed = try {
            withTimeoutOrNull(120_000L) {
                scanOcrFrames(page) { bitmap, slice, lifetime ->
            scannedFrames++
            try {
            // Bubble-first: scan independent model and enclosure proposals even if full-tile OCR is empty.
            val (sw, sh, pixels) = withContext(Dispatchers.Default) {
                val longest = max(bitmap.width, bitmap.height)
                val scale = min(1f, 640f / longest)
                val w = max(1, (bitmap.width * scale).toInt())
                val h = max(1, (bitmap.height * scale).toInt())
                val sample = if (w == bitmap.width && h == bitmap.height) bitmap
                    else Bitmap.createScaledBitmap(bitmap, w, h, true)
                val data = IntArray(w * h)
                try { sample.getPixels(data, 0, w, 0, 0, w, h) }
                finally { if (sample !== bitmap) sample.recycle() }
                Triple(w, h, data)
            }
            val trained = withContext(Dispatchers.Default) { studioModel.predict(pixels, sw, sh) }
            if (trained == null) unavailable++ else {
                val count = trained.regions().size
                proposals += count
                confidenceSum += (trained.meanConfidence() ?: 0.0) * count
            }
            val candidates = withContext(Dispatchers.Default) {
                combineBubbleCandidates(findEnclosedBubbleRegions(pixels, sw, sh), trained?.regions().orEmpty())
            }
            fun glyph(rect: Rect) = NormalizedBubbleRect(
                rect.left.toFloat() / bitmap.width, rect.top.toFloat() / bitmap.height,
                rect.right.toFloat() / bitmap.width, rect.bottom.toFloat() / bitmap.height,
            )
            fun saved(text: String, rect: NormalizedBubbleRect): Boolean {
                if (!respectSavedEdits || text.isBlank()) return false
                val global = ocrTileToPageRect(rect.left, rect.top, rect.right, rect.bottom, slice)
                return hasSavedFragmentEdit(page, text, NormalizedBubbleRect(global.left, global.top, global.right, global.bottom))
            }
            val protectedRects = mutableSetOf<Rect>()
            var firstRead: Text? = null
            repeat(2) {
                if (firstRead == null) {
                    try {
                        firstRead = withTimeoutOrNull(12_000L) { recognizeVnextTile(recognizer, bitmap, lifetime) }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* retry OCR once before reporting a frame error */ }
                }
            }
            val recognized = firstRead ?: throw IllegalStateException("تعذرت قراءة جزء من الصورة بعد محاولتين")
            val global = recognized.textBlocks.mapNotNull { b ->
                val bounds = b.boundingBox ?: return@mapNotNull null
                val raw = cleanOcrDialogue(b.text)
                val box = glyph(bounds)
                val previousContour = if (respectSavedEdits) detectSpeechBalloonRegion(pixels, sw, sh, box) else null
                if (saved(raw, box) || previousContour?.let { saved(raw, it) } == true) {
                    protectedRects += bounds
                    Triple(raw, bounds, raw)
                } else null
            }
            val valid = extractBubbleOcr(recognized, bitmap.width, bitmap.height)
                .filterNot { fragment -> protectedRects.any { it.contains(fragment.second) } }.toMutableList()
            valid += global

            // Re-read every plausible enclosed region at source-tile resolution. This also
            // recovers thought bubbles that full-page OCR overlooked in tall webtoon pages.
            var rescans = 0
            for (candidate in candidates) {
                coroutineContext.ensureActive()
                val center = slice.start + (candidate.top + candidate.bottom) / 2f * slice.height
                if (center < slice.keepStart || center >= slice.keepEnd || rescans >= 6) continue
                val known = valid.filter { bubbleOwns(candidate, glyph(it.second)) }
                if (!needsBubbleRescan(known.map { it.third })) continue
                if (protectedRects.any { bubbleIntersection(candidate, glyph(it)) > 0f }) continue
                val cropRect = Rect(
                    (candidate.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1),
                    (candidate.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1),
                    kotlin.math.ceil(candidate.right * bitmap.width).toInt().coerceIn(1, bitmap.width),
                    kotlin.math.ceil(candidate.bottom * bitmap.height).toInt().coerceIn(1, bitmap.height),
                )
                if (cropRect.width() < 18 || cropRect.height() < 12 || cropRect.width().toLong() * cropRect.height() > 1_000_000L) continue
                rescans++
                crops++
                // Insets exclude decorative border pixels that the OCR can misread as letters.
                // Existing global OCR preserves lines near the edge if this crop misses them.
                cropRect.inset((cropRect.width() * .06f).toInt(), (cropRect.height() * .09f).toInt())
                val crop = try {
                    withContext(Dispatchers.Default) {
                        val image = Bitmap.createBitmap(bitmap, cropRect.left, cropRect.top, cropRect.width(), cropRect.height())
                        val factor = min(2f, 420f / image.width).coerceAtLeast(1f)
                        if (factor > 1.1f && image.width * image.height * factor * factor < 1_500_000) {
                            try { Bitmap.createScaledBitmap(image, (image.width * factor).toInt(), (image.height * factor).toInt(), true) }
                            finally { if (image !== bitmap) image.recycle() }
                        } else image
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { continue }
                val cropLifetime = OcrInputLifetime { if (crop !== bitmap) crop.recycle() }
                try {
                    val recovered = withTimeoutOrNull(6_000L) { recognizeVnextTile(recognizer, crop, cropLifetime) } ?: continue
                    val local = extractBubbleOcr(recovered, crop.width, crop.height).map { (prior, rect, raw) ->
                        val projected = Rect(
                            cropRect.left + (rect.left.toFloat() * cropRect.width() / crop.width).toInt(),
                            cropRect.top + (rect.top.toFloat() * cropRect.height() / crop.height).toInt(),
                            cropRect.left + kotlin.math.ceil(rect.right.toFloat() * cropRect.width() / crop.width).toInt(),
                            cropRect.top + kotlin.math.ceil(rect.bottom.toFloat() * cropRect.height() / crop.height).toInt(),
                        )
                        Triple(prior, projected, raw)
                    }.filter { bubbleOwns(candidate, glyph(it.second)) }
                    val prior = valid.filter { bubbleOwns(candidate, glyph(it.second)) }
                    // Never replace a longer successful global read by an incomplete crop.
                    if (preferBubbleCrop(prior.map { it.third }, local.map { it.third })) {
                        valid.removeAll(prior.filterNot { isNonDialogueCredit(it.third) }.toSet())
                        valid += local.filterNot { item -> valid.any { it.second == item.second && it.third == item.third } }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* optional crop failure must not discard global OCR */ }
                finally { cropLifetime.release() }
            }
            if (valid.isEmpty()) return@scanOcrFrames true
            if (valid.any { !isNonDialogueCredit(it.third) && it.third.any(Char::isLetterOrDigit) }) anyOcrText = true
            val glyphBoxes = valid.map { glyph(it.second) }
            val fragments = glyphBoxes.mapIndexed { index, box -> OcrDialogueFragment(valid[index].third, box) }
            val owned = valid.indices.filterTo(mutableSetOf()) { index ->
                val owner = candidates.filter { bubbleOwns(it, glyphBoxes[index]) }.minByOrNull { bubbleArea(it) }
                val centerY = owner?.let { (it.top + it.bottom) / 2f } ?: (valid[index].second.centerY().toFloat() / bitmap.height)
                val center = slice.start + centerY * slice.height
                center >= slice.keepStart && center < slice.keepEnd
            }
            val protected = valid.indices.filterTo(mutableSetOf()) { valid[it].second in protectedRects }
            val credits = valid.indices.filter { isNonDialogueCredit(valid[it].third) }.map { glyphBoxes[it] }
            val groups = withContext(Dispatchers.Default) {
                val confirm: (List<Int>, NormalizedBubbleRect) -> NormalizedBubbleRect? = { indices, extent ->
                    val neighbors = glyphBoxes.filterIndexed { index, _ -> index !in indices && !isNonDialogueCredit(valid[index].third) }
                    if (indices.any { it in protected }) null else
                        detectSpeechBalloonRegion(pixels, sw, sh, extent, neighbors)
                            ?: trained?.match(extent, neighbors)
                            ?: detectStudioBalloonRegion(pixels, sw, sh, extent, neighbors)
                            ?: verifiedNarrationPaper(pixels, sw, sh, indices.map { glyphBoxes[it] }, neighbors + credits)
                }
                val direction = if (activeLanguage == SourceTextLanguage.JAPANESE || activeLanguage == SourceTextLanguage.CHINESE)
                    DialogueDirection.RIGHT_TO_LEFT else DialogueDirection.LEFT_TO_RIGHT
                groupBubbleDialogue(fragments, owned, candidates, direction, protected, confirm)
            }
            dialogues += groups.size
            for (group in groups) {
                coroutineContext.ensureActive()
                try {
                    val box = group.glyph
                    val detected = group.contour ?: withContext(Dispatchers.Default) {
                        val neighbors = glyphBoxes.filterIndexed { index, _ -> index !in group.indices && !isNonDialogueCredit(valid[index].third) }
                        val old = detectSpeechBalloonRegion(pixels, sw, sh, box, neighbors)
                        if (old != null) old else {
                            val previous = ocrTileToPageRect(box.left, box.top, box.right, box.bottom, slice)
                            // A manually corrected old glyph must keep its identity and geometry.
                            if (respectSavedEdits && hasSavedFragmentEdit(page, group.text,
                                NormalizedBubbleRect(previous.left, previous.top, previous.right, previous.bottom))) null
                            else trained?.match(box, neighbors) ?: detectStudioBalloonRegion(pixels, sw, sh, box, neighbors)
                                ?: verifiedNarrationPaper(pixels, sw, sh, group.indices.map { glyphBoxes[it] }, neighbors + credits)
                        }
                    }
                    fun maskFor(region: NormalizedBubbleRect, densePaper: Boolean = false): TranslationInkMask? {
                        val masks = group.indices.map { index ->
                            val glyph = glyphBoxes[index]
                            safeFlatLineInk(pixels, sw, sh, glyph, region, credits, verifiedDensePaper = densePaper)
                                ?: safeSelectiveLightInk(pixels, sw, sh, glyph, region, credits)
                                ?: safeLightBubbleInk(pixels, sw, sh, glyph, region)?.takeUnless { ink -> ink.spans.any { span -> credits.any { bubbleIntersection(span, it) > 0f } } }
                                ?: safeGradientBubbleInk(pixels, sw, sh, glyph, region)?.repair(pixels, sw, sh)
                                ?: safeStudioBubbleInk(pixels, sw, sh, glyph, region)?.repair(pixels, sw, sh)
                        }
                        // Never erase the gap between separate OCR fragments or partly hide a group.
                        return combineDialogueInk(masks)?.takeUnless { ink ->
                            ink.spans.any { span -> credits.any { bubbleIntersection(span, it) > 0f } }
                        }
                    }
                    val primaryMask = if (detected != null) withContext(Dispatchers.Default) { maskFor(detected) } else null
                    val localPaper = if (primaryMask == null && group.indices.none { it in protected }) withContext(Dispatchers.Default) {
                        val other = glyphBoxes.filterIndexed { index, _ -> index !in group.indices }
                        verifiedNarrationPaper(pixels, sw, sh, group.indices.map { glyphBoxes[it] }, other)
                    } else null
                    val localMask = if (localPaper != null) withContext(Dispatchers.Default) { maskFor(localPaper, densePaper = true) } else null
                    val mask = primaryMask ?: localMask
                    val resolved = if (primaryMask == null && localMask != null) localPaper else detected
                    val tileRect = resolved ?: box
                    val segmented = mask != null && trained != null && trained.regions().any {
                        bubbleIntersection(it, tileRect) >= .85f * maxOf(bubbleArea(it), bubbleArea(tileRect))
                    }
                    val textArea = if (segmented) withContext(Dispatchers.Default) {
                        trained.textArea(tileRect, credits)
                    } else null
                    // Never expand a failed segmentation fit back into an overlapping credit.
                    val printable = mask?.takeUnless {
                        textArea == null && (segmented || credits.any { bubbleIntersection(it, tileRect) > 0f })
                    }
                    val fullRect = ocrTileToPageRect(
                        tileRect.left, tileRect.top, tileRect.right, tileRect.bottom,
                        slice,
                    )
                    val raw = if (activeLanguage == SourceTextLanguage.JAPANESE && respectSavedEdits && group.indices.size == 1) {
                        val previous = valid[group.indices.single()].first
                        val geometry = NormalizedBubbleRect(fullRect.left, fullRect.top, fullRect.right, fullRect.bottom)
                        if (previous.isNotBlank() && previous != group.text && hasSavedFragmentEdit(page, previous, geometry)) {
                            previous
                        } else group.text
                    } else group.text
                    var arabic = recovery.take(raw, fullRect)
                    if (arabic != null) reused++
                    var reason: String? = null
                    for (attempt in 0..1) {
                        if (arabic != null) break
                        try {
                            arabic = withTimeoutOrNull(12_000L) {
                                val english = if (toEnglish != null && recognizeTextScript(raw) != SourceTextLanguage.ENGLISH) {
                                    toEnglish.translate(raw).awaitTask()
                                } else if (activeLanguage == SourceTextLanguage.ENGLISH) prepareEnglishBubble(raw) else raw
                                val machineArabic = toArabic.translate(english).awaitTask()
                                (if (activeLanguage == SourceTextLanguage.ENGLISH) correctEnglishBubbleArabic(raw, machineArabic) else machineArabic)
                                    .takeIf { it.isNotBlank() && (raw.none(Char::isLetter) || it.any { c -> c.isLetter() && c.code in 0x0600..0x06ff }) }
                            }
                            if (arabic != null) break
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { reason = classifyTranslationError(e) }
                    }
                    if (arabic == null) {
                        issue = reason ?: "انتهت مهلة الحوار أو لم ينتج المترجم نصًا عربيًا"
                        continue
                    }
                    blocks += TranslatedTextBlock(
                        raw, requireNotNull(arabic), fullRect.left, fullRect.top, fullRect.right, fullRect.bottom,
                        bubbleDetected = resolved != null,
                        inkMask = printable?.copy(textArea = textArea, spans = printable.spans.map {
                            val projected = ocrTileToPageRect(it.left, it.top, it.right, it.bottom, slice)
                            NormalizedBubbleRect(projected.left, projected.top, projected.right, projected.bottom)
                        }),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    issue = classifyTranslationError(e)
                }
            }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { issue = classifyTranslationError(e) }
            true
                }
                true
            } ?: false
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { issue = classifyTranslationError(e); false }
        if (!completed && issue == null) issue = "انتهت مهلة معالجة الصفحة؛ حُفظت النتائج المتاحة ويمكن إعادة المحاولة"
        val stats = TranslationDiagnostics(
            scannedFrames, unavailable, proposals,
            if (proposals == 0) null else (confidenceSum * 100 / proposals).toInt(),
            crops, dialogues, reused,
        )
        return if (blocks.isEmpty()) {
            // A fully scanned page with no detected text is different from a failed OCR task.
            TranslatedReaderPage(page.index, emptyList(), issue ?: if (scannedFrames == 0 || anyOcrText)
                "لم تُترجم النصوص المكتشفة؛ جرّب اللغة يدويًا أو أعد المحاولة" else null, diagnostics = stats)
        } else {
            val direction = if (activeLanguage == SourceTextLanguage.JAPANESE || activeLanguage == SourceTextLanguage.CHINESE)
                DialogueDirection.RIGHT_TO_LEFT else DialogueDirection.LEFT_TO_RIGHT
            TranslatedReaderPage(page.index, orderedDialogueIndices(blocks, direction).map { blocks[it] }, issue, diagnostics = stats)
        }
    }

    private fun extractBubbleOcr(text: Text, width: Int, height: Int): List<Triple<String, Rect, String>> {
        fun bounds(rect: Rect?): Rect? = rect?.let {
            Rect(it.left.coerceIn(0, width), it.top.coerceIn(0, height),
                it.right.coerceIn(0, width), it.bottom.coerceIn(0, height)).takeIf { r -> r.width() > 0 && r.height() > 0 }
        }
        return text.textBlocks.flatMap blocks@{ block ->
            val box = bounds(block.boundingBox) ?: return@blocks emptyList()
            if (activeLanguage == SourceTextLanguage.ENGLISH || activeLanguage == SourceTextLanguage.KOREAN) {
                block.lines.flatMap lines@{ line ->
                    val raw = cleanOcrDialogue(line.text)
                    val rect = bounds(line.boundingBox) ?: return@lines emptyList()
                    if (raw.isBlank()) return@lines emptyList()
                    // Keep a domain/logo out of a dialogue line even when OCR joined the two.
                    val elements = line.elements.mapNotNull { element ->
                        val r = bounds(element.boundingBox) ?: return@mapNotNull null
                        val value = cleanOcrDialogue(element.text)
                        if (value.isBlank()) null else Triple(value, r, value)
                    }
                    val ranges = creditTokens(elements.map { it.third })
                    if (ranges.isEmpty() || isNonDialogueCredit(raw)) listOf(Triple(raw, rect, raw))
                    else {
                        val credits = ranges.map { range ->
                            val parts = elements.slice(range)
                            val host = parts.joinToString("") { it.third }
                            val area = Rect(parts.first().second)
                            parts.drop(1).forEach { area.union(it.second) }
                            Triple(host, area, host)
                        }
                        val dialogue = elements.filterIndexed { i, _ -> ranges.none { i in it } }
                        val remaining = dialogue.joinToString(" ") { it.third }
                        if (dialogue.isEmpty()) credits else credits + Triple(remaining,
                            Rect(dialogue.minOf { it.second.left }, dialogue.minOf { it.second.top },
                                dialogue.maxOf { it.second.right }, dialogue.maxOf { it.second.bottom }), remaining)
                    }
                }.ifEmpty {
                    val raw = cleanOcrDialogue(block.text)
                    if (raw.isBlank()) emptyList() else listOf(Triple(raw, box, raw))
                }
            } else {
                val vertical = box.height() >= box.width() * 1.45f && block.lines.size > 1
                val prior = if (vertical) block.lines.sortedWith(compareByDescending<Text.Line> {
                    it.boundingBox?.centerX() ?: Int.MIN_VALUE
                }.thenBy { it.boundingBox?.top ?: 0 }).joinToString("") { it.text.trim() } else block.text
                val ordered = if (activeLanguage == SourceTextLanguage.JAPANESE) {
                    val runs = block.lines.mapNotNull { line ->
                        val r = line.boundingBox ?: return@mapNotNull null
                        JapaneseOcrRun(line.text, r.left, r.top, r.right, r.bottom)
                    }
                    if (runs.size == block.lines.size) orderJapaneseVerticalRuns(runs, box.width(), box.height()) else null
                } else null
                val raw = cleanOcrDialogue(ordered ?: if (activeLanguage == SourceTextLanguage.JAPANESE) block.text else prior)
                if (raw.isBlank()) emptyList() else listOf(Triple(cleanOcrDialogue(prior), box, raw))
            }
        }.take(240)
    }

    // An explicitly supplied provider may improve meaning using adjacent dialogue. Never
    // silently network-enable the bundled translator; malformed output keeps local results.
    private suspend fun contextualize(
        local: TranslatedReaderPage, existing: Map<Int, TranslatedReaderPage>,
    ): TranslatedReaderPage {
        val provider = contextTranslator ?: return local
        if (local.blocks.isEmpty()) return local
        val previous = existing.entries.filter { it.key < local.pageIndex }.sortedBy { it.key }
            .takeLast(2).flatMap { it.value.blocks }.takeLast(8).map { it.original }
        val reviewed = reviewDialogue(activeLanguage.tag, previous, local.blocks.map { it.original }, provider)
        if (reviewed.isEmpty()) return local
        return local.copy(
            blocks = local.blocks.mapIndexed { i, block -> reviewed[i]?.let { block.copy(arabic = it) } ?: block },
            contextReviewed = reviewed.size == local.blocks.size,
            reviewedCount = reviewed.size,
        )
    }

    /** Keep decoded input alive until ML Kit finishes, even if our coroutine stops waiting. */
    private suspend fun processOcr(
        recognizer: TextRecognizer,
        bitmap: Bitmap,
        lifetime: OcrInputLifetime,
        closeRecognizer: Boolean = false,
    ): Text {
        lifetime.retain()
        val task = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
        } catch (e: Throwable) {
            try {
                if (closeRecognizer) recognizer.close()
            } finally {
                lifetime.release()
            }
            throw e
        }
        task.addOnCompleteListener {
            try {
                if (closeRecognizer) recognizer.close()
            } finally {
                lifetime.release()
            }
        }
        return task.awaitTask()
    }

    /** Retry poor OCR only when luminance has a useful, narrow range. Keep exact OCR geometry. */
    private suspend fun recognizeVnextTile(
        recognizer: TextRecognizer,
        bitmap: Bitmap,
        lifetime: OcrInputLifetime,
    ): Text {
        val original = processOcr(recognizer, bitmap, lifetime)
        val baseline = scoreVnextOcr(original.text)
        if (!baseline.shouldRetry) return original
        return withContext(Dispatchers.Default) {
            val enhanced = contrastCopyForOcr(bitmap) ?: return@withContext original
            val enhancementLifetime = OcrInputLifetime(enhanced::recycle)
            try {
                val result = processOcr(recognizer, enhanced, enhancementLifetime)
                if (baseline.improvedBy(scoreVnextOcr(result.text))) result else original
            } catch (e: CancellationException) {
                coroutineContext.ensureActive()
                original
            } catch (_: Exception) {
                original
            } finally {
                enhancementLifetime.release()
            }
        }
    }

    private suspend fun contrastCopyForOcr(bitmap: Bitmap): Bitmap? {
        val w = bitmap.width
        val h = bitmap.height
        if (w.toLong() * h > 2_100_000L) return null
        val row = IntArray(w)
        val histogram = IntArray(256)
        fun luma(pixel: Int): Int = (54 * (pixel ushr 16 and 255) + 183 * (pixel ushr 8 and 255) +
            19 * (pixel and 255)) ushr 8
        for (y in 0 until h step 4) {
            coroutineContext.ensureActive()
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w step 4) if (row[x] ushr 24 == 255) histogram[luma(row[x])]++
        }
        val limits = ocrContrastWindow(histogram) ?: return null
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until h) {
                coroutineContext.ensureActive()
                bitmap.getPixels(row, 0, w, 0, y, w, 1)
                for (x in row.indices) {
                    val pixel = row[x]
                    if (pixel ushr 24 != 255) continue
                    val g = stretchOcrLuma(luma(pixel), limits)
                    row[x] = 0xff000000.toInt() or (g shl 16) or (g shl 8) or g
                }
                output.setPixels(row, 0, w, 0, y, w, 1)
            }
            return output
        } catch (e: Throwable) {
            output.recycle()
            throw e
        }
    }

    /** Stream at most one decoded tile at a time. All source files stay read-only.
     * The callback returns false to finish after adequate language detection. */
    @Suppress("DEPRECATION")
    private suspend fun scanOcrFrames(
        page: ReaderPage,
        maxFrames: Int = Int.MAX_VALUE,
        process: suspend (Bitmap, OcrTileSlice, OcrInputLifetime) -> Boolean,
    ) {
        awaitPage(page)
        val open = page.stream ?: error("لا تتوفر صورة الصفحة ${page.number}")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        withContext(Dispatchers.IO) { open().use { BitmapFactory.decodeStream(it, null, bounds) } }
        check(bounds.outWidth > 0 && bounds.outHeight > 0) { "صورة غير مدعومة" }
        val wide = bounds.outWidth
        val tall = bounds.outHeight
        val isLongStrip = tall > max(3600, wide * 3)
        if (isLongStrip) {
            val decoderAndStream = withContext(Dispatchers.IO) {
                val stream = open()
                try {
                    val decoder = requireNotNull(BitmapRegionDecoder.newInstance(stream, false)) {
                        "صيغة الصورة لا تدعم القراءة الجزئية"
                    }
                    Pair(decoder, stream)
                } catch (e: Throwable) {
                    stream.close()
                    // Unsupported image formats use the safe bitmap fallback below.
                    null
                }
            }
            if (decoderAndStream != null) {
                val (decoder, stream) = decoderAndStream
                val sampleSize = generateSequence(1) { it * 2 }.first { wide / it <= 1400 }
                val slices = ocrTileSlices(wide, tall, sampleSize)
                try {
                    for (slice in slices.take(maxFrames)) {
                        coroutineContext.ensureActive()
                        val bitmap = withContext(Dispatchers.IO) {
                            decoder.decodeRegion(Rect(0, slice.start, wide, slice.end),
                                BitmapFactory.Options().apply { inSampleSize = sampleSize })
                        } ?: error("تعذر قراءة جزء من صفحة المانهوا")
                        val lifetime = OcrInputLifetime(bitmap::recycle)
                        try { if (!process(bitmap, slice, lifetime)) break }
                        finally { lifetime.release() }
                    }
                } finally {
                    // Cleanup must run even after the user cancels translation;
                    // withContext(IO) would immediately rethrow cancellation.
                    decoder.recycle()
                    stream.close()
                }
                return
            }
        }
        // Normal pages and image formats without region decoding use V9's
        // conservative, memory-bounded path.
        val bitmap = withContext(Dispatchers.IO) { decodeForOcr(page) }
        val lifetime = OcrInputLifetime(bitmap::recycle)
        try { process(bitmap, OcrTileSlice(0, tall, 0, tall, wide, tall), lifetime) }
        finally { lifetime.release() }
    }

    private fun classifyTranslationError(e: Throwable): String {
        val message = e.message.orEmpty()
        return when {
            e is kotlinx.coroutines.TimeoutCancellationException -> "انتهت المهلة: تحقق من الإنترنت أو أعد محاولة الصفحة"
            message.contains("model", ignoreCase = true) || message.contains("download", ignoreCase = true) ->
                "نموذج اللغة غير متاح أو تعذر تنزيله؛ تحقق من الإنترنت"
            message.contains("page", ignoreCase = true) || message.contains("صورة") ->
                "تعذر قراءة صورة الصفحة؛ حاول إعادة تنزيلها"
            message.isNotBlank() -> "خطأ محرك الترجمة: ${message.take(180)}"
            else -> "تعذرت الترجمة؛ جرّب إعادة المحاولة أو اختيار اللغة يدويًا"
        }
    }

    private suspend fun awaitPage(page: ReaderPage) = coroutineScope {
        if (page.status == Page.State.READY) return@coroutineScope
        val loader = page.chapter.pageLoader ?: error("تعذر الوصول إلى محرك صفحات الفصل")
        // PageLoader.loadPage may never return. Cancel only our subscription on status change;
        // the already ready page and shared reader cache are NOT deleted.
        if (page.status == Page.State.ERROR) loader.retryPage(page)
        val request = launch(Dispatchers.IO) { loader.loadPage(page) }
        try {
            val state = withTimeout(90_000L) {
                page.statusFlow.first { it == Page.State.READY || it == Page.State.ERROR }
            }
            check(state == Page.State.READY) { "تعذر تنزيل الصفحة ${page.number}" }
        } finally {
            request.cancelAndJoin()
        }
    }

    /** Decode at most ~2048 pixels on the longest edge, never a full-resolution webtoon in RAM. */
    private fun decodeForOcr(page: ReaderPage): Bitmap {
        val open = page.stream ?: error("لا تتوفر صورة الصفحة ${page.number}")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        check(bounds.outWidth > 0 && bounds.outHeight > 0) { "صورة غير مدعومة" }
        val sample = generateSequence(1) { it * 2 }
            .first { max(bounds.outWidth, bounds.outHeight) / it <= 2048 }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return open().use { stream ->
            BitmapFactory.decodeStream(stream, null, options) ?: error("تعذر فك صورة الصفحة")
        }
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        if (!continuation.isActive) return@addOnCompleteListener
        when {
            task.isSuccessful -> continuation.resume(task.result)
            task.isCanceled -> continuation.resumeWithException(IllegalStateException("ألغى محرك التعرف أو الترجمة المهمة"))
            else -> continuation.resumeWithException(task.exception ?: IllegalStateException("فشل محرك ML Kit"))
        }
    }
}
