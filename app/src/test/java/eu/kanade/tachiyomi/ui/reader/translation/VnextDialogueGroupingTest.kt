package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VnextDialogueGroupingTest {
    private val head = OcrDialogueFragment("Why don't you take off", NormalizedBubbleRect(.30f, .21f, .65f, .28f))
    private val tail = OcrDialogueFragment("your clothes? You might get wet.", NormalizedBubbleRect(.25f, .31f, .70f, .39f))
    private val common = NormalizedBubbleRect(.20f, .17f, .75f, .44f)

    @Test
    fun readsContinuationInPhysicalOrderAndCreatesOneTranslationInput() {
        val result = groupEnglishDialogue(listOf(tail, head), setOf(0, 1)) { members, _ ->
            assertEquals(listOf(1, 0), members)
            common
        }.single()
        assertEquals("Why don't you take off your clothes? You might get wet.", result.text)
        assertEquals(common, result.contour)
    }

    @Test
    fun leavesFragmentsSeparateWithoutSharedContourOrIfAnExistingEditPreventsGrouping() {
        val result = groupEnglishDialogue(listOf(head, tail), setOf(0, 1)) { _, _ -> null }
        assertEquals(listOf(head.text, tail.text), result.map { it.text })
    }

    @Test
    fun doesNotJoinCompleteSpeechAndDoesNotStealAFragmentFromTheNextTile() {
        val completed = head.copy(text = "This statement ends.")
        assertEquals(2, groupEnglishDialogue(listOf(completed, tail), setOf(0, 1)) { _, _ ->
            error("Complete text must not be investigated as a continuation")
        }.size)
        assertEquals(tail.text, groupEnglishDialogue(listOf(head, tail), setOf(1)) { _, _ ->
            error("The overlapping tile owns the first fragment")
        }.single().text)
    }

    @Test
    fun confirmsOneEnclosedContourButNotTwoNeighboringBubbles() {
        val size = 160
        val pixels = IntArray(size * size) { 0xff777777.toInt() }
        fun light(top: Int, bottom: Int) {
            for (y in top..bottom) for (x in 32..121) pixels[y * size + x] = -1
        }
        val fragments = listOf(head, tail)
        fun groups() = groupEnglishDialogue(fragments, setOf(0, 1)) { _, extent ->
            detectSpeechBalloonRegion(pixels, size, size, extent)
        }
        light(26, 69)
        assertEquals(1, groups().size)
        pixels.fill(0xff777777.toInt())
        light(26, 45)
        light(48, 69)
        assertEquals(2, groups().size)
    }

    @Test
    fun masksOnlyKnownInkAndFallsBackIfAnyFragmentCannotBeRepaired() {
        val a = TranslationInkMask(123, listOf(head.glyph))
        val b = TranslationInkMask(234, listOf(tail.glyph))
        val combined = requireNotNull(combineDialogueInk(listOf(a, b)))
        assertEquals(listOf(head.glyph, tail.glyph), combined.spans)
        assertEquals(listOf(123, 234), combined.spanColors)
        assertNull(combineDialogueInk(listOf(a, null)))
    }
}
