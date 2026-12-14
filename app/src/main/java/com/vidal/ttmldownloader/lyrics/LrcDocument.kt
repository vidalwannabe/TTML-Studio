package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsTimeline.Word
import com.vidal.ttmldownloader.util.replaceEach
import com.vidal.ttmldownloader.util.scan

internal class LrcEntry(
    val row: Int, val stamp: String?, val deltaMs: Long, val voice: String?, val body: String,
    val text: String, val rawMs: Long?, val start: Long?, val words: List<Word>, val voicePrefix: String = "",
) {
    val backing = mutableListOf<LrcBacking>()
    var translation: String? = null
    var isTranslation = false
    val bg get() = if (backing.isEmpty()) "" else backing.map { it.text }.filter { it.isNotEmpty() }.joinToString(" ")
}

internal class LrcBacking(val row: Int, val body: String, val text: String, val words: List<Word>)

/** Identidade pelo tempo escrito. O offset só afeta a reprodução. */
internal class LrcDocument(
    val source: String, val rows: List<String>, val starts: IntArray,
    val entries: List<LrcEntry>, val timeline: List<LrcEntry>, val offset: Long,
    val headers: Map<Int, MatchResult>, val invalidOffset: Boolean,
) {
    val byRow by lazy { entries.groupBy { it.row } }
    val newline by lazy { LyricsText.lineEnding(source) }

    /** Reaproveita até as quebras mistas. Uma linha expandida herda a quebra da original. */
    fun rewrite(before: String? = null, emit: (Int, String) -> List<String>): String = buildString(source.length) {
        append(source, 0, starts[0])
        if (before != null) append(before).append(newline)
        var previous = -1
        for ((i, row) in rows.withIndex()) {
            for (line in emit(i, row)) {
                if (previous in 0 until rows.lastIndex) {
                    append(source, starts[previous] + rows[previous].length, starts[previous + 1])
                } else if (previous >= 0) append(newline)
                append(line)
                previous = i
            }
        }
    }
}

internal object Lrc {
    private val timedLine = Regex("""^((?:\[${LyricsText.LRC_T}\])++)(.*)$""")
    // A lista de músicas só precisa dos prefixos, sem materializar todas as palavras e repetições.
    fun voices(text: String) = text.lineSequence().mapNotNull { row ->
        val timed = timedLine.find(row.trimStart()) ?: return@mapNotNull null
        voiceMatch(timed)?.groupValues?.get(1)
    }.toSet()

    private fun voiceMatch(timed: MatchResult) = LyricsText.LRC_VOICE.find(timed.groupValues[2])

    private val offsetKey = Regex("""^\s*\[offset\s*:""", RegexOption.IGNORE_CASE)

    fun audible(rawMs: Long, offset: Long) = (rawMs + offset).coerceAtLeast(0L)

    /** Só o prefixo de uma linha cantada e suas palavras são tempos. Cabeçalhos são opacos. */
    fun mapTimed(
        line: String, prefix: (String) -> String = { it }, words: (String, Regex) -> String,
    ): String {
        val raw = line.trimStart()
        if (LyricsText.LRC_BG.matches(raw.trimEnd())) return words(line, LyricsText.LRC_WORD)
        val m = timedLine.find(raw) ?: return line
        val body = m.groupValues[2]
        return line.take(line.length - raw.length) + prefix(m.groupValues[1]) + words(body, wordMarks(body))
    }

    fun wordMarks(body: String) = if (LyricsText.LRC_WORD.containsMatchIn(body)) LyricsText.LRC_WORD else LyricsText.LRC_STAMP

    fun withVoice(voice: String?, body: String): String {
        val text = body.trimStart()
        if (voice != null) return "$voice: $text"
        // Separar a palavra inicial entre colchetes do último timestamp de linha.
        return if (LyricsText.LRC_STAMP.matchesAt(text, 0)) " $text" else text
    }

    fun formatRow(original: String, stamps: String, content: String): String =
        original.takeWhile { it.isWhitespace() } + stamps + content + original.takeLastWhile { it.isWhitespace() }

    /** Há arquivos com palavras entre colchetes e outros com início implícito na primeira sílaba. */
    fun wordBody(original: String, stamp: String?): String {
        val body = if (wordMarks(original) == LyricsText.LRC_WORD) original else
            LyricsText.LRC_STAMP.replaceEach(original) { "<" + it.value.drop(1).dropLast(1) + ">" }
        val first = LyricsText.LRC_WORD.find(body) ?: return body
        return if (stamp != null && body.substring(0, first.range.first).isNotBlank())
            "<" + stamp.drop(1).dropLast(1) + ">" + body else body
    }

    private fun clean(body: String) = body.replace(LyricsText.LRC_WORD, "").replace(LyricsText.WS, " ").trim()

