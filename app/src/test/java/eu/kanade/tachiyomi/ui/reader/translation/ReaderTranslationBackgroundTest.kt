package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderTranslationBackgroundTest {
    @Test
    fun persistedStylesAreStableAndDefaultIsSmart() {
        assertEquals(ReaderTranslationBackground.SMART, ReaderTranslationBackground.fromStored(null))
        assertEquals(ReaderTranslationBackground.SMART, ReaderTranslationBackground.fromStored("unknown"))
        assertEquals(ReaderTranslationBackground.IVORY, ReaderTranslationBackground.fromStored("IVORY"))
    }

    @Test
    fun smartUsesVerifiedLightPaperButKeepsDarkFallbackForUnknownArt() {
        val warmPaper = 0xfff6efd9.toInt()
        val known = ReaderTranslationBackground.SMART.subtitlePalette(.83f, warmPaper)
        assertEquals(warmPaper, requireNotNull(known.cardColor))
        assertEquals(0xff0f1823.toInt(), known.arabicColor)
        val unknown = ReaderTranslationBackground.SMART.subtitlePalette(.83f, 0xff17324e.toInt())
        assertEquals(-1, unknown.arabicColor)
        assertEquals(0xf6121a28.toInt(), requireNotNull(unknown.cardColor))
    }

    @Test
    fun smartReplacementOverUnverifiedArtUsesOnlyOutlinedText() {
        val automatic = ReaderTranslationBackground.SMART.subtitlePalette(.83f, preserveUnverifiedArtwork = true)
        assertNull(automatic.cardColor)
        assertNotNull(automatic.haloColor)
        val paper = 0xfff6efd9.toInt()
        assertEquals(
            paper,
            ReaderTranslationBackground.SMART.subtitlePalette(.83f, paper, preserveUnverifiedArtwork = true).cardColor,
        )
        assertNotNull(ReaderTranslationBackground.DARK.subtitlePalette(.83f, preserveUnverifiedArtwork = true).cardColor)
    }

    @Test
    fun lightAndDarkPresetsLimitOpacityAndTransparentPaintsNoCard() {
        val white = ReaderTranslationBackground.WHITE.subtitlePalette(0f)
        assertEquals(191, requireNotNull(white.cardColor) ushr 24)
        assertEquals(0xff0f1823.toInt(), white.arabicColor)
        assertEquals(-1, ReaderTranslationBackground.DARK.subtitlePalette(Float.NaN).arabicColor)
        val transparent = ReaderTranslationBackground.TRANSPARENT.subtitlePalette(1f)
        assertNull(transparent.cardColor)
        assertNotNull(transparent.haloColor)
    }
}
