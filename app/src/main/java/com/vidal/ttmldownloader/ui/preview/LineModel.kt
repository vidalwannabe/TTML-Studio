package com.vidal.ttmldownloader.ui.preview

import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.LyricsTimeline.Side

internal class Part(val text: String, val side: Side, val ranges: Map<Int, IntArray>)

/** O texto integral determina o layout. Só as palavras com tempo recebem destaque. */
internal class LineModel(val main: Part?, val bg: Part?, val extras: List<Part>, val mainIsBg: Boolean = false) {
    // TextAlign.Center only aligns within a Text's measured width. Mixed-length
    // secondary lines must share the same bounds as their singer.
    fun useFullWidth(side: Side) = side != Side.CENTER || extras.isNotEmpty()

    fun verticalPadding(padding: Int, height: Int, maxZoom: Float): Int =
        if (extras.isEmpty()) padding else maxOf(padding, kotlin.math.ceil(height * (maxZoom - 1f) / 2f).toInt())

    companion object {
        fun of(line: LyricsTimeline.Line) = LineModel(
            part(line, false, line.text, line.side),
            part(line, true, line.bgText, Side.LEFT),
            listOfNotNull(line.roman, line.translation).map { Part(it, if (line.text.isEmpty()) Side.LEFT else line.side, emptyMap()) },
        )

        private fun part(line: LyricsTimeline.Line, bg: Boolean, text: String, side: Side): Part? {
            if (text.isEmpty()) return null
            if (line.words.isEmpty()) return Part(text, side, emptyMap())
            val ranges = LinkedHashMap<Int, IntArray>()
            var cursor = 0
            var chars = 0
            for ((i, word) in line.words.withIndex()) {
                if (word.background != bg) continue
                val position = line.wordPositions?.get(i) ?: -1
                while (cursor < text.length && chars < position) {
                    if (!text[cursor++].isWhitespace()) chars++
                }
                val start = text.indexOf(word.text, cursor)
                if (start < 0) continue
                val end = start + word.text.length
                while (cursor < end) if (!text[cursor++].isWhitespace()) chars++
                ranges[i] = intArrayOf(start, end)
            }
            return Part(text, side, ranges)
        }
    }
}
