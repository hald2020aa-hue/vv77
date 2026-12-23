package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class RecoveryTest {
    @Test fun repeatedSourceRetainsIdentityAndDoesNotMatchTwice() {
        val first = TranslatedTextBlock("No", "لا", .1f, .1f, .3f, .3f)
        val second = first.copy(arabic = "كلا", top = .6f, bottom = .8f)
        val page = TranslatedReaderPage(2, listOf(first, second), "partial")
        val retry = Recovery(page)
        val rect = NormalizedOcrRect(.1f, .6f, .3f, .8f)
        assertNull(retry.take("Now", rect))
        assertEquals("كلا", retry.take("No", rect))
        assertNull(retry.take("No", rect))
        assertNull(Recovery(page.copy(blocks = listOf(second, second))).take("No", rect))
    }

    @Test fun stylesSurviveUndoAndProjection() {
        val box = NormalizedBubbleRect(.1f, .1f, .3f, .3f)
        val history = StudioEditHistory(StudioBubbleDraft(box))
        history.checkpoint()
        history.update(history.current.copy(serif = true, rightAligned = false))
        assertTrue(history.undo())
        assertNull(history.current.serif)
        assertTrue(history.redo())
        val block = history.current.toBlock(TranslatedTextBlock("Yes", "نعم", .1f, .1f, .3f, .3f))
        val spread = V9SpreadPageSlot(0f, 0f, .5f, 1f).project(block)
        assertEquals(true, spread.studioSerif)
        assertEquals(false, spread.studioRightAligned)
    }
}
