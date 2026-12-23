package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.withIOContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.PriorityBlockingQueue
import java.io.IOException
import eu.kanade.tachiyomi.util.system.ImageUtil
import eu.kanade.tachiyomi.ui.reader.translation.pagesAhead
import eu.kanade.tachiyomi.ui.reader.translation.outsideReadAheadWindow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Loader used to load chapters from an online source.
 */
class HttpPageLoader(
    private val chapter: ReaderChapter,
    private val source: HttpSource,
    private val chapterCache: ChapterCache = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
) : PageLoader() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * A queue used to manage requests one by one while allowing priorities.
     */
    private val queue = PriorityBlockingQueue<PriorityPage>()
    /** At most one scheduled entry per page, even if pager and OCR request it together. */
    private val queuedByPage = mutableMapOf<ReaderPage, PriorityPage>()
    private var focusedPage = -1
    private var loadingPage: ReaderPage? = null

    fun focusOnPage(index: Int) {
        synchronized(queue) {
            focusedPage = index
            // Demote old focus requests before pruning; rapid swipes must not leave them at
            // the same priority as the newly visible page.
            queuedByPage.values.filter { it.priority == 3 && it.page.index != index }.forEach { old ->
                queue.remove(old)
                val replacement = PriorityPage(old.page, old.basePriority, old.basePriority)
                queuedByPage[old.page] = replacement
                queue.offer(replacement)
            }
            // Cancel stale speculative queue entries, not pages already cached or being read.
            val pending = queuedByPage.filter { (page, entry) ->
                entry.priority == 0 && page.index != index && outsideReadAheadWindow(page.index, index, chapter.pages?.size ?: 0, preloadSize)
            }
            pending.forEach { (page, entry) ->
                queue.remove(entry)
                queuedByPage.remove(page)
            }
            // A speculative request for the newly visible page must outrank old requests.
            val visible = chapter.pages?.getOrNull(index)
            if (visible != null && queuedByPage.containsKey(visible)) {
                offerPage(visible, queuedByPage.getValue(visible).basePriority)
            }
        }
    }

    private fun offerPage(page: ReaderPage, priority: Int): PriorityPage? = synchronized(queue) {
        if (page.status != Page.State.QUEUE || loadingPage === page) return@synchronized null
        if (priority == 0 && focusedPage >= 0 && page.index != focusedPage &&
            outsideReadAheadWindow(page.index, focusedPage, chapter.pages?.size ?: 0, preloadSize)
        ) return@synchronized null
        val old = queuedByPage[page]
        val basePriority = maxOf(priority, old?.basePriority ?: priority)
        val effectivePriority = if (page.index == focusedPage) 3 else basePriority
        if (old != null && old.priority >= effectivePriority && old.basePriority >= basePriority) return@synchronized null
        if (old != null) queue.remove(old)
        val request = PriorityPage(page, effectivePriority, basePriority)
        queuedByPage[page] = request
        queue.offer(request)
        request
    }

    private val preloadSize = run {
        val stored = preferences.preloadSize().get()
        val migration = androidx.preference.PreferenceManager.getDefaultSharedPreferences(preferences.context)
        if (!migration.getBoolean("v6_preload_7_initialized", false)) {
            if (stored == 6) preferences.preloadSize().set(7)
            migration.edit().putBoolean("v6_preload_7_initialized", true).apply()
        }
        preferences.preloadSize().get().coerceIn(0, 20)
    }

    init {
        scope.launchIO {
            flow {
                while (true) {
                    val request = runInterruptible { queue.take() }
                    val isCurrent = synchronized(queue) {
                        if (queuedByPage[request.page] !== request) {
                            false
                        } else {
                            queuedByPage.remove(request.page)
                            val valid = request.page.status == Page.State.QUEUE &&
                                (request.priority != 0 || focusedPage < 0 ||
                                    !outsideReadAheadWindow(request.page.index, focusedPage, chapter.pages?.size ?: 0, preloadSize))
                            if (valid) loadingPage = request.page
                            valid
                        }
                    }
                    if (isCurrent) emit(request.page)
                }
            }.collect { page ->
                try {
                    if (page.status == Page.State.QUEUE) _loadPage(page)
                } finally {
                    synchronized(queue) { if (loadingPage === page) loadingPage = null }
                }
            }
        }
    }

    /**
     * Recycles this loader and the active subscriptions and queue.
     */
    override fun recycle() {
        super.recycle()
        scope.cancel()
        synchronized(queue) {
            queue.clear()
            queuedByPage.clear()
        }

        // Cache current page list progress for online chapters to allow a faster reopen
        val pages = chapter.pages
        if (pages != null) {
            launchIO {
                try {
                    // Convert to pages without reader information
                    val pagesToSave = pages.map { Page(it.index, it.url, it.imageUrl) }
                    chapterCache.putPageListToCache(chapter.chapter, pagesToSave)
                } catch (e: Throwable) {
                    if (e is CancellationException) {
                        throw e
                    }
                }
            }
        }
    }

    /**
     * Returns the page list for a chapter. It tries to return the page list from the local cache,
     * otherwise fallbacks to network.
     */
    override suspend fun getPages(): List<ReaderPage> {
        // Cached signed/CDN image URLs may expire. Only use the old list if all its images
        // are actually available locally; otherwise resolve fresh chapter pages from the source.
        val cached = try {
            chapterCache.getPageListFromCache(chapter.chapter).takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
        val completeCache = cached?.takeIf { list ->
            list.all { page -> page.imageUrl?.let { chapterCache.isImageInCache(it) } == true }
        }
        val pages = completeCache ?: source.getPageList(chapter.chapter)
        return pages.mapIndexed { index, page ->
            // Don't trust sources and use our own indexing
            ReaderPage(index, page.url, page.imageUrl)
        }
    }

    /**
     * Loads a page through the queue. Handles re-enqueueing pages if they were evicted from the cache.
     */
    override suspend fun loadPage(page: ReaderPage) {
        withIOContext {
            val imageUrl = page.imageUrl

            // Check if the image has been deleted
            if (page.status == Page.State.READY && imageUrl != null && !chapterCache.isImageInCache(imageUrl)) {
                page.status = Page.State.QUEUE
            }

            // Automatically retry failed pages when subscribed to this page
            if (page.status == Page.State.ERROR) {
                page.status = Page.State.QUEUE
            }

            offerPage(page, 1)
            preloadNextPages(page, preloadSize)

            // Consumers cancel their observation when moving away. The loader itself owns
            // queued jobs, which are deduplicated and pruned by focusOnPage(). Cancelling one
            // observer must not remove a request still needed by the visible page or translator.
            suspendCancellableCoroutine<Nothing> { continuation ->
                continuation.invokeOnCancellation { /* no shared cache or queue deletion */ }
            }
        }
    }

    /**
     * Preloads the given [amount] of pages after the [currentPage] with a lower priority.
     * @return a list of [PriorityPage] that were added to the [queue]
     */
    private fun preloadNextPages(
        currentPage: ReaderPage,
        amount: Int,
    ): List<PriorityPage> {
        val pageIndex = currentPage.index
        val pages = currentPage.chapter.pages ?: return emptyList()
        return pagesAhead(pageIndex, pages.size, amount)
            .mapNotNull { index -> offerPage(pages[index], 0) }
    }

    /**
     * Retries a page. This method is only called from user interaction on the viewer.
     */
    override fun retryPage(page: ReaderPage) {
        if (page.status == Page.State.ERROR) {
            page.status = Page.State.QUEUE
        }
        offerPage(page, 2)
    }

    /**
     * Data class used to keep ordering of pages in order to maintain priority.
     */
    private class PriorityPage(
        val page: ReaderPage,
        val priority: Int,
        val basePriority: Int,
    ) : Comparable<PriorityPage> {
        companion object {
            private val idGenerator = AtomicInteger()
        }

        private val identifier = idGenerator.incrementAndGet()

        override fun compareTo(other: PriorityPage): Int {
            val p = other.priority.compareTo(priority)
            return if (p != 0) p else identifier.compareTo(other.identifier)
        }
    }

    /**
     * Loads the page, retrieving the image URL and downloading the image if necessary.
     * Downloaded images are stored in the chapter cache.
     *
     * @param page the page whose source image has to be downloaded.
     */
    private suspend fun _loadPage(page: ReaderPage) {
        try {
            if (page.imageUrl.isNullOrEmpty()) {
                page.status = Page.State.LOAD_PAGE
                page.imageUrl = source.getImageUrl(page)
            }
            val imageUrl = page.imageUrl!!

            val existing = chapterCache.getImageFile(imageUrl)
            if (chapterCache.isImageInCache(imageUrl) &&
                ImageUtil.findImageType { existing.inputStream() } == null
            ) {
                chapterCache.removeFileFromCache(existing.name)
            }
            if (!chapterCache.isImageInCache(imageUrl)) {
                page.status = Page.State.DOWNLOAD_IMAGE
                val imageResponse = source.getImage(page)
                chapterCache.putImageToCache(imageUrl, imageResponse)
            }

            val cachedImage = chapterCache.getImageFile(imageUrl)
            if (!cachedImage.isFile || ImageUtil.findImageType { cachedImage.inputStream() } == null) {
                chapterCache.removeFileFromCache(cachedImage.name)
                throw IOException("Source did not return a supported image")
            }
            page.stream = { chapterCache.getImageFile(imageUrl).inputStream() }
            page.status = Page.State.READY
        } catch (e: Throwable) {
            page.status = Page.State.ERROR
            if (e is CancellationException) {
                throw e
            }
        }
    }
}
