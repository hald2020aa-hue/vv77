package eu.kanade.tachiyomi.ui.reader.translation

import kotlin.math.ceil
import kotlin.math.floor

/** Largest solid rectangle containing the centre of a segmented balloon.
 * A monotone histogram stack visits each cell at most twice. No mask survives the tile.
 */
internal fun interior(
    labels: IntArray, width: Int, height: Int, box: NormalizedBubbleRect,
    protected: List<NormalizedBubbleRect>,
): NormalizedBubbleRect? {
    require(width > 0 && height > 0 && width.toLong() * height == labels.size.toLong())
    val left = ceil(box.left * width).toInt()
    val right = floor(box.right * width).toInt()
    val top = ceil(box.top * height).toInt()
    val bottom = floor(box.bottom * height).toInt()
    if (left >= right || top >= bottom) return null
    val cx = (left + right) / 2
    val cy = (top + bottom) / 2
    val owner = labels[cy * width + cx]
    if (owner == 0) return null
    val heights = IntArray(width + 1)
    val stack = IntArray(width + 1)
    var area = 0
    var result: NormalizedBubbleRect? = null
    for (y in top until bottom) {
        for (x in left until right) {
            heights[x] = if (labels[y * width + x] == owner) heights[x] + 1 else 0
        }
        for (p in protected) {
            if (p.top * height >= y + 1 || p.bottom * height <= y) continue
            val start = maxOf(left, floor(p.left * width).toInt())
            val end = minOf(right, ceil(p.right * width).toInt())
            if (end > start) heights.fill(0, start, end)
        }
        var size = 0
        for (x in left..right) {
            while (size > 0 && heights[stack[size - 1]] > heights[x]) {
                val h = heights[stack[--size]]
                val l = if (size == 0) left else stack[size - 1] + 1
                val t = y + 1 - h
                if (cx in l until x && cy in t..y && (x - l) * h > area) {
                    area = (x - l) * h
                    result = NormalizedBubbleRect(l.toFloat()/width, t.toFloat()/height, x.toFloat()/width, (y+1f)/height)
                }
            }
            stack[size++] = x
        }
    }
    return result
}
