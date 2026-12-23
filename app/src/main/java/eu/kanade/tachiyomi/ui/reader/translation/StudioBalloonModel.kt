package eu.kanade.tachiyomi.ui.reader.translation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * On-device BubblePop segmentation. Model input follows the pinned upstream: grayscale
 * NHWC, white letterbox, normalization (x/255 - .449)/.226. FP32 weights avoid FP16 CPU
 * kernel limitations. No page images or OCR text leave the device.
 */
internal class StudioBalloonModel(private val weights: () -> ByteArray) : AutoCloseable {
    private var session: OrtSession? = null
    private var unavailable = false

    @Synchronized
    private fun open(): OrtSession? {
        if (unavailable) return null
        session?.let { return it }
        if (Runtime.getRuntime().maxMemory() < 128L * 1024 * 1024) return null
        return try {
            val bytes = weights()
            if (bytes.size !in 3_000_000..6_000_000 ||
                MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it.toInt() and 255) } != MODEL_SHA) {
                unavailable = true
                return null
            }
            val env = OrtEnvironment.getEnvironment()
            OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(2)
                options.setInterOpNumThreads(1)
                env.createSession(bytes, options)
            }.also { session = it }
        } catch (_: Exception) {
            unavailable = true
            null
        } catch (_: LinkageError) {
            unavailable = true
            null
        }
    }

    @Synchronized
    fun predict(pixels: IntArray, width: Int, height: Int, multiScale: Boolean = true): StudioAiBalloonRegions? {
        if (width <= 0 || height <= 0 || width.toLong() * height != pixels.size.toLong() ||
            pixels.size > 640 * 640) return null
        val s = open() ?: return null
        val eligible = BooleanArray(pixels.size)
        val confidence = FloatArray(pixels.size)
        fun infer(factor: Double) {
            val scale = minOf(MODEL_W.toDouble() / width, MODEL_H.toDouble() / height) * factor
            val rw = (width * scale).roundToInt().coerceIn(1, MODEL_W)
            val rh = (height * scale).roundToInt().coerceIn(1, MODEL_H)
            val ox = (MODEL_W - rw) / 2
            val oy = (MODEL_H - rh) / 2
            val data = FloatArray(MODEL_W * MODEL_H) { (1f - .449f) / .226f }
            for (y in 0 until rh) for (x in 0 until rw) {
                val sx = ((x + .5) * width / rw).toInt().coerceIn(0, width - 1)
                val sy = ((y + .5) * height / rh).toInt().coerceIn(0, height - 1)
                val p = pixels[sy * width + sx]
                val gray = if (p ushr 24 != 255) 255 else
                    (77 * (p ushr 16 and 255) + 150 * (p ushr 8 and 255) + 29 * (p and 255)) / 256
                data[(y + oy) * MODEL_W + x + ox] = (gray / 255f - .449f) / .226f
            }
            val env = OrtEnvironment.getEnvironment()
            OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, MODEL_H.toLong(), MODEL_W.toLong(), 1)).use { tensor ->
                s.run(mapOf("image" to tensor)).use { result ->
                    val output = result.get("logits").orElse(null) as? OnnxTensor ?: error("Missing logits")
                    val logits = output.floatBuffer
                    check(logits.limit() == MODEL_W * MODEL_H * 3)
                    for (y in 0 until height) for (x in 0 until width) {
                        val mx = ox + ((x + .5) * rw / width).toInt().coerceIn(0, rw - 1)
                        val my = oy + ((y + .5) * rh / height).toInt().coerceIn(0, rh - 1)
                        val i = (my * MODEL_W + mx) * 3
                        val mask = logits.get(i)
                        val conf = logits.get(i + 2)
                        val index = y * width + x
                        if (mask.isFinite() && conf.isFinite() && mask >= 0f) {
                            eligible[index] = true
                            val score = ((sigmoid(mask) + sigmoid(conf)) / 2.0).toFloat()
                            confidence[index] = maxOf(confidence[index], score)
                        }
                    }
                }
            }
        }
        return try {
            infer(1.0)
            // Reuse the session sequentially. Smaller objects retain their native pass.
            if (multiScale && Runtime.getRuntime().maxMemory() >= 192L * 1024 * 1024) {
                try {
                    infer(.5)
                } catch (_: Exception) {
                    // The full-scale prediction is still usable.
                }
            }
            StudioAiBalloonRegions.fromMask(width, height, eligible, confidence)
        } catch (_: Exception) {
            unavailable = true
            null
        } catch (_: LinkageError) {
            unavailable = true
            null
        }
    }

    @Synchronized
    override fun close() {
        try { session?.close() } catch (_: Exception) { }
        session = null
    }

    private companion object {
        const val MODEL_W = 768
        const val MODEL_H = 1024
        const val MODEL_SHA = "6a3973677f55b4cac1618714e0565af5f41c9a2158068353abd98e115de4e319"
        fun sigmoid(x: Float) = 1.0 / (1.0 + kotlin.math.exp(-x.toDouble()))
    }
}

