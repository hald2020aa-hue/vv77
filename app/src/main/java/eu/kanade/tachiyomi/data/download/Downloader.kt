/*
 * Modified for the independent J2K development fork (2026-11-12).
 * See FORK_CHANGELOG.md; original licenses and attribution are preserved.
 */
package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.Xml
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.download.model.DownloadQueue
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.chapter.ChapterUtil.Companion.preferredChapterName
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.DiskUtil.NOMEDIA_FILE
import eu.kanade.tachiyomi.util.storage.saveTo
import eu.kanade.tachiyomi.util.system.ImageUtil
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNow
import eu.kanade.tachiyomi.util.system.withIOContext
import eu.kanade.tachiyomi.util.system.withUIContext
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.StringWriter
import java.util.zip.ZipOutputStream
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import timber.log.Timber
import uy.kohesive.injekt.injectLazy

/**
 * This class is the one in charge of downloading chapters.
 *
 * Its [queue] contains the list of chapters to download. In order to download them, the downloader
 * job must be running - it picks what to work on off the queue's own state, so adding to the queue
 * is enough to have it start on them.
 *
 * The queue manipulation must be done in one thread (currently the main thread) to avoid unexpected
 * behavior, but it's safe to read it from multiple threads.
 *
 * @param context the application context.
 * @param provider the downloads directory provider.
 * @param cache the downloads cache, used to add the downloads to the cache after their completion.
 * @param sourceManager the source manager.
 */
