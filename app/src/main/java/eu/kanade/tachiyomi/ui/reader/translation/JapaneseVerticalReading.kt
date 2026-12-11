package eu.kanade.tachiyomi.ui.reader.translation

/** ML Kit can split one tategaki column into several slightly shifted runs. */
internal data class JapaneseOcrRun(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Double get() = (left.toDouble() + right) / 2
}

/**
 * Resolve right-to-left columns and read each column top-down; null means there is
 * not enough geometry or script evidence to override the recognizer's order.
 * Process only runs from one OCR block, never join text across panels.
 */
internal fun orderJapaneseVerticalRuns(
    runs: List<JapaneseOcrRun>,
    blockWidth: Int,
    blockHeight: Int,
): String? {
    if (runs.size !in 2..128 || blockWidth <= 0 || blockHeight <= 0) return null
    if (runs.any { it.width <= 0 || it.height <= 0 || it.text.isBlank() }) return null
    val kana = runs.sumOf { run -> run.text.count { it in '\u3041'..'\u3096' || it in '\u30a1'..'\u30fa' } }
    val japanese = runs.sumOf { run -> run.text.count {
        it in '\u3041'..'\u3096' || it in '\u30a1'..'\u30fa' || it in '\u3400'..'\u9fff'
    } }
    if (japanese < 2 || (kana == 0 && blockHeight < blockWidth * 1.4)) return null

    val tallRuns = runs.count { it.height >= it.width * 1.45 }
    val wideRuns = runs.count { it.width >= it.height * 1.45 }
    if (wideRuns > 0 || (tallRuns < 2 && blockHeight < blockWidth * 1.4)) return null

    val typicalWidth = runs.map { it.width }.sorted()[runs.size / 2]
    // A tiny side annotation may be furigana rather than its own dialogue column.
    // Keep the recognizer's original output for ambiguous block geometry.
    if (runs.any { it.width < typicalWidth * 0.48 }) return null

    val columns = mutableListOf<MutableList<JapaneseOcrRun>>()
    for (run in runs.sortedWith(compareByDescending<JapaneseOcrRun> { it.centerX }.thenBy { it.top })) {
        val column = columns.firstOrNull { members ->
            members.all { previous ->
                val horizontalOverlap = minOf(previous.right, run.right) - maxOf(previous.left, run.left)
                val verticalOverlap = minOf(previous.bottom, run.bottom) - maxOf(previous.top, run.top)
                horizontalOverlap >= minOf(previous.width, run.width) * 0.55 &&
                    verticalOverlap <= minOf(previous.height, run.height) * 0.25
            }
        }
        if (column != null) column += run else columns += mutableListOf(run)
    }
    // Overlapping columns can indicate mixed writing, ruby, or duplicate OCR boxes.
    if (columns.zipWithNext().any { (right, left) ->
        val overlap = left.maxOf { it.right } - right.minOf { it.left }
        overlap > typicalWidth * 0.35
    }) return null

    return columns.joinToString("") { column ->
        column.sortedBy { it.top }.joinToString("") { it.text.trim() }
    }
}
