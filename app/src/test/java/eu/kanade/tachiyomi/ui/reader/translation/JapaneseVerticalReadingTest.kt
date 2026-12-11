package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JapaneseVerticalReadingTest {
    @Test
    fun reassemblesOffsetFragmentsAndReadsTheRightColumnFirst() {
        val runs = listOf(
            JapaneseOcrRun("だよ。", 77, 48, 93, 87),
            JapaneseOcrRun("明日", 48, 12, 62, 58),
            JapaneseOcrRun("そう", 74, 7, 90, 44),
            JapaneseOcrRun("行こう。", 47, 61, 62, 115),
        )
        assertEquals("そうだよ。明日行こう。", orderJapaneseVerticalRuns(runs, 48, 108))
    }

    @Test
    fun usesMultipleTallRunsEvenWhenTheirBlockIsWide() {
        val runs = listOf(
            JapaneseOcrRun("待って", 8, 10, 21, 56),
            JapaneseOcrRun("ここで", 65, 5, 79, 54),
        )
        assertEquals("ここで待って", orderJapaneseVerticalRuns(runs, 71, 51))
    }

    @Test
    fun preservesNativeOrderForHorizontalTextOrPossibleFurigana() {
        val horizontal = listOf(
            JapaneseOcrRun("明日来る", 5, 10, 70, 22),
            JapaneseOcrRun("そうですか", 5, 26, 76, 40),
        )
        assertNull(orderJapaneseVerticalRuns(horizontal, 71, 30))
        val ruby = listOf(
            JapaneseOcrRun("学校に", 42, 10, 58, 58),
            JapaneseOcrRun("がっこう", 59, 10, 64, 32),
            JapaneseOcrRun("行こう", 18, 9, 34, 68),
        )
        assertNull(orderJapaneseVerticalRuns(ruby, 46, 59))
    }
}
