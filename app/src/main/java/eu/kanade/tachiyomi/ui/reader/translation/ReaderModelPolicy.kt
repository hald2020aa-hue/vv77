package eu.kanade.tachiyomi.ui.reader.translation

internal object ReaderTranslationPrefs {
    const val FILE = "reader_translation_overlay_v7"
    const val MODEL_DOWNLOAD = "vnext_model_download_policy"
    const val COMPACT_READER = "vnext_compact_reader_seekbar"
    const val OCR_LANGUAGE = "vnext_ocr_source_language"
    const val DISPLAY_MODE = "vnext_translation_mode"
    const val SHOW_BUTTON = "vnext_show_translation_button"
    const val BUTTON_X = "vnext_button_x"
    const val BUTTON_Y = "vnext_button_y"
    const val AUTO_TRANSLATE = "auto_translate"
    const val FONT_FAMILY = "vnext_font_family"
    const val FONT_SCALE = "font_scale"
    const val FONT_BOLD = "vnext_font_bold"
    const val FONT_ALIGN_RIGHT = "vnext_font_align_right"
    const val LINE_HEIGHT = "vnext_line_height"
    const val OPACITY = "opacity"
    const val BACKGROUND = "vnext_background_style"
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
