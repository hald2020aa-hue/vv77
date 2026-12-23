package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class StudioBalloonPolicyTest {
    private val size = 100
    private val glyph = NormalizedBubbleRect(.42f, .43f, .57f, .56f)
    private val background = 0xffae4050.toInt()
    private val dark = 0xff26344a.toInt()
    private val white = 0xfff8f8f8.toInt()
    private val black = 0xff111111.toInt()

    private fun ellipse(paper: Int, art: Int, ink: Int): IntArray =
        IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            if (((x - 50) * (x - 50)) / 484.0 + ((y - 50) * (y - 50)) / 324.0 <= 1) paper else art
        }.apply { for (y in 45..52) for (x in 47..48) this[y * this@StudioBalloonPolicyTest.size + x] = ink }

    @Test fun coloredAndDarkEnclosuresAreDetectedAndMasksKeepTheirOriginalColor() {
        for ((paper, ink) in listOf(background to black, dark to white)) {
            val art = 0xff9ccc79.toInt()
            val pixels = ellipse(paper, art, ink)
            val before = pixels.copyOf()
            val rect = requireNotNull(detectStudioBalloonRegion(pixels, size, size, glyph))
            assertTrue(rect.left < glyph.left && rect.right > glyph.right)
            val mask = requireNotNull(safeStudioBubbleInk(pixels, size, size, glyph, rect))
            assertEquals(paper, mask.color)
            assertTrue(mask.spans.all { it.left >= .45f && it.right <= .51f && it.top >= .43f && it.bottom <= .55f })
            assertTrue(before.contentEquals(pixels))
        }
    }

    @Test fun rejectsEscapedAreaAndNeighboringOcr() {
        val open = IntArray(size * size) { background }
        assertNull(detectStudioBalloonRegion(open, size, size, glyph))
        val pixels = ellipse(background, white, black)
        assertNull(detectStudioBalloonRegion(pixels, size, size, glyph, listOf(NormalizedBubbleRect(.60f,.42f,.64f,.50f))))
    }

    @Test fun refusesMixedPolarityAndUnsafeRing() {
        val pixels = ellipse(background, dark, black)
        pixels[51 * size + 53] = white
        val rect = requireNotNull(detectStudioBalloonRegion(pixels, size, size, glyph))
        assertNull(safeStudioBubbleInk(pixels, size, size, glyph, rect))
    }

    @Test fun directProviderMustReturnExactlyTheRequestedArabicDialogue() {
        val requested = listOf(StudioDialogue(0,"Hello"), StudioDialogue(1, "World"))
        assertEquals(mapOf(0 to "مرحبا", 1 to "العالم"),
            validateStudioContextResults(requested, listOf(StudioContextResult(1,"العالم"), StudioContextResult(0,"مرحبا"))))
        assertNull(validateStudioContextResults(requested, listOf(StudioContextResult(0,"مرحبا"), StudioContextResult(0,"العالم"))))
        assertNull(validateStudioContextResults(requested, listOf(StudioContextResult(0,"Hello"), StudioContextResult(1,"العالم"))))
    }

    @Test fun asianColumnsMergeOnlyWithConfirmedCommonBubble() {
        val fragments = listOf(
            OcrDialogueFragment("一", NormalizedBubbleRect(.55f,.30f,.60f,.55f)),
            OcrDialogueFragment("二", NormalizedBubbleRect(.49f,.31f,.54f,.56f)),
        )
        val merged = groupStudioAsianDialogue(fragments, setOf(0,1)) { _, extent -> extent }
        assertEquals("一二", merged.single().text)
        assertEquals(2, groupStudioAsianDialogue(fragments, setOf(0,1)) { _, _ -> null }.size)
    }
    @Test fun trainedMaskRejectsLowConfidenceAndNeighborMix() {
        val mask = BooleanArray(size * size) { i -> i % size in 25..74 && i / size in 25..74 }
        val conf = FloatArray(mask.size) { if (mask[it]) .9f else 0f }
        val regions = requireNotNull(StudioAiBalloonRegions.fromMask(size, size, mask, conf))
        assertNotNull(regions.match(glyph, emptyList()))
        assertNull(regions.match(glyph, listOf(NormalizedBubbleRect(.62f,.42f,.68f,.50f))))
        val low = requireNotNull(StudioAiBalloonRegions.fromMask(size, size, mask, FloatArray(mask.size) { .4f }))
        assertNull(low.match(glyph, emptyList()))
    }

}
