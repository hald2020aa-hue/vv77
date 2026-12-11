package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ReaderTranslationGlossaryTest {
    @Test
    fun augmentsOnlyDialoguesContainingTheRelevantSourceTerm() {
        val glossary = PreparedReaderGlossary(listOf(ReaderGlossaryEntry("Arthur", "ارثر", "آرثر")))
        assertEquals("وصل آرثر.", glossary.apply("Arthur arrived.", "وصل ارثر."))
        assertEquals("وصل ارثر.", glossary.apply("A guard arrived.", "وصل ارثر."))
        assertEquals("وصل ارثر.", glossary.apply("Macarthur arrived.", "وصل ارثر."))
        assertEquals("آرثر", glossary.apply("  ARTHUR ", "آرثرر"))
    }

    @Test
    fun avoidsAmbiguityAndDoesNotInsertAnUnmatchedArabicWord() {
        val glossary = PreparedReaderGlossary(listOf(
            ReaderGlossaryEntry("Knight", "الحارس", "الفارس"),
            ReaderGlossaryEntry("Guard", "الحارس", "الحارس الشخصي"),
            ReaderGlossaryEntry("Hime", "", "الأميرة"),
        ))
        assertEquals("الحارس", glossary.apply("The Knight and the Guard.", "الحارس"))
        assertEquals("وصلت.", glossary.apply("Hime arrived.", "وصلت."))
        assertEquals("الأميرة", glossary.apply("Hime", "الفتاة"))
    }

    @Test
    fun correctionIdentityChangesForAnotherSourceOrBubble() {
        val box = NormalizedBubbleRect(.2f, .2f, .6f, .5f)
        fun key(source: Long, bubble: NormalizedBubbleRect, original: String) =
            ReaderTranslationEdits.correctionKey(source, "/manga", "/chapter", 3, "/page", original, bubble)
        val first = key(1, box, "Hello")
        assertEquals(first, key(1, box, "  HELLO "))
        assertNotEquals(first, key(2, box, "Hello"))
        assertNotEquals(first, key(1, box.copy(top = .3f), "Hello"))
        assertNotEquals(first, key(1, box, "Goodbye"))
    }

    @Test
    fun clampsTypographyPreferenceAndIgnoresUnknownFamily() {
        assertEquals(1.5f, ReaderArabicTypography(lineSpacing = 2f).lineMultiplier, 0f)
        assertEquals(1f, ReaderArabicTypography(lineSpacing = Float.NaN).lineMultiplier, 0f)
        assertEquals(ReaderArabicFont.SYSTEM, ReaderArabicFont.fromStored("unknown"))
    }
}
