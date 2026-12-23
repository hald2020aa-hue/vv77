package eu.kanade.tachiyomi.ui.reader.translation

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private fun channelStudio(pixel: Int, shift: Int) = (pixel ushr shift) and 255
private fun studioOpaque(pixel: Int) = channelStudio(pixel, 24) == 255
private fun studioDistance(a: Int, b: Int): Int = maxOf(
    abs(channelStudio(a, 16) - channelStudio(b, 16)),
    abs(channelStudio(a, 8) - channelStudio(b, 8)),
    abs(channelStudio(a, 0) - channelStudio(b, 0)),
)

/**
 * A conservative local enclosure detector for flat, opaque colored or dark balloons.
 * Flood from a verified ring around the glyph, not the OCR box itself. A region escaping
 * the search window, surrounding unrelated text, or resembling a thin line is rejected.
 * Deliberately does not claim to segment unbounded transparent artwork.
 */
internal fun detectStudioBalloonRegion(
    pixels: IntArray, width: Int, height: Int, glyph: NormalizedBubbleRect,
    others: List<NormalizedBubbleRect> = emptyList(),
): NormalizedBubbleRect? {
    if (width < 16 || height < 16 || width.toLong() * height != pixels.size.toLong() ||
        pixels.size > 640 * 640) return null
    val left = floor(glyph.left * width).toInt()
    val right = ceil(glyph.right * width).toInt() - 1
    val top = floor(glyph.top * height).toInt()
    val bottom = ceil(glyph.bottom * height).toInt() - 1
    if (left < 4 || top < 4 || right >= width - 4 || bottom >= height - 4 ||
        right <= left || bottom <= top) return null
    val gw = right - left + 1
    val gh = bottom - top + 1
    val x0 = max(0, left - max(20, gw * 3))
    val y0 = max(0, top - max(20, gh * 4))
    val x1 = min(width - 1, right + max(20, gw * 3))
    val y1 = min(height - 1, bottom + max(20, gh * 4))
    val rw = x1 - x0 + 1
    val rh = y1 - y0 + 1
    val mx = (left + right) / 2
    val my = (top + bottom) / 2
    val ring = listOf(
        (left - 3) to (top - 3), (right + 3) to (top - 3),
        (left - 3) to (bottom + 3), (right + 3) to (bottom + 3),
        mx to (top - 3), mx to (bottom + 3), (left - 3) to my, (right + 3) to my,
    )
    val colors = ring.map { (x, y) -> pixels[y * width + x] }
    val base = colors.firstOrNull { c -> studioOpaque(c) &&
        colors.count { studioOpaque(it) && studioDistance(it, c) <= 18 } >= 7 } ?: return null
    val seen = BooleanArray(rw * rh)
    val queue = IntArray(rw * rh)
    val seed = ring[colors.indexOfFirst { studioOpaque(it) && studioDistance(it, base) <= 18 }]
    var tail = 1
    var head = 0
    queue[0] = (seed.second - y0) * rw + seed.first - x0
    seen[queue[0]] = true
    var loX = width
    var hiX = 0
    var loY = height
    var hiY = 0
    val cap = minOf(120_000, pixels.size / 3)
    while (head < tail) {
        if (tail > cap) return null
        val i = queue[head++]
        val xx = i % rw
        val yy = i / rw
        val x = x0 + xx
        val y = y0 + yy
        if (xx == 0 || xx == rw - 1 || yy == 0 || yy == rh - 1) return null
        loX = min(loX, x); hiX = max(hiX, x)
        loY = min(loY, y); hiY = max(hiY, y)
        for (n in intArrayOf(i - 1, i + 1, i - rw, i + rw)) {
            if (seen[n]) continue
            seen[n] = true
            val p = pixels[(y0 + n / rw) * width + x0 + n % rw]
            if (studioOpaque(p) && studioDistance(p, base) <= 22) queue[tail++] = n
        }
    }
    if (tail < 30 || loX >= left - 2 || hiX <= right + 2 || loY >= top - 2 || hiY <= bottom + 2) return null
    val bw = hiX - loX + 1
    val bh = hiY - loY + 1
    if (bw > max(gw * 7, gw + 80) || bh > max(gh * 9, gh + 80) || tail * 100 < bw * bh * 28) return null
    val region = NormalizedBubbleRect(loX.toFloat() / width, loY.toFloat() / height,
        (hiX + 1).toFloat() / width, (hiY + 1).toFloat() / height)
    if (others.any { region.left < it.right && region.right > it.left &&
            region.top < it.bottom && region.bottom > it.top }) return null
    return region
}

