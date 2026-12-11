package eu.kanade.tachiyomi.ui.source.globalsearch

import java.util.concurrent.atomic.AtomicLong

/** A cancelled source is not necessarily cooperative. Do not publish its result into a newer search. */
internal class GlobalSearchRequestGate {
    private val current = AtomicLong()
    fun begin(): Long = current.incrementAndGet()
    fun accepts(id: Long): Boolean = current.get() == id
}

internal enum class GlobalSearchEmptyState {
    HIDDEN,
    NO_SOURCES,
    NO_RESULTS,
    SEARCH_FAILED,
}

internal fun globalSearchEmptyState(
    started: Boolean,
    sourceCount: Int,
    loadingCount: Int,
    resultCount: Int,
    failureCount: Int,
    resultsOnly: Boolean,
): GlobalSearchEmptyState = when {
    !started || loadingCount > 0 || resultCount > 0 -> GlobalSearchEmptyState.HIDDEN
    sourceCount == 0 -> GlobalSearchEmptyState.NO_SOURCES
    !resultsOnly -> GlobalSearchEmptyState.HIDDEN // Unfiltered mode shows status on each source row.
    failureCount > 0 -> GlobalSearchEmptyState.SEARCH_FAILED
    else -> GlobalSearchEmptyState.NO_RESULTS
}
