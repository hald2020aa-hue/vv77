package eu.kanade.tachiyomi.ui.reader.translation

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

internal fun bubbleArea(r: NormalizedBubbleRect) = (r.right - r.left) * (r.bottom - r.top)
internal fun bubbleIntersection(a: NormalizedBubbleRect, b: NormalizedBubbleRect): Float =
    max(0f, min(a.right, b.right) - max(a.left, b.left)) *
        max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))

internal fun bubbleOwns(region: NormalizedBubbleRect, glyph: NormalizedBubbleRect): Boolean {
    val area = bubbleArea(glyph)
    return area > 0 && bubbleIntersection(region, glyph) / area >= .94f &&
        region.left <= glyph.left + .004f && region.right >= glyph.right - .004f &&
        region.top <= glyph.top + .004f && region.bottom >= glyph.bottom - .004f
}

internal fun isNonDialogueCredit(text: String): Boolean {
    val clean = cleanOcrDialogue(text).trim().lowercase(Locale.ROOT)
    if (clean.isEmpty()) return true
    // A complete domain/URL is a credit, not a spoken line. Never remove sentences that mention a domain.
    val joined = clean.replace(Regex("\\s*\\.\\s*"), ".")
    return Regex("^(?:https?://)?(?:www\\.)?[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9][a-z0-9-]*)*\\.(?:com|net|org|io|co|to|me|xyz|gg|site|info|app)(?:/[^\\s]*)?$")
        .matches(joined)
}

/**
 * Find near-white enclosed components independently of OCR. Covers clean interiors of
 * thought/spiky/oval/rectangular balloons, including those OCR missed. An open margin,
 * page edge, tiny specular highlight, or large blank panel is never a candidate.
 * The learned detector supplies colored/irregular candidates separately.
 */
internal fun findEnclosedBubbleRegions(pixels: IntArray, width: Int, height: Int): List<NormalizedBubbleRect> {
    if (width < 24 || height < 24 || width.toLong() * height != pixels.size.toLong() || pixels.size > 640 * 640) return emptyList()
    fun bright(i: Int): Boolean {
        val p = pixels[i]
        val r = p ushr 16 and 255; val g = p ushr 8 and 255; val b = p and 255
        return p ushr 24 == 255 && minOf(r, g, b) >= 208 && maxOf(r, g, b) - minOf(r, g, b) <= 38
    }
    val seen = BooleanArray(pixels.size)
    val q = IntArray(pixels.size)
    val regions = mutableListOf<NormalizedBubbleRect>()
    for (start in pixels.indices) {
        if (seen[start] || !bright(start)) continue
        var head = 0; var tail = 1
        seen[start] = true; q[0] = start
        var l = width; var r = 0; var t = height; var b = 0
        while (head < tail) {
            val i = q[head++]; val x = i % width; val y = i / width
            l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
            fun add(n: Int) {
                if (!seen[n] && bright(n)) { seen[n] = true; q[tail++] = n }
            }
            if (x > 0) add(i - 1)
            if (x + 1 < width) add(i + 1)
            if (y > 0) add(i - width)
            if (y + 1 < height) add(i + width)
        }
        val w = r - l + 1; val h = b - t + 1
        if (l <= 1 || t <= 1 || r >= width - 2 || b >= height - 2 ||
            w < max(14, width / 25) || h < max(10, height / 100) ||
            w > width * .92 || h > height * .65 || tail < 85 ||
            tail > pixels.size * .23 || tail < w * h * .40 ||
            w > h * 9 || h > w * 9) continue
        regions += NormalizedBubbleRect(l.toFloat() / width, t.toFloat() / height,
            (r + 1).toFloat() / width, (b + 1).toFloat() / height)
    }
    return regions.sortedWith(compareByDescending<NormalizedBubbleRect> { bubbleArea(it) }.thenBy { it.top }).take(32)
}

/** Prefer verified enclosed interiors over a learned outer box when they agree. */
internal fun combineBubbleCandidates(enclosed: List<NormalizedBubbleRect>, learned: List<NormalizedBubbleRect>): List<NormalizedBubbleRect> {
    val accepted = mutableListOf<NormalizedBubbleRect>()
    for (r in enclosed + learned) {
        if (bubbleArea(r) <= 0f) continue
        if (accepted.none { old ->
                val intersection = bubbleIntersection(r, old)
                val union = bubbleArea(r) + bubbleArea(old) - intersection
                union > 0f && (intersection / union >= .55f ||
                    intersection / min(bubbleArea(r), bubbleArea(old)) >= .91f)
            }) accepted += r
    }
    return accepted.sortedWith(compareBy({ it.top }, { it.left })).take(32)
}

