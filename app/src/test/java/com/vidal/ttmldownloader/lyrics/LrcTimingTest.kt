package com.vidal.ttmldownloader.lyrics

import org.junit.Assert.*
import org.junit.Test

class LrcTimingTest {
    private val early = "[00:00.10]Um\n[00:00.20]Dois\n[00:10.00]Três"
    private fun times(text: String) = LyricsTimeline.fromLrc(text).map { it.startMs }

    @Test fun negativeHeaderCanBeBakedIntoMarks() {
        val out = LyricsShift.shiftLrc("[offset:-500]\n[00:00.10]Um\n[00:10.00]Dois", -200)
        assertEquals(listOf(400L, 10300L), times(out))
        assertEquals("[offset:0]\n[00:00.40]Um\n[00:10.30]Dois", out)
    }

    @Test fun existingOffsetCanAvoidIntroducingAnArtificialTranslation() {
        val out = LyricsShift.shiftLrc("[offset:+50]\n$early", -300)
        assertEquals("[offset:+350]\n$early", out)
        assertEquals(listOf(0L, 0L, 9650L), times(out))
    }

    @Test fun neverCreatesAnUnapprovedCollision() {
        assertThrows(IllegalStateException::class.java) { LyricsShift.shiftLrc(early, -300) }
    }

    @Test fun metadataAndLineBreaksAreNotTiming() {
        val head = "\uFEFF[ti:[02:10.00] <00:20.00>]\r\n[ar:Autor]\r"
        val out = LyricsVoiceEdit.editLrc(head + early, emptyMap(), shiftMs = 100)
        assertEquals(head + "[00:00.20]Um\n[00:00.30]Dois\n[00:10.10]Três", out)
    }

    @Test fun explicitConsentIsBoundToTheExactOffset() {
        val source = "\uFEFF[ti:Teste]\r\n" + early.replace("\n", "\r\n")
        val request = assertThrows(OffsetConfirmation::class.java) {
            LyricsVoiceEdit.editLrc(source, emptyMap(), shiftMs = -300, approvedOffset = 200)
        }
        assertEquals(300L, request.value)
        val saved = LyricsVoiceEdit.editLrc(source, emptyMap(), shiftMs = -300, approvedOffset = request.value)
        assertEquals("\uFEFF[offset:+300]\r\n" + source.drop(1), saved)
        assertEquals(listOf(0L, 0L, 9700L), times(saved))
        // Um leitor sem suporte ao cabeçalho ainda encontra três linhas em tempos distintos.
        assertEquals(listOf(100L, 200L, 10000L), times(saved.substringAfter("\r\n")))
    }

    @Test fun preservesTiesThatReallyBelongToTheOriginal() {
        val source = "[offset:+500]\n[00:00.20]Dois\n[00:00.10]Um\n[00:00.100]One\n[00:10.00]Três"
        for (text in listOf(source, LyricsShift.shiftLrc(source, -300))) {
            val rows = LyricsTimeline.fromLrc(text)
            assertEquals(listOf("Um", "Dois", "Três"), rows.map { it.text })
            assertEquals(listOf("One", null, null), rows.map { it.translation })
            assertEquals(rows.last().startMs, rows[0].endMs)
            assertEquals(rows[0].endMs, rows[1].endMs)
            assertEquals(listOf("Um" to 0.0, "Dois" to 0.0), WordLrc.lrcLineStarts(text).take(2))
        }
    }

    @Test fun explicitVoicesAndWordSyncNeverBecomeTranslationsAtZero() {
        for (prefix in listOf("M: ", "F: ", "D: ", "v1: ", "v2: ", "v3: ", "v4: ", "v5: ", "<00:00.20>")) {
            val source = "[offset:500]\n[00:00.10]Um\n[00:00.10]${prefix}Dois\n[00:00.20]Três"
            val out = LyricsShift.shiftLrc(source, -250)
            assertEquals(source.replace("500", "750"), out)
            assertEquals(listOf("Um", "Dois", "Três"), LyricsTimeline.fromLrc(out).map { it.text })
        }
    }

    @Test fun existingNegativeOffsetAlsoCoversWordsBeforeTheLine() {
        val src = "  [OfFsEt:  -500 ] \r\n[00:01.00][00:11.00]M: <00:00.10>A<00:00.70>\n[bg: <00:00.20>B<00:00.80>]"
        val out = LyricsShift.shiftLrc(src, -300)
        assertEquals(src.replace("-500", "0").replace("01.00", "01.20").replace("11.00", "11.20")
            .replace("00.10", "00.30").replace("00.70", "00.90").replace("00.20", "00.40").replace("00.80", "01.00"), out)
        val words = LyricsTimeline.fromLrc(out).flatMap { it.words }
        assertEquals(listOf(300L, 400L, 10300L, 10400L), words.map { it.startMs })
        assertEquals(listOf(900L, 1000L, 10900L, 11000L), words.map { it.endMs })
    }

    @Test fun repeatedHeadersMustAgreeAndStayInPlace() {
        val headers = "[offset:-500]\n[ti:Canção]\n[OFFSET: -500 ]\n"
        val out = LyricsShift.shiftLrc(headers + early, -200)
        assertTrue(out.startsWith(headers.replace("-500", "0")))
        assertEquals(listOf(400L, 500L, 10300L), times(out))
        for (bad in listOf("[offset:bad]", "[offset:99999999999999999999]", "[offset:1]\n[offset:2]", "[offset:100]trailing")) {
            assertThrows(IllegalStateException::class.java) { LyricsShift.shiftLrc("$bad\n$early", 100) }
        }
        assertThrows(IllegalStateException::class.java) { LyricsShift.shiftLrc(early, Long.MIN_VALUE) }
    }

