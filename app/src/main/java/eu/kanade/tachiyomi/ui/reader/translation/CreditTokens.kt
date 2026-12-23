package eu.kanade.tachiyomi.ui.reader.translation

import java.util.Locale

private val domain = Regex("^(?:https?://)?(?:www\\.)?[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9][a-z0-9-]*)*\\.(?:com|net|org|io|co|to|me|xyz|gg|site|info|app)(?:/[^\\s]*)?$")

internal fun isNonDialogueCredit(text: String): Boolean {
    val clean = cleanOcrDialogue(text).trim().lowercase(Locale.ROOT)
    if (clean.isEmpty()) return true
    // A complete domain/URL is a credit, not a spoken line. Never remove sentences that mention a domain.
    val joined = clean.replace(Regex("\\s*\\.\\s*"), ".")
    return domain
        .matches(joined)
}

/** Preserve source token positions so a split host has its own protected pixel bounds. */
internal fun creditTokens(tokens: List<String>): List<IntRange> = buildList {
    var i = 0
    while (i < tokens.size) {
        val end = (minOf(i + 4, tokens.lastIndex) downTo i).firstOrNull { j ->
            (i until j).all { tokens[it].endsWith('.') || tokens[it + 1].startsWith('.') } &&
                isNonDialogueCredit(tokens.subList(i, j + 1).joinToString(""))
        }
        if (end == null) {
            i++
        } else {
            add(i..end)
            i = end + 1
        }
    }
}
