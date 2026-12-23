package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.tachiyomi.data.database.DatabaseHelper
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.translation.OnDeviceChapterTranslator
import eu.kanade.tachiyomi.ui.reader.translation.ReaderModelDownload
import eu.kanade.tachiyomi.ui.reader.translation.ReaderTranslationEdits
import eu.kanade.tachiyomi.ui.reader.translation.SourceTextLanguage
import eu.kanade.tachiyomi.ui.reader.translation.V9ChapterTranslationCache
import eu.kanade.tachiyomi.ui.reader.translation.hasReadableTranslation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

/** Explicitly opted-in chapter translation. It never fetches remote manga pages or modifies images. */
class StudioOfflineChapterJob(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val mangaId = inputData.getLong(MANGA, -1)
        val chapterId = inputData.getLong(CHAPTER, -1)
        if (mangaId <= 0 || chapterId <= 0) return@withContext failure("معرّف الفصل غير صالح")
        val prefs: PreferencesHelper = Injekt.get()
        if (prefs.incognitoMode().get()) return@withContext failure("الترجمة المحفوظة غير متاحة في وضع التصفح الخاص")
        val language = SourceTextLanguage.entries.firstOrNull { it.name == inputData.getString(LANGUAGE) }
            ?: return@withContext failure("لغة غير صالحة")
        val policy = ReaderModelDownload.entries.firstOrNull { it.name == inputData.getString(MODEL_POLICY) }
            ?: return@withContext failure("إعداد نماذج اللغة غير صالح")
        val database: DatabaseHelper = Injekt.get()
        val manga = database.getManga(mangaId).executeAsBlocking() ?: return@withContext failure("لم تعد السلسلة موجودة")
        if (eu.kanade.tachiyomi.source.isIncognitoModeForSource(manga.source, prefs)) return@withContext failure("وضع التصفح الخاص لا يسمح بالترجمة المحفوظة")
        val chapter = database.getChapter(chapterId).executeAsBlocking() ?: return@withContext failure("لم يعد الفصل موجودًا")
        if (chapter.manga_id != mangaId) return@withContext failure("الفصل لا ينتمي إلى السلسلة المحددة")
        val manager: DownloadManager = Injekt.get()
        val downloaded = try { manager.isChapterDownloaded(chapter, manga, skipCache = true) } catch (_: Exception) { false }
        if (!downloaded) {
            setProgress(workDataOf(STATE to "WAITING", MESSAGE to "في انتظار اكتمال تنزيل الفصل الأصلي"))
            val pending = manager.getChapterDownloadOrNull(chapter)
            // The download queue is restored asynchronously; wait briefly for it, but stop
            // if the user cancels the queued chapter or the original never becomes available.
            if (runAttemptCount < 12 && (pending != null || runAttemptCount < 3)) {
                return@withContext Result.retry()
            }
            return@withContext failure("الفصل غير متاح محليًا؛ تحقق من التنزيل ومجلده ثم أعد المحاولة")
        }

        val source = Injekt.get<SourceManager>().getOrStub(manga.source)
        val readerChapter = ReaderChapter(chapter)
        val loader = DownloadPageLoader(readerChapter, manga, source, manager, DownloadProvider(applicationContext))
        readerChapter.pageLoader = loader
        try {
            // Strictly bypass ChapterLoader's online fallback: same offline page loader as the
            // ordinary reader, so cache identities/order match the chapter when later opened.
            val pages = loader.getPages().onEach { it.chapter = readerChapter }
            if (pages.isEmpty()) return@withContext failure("لا توجد صفحات محلية صالحة")
            readerChapter.state = ReaderChapter.State.Loaded(pages)

            // Keep long local OCR jobs visible and cancellable. If Android refuses foreground
            // promotion, let WorkManager exercise its normal execution quota instead of bypassing it.
            try {
                setForeground(foreground(0, pages.size))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Worker progress remains available even without notification.
            }

            val edits = ReaderTranslationEdits(applicationContext)
            val translator = OnDeviceChapterTranslator(applicationContext, hasSavedFragmentEdit = { page, text, bubble ->
                val key = ReaderTranslationEdits.correctionKey(
                    manga.source, manga.url, chapter.url, page.index, page.url, text, bubble,
                )
                edits.correction(key) != null
            })
            coroutineScope {
                val progress = launch {
                    translator.progress.collectLatest { value ->
                        setProgress(workDataOf(
                            STATE to "TRANSLATING", PROCESSED to value.processedPages,
                            TOTAL to pages.size, FAILED to value.failedPages, MESSAGE to value.message.take(400),
                        ))
                        try {
                            setForeground(foreground(value.processedPages, pages.size))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // The job still reports WorkManager progress to the caller.
                        }
                    }
                }
                try {
                    translator.translateChapter(readerChapter, language, modelDownload = policy, allowDiskCache = true)
                } finally {
                    progress.cancelAndJoin()
                }
            }
            val status = translator.progress.value
            // The translator intentionally handles cache-write failures silently during reading.
            // A background job can claim a saved chapter only after checking its offline cache.
            val cache = V9ChapterTranslationCache(applicationContext)
            val languages = if (language == SourceTextLanguage.AUTO) SourceTextLanguage.entries.filter { it != SourceTextLanguage.AUTO }
                else listOf(language)
            val expected = status.translated.filterValues(::hasReadableTranslation).keys
            var saved = 0
            for (resolved in languages) {
                saved = maxOf(saved, cache.read(readerChapter, resolved).keys.intersect(expected).size)
            }
            val output = workDataOf(
                STATE to if (saved == pages.size && status.failedPages == 0) "SAVED" else "PARTIAL",
                PROCESSED to status.processedPages, TOTAL to pages.size,
                FAILED to status.failedPages, SAVED to saved,
                MESSAGE to if (saved == pages.size && status.failedPages == 0) "حُفظت ترجمة الفصل محليًا" else
                    "حُفظت ترجمة $saved من ${pages.size} صفحات؛ يمكن إعادة محاولة الباقي",
            )
            if (saved == pages.size && status.failedPages == 0) Result.success(output)
            else Result.failure(output)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failure("تعذر قراءة الفصل المحلي أو نماذج الترجمة؛ تحقق من المجلد والنماذج")
        } finally {
            loader.recycle()
            readerChapter.pageLoader = null
        }
    }

    private fun failure(message: String): Result = Result.failure(workDataOf(STATE to "ERROR", MESSAGE to message))

    private fun foreground(done: Int, total: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_DOWNLOADER)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("ترجمة فصل مانجا دون إرسال الصور")
            .setContentText("$done / $total")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(total, done, total == 0)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف الترجمة",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        val notificationId = 100_000 + (id.hashCode() and 0x7fffffff) % 1_000_000
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(notificationId, notification)
    }

    companion object {
        private const val MANGA = "manga_id"
        private const val CHAPTER = "chapter_id"
        private const val LANGUAGE = "language"
        private const val MODEL_POLICY = "model_download"
        const val STATE = "state"
        const val MESSAGE = "message"
        const val PROCESSED = "processed"
        const val TOTAL = "total"
        const val FAILED = "failed"
        const val SAVED = "saved"
        fun workName(mangaId: Long, chapterId: Long) = "studio-offline:$mangaId:$chapterId"

        /** A named WorkManager queue persists selected chapter IDs and opt-in model policy. */
        fun enqueue(context: Context, mangaId: Long, chapterId: Long,
            language: SourceTextLanguage, modelDownload: ReaderModelDownload) {
            require(mangaId > 0 && chapterId > 0)
            val request = OneTimeWorkRequestBuilder<StudioOfflineChapterJob>()
                .setInputData(workDataOf(MANGA to mangaId, CHAPTER to chapterId,
                    LANGUAGE to language.name, MODEL_POLICY to modelDownload.name))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .addTag(workName(mangaId, chapterId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(workName(mangaId, chapterId), ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context, mangaId: Long, chapterId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(mangaId, chapterId))
        }
    }
}
