package eu.kanade.tachiyomi.ui.reader.translation

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

internal const val MAX_INK_SPANS = 256

data class TranslationInkMask(
    val color: Int,
    val spans: List<NormalizedBubbleRect>,
    val spanColors: List<Int>? = null,
    // Relative to the balloon, invariant under tile, zoom and spread transforms.
    val textArea: NormalizedBubbleRect? = null,
)

internal fun combineDialogueInk(masks: List<TranslationInkMask?>): TranslationInkMask? {
    if (masks.size <= 1) return masks.singleOrNull()
    val available = masks.filterNotNull()
    if (available.size != masks.size || available.sumOf { it.spans.size } > MAX_INK_SPANS) return null
    val spans = available.flatMap { it.spans }
    val colors = available.flatMap { mask -> mask.spanColors ?: List(mask.spans.size) { mask.color } }
    return TranslationInkMask(available.first().color, spans, colors)
}

/** Conservative grayscale/light-ink mask. Decline complex art, touching outlines or oversized glyph masks. */
internal fun safeLightBubbleInk(
    pixels: IntArray,
    width: Int,
    height: Int,
    glyph: NormalizedBubbleRect,
    bubble: NormalizedBubbleRect,
): TranslationInkMask? {
    if (width < 8 || height < 8 || width.toLong() * height != pixels.size.toLong()) return null
    val x0 = floor(glyph.left * width).toInt() - 2
    val y0 = floor(glyph.top * height).toInt() - 2
    val x1 = ceil(glyph.right * width).toInt() + 2
    val y1 = ceil(glyph.bottom * height).toInt() + 2
    if (x0 < 1 || y0 < 1 || x1 >= width || y1 >= height || x1 <= x0 || y1 <= y0) return null
    if (x0 <= bubble.left * width || x1 >= bubble.right * width ||
        y0 <= bubble.top * height || y1 >= bubble.bottom * height
    ) return null

    fun rgb(pixel: Int, shift: Int) = (pixel ushr shift) and 255
    fun similar(a: Int, b: Int, distance: Int) = abs(rgb(a, 16) - rgb(b, 16)) <= distance &&
        abs(rgb(a, 8) - rgb(b, 8)) <= distance && abs(rgb(a, 0) - rgb(b, 0)) <= distance

    val base = pixels[y0 * width + x0]
    if (rgb(base, 24) != 255 || minOf(rgb(base, 16), rgb(base, 8), rgb(base, 0)) < 234 ||
        maxOf(rgb(base, 16), rgb(base, 8), rgb(base, 0)) - minOf(rgb(base, 16), rgb(base, 8), rgb(base, 0)) > 12
    ) return null

    fun paper(pixel: Int) = rgb(pixel, 24) == 255 && similar(pixel, base, 7)
    for (x in x0..x1) if (!paper(pixels[y0 * width + x]) || !paper(pixels[y1 * width + x])) return null
    for (y in y0..y1) if (!paper(pixels[y * width + x0]) || !paper(pixels[y * width + x1])) return null

    val w = x1 - x0 + 1
    val h = y1 - y0 + 1
    if (w * h > width * height / 5) return null
    val erase = BooleanArray(w * h)
    var dark = 0
    for (y in 1 until h - 1) {
        for (x in 1 until w - 1) {
            val pixel = pixels[(y0 + y) * width + x0 + x]
            if (paper(pixel)) continue
            // Reject colored artwork or inverse text rather than drawing over it.
            val r = rgb(pixel, 16)
            val g = rgb(pixel, 8)
            val b = rgb(pixel, 0)
            if (rgb(pixel, 24) != 255 || maxOf(r, g, b) - minOf(r, g, b) > 24 ||
                r > rgb(base, 16) + 4 || g > rgb(base, 8) + 4 || b > rgb(base, 0) + 4
            ) return null
            dark++
            for (dy in -1..1) for (dx in -1..1) erase[(y + dy) * w + x + dx] = true
        }
    }
    if (dark < 2 || dark * 100 > w * h * 35 || erase.count { it } * 100 > w * h * 67) return null
    val spans = ArrayList<NormalizedBubbleRect>()
    for (y in 0 until h) {
        var x = 0
        while (x < w) {
            if (!erase[y * w + x]) { x++; continue }
            val start = x
            while (x < w && erase[y * w + x]) x++
            if (spans.size >= MAX_INK_SPANS) return null
            spans += NormalizedBubbleRect(
                (x0 + start).toFloat() / width, (y0 + y).toFloat() / height,
                (x0 + x).toFloat() / width, (y0 + y + 1).toFloat() / height,
            )
        }
    }
    return TranslationInkMask(base, spans)
}
