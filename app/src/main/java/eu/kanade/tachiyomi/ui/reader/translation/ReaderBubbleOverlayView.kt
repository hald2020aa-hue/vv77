package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import eu.kanade.tachiyomi.R
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import kotlin.math.max
import kotlin.math.min

/**
 * Arabic text is drawn in a transparent, non-interactive overlay over the actual page image.
 * OCR boxes are projected through the image view's current zoom/pan transformation, and
 * the actual manga bitmap/cache is never written or modified.
 */
class ReaderBubbleOverlayView(
    context: Context,
    private val imageView: () -> View?,
) : View(context) {
    private var informedAboutPanel = false
    private var blocks: List<TranslatedTextBlock> = emptyList()
    private var enabled = false
    private var backgroundOpacity = 0.83f
    private var fontScale = 1f
    private var mode = ReaderTranslationMode.LEGACY
    private var typography = ReaderArabicTypography()
    private var arabicTypeface = android.graphics.Typeface.DEFAULT
    private val erasePaint = Paint().apply { isAntiAlias = false }
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val screenDensity = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(135, 25, 45, 65)
        style = Paint.Style.STROKE
        strokeWidth = screenDensity
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 24, 35)
        isSubpixelText = true
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    fun update(
        translated: List<TranslatedTextBlock>?, show: Boolean, opacity: Float, scale: Float,
        displayMode: ReaderTranslationMode = ReaderTranslationMode.LEGACY,
        textStyle: ReaderArabicTypography = ReaderArabicTypography(),
    ) {
        blocks = translated.orEmpty()
        mode = displayMode
        if (typography != textStyle) {
            typography = textStyle
            arabicTypeface = android.graphics.Typeface.create(
                textStyle.font.familyName,
                if (textStyle.bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL,
            )
        }
        enabled = show && blocks.isNotEmpty() && mode != ReaderTranslationMode.TRANSLATION_PANEL
        backgroundOpacity = safeArabicOverlayOpacity(opacity)
        fontScale = safeArabicOverlayFontScale(scale)
        visibility = if (enabled) VISIBLE else GONE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!enabled || blocks.isEmpty()) return
        val image = imageView() ?: return
        fill.alpha = (255f * backgroundOpacity).toInt().coerceIn(0, 255)
        val projected = blocks.mapNotNull { block ->
            if (block.arabic.isBlank()) null else getScreenRect(block, image)?.let { block to it }
        }
        val occupied = mutableListOf<SubtitleBounds>()
        if (mode != ReaderTranslationMode.LEGACY) occupied += projected.map { it.second.subtitleBounds() }
        for ((block, original) in projected) {
            if (mode != ReaderTranslationMode.LEGACY) {
                if (mode == ReaderTranslationMode.SMART_REPLACE) {
                    // Failed fits stay in the translation panel. Subtitle mode remains explicit.
                    if (!drawSafeInnerText(canvas, block, original) && !informedAboutPanel &&
                        canvas.clipBounds.intersects(original.left.toInt(), original.top.toInt(),
                            original.right.toInt(), original.bottom.toInt())) {
                        informedAboutPanel = true
                        post {
                            if (isShown && enabled && mode == ReaderTranslationMode.SMART_REPLACE) {
                                Toast.makeText(context, R.string.studio_unsafe_fit, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    continue
                }
                drawSubtitle(canvas, block, original, occupied, mode == ReaderTranslationMode.DUAL_LANGUAGE)
                continue
            }
            textPaint.color = Color.rgb(15, 24, 35)
            textPaint.typeface = android.graphics.Typeface.DEFAULT
            // OCR detects glyph bounds, not bubble contours. Pad conservatively rather than
            // covering an entire speech balloon (which may overlap drawings or another box).
            val box = RectF(original)
            if (box.width() < 10f || box.height() < 9f) continue
            val padding = min(7f * screenDensity, box.width() * 0.07f)
            val innerWidth = (box.width() - 2f * padding).toInt().coerceAtLeast(1)
            val innerHeight = (box.height() - 2f * padding).toInt().coerceAtLeast(1)
            val layout = fitArabic(block.arabic, innerWidth, innerHeight, box.height())
            val radius = min(12f * screenDensity, box.height() / 3f)
            val checkpoint = canvas.save()
            canvas.clipRect(box)
            canvas.drawRoundRect(box, radius, radius, fill)
            canvas.drawRoundRect(box, radius, radius, outline)
            // The text stays at the OCR position even when the user zooms and pans the page.
            val y = box.top + max(padding, (box.height() - layout.height) / 2f)
            canvas.translate(box.left + padding, y)
            layout.draw(canvas)
            canvas.restoreToCount(checkpoint)
        }
    }

    private fun drawSafeInnerText(canvas: Canvas, block: TranslatedTextBlock, box: RectF): Boolean {
        val ink = block.inkMask?.takeIf { block.bubbleDetected && it.spans.isNotEmpty() } ?: return false
        val area = ink.layoutRect(box)
        val usableWidth = area.width().toInt()
        val usableHeight = area.height().toInt()
        if (usableWidth < 12 || usableHeight < 12) return false
        textPaint.color = block.studioTextColor ?: studioContrast(ink.color)
        val text = fitText(block.arabic, usableWidth, usableHeight, false, block.studioFontScale ?: 1f, block) ?: return false
        val scaleX = box.width() / (block.right - block.left)
        val scaleY = box.height() / (block.bottom - block.top)
        if (!scaleX.isFinite() || !scaleY.isFinite()) return false
        // Check all spans before covering anything. The reader bitmap stays untouched.
        if (ink.spans.any { it.left < block.left || it.right > block.right ||
                it.top < block.top || it.bottom > block.bottom }
        ) return false
        val checkpoint = canvas.save()
        canvas.clipRect(box)
        for ((index, span) in ink.spans.withIndex()) {
            erasePaint.color = ink.spanColors?.getOrNull(index) ?: ink.color
            canvas.drawRect(
                box.left + (span.left - block.left) * scaleX,
                box.top + (span.top - block.top) * scaleY,
                box.left + (span.right - block.left) * scaleX,
                box.top + (span.bottom - block.top) * scaleY,
                erasePaint,
            )
        }
        canvas.translate(area.left, area.centerY() - text.height / 2f)
        text.draw(canvas)
        canvas.restoreToCount(checkpoint)
        return true
    }

    private fun drawSubtitle(
        canvas: Canvas, block: TranslatedTextBlock, anchor: RectF, occupied: MutableList<SubtitleBounds>, dual: Boolean,
    ) {
        val margin = 5f * screenDensity
        val padding = 6f * screenDensity
        val cardWidth = min(width - 2 * margin, max(116f * screenDensity, min(anchor.width(), 255f * screenDensity)))
        if (cardWidth <= 2 * padding) return
        val inner = (cardWidth - 2 * padding).toInt()
        val maxHeight = min(height * 0.24f, 116 * screenDensity)
        val contentHeight = (maxHeight - 2 * padding).toInt()
        if (contentHeight < 16 * scaledDensity) return
        val smartFallback = mode == ReaderTranslationMode.SMART_REPLACE
        // A nearby subtitle is outside the region whose paper color was verified.
        val verifiedPaper = if (smartFallback) null else {
            block.inkMask?.takeIf { block.bubbleDetected && it.spans.isNotEmpty() }?.color
        }
        val palette = typography.background.subtitlePalette(
            backgroundOpacity, verifiedPaper, preserveUnverifiedArtwork = smartFallback,
        )
        val source = if (dual && block.original.isNotBlank()) {
            fitText(block.original, inner, (contentHeight - margin).toInt() / 2, true) ?: return
        } else null
        val sourceSize = textPaint.textSize
        val remaining = contentHeight - (source?.let { (it.height + margin).toInt() } ?: 0)
        val arabic = fitText(block.arabic, inner, remaining, false) ?: return
        val arabicSize = textPaint.textSize
        val totalHeight = arabic.height + (source?.height ?: 0) + 2 * padding + if (source == null) 0f else margin
        val position = placeReaderSubtitle(
            anchor.subtitleBounds(), cardWidth, totalHeight, width.toFloat(), height.toFloat(), margin, occupied,
        ) ?: return
        occupied += position
        val card = RectF(position.left, position.top, position.right, position.bottom)
        val saved = canvas.save()
        palette.cardColor?.let {
            subtitlePaint.color = it
            canvas.drawRoundRect(card, padding, padding, subtitlePaint)
        }
        canvas.translate(card.left + padding, card.top + padding)
        if (source != null) {
            textPaint.textSize = sourceSize
            textPaint.typeface = android.graphics.Typeface.DEFAULT
            drawSubtitleText(canvas, source, palette.originalColor, palette.haloColor)
            canvas.translate(0f, source.height + margin)
        }
        textPaint.textSize = arabicSize
        textPaint.typeface = arabicTypeface
        drawSubtitleText(canvas, arabic, palette.arabicColor, palette.haloColor)
        canvas.restoreToCount(saved)
    }

    private fun drawSubtitleText(canvas: Canvas, text: StaticLayout, color: Int, halo: Int?) {
        if (halo != null) {
            // Keep transparent subtitles readable over both light and dark artwork without painting a plate.
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = 1.6f * screenDensity
            textPaint.strokeJoin = Paint.Join.ROUND
            textPaint.color = halo
            text.draw(canvas)
        }
        textPaint.style = Paint.Style.FILL
        textPaint.color = color
        text.draw(canvas)
    }

    private fun fitText(text: String, width: Int, height: Int, source: Boolean, localScale: Float = 1f, block: TranslatedTextBlock? = null): StaticLayout? {
        if (width < 1 || height < 1 || text.isEmpty()) return null
        textPaint.typeface = when {
            source -> android.graphics.Typeface.DEFAULT
            block?.studioSerif != null -> studioTypeface(block.studioSerif, typography.bold)
            else -> arabicTypeface
        }
        val smallest = (if (source) 10f else 7f) * scaledDensity
        var size = (if (source) 14f else 21f) * scaledDensity * fontScale * localScale.coerceIn(.6f, 1.8f)
        size = size.coerceAtLeast(smallest)
        while (true) {
            textPaint.textSize = size
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, width)
                .setAlignment(if ((block?.studioRightAligned ?: typography.rightAligned) && !source) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(if (source) TextDirectionHeuristics.FIRSTSTRONG_LTR else TextDirectionHeuristics.RTL)
                .setLineSpacing(0f, if (source) 1f else typography.lineMultiplier)
                .setIncludePad(false)
                .build()
            if (layout.height <= height && (0 until layout.lineCount).all { layout.getLineWidth(it) <= width }) return layout
            if (size <= smallest) return null
            size = (size * .86f).coerceAtLeast(smallest)
        }
    }

    /** Find the largest readable size that fits. Ellipsis is a last resort; full text stays
     * available from the existing "ترجمة الصفحة الحالية" action, never from changed artwork. */
    private fun fitArabic(arabic: String, width: Int, height: Int, boxHeight: Float): StaticLayout {
        val minimumSize = 7.5f * scaledDensity
        var size = min(29f * scaledDensity * fontScale, max(minimumSize, boxHeight / 2.8f))
        while (size >= minimumSize) {
            textPaint.textSize = size
            val layout = StaticLayout.Builder.obtain(arabic, 0, arabic.length, textPaint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.RTL)
                .setIncludePad(false)
                .setMaxLines(40)
                .build()
            if (layout.height <= height) return layout
            size *= 0.88f
        }
        textPaint.textSize = minimumSize
        val allowedLines = (height / textPaint.fontSpacing).toInt().coerceAtLeast(1)
        return StaticLayout.Builder.obtain(arabic, 0, arabic.length, textPaint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .setMaxLines(allowedLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    private fun getScreenRect(block: TranslatedTextBlock, image: View): RectF? {
        val normalized = normalizedBubbleRect(block.left, block.top, block.right, block.bottom)
            ?: return null
        // Keep a nearby speech balloon's OCR glyphs completely unobscured.
        val neighbors = blocks.asSequence().filter { it !== block }.mapNotNull {
            normalizedBubbleRect(it.left, it.top, it.right, it.bottom)
        }.toList()
        val region = if (block.bubbleDetected) normalized else safeOcrPlateRegion(normalized, neighbors)
        val result = when (image) {
            is SubsamplingScaleImageView -> {
                if (!image.isReady || image.sWidth <= 0 || image.sHeight <= 0) return null
                val a = image.sourceToViewCoord(PointF(region.left * image.sWidth, region.top * image.sHeight))
                    ?: return null
                val b = image.sourceToViewCoord(PointF(region.right * image.sWidth, region.bottom * image.sHeight))
                    ?: return null
                RectF(a.x, a.y, b.x, b.y)
            }
            is ImageView -> {
                val drawable = image.drawable ?: return null
                val w = drawable.intrinsicWidth.toFloat()
                val h = drawable.intrinsicHeight.toFloat()
                if (w <= 0f || h <= 0f) return null
                RectF(region.left * w, region.top * h, region.right * w, region.bottom * h).apply {
                    image.imageMatrix.mapRect(this)
                }
            }
            else -> return null
        }
        // Both views share the ReaderPageImageView frame, but their bounds can differ in webtoon.
        result.offset(image.left.toFloat() - left, image.top.toFloat() - top)
        if (!result.left.isFinite() || !result.right.isFinite() || result.width() <= 0f || result.height() <= 0f) return null
        if (!RectF.intersects(result, RectF(0f, 0f, width.toFloat(), height.toFloat()))) return null
        return result
    }
}

private fun RectF.subtitleBounds() = SubtitleBounds(left, top, right, bottom)
