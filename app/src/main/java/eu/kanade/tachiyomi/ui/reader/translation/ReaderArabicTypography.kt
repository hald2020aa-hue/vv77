package eu.kanade.tachiyomi.ui.reader.translation

enum class ReaderArabicFont(val familyName: String) {
    SYSTEM("sans-serif"),
    SERIF("serif"),
    ;

    companion object {
        fun fromStored(value: String?): ReaderArabicFont = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/** Built-in Android families retain device Arabic fallback and need no download. */
data class ReaderArabicTypography(
    val font: ReaderArabicFont = ReaderArabicFont.SYSTEM,
    val bold: Boolean = false,
    val rightAligned: Boolean = false,
    val lineSpacing: Float = 1f,
    val background: ReaderTranslationBackground = ReaderTranslationBackground.SMART,
) {
    val lineMultiplier: Float get() = if (lineSpacing.isFinite()) lineSpacing.coerceIn(.95f, 1.5f) else 1f
}