    /** Palavras de um trecho com marcas de tempo (`<mm:ss.xx>`), a [shift] ms do tempo escrito. */
    private fun lrcWords(body: String, shift: Long, bg: Boolean): List<Word> {
        val marks = LyricsText.LRC_WORD.scan(body).toList()
        val out = mutableListOf<Word>()
        for ((i, w) in marks.withIndex()) {
            val textEnd = if (i + 1 < marks.size) marks[i + 1].range.first else body.length
            val raw = body.substring(w.range.last + 1, textEnd)
            val next = if (i + 1 < marks.size) audible(LyricsText.parseLrcMs(marks[i + 1]), shift) else null
            // Espaço antes de uma palavra (ou um trecho só de espaço) conta como espaço depois da anterior
            if (raw.isNotEmpty() && raw.first().isWhitespace() && out.isNotEmpty()) out[out.size - 1] = out.last().copy(spaceAfter = true)
            if (raw.isBlank()) continue
            out += Word(raw.trim(), audible(LyricsText.parseLrcMs(w), shift), next, bg, raw.last().isWhitespace())
        }
        return out
    }

    fun parse(input: String, plainVoices: Boolean = true): LrcDocument {
        val text = input.removePrefix("\uFEFF")
        val rows = text.lines()
        val starts = IntArray(rows.size)
        var pos = input.length - text.length
        val headers = mutableMapOf<Int, MatchResult>()
        var invalid = false
        var value: Int? = null
        for ((i, row) in rows.withIndex()) {
            starts[i] = pos
            pos += row.length
            if (input.getOrNull(pos) == '\r') pos++
            if (input.getOrNull(pos) == '\n') pos++
            if (!offsetKey.containsMatchIn(row)) continue
            val header = LyricsText.LRC_OFFSET.matchEntire(row)
            val number = header?.groupValues?.get(1)?.toIntOrNull()
            if (number == null || (value != null && number != value)) invalid = true
            else {
                headers[i] = header
                value = number
            }
        }
        val offset = -(value?.toLong() ?: 0L)
        val out = mutableListOf<LrcEntry>()
        var previous: List<LrcEntry> = emptyList()
        for ((row, rawLine) in rows.withIndex()) {
            if (row in headers) continue
            val raw = rawLine.trim().removePrefix("\uFEFF")
            val bgLine = LyricsText.LRC_BG.find(raw)
            if (bgLine != null) {
                val body = bgLine.groupValues[1]
                val bgText = clean(body)
                for (e in previous) {
                    e.backing += LrcBacking(row, body, bgText, lrcWords(body, offset + e.deltaMs, true))
                }
                continue
            }
            val m = timedLine.find(raw)
            if (m == null) {
                if (raw.isNotEmpty() && !LyricsText.LRC_HEADER.matches(raw)) {
                    val prefix = if (plainVoices) LyricsText.LRC_VOICE.find(raw) else null
                    val body = raw.drop(prefix?.value?.length ?: 0)
                    val entry = LrcEntry(row, null, 0L, prefix?.groupValues?.get(1), body, body,
                        null, null, emptyList(), prefix?.value.orEmpty())
                    out += entry
                    previous = listOf(entry)
                }
                continue
            }
            val stamps = LyricsText.LRC_STAMP.scan(m.groupValues[1]).toList()
            val firstMs = LyricsText.parseLrcMs(stamps.first())
            val voice = voiceMatch(m)
            val original = m.groupValues[2].drop(voice?.value?.length ?: 0)
            val body = wordBody(original, stamps.first().value)
            val clean = clean(body)
            previous = stamps.map { stamp ->
                val rawMs = LyricsText.parseLrcMs(stamp)
                // Sempre relativo à primeira marca escrita, antes de aplicar offset e limitar em zero.
                val delta = rawMs - firstMs
                val words = if (clean.isEmpty()) emptyList() else lrcWords(body, offset + delta, false)
                LrcEntry(row, stamp.value, delta, voice?.groupValues?.get(1), original, clean,
                    rawMs, audible(rawMs, offset), words, voice?.value.orEmpty())
            }
            out += previous
        }
        // Só um par no mesmo tempo ORIGINAL pode ser uma tradução. Não esconda uma
        // segunda voz explícita, outra linha com palavras sincronizadas ou um vocal de fundo.
        val timed = out.filter { it.rawMs != null }.sortedBy { it.rawMs }
        for (i in 0 until timed.lastIndex) {
            val a = timed[i]
            val b = timed[i + 1]
            if (a.rawMs != b.rawMs || timed.getOrNull(i - 1)?.rawMs == a.rawMs ||
                timed.getOrNull(i + 2)?.rawMs == a.rawMs) continue
            if (a.text.isNotEmpty() && b.text.isNotEmpty() && a.text != b.text &&
                b.backing.isEmpty() && b.voice == null && b.words.isEmpty()) {
                a.translation = b.text
                b.isTranslation = true
            }
        }
        val visible = timed.filterNotTo(mutableListOf()) { it.isTranslation }
        out.filterTo(visible) { it.rawMs == null }
        return LrcDocument(input, rows, starts, out, visible, offset, headers, invalid)
    }
}
