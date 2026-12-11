package eu.kanade.tachiyomi.ui.reader.model

internal fun readerResumePosition(requestedPage: Int, pageCount: Int): Int? =
    if (pageCount <= 0) null else requestedPage.coerceIn(0, pageCount - 1)
