package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit.VoiceTag.*
import org.junit.Assert.*
import org.junit.Test

class LrcVoiceEditTest {
    private val chorus = "[00:10.00][00:40.00]<00:10.00>Olá <00:10.50>mundo<00:12.00>"
    private val backing = "[bg: <00:10.25>Ah<00:11.25>]"

    private fun lines(text: String) = LyricsTimeline.fromLrc(text)
    private fun tags(text: String) = LyricsVoiceEdit.readTags("x.lrc", text)

    @Test fun splitKeepsEveryWordAndEnd() {
        for (i in 0..1) {
            val out = LyricsVoiceEdit.editLrc(chorus, mapOf(i to V2))
            assertEquals(listOf(10000L, 10500L, 40000L, 40500L), lines(out).flatMap { it.words }.map { it.startMs })
            assertEquals(listOf(10500L, 12000L, 40500L, 42000L), lines(out).flatMap { it.words }.map { it.endMs })
            assertEquals(V2, tags(out)[i])
        }
    }

    @Test fun splitKeepsBackingAndTranslations() {
        val src = "$chorus\n$backing\n[bg: (oh)]\n[00:10.00][00:40.00]Hello world"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(1 to GP))
        assertEquals(listOf("Ah (oh)", "Ah (oh)"), lines(out).map { it.bgText })
        assertEquals(listOf(10250L, 40250L), lines(out).flatMap { it.words }.filter { it.background }.map { it.startMs })
        assertEquals(listOf("Hello world", "Hello world"), lines(out).map { it.translation })
    }

    @Test fun offsetKeepsDistinctRowsAtZeroInBothReaders() {
        val src = "[offset:+500]\n[00:00.10]A\n[00:00.20]B\n[00:10.00][00:40.00]C"
        assertEquals(4, lines(src).size)
        assertEquals(lines(src).size, tags(src).size)
        val out = LyricsVoiceEdit.editLrc(src, mapOf(1 to V4))
        assertNull(lines(out).first().translation)
        assertEquals(listOf(NONE, V4, NONE, NONE), tags(out))
        assertEquals("B", lines(src.replace("00:00.20", "00:00.10")).first().translation)
    }

    @Test fun partialPromotionKeepsMainWords() {
        val out = LyricsVoiceEdit.editLrc("$chorus\n$backing", mapOf(0 to V1), mapOf(1 to V3))
        assertEquals(listOf(V1, NONE, V3), tags(out))
        assertEquals(listOf(40000L, 40500L), lines(out)[1].words.map { it.startMs })
        assertEquals("Ah", lines(out)[0].bgText)
        assertEquals(40250L, lines(out)[2].words.single().startMs)
    }

    @Test fun uniformEditKeepsSharedLine() {
        val src = "$chorus\n$backing"
        assertEquals(src.replace("<00:10.00>", "v2: <00:10.00>"),
            LyricsVoiceEdit.editLrc(src, mapOf(0 to V2, 1 to V2)))
    }

    @Test fun unorderedInlineStampsAndImplicitFirstSyllable() {
        val src = "[00:40.000][00:10.005][01:20.123]F: Ol[00:40.40]á [00:40.60]世界[00:41.00]"
        val out = LyricsVoiceEdit.apply("x.elrc", src, mapOf(1 to NONE))
        assertEquals(listOf(V2, NONE, V2), tags(out))
        assertEquals(listOf(10005L, 40000L, 80123L), lines(out).map { it.startMs })
        for (l in lines(out)) {
            val start = l.startMs!!
            assertEquals(listOf(start, start + 400, start + 600), l.words.map { it.startMs })
            assertEquals(start + 1000, l.words.last().endMs)
            assertEquals("Olá 世界", l.text)
        }
        assertTrue(out.contains("[00:10.005]F: Ol[00:10.405]"))
    }

    @Test fun clippedOffsetUsesRawDeltaForBackgroundToo() {
        val src = "[offset:+500]\n[00:00.10][00:01.00]<00:00.20>A\n[bg: <00:00.30>B]"
        for (text in listOf(src, LyricsVoiceEdit.editLrc(src, mapOf(0 to V1)))) {
            assertEquals(listOf(0L, 500L), lines(text).map { it.startMs })
            assertEquals(listOf(0L, 0L, 600L, 700L), lines(text).flatMap { it.words }.map { it.startMs })
        }
    }

    @Test fun duplicatesAndGapsKeepTheirIndices() {
        val src = "[00:01.00]\n[00:10.00][00:10.00][00:40.00]M: <00:10.10>Vai\n[00:50.00]"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(2 to V5))
        assertEquals(listOf(NONE, V1, V5, V1, NONE), tags(out))
        assertEquals(listOf(10100L, 10100L, 40100L), lines(out).flatMap { it.words }.map { it.startMs })
        assertTrue(lines(out).first().isGap && lines(out).last().isGap)
    }

    @Test fun partialTranslationIsKeptWhenItsSiblingChanges() {
        val src = "[00:10.00]Hello\n[00:10.00][00:20.00]Olá"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(1 to V3))
        assertEquals("Olá", lines(out).first().translation)
        assertEquals(listOf(NONE, V3), tags(out))
    }

    @Test fun demotionAttachesToChronologicalParentOnly() {
        val src = "[00:10.00][00:40.00]Um\n[00:20.00][00:50.00]Do[00:20.30]is[00:21.00]\n[bg: <00:20.50>Ah]"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(3 to BG))
        assertEquals(listOf("", "Ah", "Dois Ah"), lines(out).map { it.bgText })
        assertEquals(listOf(50000L, 50300L, 50500L), lines(out).last().words.map { it.startMs })
        assertEquals(src, LyricsVoiceEdit.editLrc(src, mapOf(0 to BG)))
    }

    @Test fun simultaneousDemotionAndPromotion() {
        val src = "$chorus\n$backing\n[00:20.00]Ponte"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(1 to V5, 2 to BG), mapOf(2 to GP))
        assertEquals(listOf(NONE, V5, GP), tags(out))
        assertEquals(listOf("Ah", "Olá mundo", ""), lines(out).map { it.bgText })
        assertEquals(listOf(40000L, 40500L), lines(out)[1].words.map { it.startMs })
        assertEquals(40250L, lines(out).last().words.single().startMs)
    }

    @Test fun allPromotionsAndHourBoundary() {
        val src = "[00:59:59.995][01:00:10.125]A\n[bg: Hey]"
        val out = LyricsVoiceEdit.editLrc(src, emptyMap(), mapOf(0 to V1, 1 to V2))
        assertEquals(listOf(3599995L, 3599995L, 3610125L, 3610125L), lines(out).map { it.startMs })
        assertEquals(listOf(NONE, V1, NONE, V2), tags(out))
    }

    @Test fun rejectsLossOfTranslationOrAccidentalMerge() {
        val src = "[00:01.00]A\n[00:10.00][00:40.00]B\n[00:40.00]C"
        assertThrows(IllegalStateException::class.java) { LyricsVoiceEdit.editLrc(src, mapOf(2 to BG)) }
        val duet = "[00:01.00]A\n[00:01.00][00:02.00]v2: B"
        assertThrows(IllegalStateException::class.java) { LyricsVoiceEdit.editLrc(duet, mapOf(1 to NONE)) }
    }

    @Test fun repeatedSavesAndGlobalShift() {
        val src = "[offset:-100]\n$chorus\n$backing"
        val once = LyricsVoiceEdit.editLrc(src, mapOf(1 to V2))
        val shifted = LyricsVoiceEdit.editLrc(src, mapOf(1 to V2), shiftMs = 50)
        assertEquals(LyricsShift.shiftLrc(once, 50), shifted)
        val twice = LyricsVoiceEdit.editLrc(shifted, mapOf(0 to V4, 1 to V1))
        assertEquals(listOf(10150L, 40150L), lines(twice).map { it.startMs })
        assertEquals(listOf(10150L, 10650L, 10400L, 40150L, 40650L, 40400L),
            lines(twice).flatMap { it.words }.map { it.startMs })
        assertEquals(twice, LyricsVoiceEdit.editLrc(twice, mapOf(0 to V4, 1 to V1)))
    }

    @Test fun metadataAndLineEndingsSurviveSave() {
        for (nl in listOf("\n", "\r\n", "\r")) {
            val head = "\uFEFF[ar:Árvore]$nl[re:TTML Downloader]$nl"
            val tail = "[01:10.00]D:  Final  $nl"
            val src = "$head$chorus$nl$backing$nl$tail"
            val decoded = LyricsText.decode(src.toByteArray(), keepUtf8Bom = true)
            val out = AppMark.markVoicesEditedLrc(LyricsVoiceEdit.editLrc(decoded, mapOf(1 to GP)))
            assertTrue(out.startsWith(head + AppMark.LRC_VOICES_EDITED + nl))
            assertTrue(out.endsWith(tail))
            assertEquals(8, out.lines().count { it.isNotEmpty() })
        }
    }

    @Test fun generatedRepetitionsPreserveTimingAndVoices() {
        val voices = listOf(V1, V2, V3, V4, V5, GP, NONE)
        val random = kotlin.random.Random(52)
        repeat(100) {
            val times = (1..random.nextInt(2, 10)).map { it * 10000L + random.nextLong(999L) }.shuffled(random)
            val first = times.first()
            val src = times.joinToString("") { "[" + LyricsText.formatClockMs(it) + "]" } +
                "<${LyricsText.formatClockMs(first)}>A<${LyricsText.formatClockMs(first + 150)}>B" +
                "\n[bg: <${LyricsText.formatClockMs(first + 75)}>C]"
            val edits = times.indices.associateWith { voices.random(random) }
            val out = LyricsVoiceEdit.editLrc(src, edits)
            assertEquals(edits.values.toList(), tags(out))
            assertEquals(times.sorted().flatMap { listOf(it, it + 150, it + 75) },
                lines(out).flatMap { it.words }.map { it.startMs })
        }
    }

    @Test fun negativeTimingAtZeroKeepsOtherRepetitions() {
        val src = "[00:00.10][00:30.10]<00:00.10>Um <00:01.00>dois<00:02.00>\n[bg: <00:00.20>Ah]"
        for (edits in listOf(emptyMap(), mapOf(0 to V1, 1 to V1), mapOf(0 to V2))) {
            val out = LyricsVoiceEdit.editLrc(src, edits, shiftMs = -500L)
            assertEquals(listOf(0L, 29600L), lines(out).map { it.startMs })
            assertEquals(listOf(0L, 500L, 0L, 29600L, 30500L, 29700L), lines(out).flatMap { it.words }.map { it.startMs })
        }
    }

    @Test fun longSongAndLargeRefrain() {
        val times = (1L..400L).joinToString("") { "[" + LyricsText.formatClockMs(it * 10000) + "]" }
        val src = times + "<00:10.00>A <00:11.00>B<00:12.00>\n[bg: <00:10.50>C]"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(201 to V3))
        val parsed = lines(out)
        assertEquals(400, parsed.size)
        assertEquals(4000500L, parsed.last().words.last().startMs)
        assertEquals(tags(out), LyricsVoiceEdit.readTags("x.lrc", out, parsed))
        assertEquals(V3, tags(out)[201])
    }

    @Test fun combinedShiftStartsFromClippedPreviewTime() {
        val src = "[offset:+501]\n[00:00.10][00:10.10]<00:00.20>A<00:00.80>\n[bg: <00:00.30>B]"
        val out = LyricsVoiceEdit.editLrc(src, mapOf(1 to V2), shiftMs = 50)
        assertEquals(listOf(50L, 9649L), lines(out).map { it.startMs })
        assertEquals(listOf(50L, 50L, 9749L, 9849L), lines(out).flatMap { it.words }.map { it.startMs })
        assertEquals(349L, lines(out).first().words.first().endMs)
        assertTrue(out.startsWith("[offset:+501]"))
    }

    @Test fun removingVoiceDoesNotTurnFirstWordIntoAnotherRepetition() {
        val src = "[00:10.00][00:40.00]M: [00:10.10]Hey[00:10.50]"
        for (edits in listOf(mapOf(1 to NONE), mapOf(0 to NONE, 1 to NONE))) {
            val out = LyricsVoiceEdit.editLrc(src, edits)
            assertEquals(listOf(10100L, 40100L), lines(out).map { it.words.single().startMs })
            assertEquals(NONE, tags(out).last())
        }
    }
}
