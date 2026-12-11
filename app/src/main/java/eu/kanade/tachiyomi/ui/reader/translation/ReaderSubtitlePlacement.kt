package eu.kanade.tachiyomi.ui.reader.translation

internal data class SubtitleBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun intersects(other: SubtitleBounds): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

/** Find the nearest unoccupied side of the OCR region without painting over its text.
 * Prefer the established below/above placements; landscape and foldable screens can use sides.
 */
internal fun placeReaderSubtitle(
    anchor: SubtitleBounds,
    cardWidth: Float,
    cardHeight: Float,
    viewWidth: Float,
    viewHeight: Float,
    margin: Float,
    occupied: List<SubtitleBounds>,
): SubtitleBounds? {
    val maxLeft = viewWidth - margin - cardWidth
    val maxTop = viewHeight - margin - cardHeight
    if (cardWidth <= 0f || cardHeight <= 0f || maxLeft < margin || maxTop < margin) return null

    val left = ((anchor.left + anchor.right - cardWidth) / 2).coerceIn(margin, maxLeft)
    val top = ((anchor.top + anchor.bottom - cardHeight) / 2).coerceIn(margin, maxTop)
    fun candidate(x: Float, y: Float): SubtitleBounds? {
        if (x !in margin..maxLeft || y !in margin..maxTop) return null
        return SubtitleBounds(x, y, x + cardWidth, y + cardHeight)
            .takeUnless { bounds -> bounds.intersects(anchor) || occupied.any(bounds::intersects) }
    }
    return candidate(left, anchor.bottom + margin)
        ?: candidate(left, anchor.top - cardHeight - margin)
        ?: candidate(anchor.right + margin, top)
        ?: candidate(anchor.left - cardWidth - margin, top)
}
