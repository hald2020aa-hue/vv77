package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min

/** A preview is bounded to four million pixels. Source streams are reopened, never rewritten. */
internal suspend fun decodeStudioPreview(open: () -> InputStream): Bitmap {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, size) }
    require(size.outWidth > 0 && size.outHeight > 0) { "Unsupported page image" }
    var sample = 1
    while (size.outWidth.toLong() / sample * (size.outHeight.toLong() / sample) > 4_000_000L ||
        max(size.outWidth, size.outHeight) / sample > 12_000) sample *= 2
    currentCoroutineContext().ensureActive()
    return open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        ?: error("Unable to decode page")
}

internal class StudioBubbleEditorDialog(
    private val context: Context,
    private val bitmap: Bitmap,
    private val original: String,
    private val initialText: String,
    private val initial: StudioBubbleDraft,
    private val existing: Boolean,
    private val onRetranslate: (String, (String?) -> Unit) -> Unit,
    private val onCommit: (String, String?, StudioBubbleDraft, (Boolean) -> Unit) -> Unit,
) {
    fun show() {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (12 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        val history = StudioEditHistory(initial)
        val preview = StudioEditorCanvas(context, bitmap, history)
        val dp = context.resources.displayMetrics.density
        val originalInput = EditText(context).apply {
            setHint(R.string.studio_original_text)
            setText(original)
            filters = arrayOf(android.text.InputFilter.LengthFilter(8000))
            minLines = 1
            maxLines = 3
        }
        val arabic = EditText(context).apply {
            setHint(R.string.studio_arabic_text)
            textDirection = View.TEXT_DIRECTION_RTL
            setText(initialText)
            minLines = 2
            maxLines = 5
            filters = arrayOf(android.text.InputFilter.LengthFilter(8000))
        }
        preview.arabic = initialText
        content.addView(preview, LinearLayout.LayoutParams(-1, (320 * dp).toInt()))
        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun row() = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; content.addView(this) }
        fun button(parent: LinearLayout, id: Int, action: () -> Unit) {
            parent.addView(Button(context).apply {
                setText(id)
                textSize = 12f
                minimumWidth = 0
                setPadding(0, 0, 0, 0)
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.addView(TextView(context).apply { setText(R.string.studio_editor_help) })
        content.addView(controls)
        button(controls, R.string.studio_bounds) { preview.mode = 0; preview.invalidate() }
        button(controls, R.string.studio_brush) { preview.mode = 1; preview.invalidate() }
        button(controls, R.string.studio_pick_color) { preview.mode = 2; preview.invalidate() }
        val tools = row()
        button(tools, R.string.studio_restore_brush) { preview.mode = 3; preview.invalidate() }
        button(tools, R.string.studio_undo) { history.undo(); preview.invalidate() }
        button(tools, R.string.studio_redo) { history.redo(); preview.invalidate() }
        button(tools, R.string.studio_clear_mask) { history.checkpoint(); history.update(history.current.copy(spans = emptyList(), maskEdited = true)); preview.invalidate() }
        val style = row()
        fun choose(title: Int, first: Int, second: Int, applyChoice: (Boolean?) -> Unit) {
            val choices = arrayOf(R.string.studio_auto, first, second).map { context.getString(it) }
            AlertDialog.Builder(context).setTitle(title).setItems(choices.toTypedArray()) { _, index ->
                history.checkpoint()
                applyChoice(if (index == 0) null else index == 2)
                preview.invalidate()
            }.show()
        }
        button(style, R.string.studio_font) {
            choose(R.string.studio_font, R.string.studio_sans, R.string.studio_serif) {
                history.update(history.current.copy(serif = it))
            }
        }
        button(style, R.string.studio_alignment) {
            choose(R.string.studio_alignment, R.string.studio_center, R.string.vnext_typography_right) {
                history.update(history.current.copy(rightAligned = it))
            }
        }
        val more = row()
        button(more, R.string.studio_zoom) { preview.toggleZoom() }
        button(more, R.string.studio_before_after) { preview.showEdits = !preview.showEdits; preview.invalidate() }
        button(more, R.string.studio_text_color) {
            AlertDialog.Builder(context).setTitle(R.string.studio_text_color)
                .setItems(arrayOf(context.getString(R.string.studio_auto), context.getString(R.string.studio_black), context.getString(R.string.studio_white))) { _, choice ->
                    history.checkpoint()
                    history.update(history.current.copy(textColor = when (choice) { 1 -> Color.BLACK; 2 -> Color.WHITE; else -> null }))
                    preview.invalidate()
                }.show()
        }
        content.addView(TextView(context).apply { setText(R.string.studio_font_scale) })
        content.addView(SeekBar(context).apply {
            max = 120
            progress = ((initial.fontScale - .6f) * 100).toInt().coerceIn(0, 120)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) { history.checkpoint() }
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) { history.update(history.current.copy(fontScale = .6f + progress / 100f)); preview.invalidate() }
                }
            })
        })
        content.addView(originalInput)
        content.addView(Button(context).apply {
            setText(R.string.studio_retranslate)
            setOnClickListener {
                val corrected = originalInput.text.toString().trim()
                if (corrected.isBlank()) { originalInput.error = context.getString(R.string.vnext_translation_required); return@setOnClickListener }
                isEnabled = false
                onRetranslate(corrected) { translated ->
                    isEnabled = true
                    if (translated.isNullOrBlank()) originalInput.error = context.getString(R.string.studio_retranslate_failed)
                    else arabic.setText(translated)
                }
            }
        })
        content.addView(arabic)
        arabic.doAfterTextChanged { preview.arabic = it?.toString().orEmpty(); preview.invalidate() }
        val scroll = ScrollView(context).apply { addView(content) }
        val builder = AlertDialog.Builder(context)
            .setTitle(R.string.studio_editor)
            .setView(scroll)
            .setPositiveButton(R.string.vnext_translation_save, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (existing) builder.setNeutralButton(R.string.vnext_translation_restore, null)
        val dialog = builder.create()
        dialog.setOnDismissListener { bitmap.recycle() }
        dialog.show()
        fun save(text: String?) {
            val positive = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            val neutral = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)
            positive.isEnabled = false
            neutral?.isEnabled = false
            val editedSource = originalInput.text.toString().trim()
            val finalDraft = history.current.copy(sourceOverride = editedSource.takeIf { it.isNotBlank() })
            onCommit(editedSource, text, finalDraft) callback@{ success ->
                if (!dialog.isShowing) return@callback
                if (success) dialog.dismiss() else {
                    arabic.error = context.getString(R.string.vnext_translation_save_failed)
                    positive.isEnabled = true
                    neutral?.isEnabled = true
                }
            }
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val value = arabic.text.toString().trim()
            if (value.isBlank()) arabic.error = context.getString(R.string.vnext_translation_required) else save(value)
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener { save(null) }
    }
}

