package com.vidal.ttmldownloader.ui.preview

import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import org.junit.Assert.*
import org.junit.Test

class LineModelTest {
    @Test fun repeatedWordHighlightsOnlyItsTimedOccurrence() {
        val src = "<tt><body><div><p begin='0s'>Go <span begin='1s'>Go</span> now!</p></div></body></tt>"
        val main = LineModel.of(LyricsTimeline.fromTtml(src).single()).main!!
        assertEquals("Go Go now!", main.text)
        assertArrayEquals(intArrayOf(3, 5), main.ranges[0])
    }

    @Test fun keepsTimedAndUntimedBackingInSourceOrder() {
        val src = "[00:01.00]<00:01.00>A\n[bg: Echo]\n[bg: <00:02.00>Echo]\n[bg: Outro]"
        val line = LineModel.of(LyricsTimeline.fromLrc(src).single())
        assertEquals("Echo Echo Outro", line.bg!!.text)
        assertArrayEquals(intArrayOf(5, 9), line.bg.ranges[1])
        assertArrayEquals(intArrayOf(0, 1), line.main!!.ranges[0])
    }

    @Test fun joinedSyllablesAndExtrasKeepTheirPositions() {
        val src = "[00:01.00]<00:01.00>Bon<00:01.20>jour ici\n[00:01.00]Olá"
        val line = LineModel.of(LyricsTimeline.fromLrc(src).single())
        assertEquals("Bonjour ici", line.main!!.text)
        assertArrayEquals(intArrayOf(3, 11), line.main.ranges[1])
        assertEquals("Olá", line.extras.single().text)
    }

    @Test fun extrasShareVocalAlignmentAndReserveZoomRoom() {
        for (side in LyricsTimeline.Side.entries) {
            val model = LineModel.of(LyricsTimeline.Line("空", 0, 3000, emptyList(), side,
                translation = "السماء", roman = "sora"))
            assertEquals(listOf("sora", "السماء"), model.extras.map { it.text })
            assertTrue(model.extras.all { it.side == side })
            assertTrue(model.useFullWidth(side))
            assertTrue(model.verticalPadding(8, 800, 1.05f) >= 20)
            assertEquals(8, model.verticalPadding(8, 800, 1f))
        }
    }
}
