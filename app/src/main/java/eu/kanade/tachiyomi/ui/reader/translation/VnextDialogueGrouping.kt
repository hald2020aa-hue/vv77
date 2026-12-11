package eu.kanade.tachiyomi.ui.reader.translation

internal data class OcrDialogueFragment(
    val text: String,
    val glyph: NormalizedBubbleRect,
)

internal data class OcrDialogueGroup(
    val indices: List<Int>,
    val text: String,
    val glyph: NormalizedBubbleRect,
    val contour: NormalizedBubbleRect? = null,
)

/**
 * Join two vertically adjacent English fragments only if the caller confirms an enclosed shared balloon.
 * Ambiguous alternatives are skipped, not resolved by OCR array order.
 */
internal fun groupEnglishDialogue(
    fragments: List<OcrDialogueFragment>,
    owned: Set<Int>,
    confirm: (List<Int>, NormalizedBubbleRect) -> NormalizedBubbleRect?,
): List<OcrDialogueGroup> {
    val singles = owned.sorted().map { index ->
        val fragment = fragments[index]
        OcrDialogueGroup(listOf(index), fragment.text, fragment.glyph)
    }
    if (singles.size !in 2..24) return singles

    val alternatives = mutableMapOf<Int, MutableList<Int>>()
    for (i in owned) {
        for (j in owned) {
            if (i != j && canContinueDialogue(fragments[i], fragments[j])) {
                alternatives.getOrPut(i) { mutableListOf() }.add(j)
                alternatives.getOrPut(j) { mutableListOf() }.add(i)
            }
        }
    }
    val consumed = mutableSetOf<Int>()
    return buildList {
        for (single in singles) {
            val index = single.indices.single()
            if (index in consumed) continue
            val otherIndex = alternatives[index]?.singleOrNull()
            val other = otherIndex?.takeIf { it !in consumed && alternatives[it]?.singleOrNull() == index }
            if (other == null) {
                add(single)
                continue
            }
            val readingOrder = listOf(index, other).sortedBy { fragments[it].glyph.top }
            val a = fragments[readingOrder[0]]
            val b = fragments[readingOrder[1]]
            val extent = NormalizedBubbleRect(
                minOf(a.glyph.left, b.glyph.left), a.glyph.top,
                maxOf(a.glyph.right, b.glyph.right), b.glyph.bottom,
            )
            val contour = confirm(readingOrder, extent)
            if (contour == null) {
                consumed.add(index)
                add(single)
            } else {
                consumed.addAll(readingOrder)
                add(OcrDialogueGroup(readingOrder, a.text.trimEnd() + " " + b.text.trimStart(), extent, contour))
            }
        }
    }
}

private fun canContinueDialogue(a: OcrDialogueFragment, b: OcrDialogueFragment): Boolean {
    val head = a.text.trimEnd()
    val tail = b.text.trimStart()
    if (head.length < 5 || tail.length < 3 || head.length + tail.length > 500) return false
    if (head.trimEnd('"', '\'', '”', '’').lastOrNull() in listOf('.', '!', '?', '…', ':', ';')) return false
    if (tail.firstOrNull()?.isLowerCase() != true) return false
    val upper = a.glyph
    val lower = b.glyph
    val gap = lower.top - upper.bottom
    if (gap < 0f || gap > minOf(upper.bottom - upper.top, lower.bottom - lower.top) * 0.85f) return false
    val overlap = minOf(upper.right, lower.right) - maxOf(upper.left, lower.left)
    return overlap > 0f && overlap >= minOf(upper.right - upper.left, lower.right - lower.left) * 0.55f
}