private class StudioEditorCanvas(
    context: Context, private val bitmap: Bitmap, private val history: StudioEditHistory,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var viewport = NormalizedBubbleRect(0f, 0f, 1f, 1f)
    private val dest = RectF()
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    var mode = 0
    var arabic = ""
    var showEdits = true
    init { contentDescription = context.getString(R.string.studio_editor_help); isClickable = true }

    fun toggleZoom() {
        viewport = if (viewport != NormalizedBubbleRect(0f, 0f, 1f, 1f)) NormalizedBubbleRect(0f, 0f, 1f, 1f) else {
            val b = history.current.bounds
            normalizedBubbleRect(b.left - .04f, b.top - .04f, b.right + .04f, b.bottom + .04f)
                ?: NormalizedBubbleRect(0f, 0f, 1f, 1f)
        }
        invalidate()
    }

    private fun screen(rect: NormalizedBubbleRect): RectF = RectF(
        dest.left + (rect.left - viewport.left) / (viewport.right - viewport.left) * dest.width(),
        dest.top + (rect.top - viewport.top) / (viewport.bottom - viewport.top) * dest.height(),
        dest.left + (rect.right - viewport.left) / (viewport.right - viewport.left) * dest.width(),
        dest.top + (rect.bottom - viewport.top) / (viewport.bottom - viewport.top) * dest.height(),
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bitmap.isRecycled || width < 1 || height < 1) return
        val src = Rect((viewport.left * bitmap.width).toInt(), (viewport.top * bitmap.height).toInt(),
            (viewport.right * bitmap.width).toInt().coerceAtLeast(1), (viewport.bottom * bitmap.height).toInt().coerceAtLeast(1))
        if (src.width() < 1 || src.height() < 1) return
        val scale = min(width.toFloat() / src.width(), height.toFloat() / src.height())
        val w = src.width() * scale
        val h = src.height() * scale
        dest.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawBitmap(bitmap, src, dest, paint)
        val checkpoint = canvas.save()
        canvas.clipRect(dest)
        val draft = history.current
        val region = screen(draft.bounds)
        if (showEdits) {
            if (draft.spans.isNotEmpty() && arabic.isNotBlank() && region.width() > 16 && region.height() > 16) {
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = draft.textColor ?: studioContrast(draft.fillColor) }
                tp.typeface = studioTypeface(draft.serif)
                val inner = (region.width() * .85f).toInt().coerceAtLeast(1)
                var size = (region.height() * .32f * draft.fontScale).coerceIn(8f, 64f)
                while (size >= 8f) {
                    tp.textSize = size
                    val layout = StaticLayout.Builder.obtain(arabic, 0, arabic.length, tp, inner)
                        .setAlignment(studioAlignment(draft.rightAligned)).setTextDirection(TextDirectionHeuristics.RTL).setIncludePad(false).build()
                    if (layout.height <= region.height() * .9f &&
                        (0 until layout.lineCount).all { layout.getLineWidth(it) <= inner }) {
                        paint.color = draft.fillColor
                        draft.spans.forEach { canvas.drawRect(screen(it), paint) }
                        val guard = canvas.save()
                        canvas.clipRect(region)
                        canvas.translate(region.left + (region.width() - inner) / 2, region.top + (region.height() - layout.height) / 2)
                        layout.draw(canvas)
                        canvas.restoreToCount(guard)
                        break
                    }
                    size *= .85f
                }
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * resources.displayMetrics.density
            paint.color = Color.CYAN
            canvas.drawRect(region, paint)
            paint.style = Paint.Style.FILL
        }
        canvas.restoreToCount(checkpoint)
    }

    override fun performClick(): Boolean = super.performClick()
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (dest.isEmpty || bitmap.isRecycled) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !dest.contains(event.x, event.y)) return false
        val x = viewport.left + ((event.x - dest.left) / dest.width()).coerceIn(0f, 1f) * (viewport.right - viewport.left)
        val y = viewport.top + ((event.y - dest.top) / dest.height()).coerceIn(0f, 1f) * (viewport.bottom - viewport.top)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                history.checkpoint()
                downX = x; downY = y; lastX = x; lastY = y
                if (mode == 2) {
                    val px = (x * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                    val py = (y * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                    history.update(history.current.copy(fillColor = bitmap.getPixel(px, py) or 0xff000000.toInt(), maskEdited = true))
                } else if (mode == 1 || mode == 3) paintBetween(x, y, x, y)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (mode == 0) {
                    normalizedBubbleRect(min(x, downX), min(y, downY), max(x, downX), max(y, downY))
                        ?.takeIf { it.right - it.left >= .006f && it.bottom - it.top >= .006f }
                        ?.let { history.update(history.current.withBounds(it)) }
                } else if (mode == 1 || mode == 3) {
                    paintBetween(lastX, lastY, x, y)
                    lastX = x; lastY = y
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) { parent?.requestDisallowInterceptTouchEvent(false); performClick() }
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
            else -> return true
        }
        invalidate()
        return true
    }

    private fun paintBetween(x1: Float, y1: Float, x2: Float, y2: Float) {
        val radius = 7f * resources.displayMetrics.density
        val rx = radius / dest.width() * (viewport.right - viewport.left)
        val ry = radius / dest.height() * (viewport.bottom - viewport.top)
        val steps = max(1, max(kotlin.math.abs(x2-x1)/rx, kotlin.math.abs(y2-y1)/ry).toInt()).coerceAtMost(32)
        var draft = history.current
        for (i in 0..steps) {
            val x = x1 + (x2-x1)*i/steps
            val y = y1 + (y2-y1)*i/steps
            normalizedBubbleRect(x-rx, y-ry, x+rx, y+ry)?.let { draft = if (mode == 3) draft.restore(it) else draft.paint(it) }
        }
        history.update(draft)
    }
}
