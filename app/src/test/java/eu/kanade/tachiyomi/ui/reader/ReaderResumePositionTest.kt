package eu.kanade.tachiyomi.ui.reader

import eu.kanade.tachiyomi.ui.reader.model.readerResumePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderResumePositionTest {
    @Test
    fun retainsValidProgress() {
        assertEquals(7, readerResumePosition(7, 20))
        assertEquals(19, readerResumePosition(19, 20))
    }

    @Test
    fun resolvesStaleOffsetsWithoutIndexingOutsideTheChapter() {
        assertEquals(4, readerResumePosition(18, 5))
        assertEquals(0, readerResumePosition(-1, 5))
        assertEquals(0, readerResumePosition(Int.MAX_VALUE, 1))
    }

    @Test
    fun skipsScrollWhenNoPagesAreAvailable() {
        assertNull(readerResumePosition(0, 0))
    }
}