/** Resolve ownership before translating: a whole bubble is one utterance, not a pair of OCR blocks.
 * Independent balloons remain independent; retain unmatched text rather than hallucinate ownership. */
internal fun groupBubbleDialogue(
    fragments: List<OcrDialogueFragment>, owned: Set<Int>, candidates: List<NormalizedBubbleRect>,
    direction: DialogueDirection, protected: Set<Int> = emptySet(),
    confirm: (List<Int>, NormalizedBubbleRect) -> NormalizedBubbleRect?,
): List<OcrDialogueGroup> {
    val order = fragments.indices.filter { it in owned && !isNonDialogueCredit(fragments[it].text) }
    val members = linkedMapOf<NormalizedBubbleRect, MutableList<Int>>()
    for (i in order) {
        if (i in protected) continue
        val glyph = fragments[i].glyph
        val candidate = candidates.filter { bubbleOwns(it, glyph) }
            .minByOrNull { bubbleArea(it) } ?: continue
        if (protected.any { bubbleIntersection(candidate, fragments[it].glyph) > 0f }) continue
        // A clipped tile must not steal a line whose center belongs to the next tile.
        if (fragments.indices.any { it !in owned && !isNonDialogueCredit(fragments[it].text) && bubbleOwns(candidate, fragments[it].glyph) }) continue
        members.getOrPut(candidate) { mutableListOf() } += i
    }
    fun make(indices: List<Int>, contour: NormalizedBubbleRect?): OcrDialogueGroup {
        val vertical = direction == DialogueDirection.RIGHT_TO_LEFT && indices.size > 1 &&
            indices.all { val r = fragments[it].glyph; r.bottom - r.top > (r.right - r.left) * 1.3f }
        val sorted = if (vertical) indices.sortedByDescending { fragments[it].glyph.left }
            else indices.sortedWith(compareBy({ fragments[it].glyph.top }, { fragments[it].glyph.left }))
        val glyph = NormalizedBubbleRect(sorted.minOf { fragments[it].glyph.left }, sorted.minOf { fragments[it].glyph.top },
            sorted.maxOf { fragments[it].glyph.right }, sorted.maxOf { fragments[it].glyph.bottom })
        val raw = sorted.joinToString(if (direction == DialogueDirection.RIGHT_TO_LEFT) "" else " ") { fragments[it].text.trim() }
        return OcrDialogueGroup(sorted, raw, glyph, contour)
    }
    val used = mutableSetOf<Int>()
    val result = mutableListOf<OcrDialogueGroup>()
    for ((candidate, ids) in members) {
        if (ids.size > 24) continue
        val group = make(ids, candidate)
        if (group.text.length > 2000) continue
        used += ids; result += group
    }
    // Recover grouping for detector misses: test whole contiguous runs (including ALL CAPS).
    val remaining = order.filter { it !in used && it !in protected }.sortedBy { fragments[it].glyph.top }
    for (i in remaining) {
        if (i in used) continue
        val run = mutableListOf(i)
        for (j in remaining) {
            if (j in used || j == i || j in run || run.size >= 12) continue
            val a = fragments[run.last()].glyph; val b = fragments[j].glyph
            val gap = b.top - a.bottom
            val overlap = min(a.right, b.right) - max(a.left, b.left)
            if (gap >= -.003f && gap <= max(a.bottom - a.top, b.bottom - b.top) * 1.3f &&
                overlap >= min(a.right - a.left, b.right - b.left) * .28f) run += j
        }
        for (n in run.size downTo 2) {
            val group = make(run.take(n), null)
            val contour = confirm(group.indices, group.glyph) ?: continue
            result += group.copy(contour = contour); used += group.indices; break
        }
    }
    result += order.filter { it !in used }.map { make(listOf(it), null) }
    return result.sortedWith(compareBy({ it.glyph.top }, { it.glyph.left }))
}

/** The on-device model is sensitive to typography and title ambiguity. Normalize all-caps
 * utterances before inference, with source-aware correction of clear vocatives only. */
internal fun prepareEnglishBubble(text: String): String {
    val letters = text.filter { it.isLetter() && it.code < 128 }
    if (letters.length < 3 || letters.any { it.isLowerCase() }) return text
    val normal = text.lowercase(Locale.ROOT)
    return normal.replaceFirstChar { it.titlecase(Locale.ROOT) }
        .replace(Regex("\\bi\\b"), "I")
        .replace(Regex("\\bi(?=')"), "I")
        .replace(Regex("(?i)\\b(miss|mrs|mr|dr)\\.?\\s+([a-z]+(?:-[a-z]+)?)")) { m ->
            m.groupValues[1].replaceFirstChar { it.uppercase() } + " " +
                m.groupValues[2].split('-').joinToString("-") { it.replaceFirstChar { c -> c.uppercase() } }
        }
}

