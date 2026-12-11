package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderSubtitlePlacementTest {
    @Test
    fun usesBelowThenAboveWhenSpaceAllows() {
        val anchor = SubtitleBounds(160f, 80f, 240f, 120f)
        val below = SubtitleBounds(140f, 125f, 260f, 160f)
        val above = SubtitleBounds(140f, 40f, 260f, 75f)
        assertEquals(below, placeReaderSubtitle(anchor, 120f, 35f, 400f, 220f, 5f, emptyList()))
        assertEquals(above, placeReaderSubtitle(anchor, 120f, 35f, 400f, 220f, 5f, listOf(below)))
    }

    @Test
    fun usesSideInLandscapeRatherThanCoveringOtherDialogue() {
        val anchor = SubtitleBounds(160f, 15f, 240f, 85f)
        val right = SubtitleBounds(245f, 30f, 365f, 70f)
        val left = SubtitleBounds(35f, 30f, 155f, 70f)
        assertEquals(right, placeReaderSubtitle(anchor, 120f, 40f, 400f, 100f, 5f, emptyList()))
        assertEquals(left, placeReaderSubtitle(anchor, 120f, 40f, 400f, 100f, 5f, listOf(right)))
        assertNull(placeReaderSubtitle(anchor, 120f, 40f, 400f, 100f, 5f, listOf(right, left)))
    }

    @Test
    fun rejectsOversizedCardsAndClampsTheOtherAxisAtAnEdge() {
        val anchor = SubtitleBounds(-24f, 8f, 20f, 60f)
        assertNull(placeReaderSubtitle(anchor, 120f, 25f, 100f, 120f, 5f, emptyList()))
        assertEquals(
            SubtitleBounds(5f, 65f, 55f, 90f),
            placeReaderSubtitle(anchor, 50f, 25f, 100f, 120f, 5f, emptyList()),
        )
    }
}
