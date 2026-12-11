package eu.kanade.tachiyomi.ui.reader.translation

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Manages only model files, never uploads OCR input or translated text. */
internal object ReaderLocalModelManager {
    private val lock = Mutex()
    private val manager get() = RemoteModelManager.getInstance()
    val tags = listOf("ar", "ja", "ko", "zh")

    suspend fun installed(): Set<String> = manager.getDownloadedModels(TranslateRemoteModel::class.java)
        .awaitModelTask().mapTo(HashSet()) { it.language }

    suspend fun download(tag: String, policy: ReaderModelDownload) {
        require(tag in tags && policy != ReaderModelDownload.DOWNLOADED_ONLY)
        lock.withLock { manager.download(model(tag), policy.conditions()).awaitModelTask() }
    }

    suspend fun delete(tag: String) {
        require(tag in tags)
        lock.withLock { manager.deleteDownloadedModel(model(tag)).awaitModelTask() }
    }

    suspend fun missing(sourceTag: String): List<String> {
        val have = installed()
        return remoteTranslationModelsFor(sourceTag).filterNot(have::contains)
    }

    private fun model(tag: String) = TranslateRemoteModel.Builder(tag).build()
}

internal fun ReaderModelDownload.conditions(): DownloadConditions = DownloadConditions.Builder().apply {
    if (this@conditions == ReaderModelDownload.WIFI_ONLY) requireWifi()
}.build()

private suspend fun <T> Task<T>.awaitModelTask(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { completed ->
        if (!continuation.isActive) return@addOnCompleteListener
        when {
            completed.isCanceled -> continuation.cancel()
            completed.isSuccessful -> continuation.resume(completed.result)
            else -> continuation.resumeWithException(completed.exception ?: IllegalStateException("Model task failed"))
        }
    }
}
