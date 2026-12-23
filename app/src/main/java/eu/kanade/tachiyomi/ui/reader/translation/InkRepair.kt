package eu.kanade.tachiyomi.ui.reader.translation

import kotlin.math.abs
import kotlin.math.roundToInt

/** Harmonic inpainting on already verified scanline masks. Keep the prior colour estimate
 * when the boundary touches artwork, transparency or another line. No new erase pixels.
 */
internal fun TranslationInkMask.repair(source: IntArray, width: Int, height: Int): TranslationInkMask {
    val prior = spanColors ?: return this
    if (spans.isEmpty() || spans.size != prior.size || width * height != source.size) return this
    val left = (spans.minOf { it.left } * width).roundToInt() - 1
    val top = (spans.minOf { it.top } * height).roundToInt() - 1
    val right = (spans.maxOf { it.right } * width).roundToInt() + 1
    val bottom = (spans.maxOf { it.bottom } * height).roundToInt() + 1
    val w = right - left
    val h = bottom - top
    if (left < 0 || top < 0 || right > width || bottom > height || w*h !in 9..32000) return this
    val owner = IntArray(w*h) { -1 }
    val points = ArrayList<Int>()
    for ((index, span) in spans.withIndex()) {
        val y = (span.top * height).roundToInt() - top
        if ((span.bottom * height).roundToInt() - top != y + 1) return this
        for (x in (span.left * width).roundToInt() until (span.right * width).roundToInt()) {
            val p = y*w + x - left
            if (owner[p] != -1) return this
            owner[p] = index
            points.add(p)
        }
    }
    val output = IntArray(prior.size) { -0x1000000 }
    val steps = intArrayOf(-w, -1, 1, w)
    val counts = IntArray(prior.size)
    for (p in points) counts[owner[p]]++
    if (counts.any { it == 0 }) return this
    for (shift in intArrayOf(0, 8, 16)) {
        val values = FloatArray(w*h)
        for (p in points) {
            val guess = prior[owner[p]] ushr shift and 255
            values[p] = guess.toFloat()
            for (step in steps) {
                val q = p + step
                if (owner[q] >= 0) continue
                val pixel = source[(top + q / w) * width + left + q % w]
                val value = pixel ushr shift and 255
                if (pixel ushr 24 != 255 || abs(value - guess) > 20) return this
                values[q] = value.toFloat()
            }
        }
        repeat(16) {
            for (p in points) values[p] = (values[p-1] + values[p+1] + values[p-w] + values[p+w]) * .25f
        }
        val sums = FloatArray(prior.size)
        for (p in points) sums[owner[p]] += values[p]
        for (i in output.indices) output[i] = output[i] or ((sums[i] / counts[i]).roundToInt() shl shift)
    }
    return copy(spanColors = output.toList())
}
