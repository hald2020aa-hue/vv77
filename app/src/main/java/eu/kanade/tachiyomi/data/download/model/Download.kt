package eu.kanade.tachiyomi.data.download.model

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

class Download(
    val source: HttpSource,
    val manga: Manga,
    val chapter: Chapter,
) {
    var pages: List<Page>? = null
    private val _pageFailures = MutableStateFlow<Map<Int, String>>(emptyMap())
    val pageFailures = _pageFailures.asStateFlow()

    @Synchronized
    fun setPageFailure(page: Int, reason: String?) {
        _pageFailures.value = if (reason == null) _pageFailures.value - page else _pageFailures.value + (page to reason)
    }

    @Synchronized
    fun resetPageMetrics() {
        _pageFailures.value = emptyMap()
        _transferStats.value = _transferStats.value.copy(savedBytes = 0, knownChapterBytes = null, estimatedRemainingSeconds = null)
    }

    @Synchronized
    fun recordSavedPage(bytes: Long) {
        val prior = _transferStats.value
        val saved = prior.savedBytes + bytes.coerceAtLeast(0L)
        val complete = downloadedImages
        val total = pages?.size ?: 0
        val estimate = if (complete >= 2 && complete < total && prior.speedBytesPerSecond > 0) {
            ((saved.toDouble() / complete * (total - complete)) / prior.speedBytesPerSecond).toLong()
        } else null
        _transferStats.value = prior.copy(savedBytes = saved, estimatedRemainingSeconds = estimate)
    }

    /** Network bytes actually received for this transfer session, never an estimated chapter size. */
    @Transient private val _transferStats = MutableStateFlow(DownloadTransferStats())
    @Transient val transferStats: StateFlow<DownloadTransferStats> = _transferStats.asStateFlow()
    @Transient private val rate = DownloadRateMeter()

    @Synchronized
    fun addReceivedBytes(count: Long, force: Boolean = false) {
        _transferStats.value = rate.add(_transferStats.value, count, System.nanoTime() / 1_000_000, force)
    }

    @Synchronized
    fun expireTransferRate(): Boolean {
        val expired = rate.expire(_transferStats.value, System.nanoTime() / 1_000_000) ?: return false
        _transferStats.value = expired
        return true
    }

    @Synchronized
    fun stopTransferRate() {
        _transferStats.value = rate.stop(_transferStats.value)
    }

    @Synchronized
    fun setKnownChapterBytes(total: Long) {
        if (total >= 0) _transferStats.value = _transferStats.value.copy(knownChapterBytes = total)
    }


    val totalProgress: Int
        get() = pages?.sumOf(Page::progress) ?: 0

    val downloadedImages: Int
        get() = pages?.count { it.status == Page.State.READY } ?: 0

    @Volatile @Transient
    var status: State = State.default
        set(status) {
            field = status
            _statusFlow.value = status
            statusCallback?.invoke(this)
        }

    @Transient private val _statusFlow = MutableStateFlow(State.default)

    /**
     * Emits on every [status] change. The downloader watches this to notice an active download
     * erroring, which frees up its source for the next chapter without the queue itself changing.
     */
    @Transient val statusFlow: StateFlow<State> = _statusFlow.asStateFlow()

    @Transient private var statusCallback: ((Download) -> Unit)? = null

    val pageProgress: Int
        get() {
            val pages = pages ?: return 0
            return pages.map(Page::progress).sum()
        }

    val progress: Int
        get() {
            val pages = pages ?: return 0
            if (pages.isEmpty()) return 0
            return pages.map(Page::progress).average().roundToInt()
        }

    fun setStatusCallback(f: ((Download) -> Unit)?) {
        statusCallback = f
    }

    enum class State {
        CHECKED,
        NOT_DOWNLOADED,
        QUEUE,
        DOWNLOADING,
        DOWNLOADED,
        ERROR,

        /** Downloaded status not yet known - the download cache hasn't finished its initial scan. */
        PENDING,
        ;

        companion object {
            val default = NOT_DOWNLOADED
        }
    }
}
