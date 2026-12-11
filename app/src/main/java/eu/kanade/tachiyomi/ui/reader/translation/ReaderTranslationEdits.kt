package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

/** Explicit user edits are durable preferences, not evictable OCR/translation cache entries. */
internal class ReaderTranslationEdits(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("reader_translation_edits_vnext", Context.MODE_PRIVATE)
    @Volatile private var glossarySnapshot: Pair<Long, PreparedReaderGlossary>? = null

    fun prepare(sourceId: Long): PreparedReaderGlossary {
        val old = glossarySnapshot
        if (old?.first == sourceId) return old.second
        return PreparedReaderGlossary(glossary(sourceId)).also { glossarySnapshot = sourceId to it }
    }

    fun glossary(sourceId: Long): List<ReaderGlossaryEntry> = runCatching {
        val saved = JSONArray(preferences.getString("glossary:$sourceId", "[]") ?: "[]")
        buildList {
            for (index in 0 until minOf(saved.length(), MAX_TERMS)) {
                val entry = saved.getJSONObject(index)
                add(ReaderGlossaryEntry(entry.getString("source"), entry.getString("machine"), entry.getString("preferred")))
            }
        }
    }.getOrDefault(emptyList())

    @Synchronized fun changeTerm(sourceId: Long, prior: String?, updated: ReaderGlossaryEntry?): Boolean {
        val values = glossary(sourceId).filterNot {
            glossaryKey(it.source) == prior?.let(::glossaryKey) ||
                glossaryKey(it.source) == updated?.source?.let(::glossaryKey)
        }.toMutableList()
        if (updated != null) {
            if (updated.source.isBlank() || updated.preferredArabic.isBlank() || values.size >= MAX_TERMS) return false
            values.add(updated)
        }
        val json = JSONArray()
        values.forEach { entry ->
            json.put(JSONObject().put("source", entry.source).put("machine", entry.machineArabic).put("preferred", entry.preferredArabic))
        }
        return preferences.edit().putString("glossary:$sourceId", json.toString()).commit().also {
            if (glossarySnapshot?.first == sourceId) glossarySnapshot = null
        }
    }

    fun hasCorrections(): Boolean = preferences.getInt("correction_count", 0) > 0

    fun correction(key: String): String? = preferences.getString(key, null)

    @Synchronized fun changeCorrection(key: String, value: String?): Boolean {
        val size = preferences.getInt("correction_count", 0)
        val alreadySaved = preferences.contains(key)
        if (value != null && (value.isBlank() || value.length > 8_000 || !alreadySaved && size >= MAX_CORRECTIONS)) return false
        val edit = preferences.edit()
        if (value == null) edit.remove(key) else edit.putString(key, value)
        val count = size + if (value == null && alreadySaved) -1 else if (value != null && !alreadySaved) 1 else 0
        return edit.putInt("correction_count", count.coerceAtLeast(0)).commit()
    }

    companion object {
        private const val MAX_TERMS = 128
        private const val MAX_CORRECTIONS = 2_000

        fun correctionKey(sourceId: Long, mangaUrl: String, chapterUrl: String, pageIndex: Int, pageUrl: String,
            original: String, bubble: NormalizedBubbleRect,
        ): String {
            fun coordinate(value: Float) = (value * 400f).roundToInt()
            val segments = listOf(sourceId.toString(), mangaUrl, chapterUrl, pageIndex.toString(), pageUrl,
                glossaryKey(original), coordinate(bubble.left).toString(), coordinate(bubble.top).toString(),
                coordinate(bubble.right).toString(), coordinate(bubble.bottom).toString(),
            )
            val payload = segments.joinToString("") { "${it.length}:$it" }
            val sha = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            return "correction:" + sha.joinToString("") { "%02x".format(Locale.ROOT, it) }
        }
    }
}
