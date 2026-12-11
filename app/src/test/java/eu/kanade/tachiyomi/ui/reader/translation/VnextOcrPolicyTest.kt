package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VnextOcrPolicyTest {
    @Test
    fun readsMixedScriptsWithoutDiscardingPunctuation() {
        assertEquals("Sir Knight! こんにちは — 안녕", cleanOcrDialogue(" Sir\u200b  Knight!\nこんにちは — 안녕 "))
        assertFalse(scoreVnextOcr("안녕하세요").shouldRetry)
        assertFalse(scoreVnextOcr("Why don't you take off your clothes?").shouldRetry)
        assertTrue(scoreVnextOcr("\ufffd\ufffd?").shouldRetry)
        assertTrue(scoreVnextOcr("\ufffd?").improvedBy(scoreVnextOcr("骑士")))
        assertFalse(scoreVnextOcr("Good").improvedBy(scoreVnextOcr("Fҽ\ufffd")))
    }

    @Test
    fun contrastsOnlyUsefulNarrowLuminanceRange() {
        val faded = IntArray(256).apply { this[133] = 100; this[185] = 900 }
        assertEquals(133..185, ocrContrastWindow(faded))
        assertEquals(0, stretchOcrLuma(120, 133..185))
        assertEquals(127, stretchOcrLuma(159, 133..185))
        assertEquals(255, stretchOcrLuma(220, 133..185))
        assertNull(ocrContrastWindow(IntArray(256).apply { this[5] = 100; this[246] = 900 }))
        assertNull(ocrContrastWindow(IntArray(256).apply { this[151] = 1_000 }))
    }

    @Test
    fun ordersRecognizedBubblesByPageDirectionAndRetainsRealRepetition() {
        fun block(text: String, l: Float, t: Float, r: Float, b: Float) =
            TranslatedTextBlock(text, "عربي", l, t, r, b)
        val blocks = listOf(
            block("repeat", .15f, .65f, .45f, .73f),
            block("repeat", .15f, .15f, .45f, .24f),
            block("right", .60f, .14f, .90f, .24f),
            block("repeat", .151f, .151f, .45f, .24f),
        )
        assertEquals(listOf(2, 1, 0), orderedDialogueIndices(blocks, DialogueDirection.RIGHT_TO_LEFT))
        assertEquals(listOf(1, 2, 0), orderedDialogueIndices(blocks, DialogueDirection.LEFT_TO_RIGHT))
        assertEquals(listOf(2, 1, 0), orderedDialogueIndices(blocks, DialogueDirection.VERTICAL))
    }
}
