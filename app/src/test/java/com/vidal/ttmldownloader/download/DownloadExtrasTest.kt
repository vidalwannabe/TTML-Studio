package com.vidal.ttmldownloader.download

import com.vidal.ttmldownloader.download.processing.DownloadExtras
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.net.ZarzLyrics
import org.junit.Assert.*
import org.junit.Test

class DownloadExtrasTest {
    private val raw = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p key="line" begin="00:00:04.000" end="00:00:05.000">雪</p></div></body></tt>"""
    private val inline = LyricOptions(Translation(true, "pt-BR", ExtraFormat.INLINE), Romanization(true, ExtraFormat.APPLE))
    private val alternatives = listOf(
        Alternative(false, "pt-PT", "line", "wrong locale"),
        Alternative(false, "pt-BR", "line", "Neve"),
        Alternative(true, "ja-Latn", "line", "yuki")
    )
    private val result = ZarzLyrics.Result(raw.toByteArray(), null, null, null, alternatives)

    @Test fun oneOptionalLookupForBothExtras() {
        var calls = 0
        val (xml, note) = DownloadExtras(inline).prepare(raw, true, null) { calls++; result }
        assertEquals(1, calls)
        assertTrue(note.contains("from Zarz"))
        assertTrue(xml.contains("x-translation"))
        assertTrue(xml.contains("transliterations"))
        assertFalse(xml.contains("wrong locale"))
        val line = LyricsTimeline.fromTtml(xml).single()
        assertEquals("Neve", line.translation)
        assertEquals("yuki", line.roman)
    }

    @Test fun metadataFromPrimaryNeedsNoSecondRequest() {
        val (xml, _) = DownloadExtras(inline).prepare(raw, true, result) { error("unexpected lookup") }
        assertEquals("Neve", LyricsTimeline.fromTtml(xml).single().translation)
    }

    @Test fun noTranslationDoesNotRemoveRomanization() {
        val options = inline.copy(translation = Translation(false))
        val (out, _) = DownloadExtras(options).prepare(raw, true, result) { error("unexpected lookup") }
        val line = LyricsTimeline.fromTtml(out).single()
        assertNull(line.translation)
        assertEquals("yuki", line.roman)
    }

    @Test fun existingTranslationsSurviveSmartMergeWithBothDownloadsOff() {
        val disabled = DownloadExtras(LyricOptions(Translation(false), Romanization(false)))
        val (current, _) = DownloadExtras(inline).prepare(raw, true, result) { null }
        val (fresh, _) = disabled.prepare(current, true, null) { error("unexpected lookup") }
        assertNull(LyricsTimeline.fromTtml(fresh).single().roman)
        val merged = disabled.formatMerged(LyricsMerge.merge(fresh, true, "old.ttml", current).text)
        val line = LyricsTimeline.fromTtml(merged).single()
        assertEquals("pt-BR", line.translationLanguage)
        assertEquals("Neve", line.translation)
        assertEquals("ja-Latn", line.romanLanguage)
        assertEquals("yuki", line.roman)
    }

    @Test fun failedLookupKeepsOriginalTextWithoutAddingReportDetails() {
        val (text, report) = DownloadExtras(inline).prepare(raw, true, null) { null }
        assertEquals(raw, text)
        assertEquals("", report)
    }
    @Test fun lineSyncedLrcDoesNotReportMissingExtras() {
        val lrc = "[00:04.00]Snow"
        val (text, report) = DownloadExtras(inline).prepare(lrc, false, null) { error("unexpected lookup") }
        assertEquals(lrc, text)
        assertEquals("", report)
    }
}