    @Test fun impossiblePositiveCollisionIsRejectedEvenForDistinctSingers() {
        val src = "[offset:+500]\n[00:00.10]M: Um\n[00:00.20]F: Dois"
        assertThrows(IllegalStateException::class.java) { LyricsShift.shiftLrc(src, 100) }
    }

    @Test fun preservesEncodingAndBomOnSave() {
        for (cs in listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE, charset("windows-1252"), charset("GBK"))) {
            val text = if (cs == charset("GBK")) early.replace("Três", "你好") else early
            val prefixes = if (cs.name().startsWith("UTF")) listOf("", "\uFEFF") else listOf("")
            for (prefix in prefixes) {
                val bytes = (prefix + text).toByteArray(cs)
                val read = LyricsText.read(bytes)
                assertTrue(read.encoding.matches(read.text, bytes))
                val saved = read.encoding.encode(LyricsShift.shiftLrc(read.text, 1000))
                assertArrayEquals((prefix + text.replace("00:00", "00:01").replace("00:10", "00:11")).toByteArray(cs), saved)
            }
        }
    }

    @Test fun conversionsProtectMetadataAndRoles() {
        val src = "[offset:+500]\n$early"
        val ttml = LyricsConvert.lrcToTtml(src)
        assertFalse(ttml.contains("x-translation"))
        assertEquals(listOf("Um", "Dois", "Três"), LyricsTimeline.parseText("x.ttml", ttml).map { it.text })
        val head = "\uFEFF[ti:<00:01.00>]\r\n"
        val line = "[00:00.10][00:00.20]M: Um [00:00.25]dois"
        assertEquals(head + line.replace("[00:00.25]", ""), LyricsConvert.lrcToLine(head + line))
    }

    @Test fun mergeRespectsDuetsAndExistingTranslations() {
        val duet = "[offset:+500]\n[00:00.10]M: First line\n[00:00.10]F: Second line"
        val old = "[00:00.10]First line\n[00:00.10]Um\n[00:00.20]Second line\n[00:00.20]Dois"
        assertEquals(duet, LyricsMerge.merge(duet, false, "x.lrc", old).text)
        val separate = duet.replace("00:00.10]F", "00:00.20]F")
        val result = LyricsMerge.merge(separate, false, "x.lrc", old)
        assertEquals(listOf("Um", "Dois"), LyricsTimeline.fromLrc(result.text).map { it.translation })
        assertEquals(result.text, LyricsMerge.merge(result.text, false, "x.lrc", old).text)
    }

    @Test fun uncensorEditsASecondVoiceButSkipsAnActualTranslation() {
        val src = "\uFEFF[offset:+500]\r[00:00.10]M: Paper boats are drifting\r[00:00.10]F: What the f*** is this\r" +
            "[00:00.20]All the way home\r[00:00.20]Todo o caminho f***"
        val result = UncensorLrc.applyLrc(src, "Paper boats are drifting What the fuck is this All the way home")
        assertEquals(src.replaceFirst("f***", "fuck"), result.text)
    }

    @Test fun clippedWordInARepeatedRowUsesItsWrittenTime() {
        val source = "[offset:+500]\n[00:00.10][00:10.10]<00:00.30>A<00:01.00>\n[bg: <00:00.15>B]"
        val out = LyricsShift.shiftLrc(source, -200)
        assertEquals(listOf(0L, 9400L), times(out))
        assertEquals(listOf(0L, 0L, 9600L, 9450L), LyricsTimeline.fromLrc(out).flatMap { it.words }.map { it.startMs })
    }

    @Test fun clippingMatrixPreservesOriginalRolesAndEffectiveTimes() {
        val body = "[00:00.10][00:20.10]M: <00:00.05>A<00:00.75>\n[bg: <00:00.15>B]\n" +
            "[00:00.10][00:20.10]One\n[00:00.35]F: C\n[00:10.00]D: D"
        for (header in listOf(-800, -100, 0, 100, 300, 500)) {
            for (ms in listOf(-1200L, -500L, -350L, -180L, -80L, -5L, 1L, 300L)) {
                val source = "[offset:$header]\n$body"
                if (header >= 350 && ms > 0) {
                    assertThrows(IllegalStateException::class.java) { LyricsShift.shiftLrc(source, ms) }
                    continue
                }
                val out = LyricsShift.shiftLrc(source, ms)
                fun expected(raw: Long) = ((raw - header).coerceAtLeast(0L) + ms).coerceAtLeast(0L)
                val lines = LyricsTimeline.fromLrc(out)
                assertEquals(listOf(100L, 350L, 10000L, 20100L).map(::expected), lines.map { it.startMs })
                assertEquals(listOf("One", null, null, "One"), lines.map { it.translation })
                assertEquals(listOf("M", "F", "D", "M"), lines.map { it.lrcVoice })
                assertEquals(listOf(50L, 150L, 20050L, 20150L).map(::expected), lines.flatMap { it.words }.map { it.startMs })
                assertEquals(listOf(750L, 20750L).map(::expected), lines.flatMap { it.words }.mapNotNull { it.endMs })
            }
        }
    }

    @Test fun aPlainRepeatedRowCanStayGroupedWhenOneStartClips() {
        val src = "[ar:Artista]\r\n  [00:00.10][00:10.10]M:  Refrão  \n[00:00.10][00:10.10]Chorus"
        val out = LyricsShift.shiftLrc(src, -200)
        assertEquals(src.replace("00:00.10", "00:00.00").replace("00:10.10", "00:09.90"), out)
        assertEquals(listOf("Chorus", "Chorus"), LyricsTimeline.fromLrc(out).map { it.translation })
    }
}
