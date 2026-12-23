package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class StudioBubbleDraftTest {
    private val target = NormalizedBubbleRect(.2f, .2f, .8f, .8f)
    @Test fun restoreLeavesOnlyTheSurroundingPaper() {
        val original = StudioBubbleDraft(target).paint(target)
        val brush = NormalizedBubbleRect(.4f, .4f, .6f, .6f)
        val result = original.restore(brush)
        assertEquals(4, result.spans.size)
        assertTrue(result.spans.none { studioClip(it, brush) != null })
        assertEquals(.32f, result.spans.sumOf { bubbleArea(it).toDouble() }.toFloat(), .0001f)
        assertEquals(listOf(target), original.spans)
        assertTrue(result.restore(target).spans.isEmpty())
    }
    @Test fun manualPaintIsClippedToSelectedBubble() {
        val draft = StudioBubbleDraft(target).paint(NormalizedBubbleRect(.1f, .3f, .4f, .9f))
        assertEquals(listOf(NormalizedBubbleRect(.2f, .3f, .4f, .8f)), draft.spans)
        assertTrue(draft.maskEdited)
        assertEquals(draft, draft.paint(NormalizedBubbleRect(.9f, .9f, 1f, 1f)))
    }
    @Test fun undoRedoRestoresMaskAndGeometry() {
        val history = StudioEditHistory(StudioBubbleDraft(target))
        history.checkpoint()
        val edited = history.current.paint(NormalizedBubbleRect(.3f, .3f, .4f, .4f))
        history.update(edited)
        assertTrue(history.undo())
        assertEquals(emptyList<NormalizedBubbleRect>(), history.current.spans)
        assertTrue(history.redo())
        assertEquals(edited, history.current)
    }
    @Test fun automaticContrastSupportsDarkAndWhiteBalloon() {
        assertEquals(-1, studioContrast(0xff161616.toInt()))
        assertNotEquals(-1, studioContrast(-1))
    }
    @Test fun originalBlockRemainsUnmodified() {
        val original = TranslatedTextBlock("original","عربي",.2f,.2f,.8f,.8f)
        val rendered = StudioBubbleDraft(target, sourceOverride = "corrected").paint(NormalizedBubbleRect(.3f,.3f,.4f,.4f)).toBlock(original)
        assertEquals("original", original.original)
        assertNull(original.inkMask)
        assertEquals("corrected", rendered.original)
        assertNotNull(rendered.inkMask)
    }
}
