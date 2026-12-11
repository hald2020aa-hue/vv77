package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderModelPolicyTest {
    @Test
    fun usesArabicAndOnlyTheNonBuiltinSourceModel() {
        assertEquals(listOf("ar"), remoteTranslationModelsFor("en"))
        assertEquals(listOf("ja", "ar"), remoteTranslationModelsFor("ja"))
        assertEquals(listOf("ko", "ar"), remoteTranslationModelsFor("ko"))
        assertEquals(listOf("zh", "ar"), remoteTranslationModelsFor("zh"))
        assertEquals(emptyList<String>(), remoteTranslationModelsFor("auto"))
    }

    @Test
    fun preferencesDefaultToWifiAndRetainExplicitOfflineChoice() {
        assertEquals(ReaderModelDownload.WIFI_ONLY, ReaderModelDownload.fromStored(null))
        assertEquals(ReaderModelDownload.WIFI_ONLY, ReaderModelDownload.fromStored("unknown"))
        assertEquals(ReaderModelDownload.DOWNLOADED_ONLY, ReaderModelDownload.fromStored("DOWNLOADED_ONLY"))
    }
}
