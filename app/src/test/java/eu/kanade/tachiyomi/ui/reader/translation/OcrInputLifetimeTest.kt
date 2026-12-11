package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrInputLifetimeTest {
    @Test
    fun scanCancellationDoesNotRecycleBeforeLateNativeCompletion() {
        var disposals = 0
        val lifetime = OcrInputLifetime { disposals++ }
        lifetime.retain() // First recognizer exceeded its probe timeout.
        lifetime.retain() // A different recognizer still gets to scan.
        lifetime.release() // Second probe completed.
        lifetime.release() // Scan stopped waiting.
        assertEquals(0, disposals)
        lifetime.release() // Late completion of the first probe.
        assertEquals(1, disposals)
    }

    @Test
    fun completedProbesDoNotRecycleInputStillOwnedByScan() {
        var disposals = 0
        val lifetime = OcrInputLifetime { disposals++ }
        repeat(2) {
            lifetime.retain()
            lifetime.release()
        }
        assertEquals(0, disposals)
        lifetime.release()
        assertEquals(1, disposals)
    }
}