internal fun correctEnglishBubbleArabic(source: String, translated: String): String {
    val normalized = cleanOcrDialogue(source).lowercase(Locale.ROOT)
    // Explicit English title followed by a name/vocative, not "Miss Universe" or "I miss you".
    val title = Regex("^miss\\s+[a-z]+(?:-[a-z]+)?\\s*,").containsMatchIn(normalized)
    var result = if (title) translated.replace(Regex("ملكة\\s+جمال|ملكة الجمال"), "آنسة") else translated
    if (Regex("^yes,?\\s+boss[.!]?$").matches(normalized) && Regex("مدرب|المدرب").containsMatchIn(result)) {
        result = "حاضر يا سيدي."
    }
    return result
}

/** Compact flat-paper repair for a tightly recognized line. A bright ring and overwhelmingly
 * monochrome interior are required. Never fill a whole balloon or touch credit geometry.
 * The small padded rectangle restores antialiased ink without exceeding cache span limits. */
internal fun safeFlatLineInk(
    pixels: IntArray, width: Int, height: Int, glyph: NormalizedBubbleRect,
    bubble: NormalizedBubbleRect, protected: List<NormalizedBubbleRect>,
    verifiedDensePaper: Boolean = false,
): TranslationInkMask? {
    if (width < 12 || height < 12 || width.toLong() * height != pixels.size.toLong()) return null
    val l = kotlin.math.floor(glyph.left * width).toInt() - 1
    val t = kotlin.math.floor(glyph.top * height).toInt() - 1
    val r = kotlin.math.ceil(glyph.right * width).toInt() + 1
    val b = kotlin.math.ceil(glyph.bottom * height).toInt() + 1
    if (l < 1 || t < 1 || r >= width - 1 || b >= height - 1 || r - l < 4 || b - t < 4) return null
    val patch = NormalizedBubbleRect(l.toFloat() / width, t.toFloat() / height,
        r.toFloat() / width, b.toFloat() / height)
    if (patch.left <= bubble.left || patch.top <= bubble.top || patch.right >= bubble.right || patch.bottom >= bubble.bottom ||
        protected.any { bubbleIntersection(patch, it) > 0f } || bubbleArea(patch) > bubbleArea(bubble) * .75f) return null
    fun channel(p: Int, shift: Int) = p ushr shift and 255
    fun gray(p: Int) = (channel(p, 16) + channel(p, 8) + channel(p, 0)) / 3
    fun neutral(p: Int): Boolean {
        val red = channel(p, 16); val green = channel(p, 8); val blue = channel(p, 0)
        return channel(p, 24) == 255 && maxOf(red, green, blue) - minOf(red, green, blue) <= 16
    }
    val ring = buildList {
        for (x in l - 1..r) { add(pixels[(t - 1) * width + x]); add(pixels[b * width + x]) }
        for (y in t until b) { add(pixels[y * width + l - 1]); add(pixels[y * width + r]) }
    }
    val paper = ring.filter { neutral(it) && gray(it) >= 221 }.sortedBy { gray(it) }
    if (paper.size * 100 < ring.size * (if (verifiedDensePaper) 98 else 92)) return null
    val base = paper[paper.size / 2]
    if (paper.any { kotlin.math.abs(gray(it) - gray(base)) > 14 }) return null
    var foreground = 0
    val area = (b - t) * (r - l)
    for (y in t until b) for (x in l until r) {
        val p = pixels[y * width + x]
        if (!neutral(p) || gray(p) > gray(base) + 15) return null
        if (gray(p) < gray(base) - 12) foreground++
    }
    // Bold all-cap narration can exceed 49% foreground (e.g. 53–55% in
    // real samples). Only allow dense ink after the surrounding local paper was
    // independently verified, and never relax the neutral-color or credit check.
    if (foreground < 2 || foreground * 100 > area * (if (verifiedDensePaper) 70 else 49)) return null
    return TranslationInkMask(base, listOf(patch))
}

/** A crop may read decorative outlines as letters. Never replace a good existing read
 * just because the crop happens to contain more characters. Require token retention. */
