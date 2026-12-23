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

/** CJK OCR may split one balloon into two columns or two rows. Merge only an unambiguous pair
 * confirmed by the contour detector; independent neighboring balloons stay independent.
 */
internal fun groupStudioAsianDialogue(
    fragments: List<OcrDialogueFragment>,
    owned: Set<Int>,
    confirm: (List<Int>, NormalizedBubbleRect) -> NormalizedBubbleRect?,
): List<OcrDialogueGroup> {
    val singles = owned.sorted().map { i -> OcrDialogueGroup(listOf(i), fragments[i].text, fragments[i].glyph) }
    if (singles.size !in 2..24) return singles
    data class Pairing(val first: Int, val second: Int, val vertical: Boolean, val extent: NormalizedBubbleRect)
    val pairs = mutableListOf<Pairing>()
    val ids = owned.sorted()
    for ((k, i) in ids.withIndex()) for (j in ids.drop(k + 1)) {
        val a = fragments[i].glyph
        val b = fragments[j].glyph
        if (fragments[i].text.length + fragments[j].text.length > 500) continue
        val aw = a.right - a.left; val bw = b.right - b.left
        val ah = a.bottom - a.top; val bh = b.bottom - b.top
        if (minOf(aw, bw, ah, bh) <= 0f) continue
        val xOverlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val yOverlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        val xGap = maxOf(a.left, b.left) - minOf(a.right, b.right)
        val yGap = maxOf(a.top, b.top) - minOf(a.bottom, b.bottom)
        val columns = ah > aw * 1.2f && bh > bw * 1.2f && xGap >= 0f &&
            xGap <= minOf(aw, bw) * .8f && yOverlap >= minOf(ah, bh) * .6f
        val rows = yGap >= 0f && yGap <= minOf(ah, bh) * .7f && xOverlap >= minOf(aw, bw) * .6f
        if (!columns && !rows) continue
        pairs += Pairing(i, j, columns, NormalizedBubbleRect(minOf(a.left, b.left), minOf(a.top, b.top),
            maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)))
    }
    val seen = mutableSetOf<Int>()
    return buildList {
        for (single in singles) {
            val i = single.indices.single()
            if (i in seen) continue
            val pair = pairs.filter { it.first == i || it.second == i }.singleOrNull()
            val j = pair?.let { if (it.first == i) it.second else it.first }
            if (pair == null || j == null || j in seen || pairs.count { it.first == j || it.second == j } != 1) {
                add(single); continue
            }
            val order = if (pair.vertical) listOf(i, j).sortedByDescending { fragments[it].glyph.left }
                        else listOf(i, j).sortedBy { fragments[it].glyph.top }
            val contour = confirm(order, pair.extent)
            if (contour == null) { add(single); continue }
            seen.addAll(order)
            add(OcrDialogueGroup(order, order.joinToString("") { fragments[it].text.trim() }, pair.extent, contour))
        }
    }
}