class Downloader(
    private val context: Context,
    private val provider: DownloadProvider,
    private val cache: DownloadCache,
    private val sourceManager: SourceManager,
) {
    private val preferences: PreferencesHelper by injectLazy()
    private val chapterCache: ChapterCache by injectLazy()

    /**
     * Store for persisting downloads across restarts.
     */
    private val store = DownloadStore(context, sourceManager)

    /**
     * Queue where active downloads are kept.
     */
    val queue = DownloadQueue(store)

    private val handler = Handler(Looper.getMainLooper())

    /**
     * Notifier for the downloader state and progress.
     */
    private val notifier by lazy { DownloadNotifier(context) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Job deciding what to download and running it.
     */
    @Volatile
    private var downloaderJob: Job? = null
    private val retiringJobs = mutableListOf<Job>()
    private var storageDeletionActive = false
    private var deferredStart = false

    /** Individual chapter pauses persist independently from the existing download queue store. */
    private val pausedPrefs = context.getSharedPreferences("v5_paused_download_chapters", Context.MODE_PRIVATE)
    private val pausedChapterIds = MutableStateFlow(
        pausedPrefs.getStringSet("ids", emptySet()).orEmpty().mapNotNull(String::toLongOrNull).toSet(),
    )
    /** Forces the scheduler to reconsider status/priority changes without modifying queue order. */
    private val schedulerVersion = MutableStateFlow(0L)

    fun isChapterPaused(id: Long): Boolean = id in pausedChapterIds.value

    fun forgetPausedChapter(id: Long) {
        if (id !in pausedChapterIds.value) return
        pausedChapterIds.value = pausedChapterIds.value - id
        pausedPrefs.edit().putStringSet("ids", pausedChapterIds.value.map(Long::toString).toSet()).apply()
    }

    fun pauseChapter(id: Long) {
        if (queue.none { it.chapter.id == id }) return
        pausedChapterIds.value = pausedChapterIds.value + id
        pausedPrefs.edit().putStringSet("ids", pausedChapterIds.value.map(Long::toString).toSet()).apply()
        queue.firstOrNull { it.chapter.id == id }?.apply {
            stopTransferRate()
            if (status == Download.State.DOWNLOADING) status = Download.State.QUEUE
        }
        schedulerVersion.value++
        queue.updateListeners()
        if (queue.none { it.status != Download.State.DOWNLOADED && it.chapter.id !in pausedChapterIds.value }) {
            cancelDownloaderJob()
            isPaused = true
            DownloadJob.callListeners(false)
        }
    }

    fun resumeChapter(id: Long) {
        queue.firstOrNull { it.chapter.id == id }?.let { download ->
            if (download.status == Download.State.ERROR) download.status = Download.State.QUEUE
        }
        pausedChapterIds.value = pausedChapterIds.value - id
        pausedPrefs.edit().putStringSet("ids", pausedChapterIds.value.map(Long::toString).toSet()).apply()
        schedulerVersion.value++
        queue.updateListeners()
    }


    /**
     * Whether the downloader is running.
     */
    val isRunning: Boolean
        get() = downloaderJob?.isActive == true

    /**
     * Whether the downloader is paused
     */
    @Volatile
    var isPaused: Boolean = false

    private val restoreJob = launchNow {
        val chapters = async { store.restore() }
        queue.addAll(chapters.await())
        DownloadJob.callListeners()
    }

    /**
     * Starts the downloader. It doesn't do anything if it's already running or there isn't anything
     * to download.
     *
     * @return true if the downloader is started, false otherwise.
     */
    @Synchronized
    fun start(): Boolean {
        if (storageDeletionActive) {
            deferredStart = true
            return false
        }
        if (isRunning || queue.isEmpty()) {
            return false
        }

        val pending = queue.filter { it.status != Download.State.DOWNLOADED && it.chapter.id !in pausedChapterIds.value }
        if (pending.isEmpty()) {
            isPaused = true
            return false
        }
        pending.forEach { if (it.status != Download.State.QUEUE) it.status = Download.State.QUEUE }

        isPaused = false

        // Statuses first: the job picks its first batch off the queue as it starts
        launchDownloaderJob()
        return pending.isNotEmpty()
    }

    /**
     * Stops the downloader.
     */
    fun stop(reason: String? = null) {
        cancelDownloaderJob()
        queue
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach { it.status = Download.State.ERROR }

        if (reason != null) {
            notifier.onWarning(reason)
            return
        }

        DownloadJob.stop(context)
        if (isPaused && queue.isNotEmpty()) {
            handler.postDelayed({ notifier.onDownloadPaused() }, 150)
        } else {
            notifier.dismiss()
        }
        DownloadJob.callListeners(false)
        isPaused = false
    }

    /**
     * Pauses the downloader
     */
    fun pause() {
        cancelDownloaderJob()
        queue
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach {
                it.stopTransferRate()
                it.status = Download.State.QUEUE
            }
        isPaused = true
    }

    /**
     * Removes everything from the queue.
     *
     * @param isNotification value that determines if status is set (needed for view updates)
     */
    fun clearQueue(isNotification: Boolean = false) {
        cancelDownloaderJob()

        // Needed to update the chapter view
        if (isNotification) {
            queue
                .filter { it.status == Download.State.QUEUE }
                .forEach { it.status = Download.State.NOT_DOWNLOADED }
        }
        queue.clear()
        pausedChapterIds.value = emptySet()
        pausedPrefs.edit().remove("ids").apply()
        notifier.dismiss()
    }

    /**
     * Removes everything from the queue for a certain manga
     *
     * @param isNotification value that determines if status is set (needed for view updates)
     */
    fun clearQueue(
        manga: Manga,
        isNotification: Boolean = false,
    ) {
        // Needed to update the chapter view
        if (isNotification) {
            queue
                .filter { it.status == Download.State.QUEUE && it.manga.id == manga.id }
                .forEach { it.status = Download.State.NOT_DOWNLOADED }
        }
        queue.remove(manga)
        if (queue.isEmpty()) {
            if (DownloadJob.isRunning(context)) DownloadJob.stop(context)
            stop()
        }
        notifier.dismiss()
    }

    /**
     * Starts the job that decides what to download and runs it: one chapter at a time per source,
     * across at most as many sources as the concurrency setting allows. Recomputed whenever the
     * queue changes, the setting changes, or an active download errors - that last one frees up
     * its source for the next chapter without the queue itself having changed.
     */
    private fun launchDownloaderJob() {
        if (isRunning) return

        downloaderJob =
            scope.launch {
                val activeDownloadsFlow =
                    combine(
                        queue.state,
                        preferences.numberOfConcurrentSourceDownloads().asFlow(),
                        pausedChapterIds,
                        schedulerVersion,
                    ) { queued, parallelCount, paused, _ -> Triple(queued, parallelCount, paused) }
                        .transformLatest { (queued, parallelCount, paused) ->
                            while (true) {
                                val activeDownloads =
                                    queued
                                        .asSequence()
                                        .filter { it.status <= Download.State.DOWNLOADING && it.chapter.id !in paused }
                                        .groupBy { it.source }
                                        .toList()
                                        .take(parallelCount.coerceIn(1, 10))
                                        .map { (_, downloads) -> downloads.first() }
                                emit(activeDownloads)

                                if (activeDownloads.isEmpty()) break
                                // Suspend until one of them errors, then re-pick
                                combine(activeDownloads.map(Download::statusFlow)) { states ->
                                    states.contains(Download.State.ERROR)
                                }.filter { it }
                                    .first()
                            }
                        }.distinctUntilChanged()

                // supervisorScope so one failed chapter doesn't take the rest down with it
                supervisorScope {
                    val downloadJobs = mutableMapOf<Download, Job>()

                    activeDownloadsFlow.collectLatest { activeDownloads ->
                        val toStop = downloadJobs.filterKeys { it !in activeDownloads }
                        toStop.forEach { (download, job) ->
                            job.cancel()
                            download.stopTransferRate()
                            downloadJobs.remove(download)
                        }

                        activeDownloads
                            .filter { it !in downloadJobs }
                            .forEach { download -> downloadJobs[download] = launchDownloadJob(download) }
                    }
                }
            }
    }

    private fun CoroutineScope.launchDownloadJob(download: Download) =
        launch(Dispatchers.IO) {
            val expireRate = launch {
                while (true) {
                    delay(1_000L)
                    if (download.status == Download.State.DOWNLOADING && download.expireTransferRate()) {
                        notifier.onProgressChange(download)
                    }
                }
            }
            try {
                downloadChapter(download)
                // NonCancellable as a chapter that finished has to leave the queue even if a pause
                // is cancelling us right now - the status is already DOWNLOADED by this point, so
                // pause's DOWNLOADING sweep won't catch it and it would sit in the queue for good.
                // Main thread as the rest of this class assumes queue changes happen there
                withContext(NonCancellable + Dispatchers.Main) { completeDownload(download) }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                Timber.e(e)
                download.stopTransferRate()
                download.status = Download.State.ERROR
                notifier.onError(e.message)
                withContext(NonCancellable + Dispatchers.Main) { completeDownload(download) }
            } finally {
                expireRate.cancel()
            }
        }

    /**
     * Stops the job that decides what to download, cancelling anything in flight.
     */
    @Synchronized
    private fun cancelDownloaderJob() {
        retiringJobs.removeAll { it.isCompleted }
        downloaderJob?.let { job ->
            retiringJobs.add(job)
            job.cancel()
        }
        downloaderJob = null
    }

    @Synchronized
    private fun beginStorageDeletion(): Boolean {
        check(!storageDeletionActive) { "Storage deletion already running" }
        storageDeletionActive = true
        deferredStart = false
        return isRunning
    }

    @Synchronized
    private fun pendingWorkerJobs(): List<Job> = retiringJobs.toList()

    @Synchronized
    private fun finishStorageDeletion(wasRunning: Boolean): Boolean {
        retiringJobs.removeAll { it.isCompleted }
        storageDeletionActive = false
        val restart = wasRunning || deferredStart
        deferredStart = false
        return restart
    }

    /** Keep the scheduler stopped until all cancelled child workers have exited and deletion ends. */
    internal suspend fun <T> withStorageDeletion(block: suspend () -> T): T =
        withContext(Dispatchers.Main) {
            restoreJob.join()
            check(!restoreJob.isCancelled) { "Download queue unavailable" }
            val wasRunning = beginStorageDeletion()
            try {
                pause()
                pendingWorkerJobs().forEach { it.join() }
                block()
            } finally {
                if (finishStorageDeletion(wasRunning) && queue.isNotEmpty()) {
                    DownloadJob.start(context)
                }
            }
        }

    /** Only called under the storage deletion gate, on Main, after workers have joined. */
    internal fun cancelStorageWorkDownloads(workIds: Set<Long>) {
        check(storageDeletionActive)
        queue.filter { it.manga.id in workIds }.forEach { download ->
            download.chapter.id?.let(::forgetPausedChapter)
            queue.remove(download)
        }
        queue.updateListeners()
    }

    /**
     * Creates a download object for every chapter and adds them to the downloads queue.
     *
     * @param manga the manga of the chapters to download.
     * @param chapters the list of chapters to download.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     */
    fun queueChapters(
        manga: Manga,
        chapters: List<Chapter>,
        autoStart: Boolean,
    ) = launchIO {
        if (chapters.isEmpty()) {
            return@launchIO
        }

        val source = sourceManager.get(manga.source) as? HttpSource ?: return@launchIO
        val wasEmpty = queue.isEmpty()
        // Called in background thread, the operation can be slow with SAF.
        val chaptersWithoutDir =
            async {
                chapters
                    // Filter out those already downloaded.
                    .filter { provider.findChapterDir(it, manga, source) == null }
                    // Add chapters to queue from the start.
                    .sortedByDescending { it.source_order }
            }

        // Runs in main thread (synchronization needed).
        val chaptersToQueue =
            chaptersWithoutDir
                .await()
                // Filter out those already enqueued.
                .filter { chapter -> queue.none { it.chapter.id == chapter.id } }
                // Create a download for each one.
                .map { Download(source, manga, it) }

        if (chaptersToQueue.isNotEmpty()) {
            // Adding to the queue is enough - a running job re-picks off its state
            queue.addAll(chaptersToQueue)

            // Start downloader if needed
            if (autoStart && wasEmpty) {
                val queuedDownloads = queue.count { it.source !is UnmeteredSource }
                val maxDownloadsFromSource =
                    queue
                        .groupBy { it.source }
                        .filterKeys { it !is UnmeteredSource }
                        .maxOfOrNull { it.value.size } ?: 0
                if (
                    queuedDownloads > DOWNLOADS_QUEUED_WARNING_THRESHOLD ||
                    maxDownloadsFromSource > CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD
                ) {
                    withUIContext {
                        notifier.massDownloadWarning()
                    }
                }
                DownloadJob.start(context)
            } else if (!isRunning && !LibraryUpdateJob.isRunning(context)) {
                notifier.onDownloadPaused()
            }
        }
    }

    /**
     * Downloads a chapter.
     *
     * Must leave [download] in either DOWNLOADED or ERROR on every path out. Anything at or below
     * DOWNLOADING still counts as active to [launchDownloaderJob], so returning in one of those
     * states stalls that source for good - nothing would remove it from the queue or signal it.
     *
     * @param download the chapter to be downloaded.
     */
    private suspend fun downloadChapter(download: Download) {
        val existing = provider.findChapterDir(download.chapter, download.manga, download.source)
        if (existing != null) {
            // Never overwrite a completed location, including legacy names or another archive mode.
            val nonempty = if (existing.isDirectory) existing.listFiles().orEmpty().any {
                it.isFile && it.length() > 0 && it.name.orEmpty() != NOMEDIA_FILE
            } else existing.isFile && existing.length() > 0
            if (nonempty) {
                existing.name?.removeSuffix(".cbz")?.let { cache.addChapter(it, download.manga) }
                download.status = Download.State.DOWNLOADED
            } else {
                download.status = Download.State.ERROR
                notifier.onError(context.getString(R.string.vnext_download_existing_blocked), download.manga.title)
            }
            return
        }
        val mangaDir = provider.getMangaDir(download.manga, download.source)

        val availSpace = DiskUtil.getAvailableStorageSpace(mangaDir)
        val chapName = download.chapter.preferredChapterName(context, download.manga, preferences)
        if (availSpace != -1L && availSpace < MIN_DISK_SPACE) {
            download.status = Download.State.ERROR
            notifier.onError(context.getString(R.string.couldnt_download_low_space), chapName)
            return
        }
        // SAF grants and app-owned folders work without MANAGE_EXTERNAL_STORAGE.
        // Test the actual destination instead of demanding unrelated global permissions.
        if (!mangaDir.canWrite()) {
            download.status = Download.State.ERROR
            notifier.onError(context.getString(R.string.invalid_download_location), chapName, download.manga.title)
            return
        }
        val chapterDirname = provider.getChapterDirName(download.chapter)
        val tmpName = chapterDirname + TMP_DIR_SUFFIX
        val tmpDir = mangaDir.findFile(tmpName, true) ?: mangaDir.createDirectory(tmpName)
            ?: throw IOException(context.getString(R.string.invalid_download_location))

        try {
            // Resolve fresh page URLs on every attempt; signed URLs may have expired.
            // Existing complete temporary page files are reused below.
            val pageList =
                run {
                    val pages = download.source.getPageList(download.chapter)

                    if (pages.isEmpty()) {
                        throw Exception(context.getString(R.string.no_pages_found))
                    }
                    // Don't trust index from source
                    val reIndexedPages =
                        pages.mapIndexed { index, page ->
                            Page(
                                index,
                                page.url,
                                page.imageUrl,
                                page.uri,
                            )
                        }
                    download.pages = reIndexedPages
                    reIndexedPages
                }

            // Delete all temporary (unfinished) files
            tmpDir
                .listFiles()
                ?.filter { it.name?.matches(Regex("[0-9]{3,}\\.tmp")) == true }
                ?.forEach { it.delete() }

            download.status = Download.State.DOWNLOADING

            download.resetPageMetrics()
            val receipt = ChapterPageResume(context, tmpDir.uri.toString(),
                "${download.source.id}:${download.manga.id}:${download.chapter.id}:${download.chapter.url}")
            val uniqueUrls = pageList.groupingBy { it.url }.eachCount()
            val metered = runCatching {
                (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
            }.getOrDefault(true)
            val adaptiveConcurrency = adaptivePageConcurrency(preferences.numberOfConcurrentPageDownloads().get(), metered)

            // Start downloading images, consider we can have downloaded images already
            pageList
                .asFlow()
                .flatMapMerge(concurrency = adaptiveConcurrency) { page ->
                    flow {
                        withIOContext { getOrDownloadImage(page, download, tmpDir, receipt, uniqueUrls[page.url] == 1) }
                        emit(page)
                    }.flowOn(Dispatchers.IO)
                }.collect {
                    // Do when page is downloaded.
                    notifier.onProgressChange(download)
                }

            // Only measure a chapter's total size from complete local image files.
            // Never infer a whole chapter's size from an individual HTTP image header.
            if (download.downloadedImages == pageList.size && pageList.isNotEmpty()) {
                val finishedFiles = tmpDir.listFiles()?.filter { it.name?.endsWith(".tmp") != true }.orEmpty()
                if (finishedFiles.isNotEmpty()) {
                    download.setKnownChapterBytes(finishedFiles.sumOf { it.length().coerceAtLeast(0L) })
                }
            }
            // Do after download completes
            ensureSuccessfulDownload(download, mangaDir, tmpDir, chapterDirname)
            receipt.finish()
            download.stopTransferRate()
        } catch (error: Throwable) {
            download.stopTransferRate()
            if (error is CancellationException) throw error
            // If the page list threw, it will resume here
            Timber.e(error)
            download.status = Download.State.ERROR
            notifier.onError(error.message, chapName, download.manga.title)
        }
    }

    /**
     * Returns the observable which gets the image from the filesystem if it exists or downloads it
     * otherwise.
     *
     * @param page the page to download.
     * @param download the download of the page.
     * @param tmpDir the temporary directory of the download.
     */
    private suspend fun getOrDownloadImage(
        page: Page,
        download: Download,
        tmpDir: UniFile,
        receipt: ChapterPageResume,
        uniquePageUrl: Boolean,
    ) {
        val digitCount = (download.pages?.size ?: 0).toString().length.coerceAtLeast(3)
        val filename = String.format(Locale.US, "%0${digitCount}d", page.number)
        val chapName = download.chapter.preferredChapterName(context, download.manga, preferences)
        fun pageFiles(): List<UniFile> = tmpDir.listFiles().orEmpty().filter {
            it.isFile && resumePageNumber(it.name.orEmpty()) == page.number
        }
        fun validatedHashes(files: List<UniFile>): Map<String, String> = files.associate { file ->
            require(file.length() > 0 && ImageUtil.findImageType { file.openInputStream() } != null)
            file.name.orEmpty() to digestPage(file.openInputStream())
        }
        fun ready(files: List<UniFile>) {
            val primary = files.firstOrNull { ChapterDownloadIntegrity.pageNumber(it.name.orEmpty()) == page.number }
                ?: throw IOException("Page has no primary image")
            page.uri = primary.uri
            page.progress = 100
            page.status = Page.State.READY
            download.setPageFailure(page.number, null)
            download.recordSavedPage(files.sumOf { it.length().coerceAtLeast(0L) })
        }

        try {
            val temporaryFiles = pageFiles()
            // An independently persisted receipt proves both page identity and actual bytes.
            // Do not even resolve an expiring image URL for already verified pages.
            val initialIdentity = pageResumeIdentity(page.url, uniquePageUrl, page.imageUrl)
            val hashes = runCatching { validatedHashes(temporaryFiles) }.getOrDefault(emptyMap())
            if (initialIdentity != null && receipt.matches(page.number, initialIdentity, hashes)) {
                ready(temporaryFiles)
                return
            }

            if (page.imageUrl.isNullOrBlank()) {
                page.status = Page.State.LOAD_PAGE
                page.imageUrl = download.source.getImageUrl(page)
            }
            val imageUrl = page.imageUrl?.takeIf { it.isNotBlank() } ?: throw IOException("Page address not found")
            var identity = pageResumeIdentity(page.url, uniquePageUrl, imageUrl) ?: throw IOException("Page identity unavailable")
            if (receipt.matches(page.number, identity, hashes)) {
                ready(temporaryFiles)
                return
            }

            // Remove only downloader-owned incomplete files in this temporary directory for
            // this page. A legacy partial without an identity receipt cannot be trusted.
            tmpDir.findFile("$filename.tmp")?.let { if (!it.delete()) throw IOException("Unfinished page is locked") }
            temporaryFiles.forEach { if (!it.delete()) throw IOException("Unverified temporary page is locked") }
            val fromReaderCache = if (chapterCache.isImageInCache(imageUrl)) {
                moveImageFromCache(chapterCache.getImageFile(imageUrl), tmpDir, filename)
            } else null
            val file = fromReaderCache ?: try {
                downloadImage(page, download, tmpDir, filename)
            } catch (expired: HttpException) {
                // Refresh an expired/missing image once. Authentication/authorization failures
                // and throttling are not bypassed or automatically retried.
                if (expired.code != 404 && expired.code != 410) throw expired
                val refreshed = download.source.getPageList(download.chapter)
                val fresh = refreshed.getOrNull(page.index) ?: throw expired
                if (refreshed.size != download.pages?.size || fresh.url != page.url) throw expired
                val freshUrl = fresh.imageUrl?.takeIf { it.isNotBlank() } ?: download.source.getImageUrl(fresh)
                if (freshUrl.isBlank() || freshUrl == imageUrl) throw expired
                page.imageUrl = freshUrl
                identity = pageResumeIdentity(page.url, uniquePageUrl, freshUrl) ?: throw expired
                downloadImage(page, download, tmpDir, filename)
            }
            if (!splitTallImageIfNeeded(page, file)) {
                notifier.onError(context.getString(R.string.download_notifier_split_failed), chapName, download.manga.title)
            }
            val saved = pageFiles()
            val savedHashes = validatedHashes(saved)
            if (savedHashes.isEmpty()) throw IOException("Page not saved")
            receipt.remember(page.number, identity, savedHashes)
            ready(saved)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            page.progress = 0
            page.status = Page.State.ERROR
            val reason = when (e) {
                is HttpException -> "HTTP ${e.code}"
                is SecurityException -> "STORAGE_PERMISSION"
                is IOException -> "TRANSFER_OR_STORAGE"
                else -> "SOURCE_PAGE"
            }
            download.setPageFailure(page.number, reason)
            notifier.onError("Page ${page.number}: $reason", chapName, download.manga.title)
        }
    }

    /**
     * Downloads the image from network to a file in tmpDir.
     *
     * @param page the page to download.
     * @param source the source of the page.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private suspend fun downloadImage(
        page: Page,
        download: Download,
        tmpDir: UniFile,
        filename: String,
    ): UniFile {
        page.status = Page.State.DOWNLOAD_IMAGE
        page.progress = 0
        return flow {
            val file = tmpDir.createFile("$filename.tmp")
                ?: throw IOException(context.getString(R.string.invalid_download_location))
            try {
                download.source.getImage(page).use {
                    // Track bytes from the actual HTTP response as each chunk arrives.
                    // Do not infer a total chapter size from a single image's Content-Length.
                    if (!it.isSuccessful || it.code == 206) throw HttpException(it.code)
                    val expectedBytes = it.body.contentLength()
                    val sourceStream = it.body.byteStream()
                    var received = 0L
                    file.openOutputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = sourceStream.read(buffer)
                            if (read < 0) break
                            currentCoroutineContext().ensureActive()
                            output.write(buffer, 0, read)
                            received += read
                            download.addReceivedBytes(read.toLong())
                        }
                        output.flush()
                    }
                    currentCoroutineContext().ensureActive()
                    if (!ChapterDownloadIntegrity.completeTransfer(expectedBytes, received)) {
                        throw IOException("Incomplete chapter page transfer")
                    }
                    download.addReceivedBytes(0, force = true)
                    val extension = getImageExtension(file)
                    if (!file.renameTo("$filename.$extension")) {
                        throw IOException("Failed to rename downloaded image")
                    }
                }
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            emit(file)
        }
            // Retry 3 times, waiting 2, 4 and 8 seconds between attempts.
            .retryWhen { cause, attempt ->
                if (cause is CancellationException) throw cause
                if (attempt < 3 && (cause is IOException || cause is HttpException && ChapterDownloadIntegrity.retryableHttp(cause.code))) {
                    delay((2L shl attempt.toInt()).seconds)
                    true
                } else {
                    false
                }
            }.first()
    }

    /**
     * Copies the image from cache to file in tmpDir.
     *
     * @param cacheFile the file from cache.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private fun moveImageFromCache(cacheFile: File, tmpDir: UniFile, filename: String): UniFile? {
        if (!cacheFile.isFile || cacheFile.length() <= 0) return null
        val extension = try { ImageUtil.findImageType { cacheFile.inputStream() } } catch (_: IOException) { null }
            ?: return null
        val expected = cacheFile.length()
        val tmpFile = tmpDir.createFile("$filename.tmp") ?: return null
        var committed = false
        try {
            val bytes = cacheFile.inputStream().use { input ->
                tmpFile.openOutputStream().use { output -> input.copyTo(output) }
            }
            if (!ChapterDownloadIntegrity.completeTransfer(expected, bytes)) return null
            if (!tmpFile.renameTo("$filename.${extension.extension}")) return null
            committed = true
            // The reader cache is independent; eviction remains its responsibility.
            return tmpFile
        } catch (_: IOException) {
            return null
        } finally {
            if (!committed && tmpFile.exists() && !tmpFile.delete()) {
                throw IOException("Could not remove the unfinished temporary copy")
            }
        }
    }

    /** Determine the actual image format from bytes, not a possibly incorrect HTTP header. */
    private fun getImageExtension(file: UniFile): String {
        val imageType = ImageUtil.findImageType { file.openInputStream() }
            ?: throw IOException("Source did not return a supported image")
        return imageType.extension
    }

    private fun splitTallImageIfNeeded(page: Page, imageFile: UniFile): Boolean {
        if (!preferences.splitTallImages().get() || imageFile.name?.contains("__") == true) return true
        // Splitting uses raw FileOutputStream; preserve the intact original on SAF providers.
        if (imageFile.uri.scheme == "content") return true
        val imageFilePath = imageFile.filePath ?: return true
        return try {
            ImageUtil.splitTallImage(imageFile, imageFilePath)
        } catch (e: Exception) {
            Timber.e(e)
            false
        }
    }

    /**
     * Checks if the download was successful.
     *
     * @param download the download to check.
     * @param mangaDir the manga directory of the download.
     * @param tmpDir the directory where the download is currently stored.
     * @param dirname the real (non temporary) directory name of the download.
     */
    private fun ensureSuccessfulDownload(
        download: Download,
        mangaDir: UniFile,
        tmpDir: UniFile,
        dirname: String,
    ) {
        val count = download.pages?.size ?: 0
        val files = tmpDir.listFiles().orEmpty().filter { it.isFile }.map { it.name.orEmpty() to it.length() }
        if (!ChapterDownloadIntegrity.completeSet(count, download.downloadedImages, files)) {
            // Returning in DOWNLOADING would strand the source in the scheduler.
            throw IOException(context.getString(R.string.vnext_download_incomplete))
        }
        if (provider.findChapterDir(download.chapter, download.manga, download.source) != null) {
            throw IOException(context.getString(R.string.vnext_download_existing_blocked))
        }
        if (preferences.saveChaptersAsCBZ().get()) {
            archiveChapter(mangaDir, dirname, tmpDir, download.manga, download.chapter)
        } else {
            DiskUtil.createNoMediaFile(tmpDir, context)
            if (!tmpDir.renameTo(dirname)) throw IOException(context.getString(R.string.vnext_download_finalize_failed))
        }
        cache.addChapter(dirname, download.manga)
        download.status = Download.State.DOWNLOADED
    }

    /**
     * Archive the chapter pages as a CBZ.
     */
    private fun archiveChapter(
        mangaDir: UniFile,
        dirname: String,
        tmpDir: UniFile,
        manga: Manga,
        chapter: Chapter,
    ) {
        val zip = mangaDir.createFile("$dirname.cbz$TMP_DIR_SUFFIX")
            ?: throw IOException(context.getString(R.string.invalid_download_location))
        try {
            ZipOutputStream(BufferedOutputStream(zip.openOutputStream())).use { zipOut ->
                tmpDir.listFiles()?.forEach { img ->
                    val filename = img.name ?: return@forEach
                    if (filename.endsWith(".tmp") || filename == NOMEDIA_FILE) return@forEach
                    writeStoredZipEntry(zipOut, filename) { img.openInputStream() }
                }
                val metadata = createComicInfoXml(manga, chapter)
                writeStoredZipEntry(zipOut, "ComicInfo.xml") { ByteArrayInputStream(metadata) }
            }
            if (!zip.renameTo("$dirname.cbz")) {
                throw IOException("Could not finalize CBZ archive")
            }
            tmpDir.delete()
        } catch (e: Exception) {
            zip.delete()
            throw e
        }
    }

    /** Minimal ComicInfo metadata, with XML characters escaped by Android's serializer. */
    private fun createComicInfoXml(manga: Manga, chapter: Chapter): ByteArray {
        val writer = StringWriter()
        val serializer = Xml.newSerializer()
        serializer.setOutput(writer)
        serializer.startDocument("UTF-8", true)
        serializer.startTag(null, "ComicInfo")
        fun field(name: String, value: String?) {
            if (!value.isNullOrBlank()) {
                serializer.startTag(null, name)
                serializer.text(value.filter { it.code >= 32 || it == '\n' || it == '\t' || it == '\r' })
                serializer.endTag(null, name)
            }
        }
        field("Series", manga.title)
        field("Title", chapter.name)
        field("Number", chapter.chapter_number.takeIf { it >= 0f }?.toString())
        field("Writer", manga.author)
        field("Summary", manga.description)
        serializer.endTag(null, "ComicInfo")
        serializer.endDocument()
        return writer.toString().toByteArray(Charsets.UTF_8)
    }


    /**
     * Completes a download. This method is called in the main thread.
     */
    private fun completeDownload(download: Download) {
        // Delete successful downloads from queue
        if (download.status == Download.State.DOWNLOADED) {
            // Remove downloaded chapter from queue
            queue.remove(download)
        }
        if (areAllDownloadsFinished()) {
            stop()
        }
    }

    /**
     * Returns true if all the queued downloads are in DOWNLOADED or ERROR state.
     */
    private fun areAllDownloadsFinished(): Boolean = queue.none { it.status <= Download.State.DOWNLOADING }

    companion object {
        const val TMP_DIR_SUFFIX = "_tmp"
        const val CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD = 15
        private const val DOWNLOADS_QUEUED_WARNING_THRESHOLD = 30

        // Arbitrary minimum required space to start a download: 200 MB
        const val MIN_DISK_SPACE = 200 * 1024 * 1024
    }
}