internal fun preferBubbleCrop(global: List<String>, crop: List<String>): Boolean {
    fun tokens(lines: List<String>) = lines.filterNot(::isNonDialogueCredit)
        .flatMap { Regex("[\\p{L}\\p{N}]+").findAll(it.lowercase(Locale.ROOT)).map { m -> m.value }.toList() }
    val previous = tokens(global)
    val proposed = tokens(crop)
    val newLength = proposed.sumOf { it.length }
    if (newLength < 2) return false
    if (previous.isEmpty()) return true
    val oldLength = previous.sumOf { it.length }
    if (newLength <= oldLength + 1 || newLength > oldLength * 3 + 30) return false
    val retained = previous.count { old -> old in proposed }
    // In CJK words may be entire runs: retain substrings for that script.
    return retained * 100 >= previous.size * 80 ||
        previous.all { old -> proposed.any { p -> old.length >= 2 && p.contains(old) } }
}

/** On a white bubble with a colored logo nearby, restore only neutral foreground strokes,
 * preserving all colored pixels and protected credits. Uncertain overlapping ink is not erased. */
internal fun safeSelectiveLightInk(
    pixels: IntArray, width: Int, height: Int, glyph: NormalizedBubbleRect,
    bubble: NormalizedBubbleRect, protected: List<NormalizedBubbleRect>,
): TranslationInkMask? {
    if (width < 16 || height < 16 || pixels.size.toLong() != width.toLong() * height) return null
    val l = kotlin.math.floor(glyph.left * width).toInt() - 2
    val t = kotlin.math.floor(glyph.top * height).toInt() - 2
    val r = kotlin.math.ceil(glyph.right * width).toInt() + 2
    val b = kotlin.math.ceil(glyph.bottom * height).toInt() + 2
    if (l < 1 || t < 1 || r >= width || b >= height || r-l < 5 || b-t < 5 ||
        l <= bubble.left * width || t <= bubble.top * height || r >= bubble.right * width || b >= bubble.bottom * height) return null
    val w = r-l; val h=b-t
    if (w * h > 24000) return null
    fun rgb(p: Int, shift: Int) = p ushr shift and 255
    fun neutral(p: Int): Boolean = p ushr 24 == 255 &&
        maxOf(rgb(p,16),rgb(p,8),rgb(p,0))-minOf(rgb(p,16),rgb(p,8),rgb(p,0)) <= 18
    fun light(p: Int) = neutral(p) && minOf(rgb(p,16),rgb(p,8),rgb(p,0)) >= 224
    fun at(x: Int, y: Int) = pixels[(t+y)*width+l+x]
    fun covered(x: Int, y: Int): Boolean {
        val point=NormalizedBubbleRect((l+x).toFloat()/width,(t+y).toFloat()/height,
            (l+x+1).toFloat()/width,(t+y+1).toFloat()/height)
        return protected.any { bubbleIntersection(point,it)>0f }
    }
    val ring = (0 until w).flatMap { listOf(at(it,0),at(it,h-1)) } +
        (1 until h-1).flatMap { listOf(at(0,it),at(w-1,it)) }
    val paper=ring.filter(::light)
    if (paper.size * 100 < ring.size * 76) return null
    val base=paper.sortedBy { rgb(it,16)+rgb(it,8)+rgb(it,0) }[paper.size/2]
    if (paper.any { kotlin.math.abs(rgb(it,16)-rgb(base,16)) > 18 }) return null
    val ink=BooleanArray(w*h)
    var colored=0;var dark=0
    for(y in 0 until h) for(x in 0 until w) {
        val p=at(x,y)
        if(!neutral(p)) { colored++; continue }
        if(rgb(p,16) >= rgb(base,16)-10) continue
        if(x==0 || y==0 || x==w-1 || y==h-1) return null
        if(covered(x,y)) continue
        // Preserve a colored logo by never painting over its fringe.
        if((-1..1).any { dy -> (-1..1).any { dx -> !neutral(at(x+dx,y+dy)) || covered(x+dx,y+dy) } }) continue
        ink[y*w+x]=true; dark++
    }
    if(colored*100>w*h*15 || dark<3 || dark*100>w*h*45) return null
    // Refuse incomplete removal of significant unprotected neutral ink; a tiny soft fringe is okay.
    var left=0
    for(y in 1 until h-1) for(x in 1 until w-1) {
        val p=at(x,y)
        if(neutral(p) && rgb(p,16)<rgb(base,16)-20 && !covered(x,y) && !ink[y*w+x]) left++
    }
    if(left*15>dark) return null
    val spans=mutableListOf<NormalizedBubbleRect>()
    for(y in 1 until h-1) {
        var x=1
        while(x<w-1) {
            if(!ink[y*w+x]) { x++; continue }
            val start=x
            while(x<w-1 && ink[y*w+x]) x++
            if(spans.size>=MAX_INK_SPANS) return null
            spans+=NormalizedBubbleRect((l+start).toFloat()/width,(t+y).toFloat()/height,
                (l+x).toFloat()/width,(t+y+1).toFloat()/height)
        }
    }
    return TranslationInkMask(base,spans)
}
