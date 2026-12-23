package eu.kanade.tachiyomi.ui.reader.translation

import kotlin.math.max
import kotlin.math.min

/** Page-normalized, non-destructive editor state. Never stores or changes source image pixels. */
internal data class StudioBubbleDraft(
    val bounds: NormalizedBubbleRect,
    val spans: List<NormalizedBubbleRect> = emptyList(),
    val fillColor: Int = -1,
    val textColor: Int? = null,
    val fontScale: Float = 1f,
    val maskEdited: Boolean = false,
    val sourceOverride: String? = null,
    val serif: Boolean? = null,
    val rightAligned: Boolean? = null,
) {
    fun withBounds(value: NormalizedBubbleRect): StudioBubbleDraft =
        copy(bounds = value, spans = spans.mapNotNull { studioClip(it, value) })

    fun paint(span: NormalizedBubbleRect): StudioBubbleDraft {
        val clipped = studioClip(span, bounds) ?: return this
        if (spans.lastOrNull() == clipped || spans.size >= STUDIO_MAX_PAINT_SPANS) return this
        return copy(spans = spans + clipped, maskEdited = true)
    }

    /** Cut brush coverage out of the overlay, leaving the source untouched. */
    fun restore(brush: NormalizedBubbleRect): StudioBubbleDraft {
        val remaining = buildList<NormalizedBubbleRect> {
            for (span in spans) {
                val cut = studioClip(span, brush)
                if (cut == null) {
                    add(span)
                    continue
                }
                normalizedBubbleRect(span.left, span.top, span.right, cut.top)?.let { add(it) }
                normalizedBubbleRect(span.left, cut.bottom, span.right, span.bottom)?.let { add(it) }
                normalizedBubbleRect(span.left, cut.top, cut.left, cut.bottom)?.let { add(it) }
                normalizedBubbleRect(cut.right, cut.top, span.right, cut.bottom)?.let { add(it) }
            }
        }
        if (remaining.size > STUDIO_MAX_PAINT_SPANS || remaining == spans) return this
        return copy(spans = remaining, maskEdited = true)
    }

    fun toBlock(original: TranslatedTextBlock): TranslatedTextBlock {
        val retained = original.inkMask?.takeIf { mask ->
            mask.spans.all { studioClip(it, bounds) == it }
        }
        val mask = if (maskEdited) {
            spans.takeIf { it.isNotEmpty() }?.let { TranslationInkMask(fillColor, it) }
        } else if (bounds == NormalizedBubbleRect(original.left, original.top, original.right, original.bottom)) {
            retained
        } else retained?.copy(textArea = null)
        return original.copy(
            original = sourceOverride ?: original.original,
            left = bounds.left, top = bounds.top, right = bounds.right, bottom = bounds.bottom,
            bubbleDetected = original.bubbleDetected || mask != null,
            studioSerif = serif, studioRightAligned = rightAligned,
            inkMask = mask, studioTextColor = textColor, studioFontScale = fontScale.coerceIn(.6f, 1.8f),
        )
    }
}

internal const val STUDIO_MAX_PAINT_SPANS = 192

internal fun studioClip(a: NormalizedBubbleRect, b: NormalizedBubbleRect): NormalizedBubbleRect? =
    normalizedBubbleRect(max(a.left, b.left), max(a.top, b.top), min(a.right, b.right), min(a.bottom, b.bottom))

internal fun studioContrast(background: Int): Int {
    val r = background ushr 16 and 255
    val g = background ushr 8 and 255
    val b = background and 255
    return if ((r * 299 + g * 587 + b * 114) >= 145_000) 0xff111820.toInt() else -1
}

/** Bounded undo/redo of user edits; one drag/brush gesture is one undo action. */
internal class StudioEditHistory(initial: StudioBubbleDraft) {
    var current = initial
        private set
    private val undo = ArrayDeque<StudioBubbleDraft>()
    private val redo = ArrayDeque<StudioBubbleDraft>()
    fun checkpoint() {
        if (undo.size == 24) undo.removeFirst()
        undo.addLast(current)
        redo.clear()
    }
    fun update(value: StudioBubbleDraft) { current = value }
    fun undo(): Boolean {
        val prior = undo.removeLastOrNull() ?: return false
        redo.addLast(current)
        current = prior
        return true
    }
    fun redo(): Boolean {
        val next = redo.removeLastOrNull() ?: return false
        undo.addLast(current)
        current = next
        return true
    }
}
