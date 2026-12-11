package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VnextInkMaskTest {
    private val white = 0xfffcfcfc.toInt()
    private val black = 0xff181818.toInt()
    private val glyph = NormalizedBubbleRect(.40f, .40f, .55f, .55f)
    private val bubble = NormalizedBubbleRect(.20f, .20f, .80f, .80f)

    @Test
    fun leavesTheBubbleIntactAndMasksOnlyTheGlyphNeighborhood() {
        val pixels = IntArray(40 * 40) { white }
        for (y in 17..20) pixels[y * 40 + 18] = black
        val original = pixels.copyOf()
        val mask = safeLightBubbleInk(pixels, 40, 40, glyph, bubble)
        assertNotNull(mask)
        requireNotNull(mask)
        assertEquals(white, mask.color)
        assertTrue(mask.spans.all { it.left >= .42f && it.right <= .51f && it.top > .37f && it.bottom < .58f })
        assertTrue(pixels.contentEquals(original))
    }

    @Test
    fun leavesArtAndUncertainRegionsUntouched() {
        val onOutline = IntArray(40 * 40) { white }.apply { this[18 * 40 + 14] = black }
        val colored = IntArray(40 * 40) { white }.apply { this[18 * 40 + 18] = 0xffc03010.toInt() }
        assertNull(safeLightBubbleInk(onOutline, 40, 40, glyph, bubble))
        assertNull(safeLightBubbleInk(colored, 40, 40, glyph, bubble))
        assertNull(safeLightBubbleInk(IntArray(40 * 40) { black }, 40, 40, glyph, bubble))
        assertNull(safeLightBubbleInk(IntArray(40 * 40) { white }, 40, 40, glyph, glyph))
    }

    @Test
    fun unknownPreferenceFallsBackWithoutChangingThePage() {
        assertEquals(ReaderTranslationMode.SMART_REPLACE,
            ReaderTranslationMode.fromStored("future", ReaderTranslationMode.SMART_REPLACE))
        assertEquals(ReaderTranslationMode.DUAL_LANGUAGE,
            ReaderTranslationMode.fromStored("DUAL_LANGUAGE", ReaderTranslationMode.SMART_REPLACE))
    }
}
