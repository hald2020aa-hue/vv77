package eu.kanade.tachiyomi.ui.reader.translation

import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

internal enum class DialogueDirection { LEFT_TO_RIGHT, RIGHT_TO_LEFT, VERTICAL }

internal fun cleanOcrDialogue(text: String): String = Normalizer.normalize(
    text.replace("\u00ad", "").replace("\u200b", "").replace("\ufeff", ""), Normalizer.Form.NFC,
).trim().replace(Regex("[\\s\\p{Zs}]+"), " ")

internal data class OcrReadability(val meaningful: Int, val noisy: Int) {
    val shouldRetry: Boolean get() = meaningful < 4 || noisy > meaningful / 2
    fun improvedBy(other: OcrReadability): Boolean =
        other.meaningful >= max(2, meaningful + 2) && other.noisy <= max(noisy, other.meaningful / 3)
}

internal fun scoreVnextOcr(text: String): OcrReadability {
    var meaningful = 0
    var noisy = 0
    val dialogue = cleanOcrDialogue(text)
    var offset = 0
    var examined = 0
    while (offset < dialogue.length && examined++ < 512) {
        val c = dialogue.codePointAt(offset)
        offset += Character.charCount(c)
        when {
            c == 0xfffd || Character.isISOControl(c) || Character.getType(c) == Character.PRIVATE_USE.toInt() -> noisy++
            Character.isLetterOrDigit(c) -> meaningful++
            Character.getType(c) == Character.OTHER_SYMBOL.toInt() -> noisy++
        }
    }
    return OcrReadability(meaningful, noisy)
}

/**
 * Detect narrow luminance range with a bounded histogram. Never change the source image.
 * Returns null for high-contrast artwork, effectively flat samples, or no usable pixels.
 */
internal fun ocrContrastWindow(histogram: IntArray): IntRange? {
    if (histogram.size != 256 || histogram.any { it < 0 }) return null
    val total = histogram.sumOf { it.toLong() }
    if (total < 32L) return null
    val cutoff = max(1L, total / 100L)
    var seen = 0L
    val low = histogram.indices.firstOrNull { seen += histogram[it]; seen >= cutoff } ?: return null
    seen = 0
    val high = histogram.indices.reversed().firstOrNull { seen += histogram[it]; seen >= cutoff } ?: return null
    if (high - low !in 12..162) return null
    return low..high
}

internal fun stretchOcrLuma(luma: Int, limits: IntRange): Int =
    if (limits.last <= limits.first) luma.coerceIn(0, 255)
    else ((luma - limits.first).coerceIn(0, limits.last - limits.first) * 255 / (limits.last - limits.first))

/** A stable band order avoids non-transitive pairwise sorting on staggered bubbles.
 * Identical text is removed only where source boxes substantially coincide. */
internal fun orderedDialogueIndices(blocks: List<TranslatedTextBlock>, direction: DialogueDirection): List<Int> {
    data class Entry(val index: Int, val box: NormalizedBubbleRect, val text: String)
    val recognized = blocks.mapIndexedNotNull { index, block ->
        normalizedBubbleRect(block.left, block.top, block.right, block.bottom)?.let {
            Entry(index, it, cleanOcrDialogue(block.original))
        }
    }.sortedWith(compareBy({ (it.box.top + it.box.bottom) / 2f }, { it.index }))
    val accepted = ArrayList<Entry>()
    for (entry in recognized) {
        val a = entry.box
        val duplicate = entry.text.isNotBlank() && accepted.any {
            val b = it.box
            val area = max(0f, min(a.right, b.right) - max(a.left, b.left)) *
                max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
            val union = (a.right - a.left) * (a.bottom - a.top) + (b.right - b.left) * (b.bottom - b.top) - area
            entry.text == it.text && union > 0f && area / union >= .80f
        }
        if (!duplicate) accepted += entry
    }
    val bands = ArrayList<MutableList<Entry>>()
    for (entry in accepted) {
        val band = bands.lastOrNull()
        val anchor = band?.firstOrNull()?.box
        val current = entry.box
        val tolerance = if (anchor == null) 0f else
            (min(anchor.bottom - anchor.top, current.bottom - current.top) * .46f).coerceIn(.005f, .055f)
        if (band != null && anchor != null && absCenterY(anchor, current) <= tolerance) band.add(entry)
        else bands += mutableListOf(entry)
    }
    val ordered = bands.flatMap { band ->
        when (direction) {
            DialogueDirection.RIGHT_TO_LEFT -> band.sortedWith(compareBy({ -(it.box.left + it.box.right) }, { it.index }))
            DialogueDirection.LEFT_TO_RIGHT -> band.sortedWith(compareBy({ it.box.left + it.box.right }, { it.index }))
            DialogueDirection.VERTICAL -> band
        }.map { it.index }
    }
    // Preserve unexpected old cache data for the text panel, but omit coordinate duplicates.
    val validIndices = recognized.mapTo(HashSet()) { it.index }
    return ordered + blocks.indices.filterNot(validIndices::contains)
}

private fun absCenterY(a: NormalizedBubbleRect, b: NormalizedBubbleRect): Float =
    kotlin.math.abs((a.top + a.bottom - b.top - b.bottom) / 2f)
