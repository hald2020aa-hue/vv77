package eu.kanade.tachiyomi.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTranslateButtonPositionTest {
    @Test
    fun mapsRelativeLocationWhenTheAvailableWidthChanges() {
        val fraction = readerButtonFraction(80f, 20f, 140f, 1f)
        assertEquals(0.5f, fraction, 0f)
        assertEquals(200f, readerButtonPosition(fraction, 20f, 380f), 0f)
    }

    @Test
    fun respectsLimitsAndKeepsPreferenceForCollapsedRange() {
        assertEquals(0f, readerButtonFraction(-50f, 20f, 140f, 0.5f), 0f)
        assertEquals(1f, readerButtonFraction(200f, 20f, 140f, 0.5f), 0f)
        assertEquals(0.75f, readerButtonFraction(10f, 20f, 20f, 0.75f), 0f)
        assertEquals(20f, readerButtonPosition(Float.NaN, 20f, 140f), 0f)
    }
}
