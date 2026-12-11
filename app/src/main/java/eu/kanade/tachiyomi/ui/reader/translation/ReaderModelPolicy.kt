package eu.kanade.tachiyomi.ui.reader.translation

internal object ReaderTranslationPrefs {
    const val FILE = "reader_translation_overlay_v7"
    const val MODEL_DOWNLOAD = "vnext_model_download_policy"
    const val COMPACT_READER = "vnext_compact_reader_seekbar"
    const val OCR_LANGUAGE = "vnext_ocr_source_language"
}

enum class ReaderModelDownload {
    WIFI_ONLY,
    ANY_NETWORK,
    DOWNLOADED_ONLY,
    ;

    companion object {
        fun fromStored(value: String?): ReaderModelDownload = entries.firstOrNull { it.name == value } ?: WIFI_ONLY
    }
}

internal fun remoteTranslationModelsFor(sourceTag: String): List<String> =
    when (sourceTag) {
        "en" -> listOf("ar")
        "ja", "ko", "zh" -> listOf(sourceTag, "ar")
        else -> emptyList()
    }
