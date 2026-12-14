package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit.VoiceTag.*
import org.junit.Assert.*
import org.junit.Test

class EditorIntegrityTest {
    private fun tt(body: String) = """<tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>$body</div></body></tt>"""

    @Test fun emptyTimeMarkersNeverReorderEdits() {
        for (empty in listOf("<span begin='1s'/>", "<span begin='1s'></span>")) {
            val src = tt("<p>$empty<span begin='9s' end='10s'>Late</span></p><p/><p> </p><p begin='5s' end='6s'>Early</p>")
            val out = LyricsVoiceEdit.editTtml(src, mapOf(0 to V2))
            assertEquals(listOf("Early", "Late"), LyricsTimeline.fromTtml(out).map { it.text })
            assertEquals(listOf(V2, NONE), LyricsVoiceEdit.readTags("x.ttml", out))
        }
    }

    @Test fun standalonePromotionKeepsBothTimedSpansAndRemovesParagraphRole() {
        val src = tt("<p begin='10s' end='15s' ttm:role='x-bg'><span ttm:role='x-bg' begin='1s' end='2s'>Echo</span>" +
            "<span ttm:role='x-bg' begin='3s' end='4s'>Other</span></p>")
        val out = LyricsVoiceEdit.editTtml(src, mapOf(0 to V2))
        assertEquals(listOf(V2), LyricsVoiceEdit.readTags("x.ttml", out))
        assertEquals(LyricsTimeline.fromTtml(src).single().words.map { it.copy(background = false) },
            LyricsTimeline.fromTtml(out).single().words)
    }

    @Test fun promotedFramesAndAttributesStayWithTheVocal() {
        val attrs = "xml:id='bg1' xml:lang='fr' style='quiet'"
        val src = tt("<p begin='300f' end='450f'>Lead<span ttm:role='x-bg' $attrs begin='30f' end='60f'>Echo</span></p>")
        val out = LyricsVoiceEdit.editTtml(src, emptyMap(), mapOf(0 to V3))
        assertTrue(out, attrs in out)
        assertEquals(listOf(NONE, V3), LyricsVoiceEdit.readTags("x.ttml", out))
        val echo = LyricsTimeline.fromTtml(out).last()
        assertEquals(11000L, echo.startMs)
        assertEquals(12000L, echo.endMs)
    }

    @Test fun demotionRetainsDistantLineStartAndRoundTrips() {
        val src = "[offset:+50]\r\n[00:01.00]A\r\n[00:08.00]B"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(1 to BG))
        assertEquals(7950L, LyricsTimeline.fromLrc(out).single().words.single().startMs)
        val promoted = LyricsVoiceEdit.editLrc(out, emptyMap(), mapOf(0 to V2))
        assertEquals(listOf(950L, 7950L), LyricsTimeline.fromLrc(promoted).map { it.startMs })
    }

    @Test fun plainLrcSupportsVoiceEditsWithoutInventingTimes() {
        val src = "First\r\nSecond"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(1 to V4))
        assertEquals(listOf(NONE, V4), LyricsVoiceEdit.readTags("x.lrc", out))
        assertEquals(src, LyricsVoiceEdit.editLrc(out, mapOf(1 to NONE)))
        assertEquals("v4: Second", LyricsTimeline.parseText("x.txt", out).last().text)
    }

    @Test fun shiftingFramesDoesNotSerializeTheNormalizedPreview() {
        val src = tt("<!-- Keep -->\r\n<p begin='300f' end='450f'><![CDATA[one & two]]></p>")
        val out = LyricsShift.shiftTtml(src, 50)
        LyricsVoiceEdit.validateTtml(out)
        assertTrue(out.contains("<!-- Keep -->\r\n"))
        assertTrue(out.contains("<![CDATA[one & two]]>"))
        assertEquals(10050L, LyricsTimeline.fromTtml(out).single().startMs)
    }

    @Test fun rejectsBrokenXmlBeforeReplacingTheFile() {
        assertThrows(org.xml.sax.SAXException::class.java) {
            LyricsVoiceEdit.validateTtml(tt("<p><span>Broken</p>"))
        }
        assertThrows(IllegalStateException::class.java) {
            LyricsVoiceEdit.validateTtml("<!DOCTYPE tt>" + tt("<p>Test</p>"))
        }
    }

    @Test fun untaggedPromotionKeepsTheExactTimeWithoutCreatingATranslation() {
        val src = "[00:01.00]Lead\n[bg: Echo]"
        val out = LyricsVoiceEdit.editLrc(src, emptyMap(), mapOf(0 to NONE))
        val lines = LyricsTimeline.fromLrc(out)
        assertEquals(listOf("Lead", "Echo"), lines.map { it.text })
        assertEquals(listOf(1000L, 1000L), lines.map { it.startMs })
        assertNull(lines.first().translation)
    }

    @Test fun standaloneLrcBackingCanBecomeALead() {
        val src = "[00:01.00]\n[bg: Echo]"
        assertEquals(listOf(BG), LyricsVoiceEdit.readTags("x.lrc", src))
        val out = LyricsVoiceEdit.editLrc(src, mapOf(0 to V2))
        val line = LyricsTimeline.fromLrc(out).single { !it.isGap }
        assertEquals("Echo", line.text)
        assertEquals("v2", line.lrcVoice)
        assertEquals(1000L, line.startMs)
    }
}
