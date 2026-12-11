package eu.kanade.tachiyomi.data.download

/** Downloader-owned names; a split page has one base page and numbered segments. */
internal object ChapterDownloadIntegrity {
    private val COMPLETE_PAGE = Regex("([0-9]{3,})(?:__([0-9]{3,}))?\\.([a-zA-Z0-9]{2,10})")

    fun pageNumber(name: String): Int? {
        val parts = COMPLETE_PAGE.matchEntire(name) ?: return null
        if (parts.groupValues[3].equals("tmp", ignoreCase = true)) return null
        val fragment = parts.groupValues[2]
        if (fragment.isNotEmpty() && fragment.toIntOrNull() != 1) return null
        return parts.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
    }

    fun completeSet(expected: Int, ready: Int, files: List<Pair<String, Long>>): Boolean {
        if (expected <= 0 || expected != ready) return false
        val pageFiles = files.mapNotNull { (name, length) -> pageNumber(name)?.let { it to length } }
        return pageFiles.size == expected && pageFiles.all { (index, bytes) -> index in 1..expected && bytes > 0 } &&
            pageFiles.map { it.first }.toSet().size == expected
    }

    /** Do not retry authorization, permanent missing images or throttled sources in a tight loop. */
    fun retryableHttp(status: Int): Boolean = status == 408 || status in 500..599

    fun completeTransfer(expectedBytes: Long, actualBytes: Long): Boolean =
        actualBytes > 0L && (expectedBytes < 0L || expectedBytes == actualBytes)
}
