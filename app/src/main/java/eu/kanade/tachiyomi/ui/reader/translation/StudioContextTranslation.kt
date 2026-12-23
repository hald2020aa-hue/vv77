package eu.kanade.tachiyomi.ui.reader.translation

/** Optional provider supplied only by an explicitly opted-in caller.
 * Transmits no images, paths, account IDs or device data through this interface.
 * A provider must implement its own consent, credential storage, and direct-to-Arabic backend.
 * The bundled default is the existing on-device model; no remote calls are enabled by default.
 */
fun interface StudioContextTranslator {
    fun isEnabled(): Boolean = true
    suspend fun translateToArabic(request: StudioContextRequest): List<StudioContextResult>
}

data class StudioContextRequest(
    val sourceLanguage: String,
    val precedingDialogue: List<String>,
    val dialogue: List<StudioDialogue>,
)

data class StudioDialogue(val id: Int, val original: String)
data class StudioContextResult(val id: Int, val arabic: String)

/** Return null for missing, duplicated, hallucinated IDs, empty text or obviously non-Arabic output. */
internal fun validateStudioContextResults(
    requested: List<StudioDialogue>, response: List<StudioContextResult>,
): Map<Int, String>? {
    if (requested.isEmpty() || response.size != requested.size) return null
    val expected = requested.map { it.id }.toSet()
    if (expected.size != requested.size || response.map { it.id }.toSet() != expected ||
        response.map { it.id }.distinct().size != response.size) return null
    if (response.any { it.arabic.isBlank() || it.arabic.length > 4000 ||
            it.arabic.none { c -> c.code in 0x0600..0x06ff && c.isLetter() } }) return null
    return response.associate { it.id to it.arabic.trim() }
}
