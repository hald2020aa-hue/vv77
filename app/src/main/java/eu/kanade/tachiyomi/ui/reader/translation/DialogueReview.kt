package eu.kanade.tachiyomi.ui.reader.translation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Sparse overrides only. Page indices survive batching, omissions and provider reordering. */
internal suspend fun reviewDialogue(
    language: String, previous: List<String>, sources: List<String>, provider: StudioContextTranslator,
): Map<Int, String> {
    val accepted = mutableMapOf<Int, String>()
    val history = ArrayDeque(previous.takeLast(8).filter { it.length <= 1000 })
    withTimeoutOrNull(20_000L) {
        var next = 0
        while (next < sources.size) {
            val batch = mutableListOf<StudioDialogue>()
            var chars = 0
            while (next < sources.size && batch.size < 60) {
                val source = sources[next]
                if (source.isBlank() || source.length > 12_000) {
                    next++
                    continue
                }
                if (chars + source.length > 12_000) break
                batch += StudioDialogue(next++, source)
                chars += source.length
            }
            if (batch.isEmpty()) break
            val rows = try {
                if (!provider.isEnabled()) break
                provider.translateToArabic(StudioContextRequest(language, history.toList(), batch))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val byId = rows.groupBy { it.id }
            for (item in batch) {
                if (item.original.length <= 1000) {
                    history.addLast(item.original)
                    if (history.size > 8) history.removeFirst()
                }
                val row = byId[item.id]?.singleOrNull() ?: continue
                val valid = validateStudioContextResults(listOf(item), listOf(row)) ?: continue
                accepted.putAll(valid)
            }
        }
    }
    return accepted
}
