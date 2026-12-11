package eu.kanade.tachiyomi.ui.reader.translation

import eu.kanade.tachiyomi.R

enum class ReaderTranslationMode(val labelRes: Int) {
    SMART_REPLACE(R.string.vnext_mode_smart),
    DUAL_LANGUAGE(R.string.vnext_mode_dual),
    BUBBLE_SUBTITLE(R.string.vnext_mode_subtitle),
    TRANSLATION_PANEL(R.string.vnext_mode_panel),
    LEGACY(R.string.vnext_mode_legacy),
    ;

    companion object {
        fun fromStored(value: String?, default: ReaderTranslationMode): ReaderTranslationMode =
            entries.firstOrNull { it.name == value } ?: default
    }
}
