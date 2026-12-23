package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class NarrationRecoveryPolicyTest {
    private fun rect(l: Float,t: Float,r: Float,b: Float)=NormalizedBubbleRect(l,t,r,b)

    @Test fun wideNarrationWithBorderOutsideTileCanBeSafelyGroupedAndCleaned() {
        val width=256;val height=360
        val pixels=IntArray(width*height){0xff9dc9f0.toInt()}
        // A rectangular caption intersects the top of the OCR tile, so flood-fill cannot enclose it.
        for(y in 0 until 160) for(x in 80 until 252) pixels[y*width+x]=-1
        val rows=listOf(rect(.48f,.12f,.84f,.17f),rect(.44f,.20f,.88f,.25f))
        for(row in rows) {
            for(y in (row.top*height).toInt()+1 until (row.bottom*height).toInt()-1)
                for(x in (row.left*width).toInt()+1 until (row.right*width).toInt()-1)
                    if(x%6<2) pixels[y*width+x]=0xff252525.toInt()
        }
        val region=requireNotNull(verifiedNarrationPaper(pixels,width,height,rows))
        assertTrue(rows.all { bubbleOwns(region,it) })
        val masks=rows.map { safeFlatLineInk(pixels,width,height,it,region,emptyList()) }
        assertNotNull(combineDialogueInk(masks))
        val fragments=listOf(OcrDialogueFragment("THE FAMILIAR",rows[0]),
            OcrDialogueFragment("AROMA OF COFFEE.",rows[1]))
        val result=groupBubbleDialogue(fragments,setOf(0,1),emptyList(),DialogueDirection.LEFT_TO_RIGHT) { ids,_ ->
            verifiedNarrationPaper(pixels,width,height,ids.map { rows[it] })
        }
        assertEquals("THE FAMILIAR AROMA OF COFFEE.",result.single().text)
        // A real dark separation / border prevents merging independent speech balloons.
        for(x in 80 until 252) pixels[67*width+x]=0xff111111.toInt()
        assertNull(verifiedNarrationPaper(pixels,width,height,rows))
    }

    @Test fun thickLetteringOnlyPassesWithIndependentlyVerifiedPaper() {
        val width=200;val height=100
        val pixels=IntArray(width*height){-1}
        val line=rect(.21f,.35f,.78f,.58f)
        for(y in 35..57) for(x in 42..155) if(x%5<3) pixels[y*width+x]=0xff252525.toInt()
        val paper=requireNotNull(verifiedNarrationPaper(pixels,width,height,listOf(line)))
        assertNull(safeFlatLineInk(pixels,width,height,line,paper,emptyList()))
        assertNotNull(safeFlatLineInk(pixels,width,height,line,paper,emptyList(),verifiedDensePaper=true))
        // Even dense-text mode must preserve colored content.
        pixels[45*width+70]=0xffaa3344.toInt()
        assertNull(safeFlatLineInk(pixels,width,height,line,paper,emptyList(),verifiedDensePaper=true))
    }

    @Test fun noEraseWhenArtOrCreditIntersectsNarration() {
        val width=200;val height=200
        val pixels=IntArray(width*height){-1}
        val lines=listOf(rect(.3f,.4f,.65f,.46f))
        assertNull(verifiedNarrationPaper(pixels,width,height,lines,listOf(rect(.25f,.37f,.34f,.43f))))
        for(y in 76..95) for(x in 125..145) pixels[y*width+x]=0xff5b8eaa.toInt()
        assertNull(verifiedNarrationPaper(pixels,width,height,lines))
    }

    @Test fun healthyGlobalOCRDoesNotWasteCropPassesButMissingTextIsRescanned() {
        assertFalse(needsBubbleRescan(listOf("THE FAMILIAR","AROMA OF COFFEE.")))
        assertTrue(needsBubbleRescan(emptyList()))
        assertTrue(needsBubbleRescan(listOf("TEMPLESCAN.NET")))
        assertTrue(needsBubbleRescan(listOf("�")))
    }

    @Test fun retryCannotErasePriorReadablePartialPage() {
        val a=TranslatedTextBlock("Coffee","قهوة",.2f,.1f,.4f,.18f)
        val b=TranslatedTextBlock("Tea","شاي",.2f,.5f,.4f,.58f)
        val prior=TranslatedReaderPage(4,listOf(a),"partial")
        val failed=TranslatedReaderPage(4,emptyList(),"retry failed")
        assertEquals(listOf(a),keepPartialTranslation(prior,failed).blocks)
        val partial=TranslatedReaderPage(4,listOf(b),"partial")
        assertEquals(listOf(a,b),keepPartialTranslation(prior,partial).blocks)
        val fresh=TranslatedReaderPage(4,listOf(b))
        assertEquals(fresh,keepPartialTranslation(prior,fresh))
        assertFalse(hasReadableTranslation(partial))
    }
}
