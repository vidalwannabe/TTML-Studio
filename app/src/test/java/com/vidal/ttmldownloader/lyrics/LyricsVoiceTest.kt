package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit.VoiceTag.*
import org.junit.Assert.*
import org.junit.Test

class LyricsVoiceTest {
    private fun ttml(decls: String, body: String) =
        """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><head><metadata>$decls</metadata></head><body><div>$body</div></body></tt>"""
    private fun person(id: String) = """<ttm:agent type="person" xml:id="$id"/>"""
    private fun p(n: Int, agent: String?, text: String) =
        """<p begin="${n}s" end="${n + 1}s"${agent?.let { " ttm:agent=\"$it\"" }.orEmpty()}>$text</p>"""
    private fun tags(xml: String) = LyricsVoiceEdit.readTags("x.ttml", xml)
    private fun lrc(xml: String) = LyricsConvert.ttmlToLrc(xml, true).text

    @Test fun allSubsetsSurviveBothProfilesAndRoundTrip() {
        for (mask in 1..31) {
            val ids = (1..5).filter { mask and (1 shl (it - 1)) != 0 }
            val src = ids.joinToString("\n") { "[00:0$it.00]v$it: Voice $it" } + "\n[00:09.00]No singer"
            val xml = LyricsConvert.lrcToTtml(src)
            for (out in listOf(xml, TtmlStandard.toApple(xml))) {
                assertEquals(LyricsVoiceEdit.readTags("x.lrc", src), tags(out))
                assertEquals(src, lrc(out).trim())
                assertEquals(ids.map { "v$it" }.toSet(), TtmlInfo.of(out).voices)
                assertEquals(ids.size, Regex("<ttm:agent ").findAll(out).count())
            }
        }
    }

    @Test fun sparseIdsAndCustomNamesKeepTheirSlots() {
        val custom = """<ttm:agent xml:id="anna" type="person"><ttm:name>Anna</ttm:name></ttm:agent>"""
        val xml = ttml(custom + person("v5") + person("v1"), p(1, "v5", "A") + p(2, "anna", "B") + p(3, "v1", "C"))
        assertEquals(listOf(V5, V2, V1), tags(xml))
        val edited = LyricsVoiceEdit.editTtml(xml, mapOf(2 to V4))
        assertEquals(listOf(V5, V2, V4), tags(edited))
        assertTrue(edited.contains(custom + person("v5") + person("v1")))
        assertFalse(edited.contains(person("v3")))
    }

    @Test fun repeatedRowsAndExtraVoicesSurvive() {
        val src = "[00:01.00][00:05.00]v7: <00:01.00>Hey<00:01.50>\n[bg: (ah)]\n[00:01.00][00:05.00]Oi\n[00:10.00]v8: Bye"
        val xml = LyricsConvert.lrcToTtml(src)
        val back = LyricsTimeline.fromLrc(lrc(xml))
        assertEquals(listOf("v7","v7","v8"), back.map { it.lrcVoice })
        assertEquals(listOf("Oi","Oi",null), back.map { it.translation })
        assertEquals(listOf("(ah)","(ah)",""), back.map { it.bgText })
    }

    @Test fun mergeAllFormatPairsAndKeepExplicitDestination() {
        val src = "[00:01.00]v3: First line\n[00:02.00]v5: Second line\n[00:03.00]v4: Third line"
        val dest = "[00:01.00]First line\n[00:02.00]Second line\n[00:03.00]v2: Third line"
        for (a in listOf(true, false)) for (b in listOf(true, false)) {
            val result = LyricsMerge.merge(if (a) LyricsConvert.lrcToTtml(dest) else dest, a,
                if (b) "x.ttml" else "x.lrc", if (b) LyricsConvert.lrcToTtml(src) else src)
            assertEquals(listOf(V3,V5,V2), LyricsVoiceEdit.readTags(if (a) "x.ttml" else "x.lrc", result.text))
        }
    }

    @Test fun simultaneousSingersNeedNoJitter() {
        val xml = ttml(person("v3")+person("v4"), p(1,"v3","One") + p(1,"v4","Two"))
        assertEquals(listOf(1000L,1000L), LyricsTimeline.fromLrc(lrc(xml)).map { it.startMs })
    }

