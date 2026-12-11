package eu.kanade.tachiyomi.ui.reader.translation

/** The scan owns one reference; every native OCR task owns one until completion. */
internal class OcrInputLifetime(private val dispose: () -> Unit) {
    private var references = 1

    @Synchronized
    fun retain() {
        check(references > 0)
        references++
    }

    fun release() {
        val lastReference = synchronized(this) {
            check(references > 0)
            --references == 0
        }
        if (lastReference) dispose()
    }
}
