package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VnextGradientInkTest {
    private val glyph = NormalizedBubbleRect(.40f, .40f, .58f, .58f)
    private val bubble = NormalizedBubbleRect(.20f, .20f, .80f, .80f)

    private fun sample(): IntArray = IntArray(40 * 40) { index ->
        val x = index % 40
        val y = index / 40
        val ink = if (x == 19 && y in 17..22) 124 else 0
        val r = 224 + y / 2 - ink
        val g = 213 + x / 2 - ink
        val b = 223 + y / 4 - ink
        0xff000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    @Test
    fun estimatesOnlyInkNeighborhoodOnASmoothColorGradient() {
        val clean = sample()
        val before = clean.copyOf()
        assertNull(safeLightBubbleInk(clean, 40, 40, glyph, bubble))
        val mask = safeGradientBubbleInk(clean, 40, 40, glyph, bubble)
        assertNotNull(mask)
        requireNotNull(mask)
        assertEquals(mask.spans.size, mask.spanColors?.size)
        assertTrue(mask.spanColors.orEmpty().distinct().size > 1)
        assertTrue(mask.spans.all { it.left >= .44f && it.right <= .54f && it.top > .37f && it.bottom < .62f })
        assertTrue(clean.contentEquals(before))
    }

    @Test
    fun refusesUnpredictableEdgeAndNonInkColors() {
        val edge = sample().apply { this[18 * 40 + 14] = 0xff6e6962.toInt() }
        val coloredForeground = sample().apply { this[18 * 40 + 20] = 0xffce4184.toInt() }
        assertNull(safeGradientBubbleInk(edge, 40, 40, glyph, bubble))
        assertNull(safeGradientBubbleInk(coloredForeground, 40, 40, glyph, bubble))
    }
}