    @Test fun groupIdentityUsesTypeAndNeverStealsAnXmlId() {
        val xml = ttml(person("v1000") + """<ttm:agent type="other" xml:id="solo"/>""",
            p(1,"v1000","Solo") + p(2,"solo","Different") + p(3,null,"Together"))
        val out = LyricsVoiceEdit.editTtml(xml, mapOf(2 to GP))
        assertEquals(listOf(EXTRA,EXTRA,GP), tags(out))
        assertTrue(out.contains(person("v1000")))
        assertFalse(LyricsVoice.Catalog(out).invalid)
        val apple = ttml("""<ttm:agent xml:id="v2000" type="other"/>""", p(1,"v2000","Group"))
        assertEquals(listOf(GP), tags(apple))
        assertTrue(lrc(apple).contains("D: Group"))
    }

    @Test fun onlyChangesTheRequestedAttributeAndNeverTouchesComments() {
        val decls = "<!--" + person("v4") + "-->" + person("v1") + person("v4")
        val xml = ttml(decls, p(1, "v1", "One").replace("ttm:agent=\"v1\"", "xml:lang='en' ttm:agent = 'v1'") +
            p(2, "v4", "Other"))
        assertEquals(xml.replace("'v1'","'v4'"), LyricsVoiceEdit.editTtml(xml,mapOf(0 to V4)))
        val missing = ttml("<!--" + person("v4") + "-->", p(1,null,"Hey"))
        val out = LyricsVoiceEdit.editTtml(missing,mapOf(0 to V4))
        assertTrue(out.contains("-->" + person("v4")))
        assertEquals(listOf(V4), tags(out))
    }

    @Test fun mixedLrcConventionsAndExtraVoicesStayDistinct() {
        val tokens = listOf("v1","M","v2","F","v3","v7","v8","D")
        val src = tokens.mapIndexed { i, v -> "[00:0$i.00]$v: Row $i" }.joinToString("\n")
        val out = LyricsConvert.lrcToTtml(src)
        assertEquals(tokens.size, TtmlInfo.of(out).voices.size)
        assertEquals(src, lrc(out).trim())
        assertEquals(listOf(EXTRA,EXTRA), tags(out).subList(5,7))
        val edited = LyricsVoiceEdit.editTtml(out, mapOf(4 to V5))
        assertEquals(tokens.toMutableList().apply { set(4,"v5") }, LyricsTimeline.fromLrc(lrc(edited)).map { it.lrcVoice })
    }

    @Test fun multiAgentAndUntimedLossAreReported() {
        val xml = ttml(person("v3")+person("v4"), p(1,"v3 v4","Duet"))
        assertEquals(setOf("v3","v4"), TtmlInfo.of(xml).voices)
        assertTrue(LyricsConvert.ttmlToLrc(xml, false).lostSingers)
        val plain = ttml(person("v5"), """<p ttm:agent="v5">Plain</p>""")
        assertTrue(LyricsConvert.ttmlToLrc(plain, false).lostSingers)
        val nested = ttml(person("v3"), p(1, null, """<span ttm:agent="v3">One</span>"""))
        assertTrue(LyricsConvert.ttmlToLrc(nested,false).lostSingers)
    }

    @Test fun simultaneousPlainLinesCannotBecomeTranslations() {
        val xml = ttml("",p(1,null,"A")+p(1,null,"B"))
        assertThrows(IllegalStateException::class.java) { lrc(xml) }
        val close = ttml("",p(1,null,"A")+p(1,null,"B").replace("1s","1.001s"))
        assertEquals(listOf(1000L,1001L), LyricsTimeline.fromLrc(lrc(close)).map { it.startMs })
    }

    @Test fun splitRefrainsWithDifferentVoicesDuringMerge() {
        val dest = "[00:01.00][00:05.00]<00:01.00>Chorus<00:01.50>\n[bg: <00:01.25>Echo]"
        val old = "[00:01.00]v3: Chorus\n[00:05.00]v5: Chorus"
        val merged = LyricsMerge.merge(dest,false,"old.lrc",old).text
        assertEquals(listOf(V3,V5), LyricsVoiceEdit.readTags("x.lrc",merged))
        assertEquals(listOf(1000L,1250L,5000L,5250L), LyricsTimeline.fromLrc(merged).flatMap { it.words }.map { it.startMs })
        assertNull(LyricsMerge.replacementRisk(merged,false,listOf("old.lrc" to old)))
    }

    @Test fun preserveNamesAndReportUnrepresentableMetadata() {
        val decl = """<ttm:agent xml:id="artistA" type="person"><ttm:name>Anna</ttm:name></ttm:agent>"""
        val src = ttml(decl,p(1,"artistA","Sing here"))
        val dest = ttml(person("v3"),p(1,null,"Sing here")+p(2,null,"Unmatched"))
        val out = LyricsMerge.merge(dest,true,"old.ttml",src).text
        assertTrue(out.contains(person("v3")+decl))
        assertEquals(listOf(V1,NONE), tags(out))
        val old = listOf("old.ttml" to src)
        assertNull(LyricsMerge.replacementRisk(out,true,old))
        val result = LyricsConvert.ttmlToLrc(src,false)
        assertTrue(result.lostMetadata)
        assertNotNull(LyricsMerge.replacementRisk(result.text,false,old))
    }

