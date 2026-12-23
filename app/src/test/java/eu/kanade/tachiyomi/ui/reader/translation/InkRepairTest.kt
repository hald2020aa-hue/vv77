package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class InkRepairTest {
    @Test fun reconstructsSmoothPaperWithoutModifyingSourceOrMask() {
        val paper = IntArray(100) { -0x1000000 or ((120 + it / 10 * 2) * 0x10101) }
        val spans = (3..6).map { NormalizedBubbleRect(.3f, it / 10f, .7f, (it + 1) / 10f) }
        val input = paper.copyOf()
        for (y in 3..6) for (x in 3..6) input[y*10+x] = -1
        val before = input.copyOf()
        val mask = TranslationInkMask(paper[55], spans, List(4) { paper[55] })
        val result = mask.repair(input, 10, 10)
        assertArrayEquals(before, input)
        assertEquals(mask.spans, result.spans)
        result.spanColors!!.forEachIndexed { i, color ->
            assertTrue(kotlin.math.abs((color and 255) - (paper[30 + i*10] and 255)) <= 1)
        }
        input[24] = 0
        assertSame(mask, mask.repair(input, 10, 10))
    }
}
