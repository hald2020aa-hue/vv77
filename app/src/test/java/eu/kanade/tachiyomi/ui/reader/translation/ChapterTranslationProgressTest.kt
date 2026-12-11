package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ChapterTranslationProgressTest {
    @Test
    fun samePageIndexInAnotherChapterDoesNotExposeOldTextOrError() {
        val oldText = TranslatedReaderPage(0, emptyList())
        val oldError = TranslatedReaderPage(1, emptyList(), error = "OCR failed")
        val previous = ChapterTranslationProgress(chapterId = 17L, translated = mapOf(0 to oldText, 1 to oldError))

        assertSame(oldText, previous.pageFor(17L, 0))
        assertSame(oldError, previous.pageFor(17L, 1))
        assertNull(previous.pageFor(17L, 2))
        assertNull(previous.pageFor(18L, 0))
        assertNull(previous.pageFor(18L, 1))
        assertNull(previous.pageFor(null, 0))
        assertNull(ChapterTranslationProgress(translated = mapOf(0 to oldText)).pageFor(17L, 0))
    }
}
