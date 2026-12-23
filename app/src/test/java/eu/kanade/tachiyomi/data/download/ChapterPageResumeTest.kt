package eu.kanade.tachiyomi.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class ChapterPageResumeTest {
    @Test
    fun uniquePageIdentitySurvivesSignedImageRotation() {
        assertEquals(pageResumeIdentity("/ch/1/page/2", true, "https://img/a?token=1"),
            pageResumeIdentity("/ch/1/page/2", true, "https://img/a?token=2"))
        assertNotEquals(pageResumeIdentity("", false, "https://img/a?token=1"),
            pageResumeIdentity("", false, "https://img/a?token=2"))
        assertNull(pageResumeIdentity("", false, null))
    }

    @Test
    fun modifiedBytesCannotMatchSameDigest() {
        assertEquals(digestText("valid"), digestPage(ByteArrayInputStream("valid".toByteArray())))
        assertNotEquals(digestText("valid"), digestText("invalid"))
    }

    @Test
    fun downloaderPageNumbersIncludeSplitFragmentsButNotTemporaryOrUnknownFiles() {
        assertEquals(1, resumePageNumber("001.jpg"))
        assertEquals(1, resumePageNumber("001__002.webp"))
        assertEquals(1100, resumePageNumber("1100.avif"))
        assertNull(resumePageNumber("001.tmp"))
        assertNull(resumePageNumber("001.txt"))
        assertNull(resumePageNumber("other.png"))
    }

    @Test
    fun parallelismNeverExceedsUserCapAndShrinksOnMeteredNetworks() {
        assertEquals(1, adaptivePageConcurrency(1, true))
        assertEquals(2, adaptivePageConcurrency(15, true))
        assertEquals(6, adaptivePageConcurrency(15, false))
        assertEquals(3, adaptivePageConcurrency(3, false))
    }
}
