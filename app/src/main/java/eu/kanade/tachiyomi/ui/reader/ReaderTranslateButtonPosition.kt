package eu.kanade.tachiyomi.ui.reader

/** Screen-size-independent position. The zero-span case preserves the saved coordinate. */
internal fun readerButtonPosition(fraction: Float, start: Float, end: Float): Float {
    val span = (end - start).coerceAtLeast(0f)
    return start + span * if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
}

internal fun readerButtonFraction(position: Float, start: Float, end: Float, previous: Float): Float =
    if (end <= start) previous else ((position - start) / (end - start)).coerceIn(0f, 1f)
