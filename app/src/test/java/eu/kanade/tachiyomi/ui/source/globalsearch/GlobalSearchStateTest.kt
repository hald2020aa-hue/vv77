package eu.kanade.tachiyomi.ui.source.globalsearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalSearchStateTest {
    @Test
    fun aRetryOrNewSearchCannotReceiveAnOldSourceResponse() {
        val gate = GlobalSearchRequestGate()
        val old = gate.begin()
        assertTrue(gate.accepts(old))
        val current = gate.begin()
        assertFalse(gate.accepts(old))
        assertTrue(gate.accepts(current))
    }

    @Test
    fun resultsOnlyDistinguishesFailureEmptyAndNoSources() {
        assertEquals(GlobalSearchEmptyState.NO_SOURCES, globalSearchEmptyState(true, 0, 0, 0, 0, true))
        assertEquals(GlobalSearchEmptyState.SEARCH_FAILED, globalSearchEmptyState(true, 2, 0, 0, 1, true))
        assertEquals(GlobalSearchEmptyState.NO_RESULTS, globalSearchEmptyState(true, 2, 0, 0, 0, true))
    }

    @Test
    fun avoidsCoveringLoadingSuccessfulOrVisibleErrorRows() {
        assertEquals(GlobalSearchEmptyState.HIDDEN, globalSearchEmptyState(true, 2, 1, 0, 1, true))
        assertEquals(GlobalSearchEmptyState.HIDDEN, globalSearchEmptyState(true, 2, 0, 1, 1, true))
        assertEquals(GlobalSearchEmptyState.HIDDEN, globalSearchEmptyState(true, 2, 0, 0, 1, false))
        assertEquals(GlobalSearchEmptyState.HIDDEN, globalSearchEmptyState(false, 0, 0, 0, 0, true))
    }
}
