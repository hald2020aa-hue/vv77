package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatImageButton

/** Keeps the normal click/long-click lifecycle until drag exceeds the platform touch slop. */
internal class ReaderTranslateButton(context: Context) : AppCompatImageButton(context) {
    var onMove: ((Float, Float) -> Unit)? = null
    var onDragFinished: (() -> Unit)? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private var interrupted = false

    init {
        background = GradientDrawable(
            GradientDrawable.Orientation.BL_TR,
            intArrayOf(Color.rgb(92, 30, 174), Color.rgb(0, 105, 143)),
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke((resources.displayMetrics.density * 1.5f).toInt().coerceAtLeast(1), Color.rgb(128, 224, 255))
        }
        setColorFilter(Color.WHITE)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                downX = event.rawX
                downY = event.rawY
                startX = x
                startY = y
                dragging = false
                interrupted = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!dragging && !interrupted) cancelDefaultGesture(event)
                if (dragging) onDragFinished?.invoke()
                dragging = false
                interrupted = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (interrupted || event.getPointerId(0) != pointerId) return true
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && dx * dx + dy * dy > touchSlop.toFloat() * touchSlop) {
                    cancelDefaultGesture(event)
                    dragging = true
                }
                if (dragging) {
                    onMove?.invoke(startX + dx, startY + dy)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                pointerId = -1
                if (dragging || interrupted) {
                    if (dragging) onDragFinished?.invoke()
                    dragging = false
                    interrupted = false
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    private fun cancelDefaultGesture(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.onTouchEvent(cancel)
        cancel.recycle()
    }
}
