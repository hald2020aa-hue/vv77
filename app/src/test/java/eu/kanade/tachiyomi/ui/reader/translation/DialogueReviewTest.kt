package eu.kanade.tachiyomi.ui.reader.translation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DialogueReviewTest {
    @Test fun keepsCompleteSourcesAndRejectsAmbiguousIds() = runBlocking {
        val long = "x".repeat(3000)
        val requests = mutableListOf<StudioContextRequest>()
        val result = reviewDialogue("en", listOf("prior"), List(6) { long }, StudioContextTranslator {
            requests += it
            if (it.dialogue.first().id == 0) listOf(
                StudioContextResult(1,"نعم"), StudioContextResult(1,"لا"),
                StudioContextResult(3,"انتظر"), StudioContextResult(0,"hi"),
            ) else it.dialogue.map { row -> StudioContextResult(row.id,"أجل") }
        })
        assertEquals(listOf(4,2), requests.map { it.dialogue.size })
        assertTrue(requests.flatMap { it.dialogue }.all { it.original == long })
        assertEquals(mapOf(3 to "انتظر", 4 to "أجل", 5 to "أجل"), result)
    }

    @Test fun isolatedFailuresAndConsent() = runBlocking {
        var calls = 0
        val provider = object : StudioContextTranslator {
            override fun isEnabled() = calls < 2
            override suspend fun translateToArabic(request: StudioContextRequest): List<StudioContextResult> {
                if (++calls == 1) error("connection")
                return request.dialogue.map { StudioContextResult(it.id, "نعم") }
            }
        }
        val result = reviewDialogue("en", emptyList(), List(121) { "yes" }, provider)
        assertEquals((60..119).toSet(), result.keys)
        assertEquals(2, calls)
    }
}
