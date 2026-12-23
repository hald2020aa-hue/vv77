package eu.kanade.tachiyomi.data.download

import android.content.Context
import java.security.MessageDigest
import java.io.InputStream

/** Receipt storage is app-private. Never store source URLs, authentication tokens, or credentials. */
internal class ChapterPageResume(context: Context, destination: String, chapterKey: String) {
    private val prefs = context.getSharedPreferences("ai_studio_page_receipts_v1", Context.MODE_PRIVATE)
    private val prefix = digestText("$destination\u0000$chapterKey") + ":"

    fun matches(pageNumber: Int, identity: String, files: Map<String, String>): Boolean =
        files.isNotEmpty() && prefs.getString(prefix + pageNumber, null) == receipt(identity, files)

    fun remember(pageNumber: Int, identity: String, files: Map<String, String>) {
        // commit(), not apply(): a successful page is recoverable even after process death.
        prefs.edit().putString(prefix + pageNumber, receipt(identity, files)).commit()
    }

    fun finish() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }

    private fun receipt(identity: String, files: Map<String, String>): String =
        digestText(identity + "\n" + files.toSortedMap().entries.joinToString("\n") { "${it.key}:${it.value}" })
}

internal fun digestText(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal fun digestPage(input: InputStream): String = input.use {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val length = it.read(buffer)
        if (length < 0) break
        digest.update(buffer, 0, length)
    }
    digest.digest().joinToString("") { byte -> "%02x".format(byte) }
}

/** A unique page URL is stable across re-issued image URLs; otherwise require an exact image URL. */
internal fun pageResumeIdentity(pageUrl: String, uniquePageUrl: Boolean, imageUrl: String?): String? =
    if (uniquePageUrl && pageUrl.isNotBlank()) "page:$pageUrl"
    else imageUrl?.takeIf { it.isNotBlank() }?.let { "image:$it" }

/** Count all fragments of a source page; don't count temporary files or unrelated user files. */
internal fun resumePageNumber(name: String): Int? =
    Regex("([0-9]{3,})(?:__[0-9]{3,})?\\.([a-zA-Z0-9]{2,10})").matchEntire(name)?.let {
        if (it.groupValues[2].lowercase() !in setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "heif", "heic", "bmp", "jxl")) null else it.groupValues[1].toIntOrNull()?.takeIf { n -> n > 0 }
    }

internal fun adaptivePageConcurrency(configured: Int, metered: Boolean): Int =
    configured.coerceIn(1, 15).coerceAtMost(if (metered) 2 else 6)
