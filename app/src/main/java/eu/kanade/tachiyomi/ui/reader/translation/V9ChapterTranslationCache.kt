package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import android.util.AtomicFile
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * A bounded, app-private, atomic on-device cache of OCR rectangles and Arabic text.
 * No manga images, translator models, or chapter files are modified.
 * This is a disposable cache; Android or the user may clear it.
 */
class V9ChapterTranslationCache(context: Context) {
    private val root = File(context.cacheDir, "jh_v9_arabic_page_text")

    private fun key(chapter: ReaderChapter, source: SourceTextLanguage): String {
        val pages = chapter.pages.orEmpty()
        val fingerprint = buildString {
            append("segmented-layout-122|")
            append(chapter.chapter.id)
            append('|')
            append(source.tag)
            append('|')
            append(pages.size)
            pages.forEach { append('|'); append(it.url) }
        }
        return MessageDigest.getInstance("SHA-256").digest(fingerprint.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    internal fun generation(): Long = diskGeneration.get()

    internal suspend fun bytesOnDisk(): Long = withContext(Dispatchers.IO) {
        synchronized(diskLock) { temporaryFiles().sumOf(File::length) }
    }

    internal suspend fun clearTemporaryResults(): Int = withContext(Dispatchers.IO) {
        synchronized(diskLock) {
            diskGeneration.incrementAndGet()
            temporaryFiles().count { !it.delete() }
        }
    }

    private fun temporaryFiles(): List<File> = root.listFiles()?.filter {
        it.isFile && CACHE_ENTRY.matches(it.name)
    }.orEmpty()

    private companion object {
        val diskLock = Any()
        val diskGeneration = java.util.concurrent.atomic.AtomicLong()
        val CACHE_ENTRY = Regex("[0-9a-f]{64}\\.json(?:\\.new|\\.bak)?")
    }

    suspend fun read(chapter: ReaderChapter, source: SourceTextLanguage): Map<Int, TranslatedReaderPage> = withContext(Dispatchers.IO) {
        synchronized(diskLock) {
            val file = File(root, "${key(chapter, source)}.json")
            if (!file.isFile || file.length() !in 2..2_000_000) return@withContext emptyMap()
            runCatching {
                val content = AtomicFile(file).openRead().bufferedReader().use { it.readText() }
                val pages = JSONObject(content).getJSONArray("pages")
                buildMap {
                    for (i in 0 until pages.length()) {
                        val item = pages.getJSONObject(i)
                        val index = item.getInt("index")
                        if (index !in chapter.pages.orEmpty().indices) continue
                        val blocks = item.getJSONArray("blocks")
                        val values = buildList {
                            for (j in 0 until blocks.length()) {
                                val b = blocks.getJSONObject(j)
                                val coords = normalizedBubbleRect(
                                    b.getDouble("l").toFloat(), b.getDouble("t").toFloat(),
                                    b.getDouble("r").toFloat(), b.getDouble("b").toFloat(),
                                ) ?: continue
                                add(TranslatedTextBlock(
                                    original = b.getString("src").take(8_000),
                                    arabic = b.getString("ar").take(8_000),
                                    left = coords.left, top = coords.top,
                                    right = coords.right, bottom = coords.bottom,
                                    bubbleDetected = b.optBoolean("bubble", false),
                                    inkMask = readInkMask(b),
                                ))
                            }
                        }
                        // Older builds recorded empty OCR pages as completed. They
                        // contain no Arabic text and must not prevent a fresh attempt.
                        if (values.isNotEmpty()) {
                            val retry = if (item.optBoolean("partial")) "نتيجة جزئية، أعد محاولة الصفحة" else null
                            put(index, TranslatedReaderPage(index, values, retry))
                        }
                    }
                }
            }.getOrDefault(emptyMap())
        }
    }

    private fun readInkMask(block: JSONObject): TranslationInkMask? {
        val ink = block.optJSONArray("ink") ?: return null
        if (ink.length() !in 1..MAX_INK_SPANS || !block.has("inkColor")) return null
        val spans = buildList {
            for (i in 0 until ink.length()) {
                val point = ink.optJSONArray(i) ?: return null
                add(normalizedBubbleRect(
                    point.optDouble(0).toFloat(), point.optDouble(1).toFloat(),
                    point.optDouble(2).toFloat(), point.optDouble(3).toFloat(),
                ) ?: return null)
            }
        }
        val color = block.optInt("inkColor")
        if ((color ushr 24) != 255) return null
        val colorsJson = block.optJSONArray("inkSpanColors")
        val colors = if (colorsJson == null) null else {
            if (colorsJson.length() != spans.size) return null
            (0 until colorsJson.length()).map { colorsJson.optInt(it) }.takeIf { values ->
                values.all { (it ushr 24) == 255 }
            } ?: return null
        }
        val area = if (block.has("area")) {
            val a = block.optJSONArray("area") ?: return null
            normalizedBubbleRect(
                a.optDouble(0).toFloat(), a.optDouble(1).toFloat(),
                a.optDouble(2).toFloat(), a.optDouble(3).toFloat(),
            ) ?: return null
        } else null
        return TranslationInkMask(color, spans, colors, area)
    }

    suspend fun write(
        chapter: ReaderChapter, source: SourceTextLanguage, saved: Map<Int, TranslatedReaderPage>,
        startedAtGeneration: Long = generation(),
    ) = withContext(Dispatchers.IO) {
        synchronized(diskLock) {
            if (saved.isEmpty() || startedAtGeneration != generation()) return@withContext
            root.mkdirs()
            val file = AtomicFile(File(root, "${key(chapter, source)}.json"))
            val pages = JSONArray()
            // Masks are optional. Keep text reusable even for chapters with many masked bubbles.
            var remainingInkSpans = 4_000
            saved.values.asSequence().filter { it.blocks.any { b -> b.arabic.isNotBlank() } }.sortedBy { it.pageIndex }.take(500).forEach { page ->
                val blocks = JSONArray()
                val complete = page.blocks.filter { it.original.length <= 8000 && it.arabic.length <= 8000 }.take(150)
                var partial = page.error != null || complete.size < page.blocks.size
                complete.forEach { b ->
                    if ((b.inkMask?.spans?.size ?: 0) > remainingInkSpans) partial = true
                    blocks.put(JSONObject().apply {
                        put("src", b.original.take(8_000)); put("ar", b.arabic.take(8_000))
                        put("l", b.left.toDouble()); put("t", b.top.toDouble())
                        put("r", b.right.toDouble()); put("b", b.bottom.toDouble())
                        put("bubble", b.bubbleDetected)
                        b.inkMask?.takeIf { it.spans.size in 1..minOf(remainingInkSpans, MAX_INK_SPANS) }?.let { ink ->
                            remainingInkSpans -= ink.spans.size
                            put("inkColor", ink.color)
                            ink.textArea?.let { a ->
                                put("area", JSONArray().put(a.left.toDouble()).put(a.top.toDouble())
                                    .put(a.right.toDouble()).put(a.bottom.toDouble()))
                            }
                            ink.spanColors?.takeIf { it.size == ink.spans.size }?.let { colors ->
                                put("inkSpanColors", JSONArray().apply { colors.forEach { put(it) } })
                            }
                            put("ink", JSONArray().apply {
                                ink.spans.take(MAX_INK_SPANS).forEach { span ->
                                    put(JSONArray().put(span.left.toDouble()).put(span.top.toDouble())
                                        .put(span.right.toDouble()).put(span.bottom.toDouble()))
                                }
                            })
                        }
                    })
                }
                pages.put(JSONObject().put("index", page.pageIndex).put("partial", partial).put("blocks", blocks))
            }
            val bytes = JSONObject().put("pages", pages).toString().toByteArray(Charsets.UTF_8)
            if (bytes.size > 2_000_000) return@withContext
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
            // Bounding by count and total size keeps thousands of manga chapters from filling storage.
            val ordered = root.listFiles()?.filter { it.isFile && it.extension == "json" }
                ?.sortedByDescending { it.lastModified() } ?: return@withContext
            var size = 0L
            ordered.forEachIndexed { i, entry ->
                size += entry.length()
                if (i >= 32 || size > 24L * 1024 * 1024) entry.delete()
            }
        }
    }
}
