package eu.kanade.tachiyomi.data.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterDownloadIntegrityTest {
    @Test
    fun countsOnlyOneEntryPerOriginalPageAndPreservesSplitFiles() {
        val pages = listOf("001.jpg" to 120L, "002__001.jpg" to 90L, "002__002.jpg" to 72L, ".nomedia" to 0L, "003.tmp" to 4L)
        assertTrue(ChapterDownloadIntegrity.completeSet(2, 2, pages))
        assertFalse(ChapterDownloadIntegrity.completeSet(2, 1, pages))
        assertFalse(ChapterDownloadIntegrity.completeSet(2, 2, pages + ("002.webp" to 1L)))
        assertFalse(ChapterDownloadIntegrity.completeSet(2, 2, listOf("001.jpg" to 120L, "003.jpg" to 1L)))
        assertFalse(ChapterDownloadIntegrity.completeSet(2, 2, listOf("001.jpg" to 120L, "002.jpg" to 0L)))
        assertFalse(ChapterDownloadIntegrity.completeSet(0, 0, emptyList()))
    }

    @Test
    fun rejectsEmptyOrTruncatedBodiesAndDoesNotRequireContentLength() {
        assertTrue(ChapterDownloadIntegrity.completeTransfer(-1, 1))
        assertTrue(ChapterDownloadIntegrity.completeTransfer(32, 32))
        assertFalse(ChapterDownloadIntegrity.completeTransfer(32, 30))
        assertFalse(ChapterDownloadIntegrity.completeTransfer(-1, 0))
    }

    @Test
    fun skipsAuthorizationAndRateLimitRetries() {
        for (status in listOf(206, 401, 403, 404, 429)) assertFalse(ChapterDownloadIntegrity.retryableHttp(status))
        for (status in listOf(408, 500, 503)) assertTrue(ChapterDownloadIntegrity.retryableHttp(status))
    }
}
