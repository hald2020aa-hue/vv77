package eu.kanade.tachiyomi.ui.reader.translation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import eu.kanade.tachiyomi.util.system.ImageUtil
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.min

internal data class StudioExportPage(val open: () -> InputStream, val blocks: List<TranslatedTextBlock>)
internal data class StudioExportResult(val pages: Int, val replaced: Int, val unplaced: Int)

/** Export a separate CBZ. No writes to original chapters or original image streams. */
internal suspend fun exportStudioCbz(pages: List<StudioExportPage>, output: File): StudioExportResult {
    require(pages.isNotEmpty())
    var replaced = 0
    var skipped = 0
    val digits = pages.size.toString().length.coerceAtLeast(3)
    ZipOutputStream(output.outputStream().buffered()).use { zip ->
        for ((index, page) in pages.withIndex()) {
            currentCoroutineContext().ensureActive()
            val name = (index + 1).toString().padStart(digits, '0')
            val usable = page.blocks.filter { it.inkMask != null && it.bubbleDetected && it.arabic.isNotBlank() }
            skipped += page.blocks.size - usable.size
            if (usable.isEmpty()) {
                val type = ImageUtil.findImageType(page.open) ?: error("Unsupported image on page ${index + 1}")
                zip.putNextEntry(ZipEntry("$name.${type.extension}"))
                page.open().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        zip.write(buffer, 0, n)
                    }
                }
                zip.closeEntry()
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                page.open().use { BitmapFactory.decodeStream(it, null, bounds) }
                // Preserve full resolution; reject rather than silently downsample large webtoon strips.
                check(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 12_000_000L) {
                    "Page ${index + 1} is too large to render safely; original remains unchanged."
                }
                val bitmap = page.open().use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 })
                } ?: error("Cannot decode page ${index + 1}")
                try {
                    val canvas = Canvas(bitmap)
                    for (block in usable) {
                        if (drawStudioExportBubble(canvas, bitmap.width, bitmap.height, block)) replaced++ else skipped++
                    }
                    zip.putNextEntry(ZipEntry("$name.png"))
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip)) { "Failed to encode page ${index + 1}" }
                    zip.closeEntry()
                } finally { bitmap.recycle() }
            }
            zip.flush()
            check(output.length() < 256L * 1024 * 1024) { "Export exceeds the 256 MiB temporary storage limit" }
        }
    }
    return StudioExportResult(pages.size, replaced, skipped)
}

private fun drawStudioExportBubble(canvas: Canvas, width: Int, height: Int, block: TranslatedTextBlock): Boolean {
    val bounds = normalizedBubbleRect(block.left, block.top, block.right, block.bottom) ?: return false
    val mask = block.inkMask ?: return false
    if (mask.spans.isEmpty() || mask.spans.any { studioClip(it, bounds) != it }) return false
    val rect = RectF(bounds.left * width, bounds.top * height, bounds.right * width, bounds.bottom * height)
    val padding = min(rect.width(), rect.height()) * .15f
    val inner = (rect.width() - 2 * padding).toInt()
    val h = (rect.height() - 2 * padding).toInt()
    if (inner < 12 || h < 12) return false
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = block.studioTextColor ?: studioContrast(mask.color) }
    var font = (h * .65f * (block.studioFontScale ?: 1f)).coerceAtMost(width * .09f).coerceAtLeast(12f)
    var layout: StaticLayout? = null
    while (font >= 12f) {
        textPaint.textSize = font
        val attempt = StaticLayout.Builder.obtain(block.arabic, 0, block.arabic.length, textPaint, inner)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setTextDirection(TextDirectionHeuristics.RTL).setIncludePad(false).build()
        if (attempt.height <= h && (0 until attempt.lineCount).all { attempt.getLineWidth(it) <= inner }) {
            layout = attempt
            break
        }
        font *= .85f
    }
    val ready = layout ?: return false // No partial erase when the text cannot fit.
    val paint = Paint()
    val save = canvas.save()
    canvas.clipRect(rect)
    mask.spans.forEachIndexed { index, span ->
        paint.color = mask.spanColors?.getOrNull(index) ?: mask.color
        canvas.drawRect(span.left * width, span.top * height, span.right * width, span.bottom * height, paint)
    }
    canvas.translate(rect.left + padding, rect.top + (rect.height() - ready.height) / 2)
    ready.draw(canvas)
    canvas.restoreToCount(save)
    return true
}
