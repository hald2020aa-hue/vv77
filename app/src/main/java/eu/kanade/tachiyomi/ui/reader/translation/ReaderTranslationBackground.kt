package eu.kanade.tachiyomi.ui.reader.translation

import eu.kanade.tachiyomi.R
import kotlin.math.roundToInt

/** Card presentation only. A verified ink mask always keeps its sampled image colors. */
enum class ReaderTranslationBackground(val labelRes: Int) {
    SMART(R.string.vnext_background_smart),
    WHITE(R.string.vnext_background_white),
    IVORY(R.string.vnext_background_ivory),
    DARK(R.string.vnext_background_dark),
    TRANSPARENT(R.string.vnext_background_transparent),
    ;

    companion object {
        fun fromStored(name: String?): ReaderTranslationBackground =
            entries.firstOrNull { it.name == name } ?: SMART
    }
}

internal data class ReaderSubtitlePalette(
    val cardColor: Int?,
    val originalColor: Int,
    val arabicColor: Int,
    val haloColor: Int? = null,
)

internal fun ReaderTranslationBackground.subtitlePalette(
    opacity: Float,
    verifiedPaper: Int? = null,
    preserveUnverifiedArtwork: Boolean = false,
): ReaderSubtitlePalette {
    val alpha = ((if (opacity.isFinite()) opacity else .83f).coerceIn(.75f, 1f) * 255f).roundToInt()
    fun card(rgb: Int): Int = (alpha shl 24) or rgb
    val darkInk = 0xff0f1823.toInt()
    val sourceInk = 0xff223e59.toInt()
    return when (this) {
        ReaderTranslationBackground.SMART -> {
            val paper = verifiedPaper?.takeIf {
                it ushr 24 == 255 && (it ushr 16 and 255) >= 212 &&
                    (it ushr 8 and 255) >= 212 && (it and 255) >= 212
            }
            if (paper != null) ReaderSubtitlePalette(paper, sourceInk, darkInk)
            else if (preserveUnverifiedArtwork) outlinedArtSubtitle()
            else ReaderSubtitlePalette(0xf6121a28.toInt(), 0xffabe3ff.toInt(), -1)
        }
        ReaderTranslationBackground.WHITE -> ReaderSubtitlePalette(card(0xffffff), sourceInk, darkInk)
        ReaderTranslationBackground.IVORY -> ReaderSubtitlePalette(card(0xfff2d7), sourceInk, darkInk)
        ReaderTranslationBackground.DARK -> ReaderSubtitlePalette(card(0x111b2b), 0xffabe3ff.toInt(), -1)
        ReaderTranslationBackground.TRANSPARENT -> outlinedArtSubtitle()
    }
}

private fun outlinedArtSubtitle() = ReaderSubtitlePalette(null, 0xffd1efff.toInt(), -1, 0xff111824.toInt())
