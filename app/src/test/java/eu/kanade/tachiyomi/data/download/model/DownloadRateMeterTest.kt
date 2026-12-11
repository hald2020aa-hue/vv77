package eu.kanade.tachiyomi.data.download.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadRateMeterTest {
    @Test
    fun smallPageFlushDoesNotResetTheMeasurementWindow() {
        val meter = DownloadRateMeter()
        var stats = meter.add(DownloadTransferStats(knownChapterBytes = 4076L), 400L, 10_000L)
        stats = meter.add(stats, 0L, 10_100L, force = true)
        assertEquals(400L, stats.receivedBytes)
        assertEquals(0L, stats.speedBytesPerSecond)
        stats = meter.add(stats, 200L, 10_300L)
        assertEquals(600L, stats.receivedBytes)
        assertEquals(2_000L, stats.speedBytesPerSecond)
        assertEquals(4076L, requireNotNull(stats.knownChapterBytes))
    }

    @Test
    fun stalledRateExpiresButMeasuredBytesSurvive() {
        val meter = DownloadRateMeter()
        var stats = meter.add(DownloadTransferStats(), 300L, 10L)
        stats = meter.add(stats, 300L, 310L)
        assertNull(meter.expire(stats, 2_809L))
        stats = requireNotNull(meter.expire(stats, 2_810L))
        assertEquals(600L, stats.receivedBytes)
        assertEquals(0L, stats.speedBytesPerSecond)
        assertNull(meter.expire(stats, 3_810L))
        stats = meter.add(stats, 150L, 4_010L)
        stats = meter.add(stats, 150L, 4_310L)
        assertEquals(900L, stats.receivedBytes)
        assertEquals(1_000L, stats.speedBytesPerSecond)
    }
}
