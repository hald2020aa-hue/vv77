package eu.kanade.tachiyomi.ui.reader.translation

import com.google.android.gms.tasks.Task
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal suspend fun translateStudioCorrectedText(
    original: String,
    language: SourceTextLanguage,
    policy: ReaderModelDownload,
    provider: StudioContextTranslator?,
): String {
    require(original.isNotBlank() && original.length <= 8000)
    val source = if (language == SourceTextLanguage.AUTO) recognizeTextScript(original) ?: SourceTextLanguage.ENGLISH else language
    if (provider?.isEnabled() == true) {
        try {
            val dialogue = listOf(StudioDialogue(0, original))
            val output = withTimeout(20_000) { provider.translateToArabic(StudioContextRequest(source.tag, emptyList(), dialogue)) }
            validateStudioContextResults(dialogue, output)?.get(0)?.let { return it }
        } catch (e: CancellationException) {
            if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
        } catch (_: Exception) { /* Explicit local fallback. */ }
    }
    var intermediate: Translator? = null
    var arabic: Translator? = null
    fun build(from: String, to: String) = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build(),
    )
    try {
        if (requiresEnglishPivot(source)) intermediate = build(source.tag, TranslateLanguage.ENGLISH)
        val arabicClient = build(TranslateLanguage.ENGLISH, TranslateLanguage.ARABIC)
        arabic = arabicClient
        if (policy == ReaderModelDownload.DOWNLOADED_ONLY) {
            check(ReaderLocalModelManager.missing(source.tag).isEmpty()) { "Language models are not downloaded" }
        } else withTimeout(180_000) { intermediate?.downloadModelIfNeeded(policy.conditions())?.awaitStudioTask(); arabicClient.downloadModelIfNeeded(policy.conditions()).awaitStudioTask() }
        return withTimeout(45_000) {
            val text = intermediate?.translate(original)?.awaitStudioTask()
                ?: if (source == SourceTextLanguage.ENGLISH) prepareEnglishBubble(original) else original
            val result = arabicClient.translate(text).awaitStudioTask()
            if (source == SourceTextLanguage.ENGLISH) correctEnglishBubbleArabic(original, result) else result
        }
    } finally { intermediate?.close(); arabic?.close() }
}

private suspend fun <T> Task<T>.awaitStudioTask(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        if (!continuation.isActive) return@addOnCompleteListener
        when {
            task.isCanceled -> continuation.cancel()
            task.isSuccessful -> continuation.resume(task.result)
            else -> continuation.resumeWithException(task.exception ?: IllegalStateException("Translation failed"))
        }
    }
}
