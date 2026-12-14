package com.vidal.ttmldownloader.lyrics

import org.junit.Assert.*
import org.junit.Test

class TtmlExtrasTest {
    private val block = """<translation xml:lang="en-US"><text for="L1">Hello</text></translation>
        <translation xml:lang="pt-BR"><text for="L1">Olá &amp; oi</text><text for="L2">Lua</text></translation>"""
    private val source = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xml:lang="ja"><head><metadata><sourceMetadata xmlns="http://lrc.red/lyric-ttml-internal"><translations>$block</translations><transliterations><transliteration xml:lang="ja-Latn"><text for="L1">asa</text></transliteration></transliterations></sourceMetadata></metadata></head><body><div begin="00:00:05.000" end="00:00:30.000"><p lrc:key="L1" begin="00:00:07.000" end="00:00:10.000"><span begin="00:00:00.000" end="00:00:02.000">朝</span></p><p lrc:key="L2" begin="00:00:11.000" end="00:00:13.000">月</p></div></body></tt>"""
    private val inline = LyricOptions(Translation(true, "pt-BR", ExtraFormat.INLINE), Romanization(true, ExtraFormat.INLINE))
    private val apple = LyricOptions(Translation(true, "pt-BR", ExtraFormat.APPLE), Romanization(true, ExtraFormat.APPLE))
    private val off = LyricOptions(Translation(false), Romanization(false))
    private fun String.convert(options: LyricOptions) = TtmlExtras(this).apply(options).first

    @Test fun originalPreservedAndPreviewNeverMixesLanguages() {
        assertEquals(source, source.convert(LyricOptions()))
        val lines = LyricsTimeline.fromTtml(source)
        assertEquals("Hello", lines.first().translation)
        assertNull(lines.last().translation)
    }

    @Test fun lrcRedToInline() {
        val text = source.convert(inline)
        assertFalse(text.contains("Hello"))
        assertTrue(text.contains("x-translation"))
        val lines = LyricsTimeline.fromTtml(text)
        assertEquals("pt-BR", lines.first().translationLanguage)
        assertEquals("Olá & oi", lines.first().translation)
        assertEquals("asa", lines.first().roman)
        assertEquals("Lua", lines.last().translation)
        assertEquals("朝", lines.first().text)
        assertEquals(12000L, lines.first().words.first().startMs)
    }

    @Test fun metadataSurvivesBothClocksAndRoundTrip() {
        val text = source.convert(inline).convert(apple)
        assertTrue(text.contains("itunes:key="))
        assertTrue(text.contains("iTunesMetadata"))
        assertTrue(text.contains("transliterations"))
        assertFalse(text.contains("x-translation"))
        for (absolute in listOf(true, false)) {
            val prepared = TtmlStandard.prepare(text.toByteArray(), absolute).data.decodeToString()
            val line = LyricsTimeline.fromTtml(prepared.convert(inline)).first()
            assertEquals(12000L, line.startMs)
            assertEquals("Olá & oi", line.translation)
            assertEquals("asa", line.roman)
        }
    }

    @Test fun timedRomanizationMovesBetweenSongAndParagraphClocks() {
        val timed = source.replace(">asa<", """><span xmlns="http://www.w3.org/ns/ttml" begin="00:00:12.100" end="00:00:13.000">asa</span><""")
        val converted = timed.convert(inline)
        assertTrue(converted.contains("begin=\"00:00:00.100\""))
        assertEquals(TtmlStandard.Layout.RELATIVE, TtmlStandard.layout(converted))
        assertTrue(converted.convert(apple).contains("begin=\"00:00:12.100\""))
        assertEquals("asa", LyricsTimeline.fromTtml(converted).first().roman)
    }

    @Test fun onlyRomanization() {
        val line = LyricsTimeline.fromTtml(source.convert(inline.copy(translation = Translation(false)))).first()
        assertNull(line.translation)
        assertEquals("asa", line.roman)
    }

    @Test fun missingLanguageAndDisabledRomanization() {
        val (text, report) = TtmlExtras(source).apply(off.copy(translation = Translation(true, "fr")))
        assertEquals("", report)
        assertTrue(LyricsTimeline.fromTtml(text).all { it.translation == null && it.roman == null })
    }

    @Test fun providerAlternativesRespectKeysAndEscapeText() {
        val output = TtmlExtras(source.convert(off)).apply(inline, listOf(
            Alternative(false, "pt-BR", "L2", "A < B"), Alternative(true, "ja-Latn", "missing", "orphan")
        )).first
        assertEquals("A < B", LyricsTimeline.fromTtml(output).last().translation)
        assertFalse(output.contains("orphan"))
    }

    @Test fun supplementRequiresMatchingPerformance() {
        val plain = source.convert(off)
        fun supplement(text: String) = TtmlExtras(plain).apply(inline) { TtmlExtras(text) }.first
        assertEquals("Lua", LyricsTimeline.fromTtml(supplement(source)).last().translation)
        assertEquals(plain, supplement(source.replace("月", "雪")))
        assertEquals(plain, supplement(source.replace("11.000", "12.000")))
    }

    @Test fun lrcDoesNotStripDuets() {
        val text = "[00:02]A\n[00:02]B\n[00:03]v1: C\n[00:03]v2: D"
        assertEquals("[00:02]A\n[00:03]v1: C\n[00:03]v2: D", off.filterLrc(text))
    }

    @Test fun rejectsDoctype() {
        assertThrows(IllegalArgumentException::class.java) { TtmlExtras("<!DOCTYPE tt>$source") }
    }
}
