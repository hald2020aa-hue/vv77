package eu.kanade.tachiyomi.ui.reader.translation

import java.text.Normalizer
import java.util.Locale

data class ReaderGlossaryEntry(val source: String, val machineArabic: String, val preferredArabic: String)

internal fun glossaryKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC).trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

private fun isEastAsian(c: Char): Boolean =
    c in '\u3040'..'\u30ff' || c in '\u3400'..'\u9fff' || c in '\uac00'..'\ud7af'

private fun boundedTerm(text: String): Regex =
    Regex("(?<![\\p{L}\\p{M}\\p{N}])" + Regex.escape(text) + "(?![\\p{L}\\p{M}\\p{N}])")

/** Prepared once per source/load. Exact fragments may be replaced directly; within a
 * sentence only replace a machine-rendered term the user explicitly provided and
 * only when the corresponding source phrase occurs in this dialogue. */
internal class PreparedReaderGlossary(entries: List<ReaderGlossaryEntry>) {
    private val exact = entries.associateBy { glossaryKey(it.source) }
    private val candidates = exact.entries.map { (source, entry) ->
        Triple(source, if (source.any(::isEastAsian)) null else boundedTerm(source), entry)
    }

    fun apply(original: String, machineArabic: String): String {
        val normalized = glossaryKey(original)
        exact[normalized]?.let { return it.preferredArabic }
        val variants = linkedMapOf<String, String>()
        for ((source, pattern, entry) in candidates) {
            if (entry.machineArabic.isBlank()) continue
            if (!(pattern?.containsMatchIn(normalized) ?: normalized.contains(source))) continue
            val previous = variants[entry.machineArabic]
            if (previous == null) variants[entry.machineArabic] = entry.preferredArabic
            else if (previous != entry.preferredArabic) variants[entry.machineArabic] = ""
        }
        val clean = variants.filterValues { it.isNotEmpty() }
        if (clean.isEmpty()) return machineArabic
        val words = clean.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val pattern = Regex("(?<![\\p{L}\\p{M}\\p{N}])(?:$words)(?![\\p{L}\\p{M}\\p{N}])")
        return pattern.replace(machineArabic) { clean[it.value] ?: it.value }
    }
}