/** Connected instances, with minimum area and confidence and conservative OCR ownership. */
internal class StudioAiBalloonRegions private constructor(
    private val width: Int, private val height: Int, private val labels: IntArray,
    private val boxes: Map<Int, NormalizedBubbleRect>,
    private val scores: Map<Int, Float>,
) {
    fun textArea(region: NormalizedBubbleRect, credits: List<NormalizedBubbleRect>): NormalizedBubbleRect? {
        val centreX = ((region.left + region.right) * width / 2).toInt().coerceIn(0, width - 1)
        val centreY = ((region.top + region.bottom) * height / 2).toInt().coerceIn(0, height - 1)
        if (labels[centreY * width + centreX] !in boxes) return null
        val safe = interior(labels, width, height, region, credits) ?: return null
        val w = region.right - region.left
        val h = region.bottom - region.top
        return normalizedBubbleRect(
            (safe.left - region.left) / w, (safe.top - region.top) / h,
            (safe.right - region.left) / w, (safe.bottom - region.top) / h,
        )
    }

    internal fun containsPixel(index: Int) = labels[index] in boxes

    fun meanConfidence(): Double? = scores.values.takeIf { it.isNotEmpty() }?.average()

    fun regions(): List<NormalizedBubbleRect> = boxes.values.toList()

    fun match(glyph: NormalizedBubbleRect, others: List<NormalizedBubbleRect>): NormalizedBubbleRect? {
        val left = floor(glyph.left * width).toInt().coerceIn(0, width - 1)
        val top = floor(glyph.top * height).toInt().coerceIn(0, height - 1)
        val right = ceil(glyph.right * width).toInt().coerceIn(left + 1, width)
        val bottom = ceil(glyph.bottom * height).toInt().coerceIn(top + 1, height)
        val hits = mutableMapOf<Int, Int>()
        for (y in top until bottom) for (x in left until right) {
            val id = labels[y * width + x]
            if (id in boxes) hits[id] = (hits[id] ?: 0) + 1
        }
        val ranked = hits.entries.sortedByDescending { it.value }
        val first = ranked.firstOrNull() ?: return null
        if (first.value * 5 < (right - left) * (bottom - top) ||
            ranked.getOrNull(1)?.let { it.value * 2 >= first.value } == true) return null
        val box = boxes.getValue(first.key)
        // A mask may miss the text hole; require the bounding region to contain glyph fully
        // and not claim another independently recognized dialogue.
        if (box.left > glyph.left || box.top > glyph.top || box.right < glyph.right || box.bottom < glyph.bottom) return null
        val area = (box.right - box.left) * (box.bottom - box.top)
        val glyphArea = (glyph.right - glyph.left) * (glyph.bottom - glyph.top)
        if (glyphArea <= 0f || area > glyphArea * 24f ||
            others.any { box.left < it.right && box.right > it.left && box.top < it.bottom && box.bottom > it.top }) return null
        return box
    }

    companion object {
        fun fromMask(width: Int, height: Int, eligible: BooleanArray, confidence: FloatArray): StudioAiBalloonRegions? {
            if (width <= 0 || height <= 0 || width.toLong() * height != eligible.size.toLong() ||
                eligible.size != confidence.size || eligible.size > 640 * 640) return null
            val labels = IntArray(eligible.size)
            val queue = IntArray(eligible.size)
            val boxes = mutableMapOf<Int, NormalizedBubbleRect>()
            val scores = mutableMapOf<Int, Float>()
            var id = 0
            for (start in eligible.indices) {
                if (!eligible[start] || labels[start] != 0) continue
                id++
                var head = 0
                var tail = 1
                var score = 0.0
                queue[0] = start
                labels[start] = id
                var x0 = width; var x1 = 0; var y0 = height; var y1 = 0
                while (head < tail) {
                    val k = queue[head++]
                    val x = k % width
                    val y = k / width
                    x0 = minOf(x0, x); x1 = maxOf(x1, x); y0 = minOf(y0, y); y1 = maxOf(y1, y)
                    score += confidence[k]
                    for (dy in -1..1) for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width || ny !in 0 until height) continue
                        val n = ny * width + nx
                        if (!eligible[n] || labels[n] != 0) continue
                        labels[n] = id
                        queue[tail++] = n
                    }
                }
                if (tail >= 20 && tail <= eligible.size / 2 && score / tail >= .65 &&
                    x0 > 0 && y0 > 0 && x1 < width - 1 && y1 < height - 1) {
                    scores[id] = (score / tail).toFloat()
                    boxes[id] = NormalizedBubbleRect(x0.toFloat() / width, y0.toFloat() / height,
                        (x1 + 1).toFloat() / width, (y1 + 1).toFloat() / height)
                }
            }
            return StudioAiBalloonRegions(width, height, labels, boxes, scores)
        }
    }
}