    @Test fun replacementChecksIdsPerLineEvenWhenCountsMatch() {
        val old = "[00:01.00]v3: First\n[00:02.00]v5: Second"
        val inputs = listOf("old.lrc" to old)
        val conflicting = ttml(person("v3")+person("v5"),p(1,"v5","First")+p(2,"v3","Second"))
        val result = LyricsMerge.mergeAll(conflicting,true,inputs)
        assertEquals(conflicting,result.text)
        assertNotNull(LyricsMerge.replacementRisk(result.text,true,inputs))
        val ok = TtmlStandard.toApple(LyricsConvert.lrcToTtml(old))
        assertNull(LyricsMerge.replacementRisk(ok,true,inputs))
        assertNotNull(LyricsMerge.replacementRisk(ok.replace(person("v5"),""),true,inputs))
    }

    @Test fun duplicateOrConflictingXmlIdsPreventAnUnsafeEdit() {
        for (decl in listOf(person("v1")+person("v1"),"""<metadata xml:id="v5"/>""")) {
            val xml = ttml(decl,p(1,null,"Sample"))
            assertThrows(IllegalStateException::class.java) { LyricsVoiceEdit.editTtml(xml,mapOf(0 to V5)) }
        }
    }

    @Test fun metadataPrefixAndRolesSurviveEdits() {
        val xml = ttml(person("v3") + person("v5"),
            p(1,"v3","Words<span ttm:role=\"x-translation\">Palavras</span><span ttm:role=\"x-bg\">Echo</span>"))
            .replace("xmlns:ttm=", "xmlns:meta=").replace("ttm:", "meta:")
        val out = LyricsVoiceEdit.editTtml(xml, mapOf(0 to V5))
        assertEquals(xml.replace("meta:agent=\"v3\"","meta:agent=\"v5\""), out)
        assertEquals(listOf(V5),tags(out))
        assertEquals(setOf("v5"),TtmlInfo.of(out).voices)
        assertTrue(TtmlInfo.of(out).hasBg)
        val line = LyricsTimeline.fromLrc(lrc(out)).single()
        assertEquals("Echo",line.bgText)
        assertEquals("Palavras",line.translation)
    }

    @Test fun ambiguousRepetitionsStayUnassigned() {
        val old = "[00:01.00]v3: Chorus\n[00:05.00]v4: Chorus"
        val dest = "[00:03.00]Chorus"
        assertEquals(dest, LyricsMerge.merge(dest, false, "x.lrc", old).text)
        assertNotNull(LyricsMerge.replacementRisk(dest,false,listOf("x.lrc" to old)))
    }

    @Test fun aSingleExplicitSingerIsNotAnEmptyFile() {
        val old = "[00:01.00]v2: Another part\n[00:02.00]D: Together now"
        for (id in listOf("v1","voice1","v1000")) {
            val dest = ttml(person(id),p(1,id,"Another part") + "<p/>" + p(2,id,"Together now"))
            val result = LyricsMerge.merge(dest,true,"x.lrc",old)
            assertEquals(dest,result.text)
            assertNotNull(LyricsMerge.replacementRisk(result.text,true,listOf("x.lrc" to old)))
        }
    }

    @Test fun timeAndVoiceEditsPreserveOtherRolesAndRawIds() {
        val body = """<span begin="1s" end="1.5s">Hey</span><span ttm:role="x-roman">Hei</span>""" +
            """<span ttm:role="x-translation">Oi</span><span ttm:role="x-bg">Echo</span>"""
        val input = ttml(person("v3")+person("v7"), p(1,"v3",body) + p(3,"v7","Other"))
        val changed = LyricsVoiceEdit.editTtml(input, mapOf(0 to V5))
        assertTrue(changed.contains(body))
        val shifted = LyricsShift.shiftTtml(changed,50)
        val lines = LyricsTimeline.fromTtml(shifted)
        assertEquals(listOf("v5","v7"),lines.map { it.identity?.id })
        assertEquals("Hei",lines[0].roman)
        assertEquals("Oi",lines[0].translation)
        assertEquals("Echo",lines[0].bgText)
        assertEquals(1050L,lines[0].words.single().startMs)
    }
}