/**
 * Restore glyph-local pixels from a smooth color ring (both white-on-dark and dark-on-color).
 * Only paint foreground with a consistent polarity, reject complex artwork, leave original
 * bitmap intact. The spans carry per-run reconstructed colors for gradient backgrounds.
 */
internal fun safeStudioBubbleInk(
    pixels: IntArray, width: Int, height: Int, glyph: NormalizedBubbleRect, bubble: NormalizedBubbleRect,
): TranslationInkMask? {
    if (width < 16 || height < 16 || width.toLong() * height != pixels.size.toLong()) return null
    val x0 = floor(glyph.left * width).toInt() - 2
    val y0 = floor(glyph.top * height).toInt() - 2
    val x1 = ceil(glyph.right * width).toInt() + 2
    val y1 = ceil(glyph.bottom * height).toInt() + 2
    if (x0 < 1 || y0 < 1 || x1 >= width || y1 >= height || x1 - x0 < 6 || y1 - y0 < 6 ||
        x0 <= bubble.left * width || y0 <= bubble.top * height ||
        x1 >= bubble.right * width || y1 >= bubble.bottom * height) return null
    val w = x1 - x0 + 1
    val h = y1 - y0 + 1
    if (w * h > minOf(32_000, pixels.size / 6)) return null
    fun at(x: Int, y: Int) = pixels[(y0 + y) * width + x0 + x]
    val corners = intArrayOf(at(0, 0), at(w - 1, 0), at(0, h - 1), at(w - 1, h - 1))
    if (corners.any { !studioOpaque(it) } || corners.any { studioDistance(it, corners[0]) > 45 }) return null
    fun estimate(x: Int, y: Int): Int {
        val fx = x.toFloat() / (w - 1)
        val fy = y.toFloat() / (h - 1)
        var color = 0xff000000.toInt()
        for (shift in intArrayOf(16, 8, 0)) {
            val upper = channelStudio(corners[0], shift) * (1 - fx) + channelStudio(corners[1], shift) * fx
            val lower = channelStudio(corners[2], shift) * (1 - fx) + channelStudio(corners[3], shift) * fx
            color = color or ((upper * (1 - fy) + lower * fy + .5f).toInt() shl shift)
        }
        return color
    }
    fun agrees(x: Int, y: Int) = studioOpaque(at(x, y)) && studioDistance(at(x, y), estimate(x, y)) <= 10
    for (x in 0 until w) if (!agrees(x, 0) || !agrees(x, h - 1)) return null
    for (y in 0 until h) if (!agrees(0, y) || !agrees(w - 1, y)) return null
    val erase = BooleanArray(w * h)
    var ink = 0
    var polarity = 0
    fun luma(p: Int) = (77 * channelStudio(p, 16) + 150 * channelStudio(p, 8) + 29 * channelStudio(p, 0)) / 256
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        if (agrees(x, y)) continue
        val actual = at(x, y)
        val bg = estimate(x, y)
        if (!studioOpaque(actual)) return null
        val delta = luma(actual) - luma(bg)
        if (abs(delta) < 12) return null
        val p = if (delta > 0) 1 else -1
        if (polarity != 0 && p != polarity) return null
        polarity = p
        // All channels must broadly agree about whether ink is lighter or darker.
        if (intArrayOf(16, 8, 0).any { p * (channelStudio(actual, it) - channelStudio(bg, it)) < -8 }) return null
        ink++
        for (dy in -1..1) for (dx in -1..1) erase[(y + dy) * w + x + dx] = true
    }
    if (ink < 2 || ink * 100 > w * h * 30 || erase.count { it } * 100 > w * h * 60) return null
    val spans = mutableListOf<NormalizedBubbleRect>()
    val colors = mutableListOf<Int>()
    for (y in 0 until h) {
        var x = 0
        while (x < w) {
            if (!erase[y * w + x]) { x++; continue }
            val start = x
            while (x < w && x - start < 8 && erase[y * w + x]) x++
            if (spans.size >= MAX_INK_SPANS) return null
            spans += NormalizedBubbleRect((x0 + start).toFloat() / width, (y0 + y).toFloat() / height,
                (x0 + x).toFloat() / width, (y0 + y + 1).toFloat() / height)
            colors += estimate((start + x - 1) / 2, y)
        }
    }
    return TranslationInkMask(estimate(w / 2, h / 2), spans, colors)
}
