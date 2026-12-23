package eu.kanade.tachiyomi.ui.reader.translation

/** A retry may reuse text, never a stale pixel mask. Require the same page, language
 * (checked by the caller), complete source and unique location, even for repeated lines.
 */
internal class Recovery(previous: TranslatedReaderPage?) {
    private val entries = previous?.blocks.orEmpty().filter { it.arabic.isNotBlank() }.groupBy { it.original }
    private val used = mutableSetOf<TranslatedTextBlock>()

    fun take(source: String, rect: NormalizedOcrRect): String? {
        val bounds = NormalizedBubbleRect(rect.left, rect.top, rect.right, rect.bottom)
        val block = entries[source]?.singleOrNull {
            val prior = NormalizedBubbleRect(it.left, it.top, it.right, it.bottom)
            val overlap = bubbleIntersection(bounds, prior)
            overlap > 0f && overlap >= .9f * (bubbleArea(bounds) + bubbleArea(prior) - overlap)
        } ?: return null
        return block.arabic.takeIf { used.add(block) }
    }
}
