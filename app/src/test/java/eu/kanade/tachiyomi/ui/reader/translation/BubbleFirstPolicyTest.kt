package eu.kanade.tachiyomi.ui.reader.translation

import org.junit.Assert.*
import org.junit.Test

class BubbleFirstPolicyTest {
    private fun rect(l: Float, t: Float, r: Float, b: Float) = NormalizedBubbleRect(l,t,r,b)
    @Test fun completeUppercaseThoughtAndSeparateSpeechAndCredit() {
        val thought = rect(.07f,.15f,.63f,.31f)
        val speech = rect(.10f,.72f,.55f,.84f)
        val fragments = listOf(
            OcrDialogueFragment("A BIT...",rect(.28f,.26f,.42f,.28f)),
            OcrDialogueFragment("I MUST'VE",rect(.24f,.18f,.46f,.20f)),
            OcrDialogueFragment("FALLEN ASLEEP FOR",rect(.15f,.22f,.55f,.24f)),
            OcrDialogueFragment("TEMPLESCAN.NET",rect(.02f,.58f,.28f,.61f)),
            OcrDialogueFragment("BREAK TIME IS",rect(.16f,.76f,.48f,.78f)),
            OcrDialogueFragment("ALMOST OVER...",rect(.15f,.79f,.49f,.81f)),
        )
        val groups = groupBubbleDialogue(fragments, fragments.indices.toSet(), listOf(thought,speech), DialogueDirection.LEFT_TO_RIGHT) { _,_ -> null }
        assertEquals(listOf("I MUST'VE FALLEN ASLEEP FOR A BIT...", "BREAK TIME IS ALMOST OVER..."),groups.map { it.text })
        assertEquals(listOf(thought,speech),groups.map { it.contour })
    }
    @Test fun exactEnclosureRequiredForFallbackAndProtectedCorrections() {
        val fragments = listOf(
            OcrDialogueFragment("MISS HAE-SOO,",rect(.2f,.3f,.5f,.33f)),
            OcrDialogueFragment("WAIT.",rect(.27f,.34f,.42f,.37f)),
        )
        val candidate = rect(.12f,.27f,.62f,.43f)
        val ungrouped = groupBubbleDialogue(fragments,setOf(0,1),emptyList(),DialogueDirection.LEFT_TO_RIGHT) { _,_ -> null }
        assertEquals(2,ungrouped.size)
        val protected = groupBubbleDialogue(fragments,setOf(0,1),listOf(candidate),DialogueDirection.LEFT_TO_RIGHT,setOf(0)) { _,_ -> null }
        assertEquals(2,protected.size)
        val grouped = groupBubbleDialogue(fragments,setOf(0,1),emptyList(),DialogueDirection.LEFT_TO_RIGHT) { _,_ -> candidate }
        assertEquals("MISS HAE-SOO, WAIT.",grouped.single().text)
    }
    @Test fun independentEnclosureFindsThreeBalloonsWithoutAnyOCR() {
        val w=200; val h=512
        val paper=0xffffffff.toInt()
        val pixels=IntArray(w*h){0xff53644e.toInt()}
        val expected = listOf(rect(.12f,.08f,.62f,.23f),rect(.2f,.45f,.70f,.58f),rect(.08f,.76f,.48f,.88f))
        for (box in expected) {
            val left=(box.left*w).toInt();val right=(box.right*w).toInt();val top=(box.top*h).toInt();val bottom=(box.bottom*h).toInt()
            for(y in top until bottom) for (x in left until right) {
                val nx=(x-(left+right)/2f)/((right-left)/2f);val ny=(y-(top+bottom)/2f)/((bottom-top)/2f)
                if(nx*nx+ny*ny < .96f) pixels[y*w+x]=paper
            }
            for(y in (top+bottom)/2-2..(top+bottom)/2+2) for(x in left+25 until right-25) if(x%4<2) pixels[y*w+x]=0xff555555.toInt()
        }
        // Open white gutters must be rejected even with no OCR.
        for(y in 0..20) for(x in 0 until w) pixels[y*w+x]=paper
        val found=findEnclosedBubbleRegions(pixels,w,h)
        assertEquals(3,found.size)
        for(box in expected) assertTrue(found.any { bubbleIntersection(box,it)/bubbleArea(box) > .85f })
    }
    @Test fun flatLineRepairRejectsCreditsAndChangesOnlyLocalInkRegion() {
        val w=120;val h=100
        val p=IntArray(w*h){-1}
        val bubble=rect(.12f,.15f,.88f,.85f);val glyph=rect(.3f,.44f,.70f,.56f)
        for(y in 45..53) for(x in 38..81) if(x%5<2) p[y*w+x]=0xff666666.toInt()
        val mask=requireNotNull(safeFlatLineInk(p,w,h,glyph,bubble,emptyList()))
        assertEquals(1,mask.spans.size)
        assertTrue(bubbleOwns(bubble,mask.spans.single()))
        assertNull(safeFlatLineInk(p,w,h,glyph,bubble,listOf(rect(.25f,.42f,.42f,.50f))))
        p[49*w+42]=0xffca6666.toInt()
        assertNull(safeFlatLineInk(p,w,h,glyph,bubble,emptyList()))
    }
    @Test fun offlineInputAndContextAwareTitlesAndNoDomainInDialogue() {
        assertEquals("I must've fallen asleep for a bit...",prepareEnglishBubble("I MUST'VE FALLEN ASLEEP FOR A BIT..."))
        assertEquals("Miss Hae-Soo, wait.",prepareEnglishBubble("MISS HAE-SOO, WAIT."))
        assertEquals("آنسة هاي سو، انتظري.",correctEnglishBubbleArabic("MISS HAE-SOO, WAIT.","ملكة جمال هاي سو، انتظري."))
        assertEquals("حاضر يا سيدي.",correctEnglishBubbleArabic("YES, BOSS.","نعم، مدرب."))
        assertEquals("أفتقدك",correctEnglishBubbleArabic("I MISS YOU","أفتقدك"))
        assertTrue(isNonDialogueCredit("TEMPLESCAN.NET"))
        assertFalse(isNonDialogueCredit("Visit example.com"))
        assertFalse(preferBubbleCrop(listOf("MISS HAE-SOO, WAIT."),listOf("WE 000 JUNK QUERY WAIT!")))
        assertTrue(preferBubbleCrop(listOf("BREAK TIME IS"),listOf("BREAK TIME IS","ALMOST OVER...")))
        assertTrue(preferBubbleCrop(emptyList(),listOf("YES, BOSS.")))
    }
}
