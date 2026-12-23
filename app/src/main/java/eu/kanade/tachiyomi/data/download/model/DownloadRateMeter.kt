package eu.kanade.tachiyomi.data.download.model

/** A last-known rate must not be shown as current when a server stalls or is backing off. */
internal fun measuredDownloadRateIsStale(lastPayloadAtMillis: Long, nowMillis: Long): Boolean =
    nowMillis - lastPayloadAtMillis >= 2_500L

/** Owned by one download; callers serialize concurrent page writes. */
internal class DownloadRateMeter {
    private var sampleBytes = 0L
    private var totalReceivedBytes = 0L
    private var sampleTime = 0L
    private var lastPayloadAt: Long? = null

    fun add(prior: DownloadTransferStats, count: Long, now: Long, force: Boolean = false): DownloadTransferStats {
        if (count < 0) return prior
        var current = prior
        if (count > 0) {
            val last = lastPayloadAt
            if (last == null || measuredDownloadRateIsStale(last, now)) {
                sampleBytes = totalReceivedBytes
                sampleTime = now
                current = prior.copy(speedBytesPerSecond = 0)
            }
            lastPayloadAt = now
            totalReceivedBytes += count
        }
        val elapsed = now - sampleTime
        val hasWindow = lastPayloadAt != null && elapsed >= 300L && (count > 0 || totalReceivedBytes > sampleBytes)
        if (hasWindow) {
            val measured = (totalReceivedBytes - sampleBytes) * 1000L / elapsed
            sampleBytes = totalReceivedBytes
            sampleTime = now
            return current.copy(receivedBytes = totalReceivedBytes, speedBytesPerSecond = measured)
        }
        // A completed page can flush the byte count without discarding the measurement window.
        return if (force) current.copy(receivedBytes = totalReceivedBytes) else current
    }

    fun expire(prior: DownloadTransferStats, now: Long): DownloadTransferStats? {
        val last = lastPayloadAt ?: return null
        return if (prior.speedBytesPerSecond > 0 && measuredDownloadRateIsStale(last, now)) stop(prior) else null
    }

    fun stop(prior: DownloadTransferStats): DownloadTransferStats {
        sampleBytes = totalReceivedBytes
        lastPayloadAt = null
        return prior.copy(receivedBytes = totalReceivedBytes, speedBytesPerSecond = 0)
    }
}

/** A nullable total means the source does not disclose the full chapter size yet. */
data class DownloadTransferStats(
    val receivedBytes: Long = 0L,
    val knownChapterBytes: Long? = null,
    val speedBytesPerSecond: Long = 0L,
    val savedBytes: Long = 0L,
    val estimatedRemainingSeconds: Long? = null,
)
