package eu.kanade.tachiyomi.ui.reader.translation

import android.graphics.RectF

/** Both live viewing and CBZ rendering use the same verified interior. */
internal fun TranslationInkMask.layoutRect(box: RectF): RectF {
    val area = textArea ?: return RectF(box).apply { inset(width() * .15f, height() * .13f) }
    return RectF(
        box.left + area.left * box.width(), box.top + area.top * box.height(),
        box.left + area.right * box.width(), box.top + area.bottom * box.height(),
    ).apply { inset(width() * .04f, height() * .04f) }
}

internal fun studioTypeface(serif: Boolean?, bold: Boolean = false): android.graphics.Typeface =
    android.graphics.Typeface.create(
        if (serif == true) "serif" else "sans-serif",
        if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL,
    )

internal fun studioAlignment(right: Boolean?) =
    if (right == true) android.text.Layout.Alignment.ALIGN_NORMAL else android.text.Layout.Alignment.ALIGN_CENTER
