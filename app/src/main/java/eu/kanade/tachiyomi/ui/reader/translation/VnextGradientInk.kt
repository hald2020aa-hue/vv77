package eu.kanade.tachiyomi.ui.reader.translation

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private val rgbShifts = intArrayOf(16, 8, 0)

/** Estimate the unoccluded light background inside a confirmed bubble from its OCR-local ring.
 * A smooth, chromatically consistent gradient is eligible; illustration edges, dark patches,
 * transparent pixels, and uncertain foreground are rejected rather than repainted.
 */
internal fun safeGradientBubbleInk(
    pixels: IntArray, width: Int, height: Int, glyph: NormalizedBubbleRect, bubble: NormalizedBubbleRect,
): TranslationInkMask? {
    if (width < 16 || height < 16 || width.toLong() * height != pixels.size.toLong()) return null
    val x0 = floor(glyph.left * width).toInt() - 2
    val x1 = ceil(glyph.right * width).toInt() + 2
    val y0 = floor(glyph.top * height).toInt() - 2
    val y1 = ceil(glyph.bottom * height).toInt() + 2
    if (x0 < 1 || y0 < 1 || x1 >= width || y1 >= height || x1 - x0 < 6 || y1 - y0 < 6) return null
    if (x0 <= bubble.left * width || x1 >= bubble.right * width ||
        y0 <= bubble.top * height || y1 >= bubble.bottom * height
    ) return null
    val w = x1 - x0 + 1
    val h = y1 - y0 + 1
    if (w * h > minOf(width * height / 6, 32_000)) return null
    fun at(x: Int, y: Int) = pixels[(y0 + y) * width + x0 + x]
    val corners = intArrayOf(at(0, 0), at(w - 1, 0), at(0, h - 1), at(w - 1, h - 1))
    if (corners.any { it ushr 24 != 255 || rgbShifts.any { shift -> channel(it, shift) < 208 } }) return null

    fun estimated(x: Int, y: Int): Int {
        val fx = x.toFloat() / (w - 1)
        val fy = y.toFloat() / (h - 1)
        var color = 0xff000000.toInt()
        for (shift in rgbShifts) {
            val top = channel(corners[0], shift) * (1 - fx) + channel(corners[1], shift) * fx
            val bottom = channel(corners[2], shift) * (1 - fx) + channel(corners[3], shift) * fx
            color = color or (((top * (1 - fy) + bottom * fy) + .5f).toInt() shl shift)
        }
        return color
    }
    fun agrees(x: Int, y: Int): Boolean {
        val observed = at(x, y)
        val guess = estimated(x, y)
        return observed ushr 24 == 255 && rgbShifts.all { abs(channel(observed, it) - channel(guess, it)) <= 8 }
    }
    for (x in 0 until w) if (!agrees(x, 0) || !agrees(x, h - 1)) return null
    for (y in 0 until h) if (!agrees(0, y) || !agrees(w - 1, y)) return null

    val erase = BooleanArray(w * h)
    var dark = 0
    for (y in 1 until h - 1) {
        for (x in 1 until w - 1) {
            if (agrees(x, y)) continue
            val p = at(x, y)
            val bg = estimated(x, y)
            if (p ushr 24 != 255) return null
            var minDrop = 255
            var maxDrop = 0
            for (shift in rgbShifts) {
                val drop = channel(bg, shift) - channel(p, shift)
                minDrop = minOf(minDrop, drop)
                maxDrop = maxOf(maxDrop, drop)
            }
            if (minDrop < 9 || maxDrop - minDrop > 36) return null
            dark++
            for (dy in -1..1) for (dx in -1..1) erase[(y + dy) * w + x + dx] = true
        }
    }
    if (dark < 2 || dark * 100 > w * h * 30 || erase.count { it } * 100 > w * h * 60) return null

    val spans = ArrayList<NormalizedBubbleRect>()
    val colors = ArrayList<Int>()
    for (y in 0 until h) {
        var x = 0
        while (x < w) {
            if (!erase[y * w + x]) { x++; continue }
            val start = x
            // Limit each run so sampled color follows the gradient across wide lettering.
            while (x < w && x - start < 8 && erase[y * w + x]) x++
            if (spans.size >= MAX_INK_SPANS) return null
            spans += NormalizedBubbleRect(
                (x0 + start).toFloat() / width, (y0 + y).toFloat() / height,
                (x0 + x).toFloat() / width, (y0 + y + 1).toFloat() / height,
            )
            colors += estimated((start + x - 1) / 2, y)
        }
    }
    return TranslationInkMask(corners[0], spans, colors)
}

private fun channel(color: Int, shift: Int): Int = (color ushr shift) and 255
