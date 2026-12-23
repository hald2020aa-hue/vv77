package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

internal data class StudioManualBubble(val id: String, val original: String, val arabic: String, val draft: StudioBubbleDraft) {
    fun block(): TranslatedTextBlock = draft.toBlock(
        TranslatedTextBlock(original, arabic, draft.bounds.left, draft.bounds.top, draft.bounds.right, draft.bounds.bottom, bubbleDetected = false),
    )
}

/** Edits are independent of OCR cache, source images and signed CDN URLs. */
internal class StudioBubbleStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ai_studio_bubbles_v1", Context.MODE_PRIVATE)
    fun geometry(key: String): StudioBubbleDraft? = runCatching {
        prefs.getString("geometry:$key", null)?.let { decode(JSONObject(it)) }
    }.getOrNull()

    @Synchronized fun saveGeometry(key: String, draft: StudioBubbleDraft?): Boolean {
        val storageKey = "geometry:$key"
        val edit = prefs.edit()
        if (draft == null) edit.remove(storageKey) else edit.putString(storageKey, encode(draft).toString())
        return edit.commit()
    }

    fun manual(pageKey: String): List<StudioManualBubble> = runCatching {
        val arr = JSONArray(prefs.getString("manual:$pageKey", "[]") ?: "[]")
        (0 until minOf(arr.length(), 64)).mapNotNull { index ->
            val entry = arr.getJSONObject(index)
            val draft = decode(entry.getJSONObject("draft")) ?: return@mapNotNull null
            val arabic = entry.getString("arabic").take(8000)
            if (arabic.isBlank()) return@mapNotNull null
            StudioManualBubble(entry.getString("id"), entry.optString("original").take(8000), arabic, draft)
        }
    }.getOrDefault(emptyList())

    @Synchronized fun saveManual(pageKey: String, id: String?, original: String, arabic: String?, draft: StudioBubbleDraft): Boolean {
        val values = manual(pageKey).filterNot { it.id == id }.toMutableList()
        if (arabic != null) {
            if (arabic.isBlank() || arabic.length > 8000 || original.length > 8000 || values.size >= 64) return false
            values += StudioManualBubble(id ?: UUID.randomUUID().toString(), original, arabic, draft)
        }
        val arr = JSONArray()
        values.forEach { value ->
            arr.put(JSONObject().put("id", value.id).put("original", value.original).put("arabic", value.arabic).put("draft", encode(value.draft)))
        }
        val edit = prefs.edit()
        if (values.isEmpty()) edit.remove("manual:$pageKey") else edit.putString("manual:$pageKey", arr.toString())
        return edit.commit()
    }

    companion object {
        fun pageKey(sourceId: Long, manga: String, chapter: String, index: Int): String {
            val segments = listOf(sourceId.toString(), manga, chapter, index.toString())
            val payload = segments.joinToString("") { "${it.length}:$it" }
            return MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
        }

        private fun rect(r: NormalizedBubbleRect): JSONArray =
            JSONArray().put(r.left.toDouble()).put(r.top.toDouble()).put(r.right.toDouble()).put(r.bottom.toDouble())

        private fun readRect(a: JSONArray): NormalizedBubbleRect? =
            normalizedBubbleRect(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getDouble(3).toFloat())

        private fun encode(d: StudioBubbleDraft): JSONObject = JSONObject().put("bounds", rect(d.bounds))
            .put("spans", JSONArray().apply { d.spans.take(STUDIO_MAX_PAINT_SPANS).forEach { put(rect(it)) } })
            .put("fill", d.fillColor).put("text", d.textColor ?: JSONObject.NULL)
            .put("serif", d.serif ?: JSONObject.NULL).put("right", d.rightAligned ?: JSONObject.NULL)
            .put("scale", d.fontScale.toDouble()).put("edited", d.maskEdited).put("source", d.sourceOverride ?: JSONObject.NULL)

        private fun decode(o: JSONObject): StudioBubbleDraft? {
            val bounds = readRect(o.getJSONArray("bounds")) ?: return null
            val spans = o.optJSONArray("spans") ?: JSONArray()
            val clipped = (0 until minOf(spans.length(), STUDIO_MAX_PAINT_SPANS)).mapNotNull {
                readRect(spans.getJSONArray(it))?.let { span -> studioClip(span, bounds) }
            }
            val scale = o.optDouble("scale", 1.0).toFloat().takeIf { it.isFinite() }?.coerceIn(.6f, 1.8f) ?: 1f
            return StudioBubbleDraft(bounds, clipped, o.optInt("fill", -1), if (o.isNull("text")) null else o.optInt("text"), scale, o.optBoolean("edited"), o.optString("source", "").take(8000).takeIf { !o.isNull("source") && it.isNotBlank() },
                serif = o.optBoolean("serif").takeUnless { o.isNull("serif") },
                rightAligned = o.optBoolean("right").takeUnless { o.isNull("right") },
            )
        }
    }
}
