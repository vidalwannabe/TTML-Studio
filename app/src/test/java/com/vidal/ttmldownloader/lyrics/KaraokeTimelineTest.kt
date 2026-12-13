package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsTimeline.Line
import com.vidal.ttmldownloader.lyrics.LyricsTimeline.Word
import org.junit.Assert.*
import org.junit.Test

class KaraokeTimelineTest {
    private fun word(start: Long, end: Long? = null, bg: Boolean = false) = Word("a", start, end, bg)
    private fun row(start: Long?, end: Long?, vararg words: Word) = Line("a", start, end, words.toList())

    @Test fun binarySearchFindsLastTieAndSkipsUntimedTail() {
        val lines = listOf(row(10, 50), row(50, 80), row(50, 80), row(null, null))
        assertEquals(-1, LyricsTimeline.currentLine(emptyList(), 30))
        assertEquals(-1, LyricsTimeline.currentLine(lines, 9))
        assertEquals(0, LyricsTimeline.currentLine(lines, 10))
        assertEquals(2, LyricsTimeline.currentLine(lines, 50))
        assertEquals(2, LyricsTimeline.currentLine(lines, Long.MAX_VALUE))
    }

    @Test fun missingEndsUseNextWordOfSamePartThenLineOrFallback() {
        val line = row(0, null, word(0), word(50, bg = true), word(200), word(350, bg = true))
        val timeline = KaraokeTimeline(listOf(line), false)
        timeline.update(125, 0)
        assertArrayEquals(floatArrayOf(.625f, .25f, 0f, 0f), timeline.fills(0), 0f)
        timeline.update(500, 0)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, .5f), timeline.fills(0), 0f)
        val bounded = KaraokeTimeline(listOf(row(0, 1000, word(0))), false)
        bounded.update(500, 0)
        assertEquals(.5f, bounded.fills(0)!![0], 0f)
    }

    @Test fun overlappingWordsCanFinishOutOfOrderAndRewind() {
        val timeline = KaraokeTimeline(listOf(row(0, 800, word(0, 800), word(200, 300), word(100, 400))), false)
        timeline.update(400, 0)
        val buffer = timeline.fills(0)
        assertArrayEquals(floatArrayOf(.5f, 1f, 1f), buffer, 0f)
        val active = timeline.activeLines
        timeline.update(250, 0)
        assertSame(buffer, timeline.fills(0))
        assertSame(active, timeline.activeLines)
        assertArrayEquals(floatArrayOf(.3125f, .5f, .5f), buffer, 0f)
        timeline.update(0, 0)
        assertArrayEquals(FloatArray(3), buffer, 0f)
    }

    @Test fun simultaneousLrcLinesAndNegativeOffsetsRetainSeparateProgress() {
        val lines = List(10) { row(it * 10L, null, word(it * 10L)) }
        val timeline = KaraokeTimeline(lines, true)
        timeline.update(150, -100)
        assertEquals(0, timeline.scrollLine)
        assertEquals(lines.indices.toSet(), timeline.activeLines.toSet())
        for (i in lines.indices) assertEquals(.5f, timeline.fills(i)!![0], 0f)
        timeline.update(150, 0)
        assertEquals(9, timeline.scrollLine)
        assertEquals(setOf(9), timeline.activeLines.toSet())
        assertEquals(.2f, timeline.fills(9)!![0], 0f)
        timeline.update(150, 200)
        assertEquals(-1, timeline.current)
        assertTrue(timeline.activeLines.isEmpty())
    }

    @Test fun scrollFollowsLastWordEndEvenDuringGap() {
        val lines = listOf(row(0, 100, word(0, 400)), Line("", 100, 500, emptyList()), row(500, 600))
        val timeline = KaraokeTimeline(lines, false)
        timeline.update(399, 0)
        assertEquals(0, timeline.scrollLine)
        assertEquals(setOf(0), timeline.activeLines.toSet())
        timeline.update(400, 0)
        assertTrue(timeline.activeLines.isEmpty())
        assertEquals(1, timeline.scrollLine)
        timeline.update(500, 0)
        assertNull(timeline.fills(2))
        timeline.update(200, 0)
        assertEquals(.5f, timeline.fills(0)!![0], 0f)
    }

    @Test fun noRedrawBetweenWordsOrOnRepeatedFrame() {
        val timeline = KaraokeTimeline(listOf(row(0, 800, word(0, 100), word(500, 800))), false)
        timeline.update(100, 0)
        assertFalse(timeline.update(100, 0))
        assertFalse(timeline.update(490, 0))
        assertTrue(timeline.update(650, 0))
        assertFalse(timeline.update(650, 0))
    }
}
