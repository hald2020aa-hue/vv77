package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class InteriorTest {
    private val box = NormalizedBubbleRect(.1f, .1f, .9f, .9f)

    @Test fun excludesWatermarkAndTail() {
        val labels = IntArray(100) { if (it % 10 in 1..8 && it / 10 in 1..8) 1 else 0 }
        labels[81] = 0
        val safe = requireNotNull(interior(labels, 10, 10, box, listOf(NormalizedBubbleRect(0f, 0f, .6f, .3f))))
        assertTrue(safe.top >= .3f)
        assertTrue(safe.left >= .2f || safe.bottom <= .8f)
    }

    @Test fun rejectsEmptyOrUnrelatedMask() {
        assertNull(interior(IntArray(100), 10, 10, box, emptyList()))
        assertNull(interior(IntArray(100) { 1 }, 10, 10, box, listOf(box)))
    }

    @Test fun retainsMaximumAreaOnSmallMasks() {
        for (bits in 0 until 512) {
            val labels = IntArray(9) { bits shr it and 1 }
            val actual = interior(labels, 3, 3, NormalizedBubbleRect(0f, 0f, 1f, 1f), emptyList())
            var best = 0
            for (l in 0..1) for (r in 1..2) for (t in 0..1) for (b in 1..2) {
                if ((t..b).all { y -> (l..r).all { x -> labels[y * 3 + x] == 1 } }) {
                    best = maxOf(best, (b - t + 1) * (r - l + 1))
                }
            }
            assertEquals(best.toFloat(), actual?.let { (it.right-it.left)*(it.bottom-it.top)*9 } ?: 0f, .001f)
        }
    }
}
