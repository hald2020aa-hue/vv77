package eu.kanade.tachiyomi.ui.reader.translation

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A narration box can be much bigger than the tiled image, or its enclosing line
 * can be open/cropped. Verify a local paper rectangle surrounding OCR lines rather
 * than requiring an entire closed speech bubble. Every ink patch still goes through
 * the normal mask validation. No frame/artwork is painted over.
 */
internal fun verifiedNarrationPaper(
    pixels: IntArray, width: Int, height: Int, lines: List<NormalizedBubbleRect>,
    otherText: List<NormalizedBubbleRect> = emptyList(),
): NormalizedBubbleRect? {
    if (width < 16 || height < 16 || width.toLong() * height != pixels.size.toLong() ||
        lines.isEmpty() || lines.size > 16 || pixels.size > 640 * 640) return null
    data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
        fun contains(x: Int,y: Int) = x in l until r && y in t until b
    }
    val ink = lines.map {
        Box(floor(it.left*width).toInt()-2, floor(it.top*height).toInt()-2,
            ceil(it.right*width).toInt()+2, ceil(it.bottom*height).toInt()+2)
    }
    if (ink.any { it.r <= it.l || it.b <= it.t || it.l < 1 || it.t < 1 || it.r >= width-1 || it.b >= height-1 }) return null
    val l = ink.minOf { it.l }; val t = ink.minOf { it.t }; val r = ink.maxOf { it.r }; val b = ink.maxOf { it.b }
    val xPad = max(4, ((r-l)*.12f).toInt()); val yPad = max(4, ((b-t)*.35f).toInt())
    // If the caption approaches an image edge, shrink padding but never crop the glyphs.
    val x0 = max(1,l-xPad); val y0 = max(1,t-yPad); val x1 = min(width-1,r+xPad); val y1 = min(height-1,b+yPad)
    if (l-x0 < 2 || t-y0 < 2 || x1-r < 2 || y1-b < 2 || (x1-x0)*(y1-y0)>pixels.size*.5f) return null
    val result = NormalizedBubbleRect(x0.toFloat()/width,y0.toFloat()/height,x1.toFloat()/width,y1.toFloat()/height)
    if (otherText.any { bubbleIntersection(result,it)>0f }) return null
    fun paper(p:Int):Boolean {
        val red=p ushr 16 and 255;val green=p ushr 8 and 255;val blue=p and 255
        return p ushr 24==255 && minOf(red,green,blue)>=220 && maxOf(red,green,blue)-minOf(red,green,blue)<=22
    }
    var paperCount=0;var outside=0
    for (y in y0 until y1) for(x in x0 until x1) {
        if(ink.any { it.contains(x,y) }) continue
        outside++
        if(paper(pixels[y*width+x])) paperCount++
    }
    if (outside < 24 || paperCount * 100 < outside * 98) return null
    // Outlines between independent balloons must not be crossed when assembling a narration.
    for (y in y0 until y1) {
        var nonPaper=0;var checked=0
        for(x in x0 until x1) if(ink.none { it.contains(x,y) }) {
            checked++; if(!paper(pixels[y*width+x])) nonPaper++
        }
        if (checked >= 8 && nonPaper * 100 > checked * 15) return null
    }
    return result
}

/** Crop re-OCR is for uncovered or unreadable regions, not every successfully read line. */
internal fun needsBubbleRescan(dialogue: List<String>): Boolean {
    val text=dialogue.filterNot(::isNonDialogueCredit).joinToString(" ")
    val score=scoreVnextOcr(text)
    return text.isBlank() || score.shouldRetry
}

/** Keep good text from a partial page when a later frame/translation fails.
 * A complete new result replaces it. New reads take precedence at overlapping positions.
 */
internal fun keepPartialTranslation(previous: TranslatedReaderPage?, current: TranslatedReaderPage): TranslatedReaderPage {
    if (current.error == null || previous == null || previous.pageIndex != current.pageIndex) return current
    val fresh=current.blocks.filter { it.arabic.isNotBlank() }
    val retained=previous.blocks.filter { old ->
        if (old.arabic.isBlank()) false else {
            val a=NormalizedBubbleRect(old.left,old.top,old.right,old.bottom)
            fresh.none { new ->
                val b=NormalizedBubbleRect(new.left,new.top,new.right,new.bottom)
                val area=min(bubbleArea(a),bubbleArea(b))
                area>0 && bubbleIntersection(a,b)/area>=.6f
            }
        }
    }
    return current.copy(blocks=(fresh+retained).sortedWith(compareBy({it.top},{it.left})))
}
