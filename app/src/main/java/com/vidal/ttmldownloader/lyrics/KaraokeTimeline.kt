package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsTimeline.Line

/**
 * Estado de reprodução de uma letra, usado somente na thread da tela. As frações são
 * reutilizadas no desenho. A lista de linhas ativas só muda quando muda o destaque.
 */
internal class KaraokeTimeline(private val lines: List<Line>, private val lrc: Boolean) {
    private val ends = LongArray(lines.size) { i ->
        val line = lines[i]
        var end = line.endMs ?: Long.MIN_VALUE
        for (word in line.words) end = maxOf(end, word.endMs ?: word.startMs)
        end
    }
    private val progress = Array(lines.size) { i ->
        if (lines[i].words.isEmpty()) null else WordProgress(lines[i])
    }
    private val candidates = IntArray(lines.size)

    var current = -1
        private set
    var scrollLine = -1
        private set
    var activeLines = IntArray(0)
        private set

    fun fills(index: Int): FloatArray? = progress.getOrNull(index)?.fractions

    /** Recebe a posição do player. Retorna true apenas se o preenchimento precisa ser redesenhado. */
    fun update(realMs: Long, offsetMs: Long): Boolean {
        val pos = realMs - offsetMs
        val idx = LyricsTimeline.currentLine(lines, pos)
        current = idx
        scrollLine = idx
        var count = 0
        if (idx >= 0) {
            if (!lines[idx].isGap) candidates[count++] = idx
            val start = lines[idx].startMs!!
            val togetherAtZero = lrc && start + offsetMs <= 0
            // Mantém a janela de seis linhas para sobreposições, sem cortar empates do LRC.
            for (j in idx - 1 downTo 0) {
                val other = lines[j]
                val simultaneous = lrc && (togetherAtZero || other.startMs == start)
                if (!simultaneous && idx - j > 6) break
                if (!other.isGap && (simultaneous || pos < ends[j])) {
                    candidates[count++] = j
                    scrollLine = j
                }
            }
        }
        val changed = !sameActiveLines(count)
        if (changed) activeLines = candidates.copyOf(count)
        var redraw = changed
        val floor = if (lrc) -offsetMs else Long.MIN_VALUE
        for (i in activeLines) {
            if (progress[i]?.update(pos, floor) == true) redraw = true
        }
        return redraw
    }

    private fun sameActiveLines(count: Int): Boolean {
        if (count != activeLines.size) return false
        for (i in 0 until count) if (candidates[i] != activeLines[i]) return false
        return true
    }

    private class WordProgress(line: Line) {
        private val words = line.words
        val fractions = FloatArray(words.size)
        private val ends = LongArray(words.size)
        private var ordered = true
        private var first = 0
        private var lastPosition = Long.MIN_VALUE
        private var lastFloor = Long.MIN_VALUE

        init {
            // Uma passagem de trás para frente mantém os dois vocais independentes.
            var main = line.endMs
            var backing = line.endMs
            for (i in words.indices.reversed()) {
                val word = words[i]
                val next = if (word.background) backing else main
                ends[i] = word.endMs ?: next ?: Long.MIN_VALUE
                if (word.background) backing = word.startMs else main = word.startMs
                if (i > 0 && word.startMs < words[i - 1].startMs) ordered = false
            }
        }

        fun update(pos: Long, floor: Long): Boolean {
            if (pos == lastPosition && floor == lastFloor) return false
            val reset = pos < lastPosition || floor != lastFloor
            if (reset) {
                first = 0
                fractions.fill(0f)
            }
            lastPosition = pos
            lastFloor = floor
            var changed = reset
            for (i in first until words.size) {
                if (fractions[i] == 1f) continue
                val start = maxOf(words[i].startMs, floor)
                if (pos <= start) {
                    // As palavras de fundo podem vir depois de todo o vocal principal no arquivo.
                    if (ordered) break
                    continue
                }
                val end = if (ends[i] == Long.MIN_VALUE) start + 300 else ends[i]
                val fraction = if (pos >= end) 1f else (pos - start).toFloat() / (end - start)
                if (fractions[i] != fraction) {
                    fractions[i] = fraction
                    changed = true
                }
            }
            while (first < words.size && fractions[first] == 1f) first++
            return changed
        }
    }
}
