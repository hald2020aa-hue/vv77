package eu.kanade.tachiyomi.ui.reader.translation

enum class ReaderTranslationMode {
    SMART_REPLACE,
    DUAL_LANGUAGE,
    BUBBLE_SUBTITLE,
    TRANSLATION_PANEL,
    LEGACY,
    ;

    companion object {
        fun fromStored(value: String?, default: ReaderTranslationMode): ReaderTranslationMode =
            entries.firstOrNull { it.name == value } ?: default
    }
}
