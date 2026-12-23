package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class CreditTokensTest {
    @Test fun separateJoinedHostFromSpeech() {
        assertEquals(listOf(0..2), creditTokens(listOf("ART", ".", "ORG", "STOP!")))
        assertEquals(listOf(1..2), creditTokens(listOf("WAIT", "studio.", "net")))
        assertEquals(emptyList<IntRange>(), creditTokens(listOf("WE", "ARE", "READY.")))
    }
}
