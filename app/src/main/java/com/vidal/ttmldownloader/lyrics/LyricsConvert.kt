package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
import com.vidal.ttmldownloader.util.scan

/**
 * Conversões das opções Sync preference e Lyrics type (Settings › Downloads). Não depende do
 * Android (dá para testar no computador).
 *
 * - Sincronia para baixo, no mesmo formato: por palavra → por linha → sem tempos. No TTML, só os
 *   tempos saem: as vozes (cantores, grupo, vozes de fundo) ficam.
 * - Formato: LRC ↔ TTML. [LrcResult] informa quais dados não couberam no LRC.
 *
 * Os TTML de entrada e de saída estão no padrão do app ([TtmlStandard]).
 */
object LyricsConvert {

    private val SPAN_OPEN = Regex("""<span\b[^>]*>""")
    private val ANY_OPEN = Regex("""<(?!/)(?![?!])[A-Za-z_][\w:.-]*\b[^>]*>""")
    private val TIME_ATTR = Regex("""\s+(?:begin|end|dur)="[^"]*"""")
    private val TT_OPEN = Regex("""<(?:[\w.-]+:)?tt\b[^>]*>""")
    private val TIMING_ATTR = Regex("""\b(lrc|itunes):timing="[^"]*"""")
    private val SPACES = Regex("""[ \t]{2,}""")
    private val BLANKS = Regex("""\n{3,}""")

    // ------------------------------------------------------------------ sincronia, no mesmo formato

    private fun withTiming(ttml: String, timing: String): String {
        val tt = TT_OPEN.find(ttml) ?: return ttml
        if (!TIMING_ATTR.containsMatchIn(tt.value)) return ttml
        val updated = TIMING_ATTR.replaceEach(tt.value) { "${it.groupValues[1]}:timing=\"$timing\"" }
        return ttml.replaceRange(tt.range, updated)
    }

    /** TTML por palavra → por linha: os tempos das palavras saem, os das linhas e as vozes ficam. */
    fun ttmlToLine(ttml: String): String =
        withTiming(SPAN_OPEN.replaceEach(ttml) { it.value.replace(TIME_ATTR, "") }, "Line")

    /**
     * TTML → sem tempos: todos os tempos saem; o texto e as vozes ficam. Antes, as linhas vão para a
     * ordem de tempo (a mesma da letra sincronizada): sem tempos, a ordem é a do arquivo, e linhas
     * que se cruzam (duetos, vozes de fundo em linha própria) às vezes vêm fora de ordem nele.
     */
    fun ttmlToPlain(ttml: String): String =
        withTiming(ANY_OPEN.replaceEach(inTimeOrder(ttml)) { it.value.replace(TIME_ATTR, "") }, "None")

    private val DIV_AND_P = Regex("""<(/?)div\b([^>]*)>|<p\b([^>]*?(?<!/))>.*?</p>""", RegexOption.DOT_MATCHES_ALL)
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")

    /** As linhas (<p>) de todos os <div> num <div> só, na ordem de tempo. */
    private fun inTimeOrder(ttml: String): String {
        val isAbsolute = TtmlStandard.layout(ttml) == TtmlStandard.Layout.ABSOLUTE
        val stack = ArrayDeque<Double>().apply { addLast(0.0) }
        val ps = ArrayList<Pair<Double, String>>()
        var firstDivStart = -1
        var lastDivEnd = -1
        var firstDivOpen = "<div>"
        for (m in DIV_AND_P.scan(ttml)) {
            val (closing, divAttrs, pAttrs) = m.destructured
            if (m.value.startsWith("<p", ignoreCase = true) && closing.isEmpty()) {
                val b = BEGIN.find(pAttrs)?.let { secs(it.groupValues[1]) } ?: 0.0
                val pStart = if (isAbsolute) b else stack.last() + b
                ps += pStart to m.value
            } else if (closing.isNotEmpty()) {
                if (stack.size > 1) stack.removeLast()
                if (firstDivStart >= 0) lastDivEnd = m.range.last + 1
            } else {
                if (!m.value.endsWith("/>")) {
                    if (firstDivStart < 0) {
                        firstDivStart = m.range.first
                        firstDivOpen = m.value
                    }
                    val db = BEGIN.find(divAttrs)?.let { secs(it.groupValues[1]) } ?: 0.0
                    val dStart = if (isAbsolute) db else stack.last() + db
                    stack.addLast(dStart)
                    lastDivEnd = m.range.last + 1
                } else if (firstDivStart >= 0) {
                    lastDivEnd = m.range.last + 1
                }
            }
        }
        if (ps.isEmpty() || firstDivStart < 0 || lastDivEnd <= firstDivStart) return ttml
        val sorted = ps.sortedBy { it.first } // estável: o que começa junto fica na ordem do arquivo
        if (sorted.indices.all { sorted[it].second == ps[it].second }) return ttml
        return ttml.substring(0, firstDivStart) + firstDivOpen + sorted.joinToString("") { it.second } + "</div>" + ttml.substring(lastDivEnd)
    }

    /** Segundos de um tempo do padrão (hh:mm:ss.fff) ou parecido (mm:ss.fff, ss.fff, 1500ms). */
    private fun secs(t: String): Double = runCatching { TtmlStandard.secs(t) }.getOrDefault(0.0)

    /** Retira apenas a sincronização das palavras, mantendo repetições e metadados. */
    fun lrcToLine(lrc: String): String = Lrc.parse(lrc).rewrite { _, line ->
        listOf(Lrc.mapTimed(line) { body, marks ->
            if (marks.containsMatchIn(body)) body.replace(marks, "").replace(SPACES, " ").trimEnd() else body
        })
    }

    /** LRC → letra sem tempos: tira os tempos e as etiquetas ([ar:], [offset:]…); mantém as estrofes e [bg:]. */
    fun lrcToPlain(lrc: String): String {
        val doc = Lrc.parse(lrc)
        val out = doc.rows.mapIndexedNotNull { row, raw ->
            val entry = doc.byRow[row]?.first()
            val line = raw.trim()
            if (entry?.rawMs != null) return@mapIndexedNotNull entry.text
            val bg = LyricsText.LRC_BG.find(line)
            if (entry == null && bg == null && line.isNotBlank()) return@mapIndexedNotNull null
            val body = bg?.groupValues?.get(1) ?: line.replaceFirst(LyricsText.LRC_VOICE, "")
            body.replace(LyricsText.LRC_STAMP, "").replace(LyricsText.LRC_WORD, "").replace(SPACES, " ").trim()
        }.joinToString("\n")
        return out.replace(BLANKS, "\n\n").trim() + "\n"
    }

    // ------------------------------------------------------------------ TTML → LRC

    /** LRC convertido de um TTML e o que não coube nele. */
    class LrcResult(
        val text: String, val lostBackground: Boolean, val lostSingers: Boolean,
        val lostMetadata: Boolean = false, val lostRomanization: Boolean = false,
    ) {
        internal val lostVocals get() = listOfNotNull(
            "background vocals".takeIf { lostBackground }, "singers".takeIf { lostSingers },
            "agent metadata".takeIf { lostMetadata },
        ).joinToString(" and ")
        val lost get() = listOfNotNull(lostVocals.ifEmpty { null }, "romanization".takeIf { lostRomanization })
            .joinToString(" and ")
    }

    /** Só uma marca de cantor por linha cabe no LRC. Nunca criar uma voz pela posição visual. */
    fun ttmlToLrc(ttml: String, words: Boolean): LrcResult {
        val lines = LyricsTimeline.parseText("x.ttml", ttml)
        val sb = StringBuilder()
        var lostBg = false
        var lostSingers = LyricsVoice.Catalog(ttml).hasNestedAgents
        fun vocal(text: String, parts: List<LyricsTimeline.Word>, end: Long?) {
            if (!words || parts.isEmpty()) {
                sb.append(text.trim())
                return
            }
            for (w in parts) {
                sb.append('<').append(ts(w.startMs)).append('>').append(w.text)
                if (w.spaceAfter) sb.append(' ')
            }
            (parts.last().endMs ?: end)?.let { sb.append('<').append(ts(it)).append('>') }
        }
        for (l in lines) {
            val main = l.words.filterNot { it.background }
            val text = if (main.isNotEmpty()) joinWords(main) else l.text
            if (l.identity != null && (l.startMs == null || l.lrcVoice == null || text.isBlank())) lostSingers = true
            if (l.startMs == null) {
                if (text.isNotBlank()) sb.append(text.trim()).append('\n')
                if (l.bgText.isNotBlank()) lostBg = true
                continue
            }
            val stamp = "[" + ts(l.startMs) + "]"
            sb.append(stamp)
            if (text.isNotBlank()) {
                l.lrcVoice?.let { sb.append(it).append(": ") }
                vocal(text, main, l.endMs)
            }
            sb.append('\n')
            if (l.bgText.isNotBlank()) {
                sb.append("[bg: ")
                vocal(l.bgText, l.words.filter { it.background }, null)
                sb.append("]\n")
            }
            if (!l.translation.isNullOrBlank()) sb.append(stamp).append(l.translation.trim()).append('\n')
        }
        val out = sb.toString()
        // Tempos iguais são válidos para duetos. Recusar ambiguidades em vez de alterar a sincronia.
        val timed = lines.filter { it.startMs != null }
        val reopened = Lrc.parse(out).timeline.filter { it.start != null }
        check(timed.size == reopened.size && timed.indices.all { i ->
            val line = timed[i]
            val row = reopened[i]
            row.start == line.startMs && row.text == line.text && row.translation == line.translation &&
                row.voice == line.lrcVoice.takeIf { line.text.isNotBlank() } && row.bg == line.bgText
        }) { "These lines cannot be represented in LRC without changing their roles." }
        return LrcResult(out, lostBg, lostSingers, lines.any { it.identity?.losesMetadata == true },
            lines.any { !it.roman.isNullOrBlank() })
    }

    private fun joinWords(ws: List<LyricsTimeline.Word>) = buildString {
        for (w in ws) { append(w.text); if (w.spaceAfter) append(' ') }
    }.trim()

    /** Mantém milissegundos quando necessários, inclusive em duetos. */
    private fun ts(ms: Long): String {
        if (ms >= 60_000_000) return LyricsText.formatClockMs(ms)
        val value = String.format(java.util.Locale.ROOT, "%02d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000)
        return if (ms % 10 == 0L) value.dropLast(1) else value
    }

    // ------------------------------------------------------------------ LRC → TTML

    /**
     * LRC → TTML (padrão do app) na sincronia que o LRC tem: por palavra, por linha ou sem tempos.
     * Mantém as identidades vocais, vocais de fundo (`[bg: …]` → `x-bg`) e traduções
     * (`x-translation`). O TTML é escrito com tempos contados do início da música (como o do Apple
     * Music) e passa pelo [TtmlStandard], que o deixa no padrão.
     */
    fun lrcToTtml(lrc: String): String {
        val lines = LyricsTimeline.parseText("x.lrc", lrc)
        val sync = LyricsTimeline.syncOf(lines)
        val timed = sync != Sync.NONE
        val identities = lines.mapNotNull { it.identity }.distinctBy { it.id }
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"")
        sb.append(" itunes:timing=\"").append(when (sync) { Sync.WORD -> "Word"; Sync.LINE -> "Line"; Sync.NONE -> "None" }).append("\">")
        sb.append("<head><metadata>")
        for (voice in identities) sb.append(LyricsVoice.declare(voice.id, voice.kind))
        sb.append("</metadata></head>")
        val ps = StringBuilder()
        var first: Long? = null
        var last: Long? = null
        for ((i, l) in lines.withIndex()) {
            val main = l.words.filter { !it.background }
            val bgWords = l.words.filter { it.background }
            val text = (if (main.isNotEmpty()) joinWords(main) else l.text).trim()
            val bgText = l.bgText.trim()
            val trans = l.translation?.trim().orEmpty()
            if (text.isEmpty() && bgText.isEmpty()) continue
            val agent = LyricsVoice.attribute(l.identity?.id)
            if (!timed || l.startMs == null) {
                ps.append("<p").append(agent).append(">")
                if (text.isNotEmpty()) ps.append(LyricsText.escapeXml(text))
                if (bgText.isNotEmpty()) {
                    if (text.isNotEmpty()) ps.append(' ')
                    ps.append("<span ttm:role=\"x-bg\">").append(LyricsText.escapeXml(bgText)).append("</span>")
                }
                if (trans.isNotEmpty()) ps.append("<span ttm:role=\"x-translation\">").append(LyricsText.escapeXml(trans)).append("</span>")
                ps.append("</p>")
                continue
            }
            val bgMin = bgWords.minOfOrNull { it.startMs }
            val start = minOf(l.startMs, bgMin ?: l.startMs)
            var nextStart: Long? = null
            for (j in i + 1 until lines.size) {
                val ns = lines[j].startMs
                if (ns != null && ns > l.startMs) { nextStart = ns; break }
            }
            // A linha vai pelo menos até a última palavra (principal ou de fundo)
            val wordsEnd = l.words.maxOfOrNull { maxOf(it.startMs, it.endMs ?: it.startMs) } ?: 0L
            val end = maxOf(start + 1, wordsEnd, l.endMs ?: main.lastOrNull()?.endMs ?: nextStart ?: (start + 4000))
            if (first == null || start < first) first = start
            last = maxOf(last ?: end, end)
            ps.append("<p begin=\"").append(LyricsText.formatClockMs(start)).append("\" end=\"").append(LyricsText.formatClockMs(end)).append('"').append(agent).append(">")
            if (text.isNotEmpty()) {
                if (sync == Sync.WORD && main.isNotEmpty()) {
                    for ((k, w) in main.withIndex()) {
                        val ws = w.startMs.coerceIn(start, end)
                        val wEnd = (w.endMs ?: main.getOrNull(k + 1)?.startMs ?: end).coerceIn(ws, end)
                        ps.append("<span begin=\"").append(LyricsText.formatClockMs(ws)).append("\" end=\"").append(LyricsText.formatClockMs(wEnd)).append("\">")
                            .append(LyricsText.escapeXml(w.text)).append("</span>")
                        if (w.spaceAfter && k < main.size - 1) ps.append(' ')
                    }
                } else ps.append(LyricsText.escapeXml(text))
            }
            if (bgText.isNotEmpty()) {
                if (text.isNotEmpty()) ps.append(' ')
                ps.append("<span ttm:role=\"x-bg\">")
                if (sync == Sync.WORD && bgWords.isNotEmpty()) {
                    for ((k, w) in bgWords.withIndex()) {
                        val ws = w.startMs.coerceIn(start, end)
                        val wEnd = (w.endMs ?: bgWords.getOrNull(k + 1)?.startMs ?: end).coerceIn(ws, end)
                        ps.append("<span begin=\"").append(LyricsText.formatClockMs(ws)).append("\" end=\"").append(LyricsText.formatClockMs(wEnd)).append("\">")
                            .append(LyricsText.escapeXml(w.text)).append("</span>")
                        if (w.spaceAfter && k < bgWords.size - 1) ps.append(' ')
                    }
                } else if (sync == Sync.WORD) {
                    ps.append("<span begin=\"").append(LyricsText.formatClockMs(start)).append("\" end=\"").append(LyricsText.formatClockMs(end)).append("\">")
                        .append(LyricsText.escapeXml(bgText)).append("</span>")
                } else {
                    ps.append(LyricsText.escapeXml(bgText))
                }
                ps.append("</span>")
            }
            if (trans.isNotEmpty()) ps.append("<span ttm:role=\"x-translation\">").append(LyricsText.escapeXml(trans)).append("</span>")
            ps.append("</p>")
        }
        if (timed && first != null && last != null) {
            sb.append("<body dur=\"").append(LyricsText.formatClockMs(last)).append("\"><div begin=\"").append(LyricsText.formatClockMs(first)).append("\" end=\"").append(LyricsText.formatClockMs(last)).append("\">")
        } else sb.append("<body><div>")
        sb.append(ps).append("</div></body></tt>\n")
        val std = TtmlStandard.standardize(sb.toString().toByteArray(Charsets.UTF_8))
        return String(std.data, Charsets.UTF_8)
    }
}
