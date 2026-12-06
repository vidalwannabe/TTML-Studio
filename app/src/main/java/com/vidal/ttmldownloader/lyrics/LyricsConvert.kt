package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
import com.vidal.ttmldownloader.util.scan

/**
 * Conversões das opções Sync preference e Lyrics type (Settings › Downloads). Não depende do
 * Android (dá para testar no computador).
 *
 * - Sincronia para baixo, no mesmo formato: por palavra → por linha → sem tempos. No TTML, só os
 *   tempos saem: as vozes (cantores, grupo, vozes de fundo) ficam.
 * - Formato: LRC → TTML (nada se perde) e TTML → LRC (cantores e vozes de fundo ficam, com as
 *   marcas v1:/v2:/D: e [bg: …]; só saem numa letra sem tempos, e [LrcResult] diz o que saiu).
 *
 * Os TTML de entrada e de saída estão no padrão do app ([TtmlStandard]).
 */
object LyricsConvert {

    private val SPAN_OPEN = Regex("""<span\b[^>]*>""")
    private val ANY_OPEN = Regex("""<(?!/)(?![?!])[A-Za-z_][\w:.-]*\b[^>]*>""")
    private val TIME_ATTR = Regex("""\s+(?:begin|end|dur)="[^"]*"""")
    private val TT_OPEN = Regex("""<(?:[\w.-]+:)?tt\b[^>]*>""")
    private val TIMING_ATTR = Regex("""\b(lrc|itunes):timing="[^"]*"""")
    private val LRC_WORD = Regex("""<\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?>""")
    private val LRC_STAMP = Regex("""\[\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?\]""")
    private val HEADER = Regex("""^\[[A-Za-z#][\w#]*:.*\]$""")
    private val BG_LINE = Regex("""^\[bg:\s*(.*)\]$""", RegexOption.IGNORE_CASE)
    private val VOICE_PREFIX = Regex("""^\s*(?:v\d+|M|F|D)\s*:\s*""")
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

    /** LRC por palavra → por linha: só os tempos de cada palavra (<mm:ss.xx>) saem. */
    fun lrcToLine(lrc: String): String = lrc.lines().joinToString("\n") { line ->
        if (!LRC_WORD.containsMatchIn(line)) line else line.replace(LRC_WORD, "").replace(SPACES, " ").trimEnd()
    }

    /** LRC → letra sem tempos: tira os tempos e as etiquetas ([ar:], [offset:]…); mantém as estrofes e [bg:]. */
    fun lrcToPlain(lrc: String): String {
        val out = lrc.removePrefix("\uFEFF").lines().mapNotNull { raw ->
            val line = raw.trim()
            val bg = BG_LINE.find(line)
            if (bg != null) {
                return@mapNotNull bg.groupValues[1].replace(LRC_STAMP, "").replace(LRC_WORD, "").replace(SPACES, " ").trim()
            }
            if (HEADER.matches(line) && !LRC_STAMP.containsMatchIn(line)) return@mapNotNull null
            line.replace(LRC_STAMP, "").replace(LRC_WORD, "").replaceFirst(VOICE_PREFIX, "").replace(SPACES, " ").trim()
        }.joinToString("\n")
        return out.replace(BLANKS, "\n\n").trim() + "\n"
    }

    // ------------------------------------------------------------------ TTML → LRC

    /** LRC convertido de um TTML e o que não coube nele. */
    class LrcResult(val text: String, val lostBackground: Boolean, val lostSingers: Boolean) {
        /** Para a mensagem da música: "background vocals and singers", ou vazio. */
        val lost: String get() = listOfNotNull("background vocals".takeIf { lostBackground }, "singers".takeIf { lostSingers }).joinToString(" and ")
    }

    /**
     * TTML → LRC na sincronia que o TTML tem (por palavra só com [words]). As linhas sem texto viram
     * uma marca de tempo vazia (o fim da linha de antes). Nas linhas com tempo, as vozes ficam, com
     * as mesmas marcas que o app lê e que o [LyricsMerge] escreve: quem canta no começo da linha
     * (v1:, v2:, D: para o grupo; só quando há mais de um cantor) e o vocal de fundo na linha
     * `[bg: …]` logo abaixo (por palavra, com os tempos das palavras). Sem tempos, as vozes saem
     * ([LrcResult] diz): numa letra só texto, as marcas apareceriam como texto.
     */
    fun ttmlToLrc(ttml: String, words: Boolean): LrcResult {
        val lines = LyricsTimeline.parseText("x.ttml", ttml)
        val sync = LyricsTimeline.syncOf(lines)
        val timed = sync != Sync.NONE
        val hasBg = lines.any { it.bgText.isNotBlank() }
        val hasSingers = lines.any { it.side != LyricsTimeline.Side.LEFT }
        val sb = StringBuilder()
        // Duas linhas no mesmo instante (ou no mesmo centésimo): no LRC, a segunda seria lida como
        // tradução da primeira. Cada linha começa pelo menos um centésimo depois da de antes
        var lastCs = -1L
        fun stamp(ms: Long): String { val cs = maxOf((ms.coerceAtLeast(0) + 5) / 10, lastCs + 1); lastCs = cs; return csTs(cs) }
        fun voice(l: LyricsTimeline.Line) = if (!hasSingers) "" else when (l.side) {
            LyricsTimeline.Side.LEFT -> "v1: "; LyricsTimeline.Side.RIGHT -> "v2: "; LyricsTimeline.Side.CENTER -> "D: "
        }
        for (l in lines) {
            val main = l.words.filter { !it.background }
            val text = if (main.isNotEmpty()) joinWords(main) else l.text
            if (sync == Sync.NONE || l.startMs == null) {
                if (text.isNotBlank()) sb.append(text.trim()).append('\n')
                continue
            }
            val lineStamp = stamp(l.startMs)
            sb.append('[').append(lineStamp).append(']')
            if (text.isNotBlank()) sb.append(voice(l))
            if (words && main.isNotEmpty()) {
                for (w in main) sb.append('<').append(ts(w.startMs)).append('>').append(w.text).append(if (w.spaceAfter) " " else "")
                val end = main.last().endMs ?: l.endMs
                if (end != null) sb.append('<').append(ts(end)).append('>')
            } else sb.append(text.trim())
            sb.append('\n')
            if (l.bgText.isNotBlank()) {
                val bg = l.words.filter { it.background }
                sb.append("[bg: ")
                if (words && bg.isNotEmpty()) {
                    for (w in bg) sb.append('<').append(ts(w.startMs)).append('>').append(w.text).append(if (w.spaceAfter) " " else "")
                    bg.last().endMs?.let { sb.append('<').append(ts(it)).append('>') }
                } else sb.append(l.bgText.trim())
                sb.append("]\n")
            }
            if (!l.translation.isNullOrBlank()) {
                sb.append('[').append(lineStamp).append(']').append(l.translation.trim()).append('\n')
            }
        }
        return LrcResult(sb.toString(), lostBackground = hasBg && !timed, lostSingers = hasSingers && !timed)
    }

    private fun joinWords(ws: List<LyricsTimeline.Word>) = buildString {
        for (w in ws) { append(w.text); if (w.spaceAfter) append(' ') }
    }.trim()

    /** mm:ss.xx (centésimos), como no LRC. */
    private fun ts(ms: Long): String = csTs((ms.coerceAtLeast(0) + 5) / 10)

    private fun csTs(cs: Long): String {
        return String.format(java.util.Locale.ROOT, "%02d:%02d.%02d", cs / 6000, (cs / 100) % 60, cs % 100)
    }

    // ------------------------------------------------------------------ LRC → TTML

    /**
     * LRC → TTML (padrão do app) na sincronia que o LRC tem: por palavra, por linha ou sem tempos.
     * Mantém cantores (v1/v2 e grupo D: → v1000), vocais de fundo (`[bg: …]` → `x-bg`) e traduções
     * (`x-translation`). O TTML é escrito com tempos contados do início da música (como o do Apple
     * Music) e passa pelo [TtmlStandard], que o deixa no padrão.
     */
    fun lrcToTtml(lrc: String): String {
        val lines = LyricsTimeline.parseText("x.lrc", lrc)
        val sync = LyricsTimeline.syncOf(lines)
        val timed = sync != Sync.NONE
        val hasGroup = lines.any { it.side == LyricsTimeline.Side.CENTER }
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"")
        sb.append(" itunes:timing=\"").append(when (sync) { Sync.WORD -> "Word"; Sync.LINE -> "Line"; Sync.NONE -> "None" }).append("\">")
        sb.append("<head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/><ttm:agent type=\"person\" xml:id=\"v2\"/>")
        if (hasGroup) sb.append("<ttm:agent type=\"group\" xml:id=\"v1000\"/>")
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
            val agent = when (l.side) {
                LyricsTimeline.Side.RIGHT -> "v2"
                LyricsTimeline.Side.CENTER -> "v1000"
                LyricsTimeline.Side.LEFT -> "v1"
            }
            if (!timed || l.startMs == null) {
                ps.append("<p ttm:agent=\"").append(agent).append("\">")
                if (text.isNotEmpty()) ps.append(esc(text))
                if (bgText.isNotEmpty()) {
                    if (text.isNotEmpty()) ps.append(' ')
                    ps.append("<span ttm:role=\"x-bg\">").append(esc(bgText)).append("</span>")
                }
                if (trans.isNotEmpty()) ps.append("<span ttm:role=\"x-translation\">").append(esc(trans)).append("</span>")
                ps.append("</p>")
                continue
            }
            val bgMin = bgWords.minOfOrNull { it.startMs }
            val start = minOf(l.startMs, bgMin ?: l.startMs)
            var nextStart: Long? = null
            for (j in i + 1 until lines.size) {
                val ns = lines[j].startMs
                if (ns != null) { nextStart = ns; break }
            }
            // A linha vai pelo menos até a última palavra (principal ou de fundo)
            val wordsEnd = l.words.maxOfOrNull { maxOf(it.startMs, it.endMs ?: it.startMs) } ?: 0L
            val end = maxOf(start + 1, wordsEnd, l.endMs ?: main.lastOrNull()?.endMs ?: nextStart ?: (start + 4000))
            if (first == null || start < first) first = start
            last = maxOf(last ?: end, end)
            ps.append("<p begin=\"").append(abs(start)).append("\" end=\"").append(abs(end)).append("\" ttm:agent=\"").append(agent).append("\">")
            if (text.isNotEmpty()) {
                if (sync == Sync.WORD && main.isNotEmpty()) {
                    for ((k, w) in main.withIndex()) {
                        val ws = w.startMs.coerceIn(start, end)
                        val wEnd = (w.endMs ?: main.getOrNull(k + 1)?.startMs ?: end).coerceIn(ws, end)
                        ps.append("<span begin=\"").append(abs(ws)).append("\" end=\"").append(abs(wEnd)).append("\">")
                            .append(esc(w.text)).append("</span>")
                        if (w.spaceAfter && k < main.size - 1) ps.append(' ')
                    }
                } else ps.append(esc(text))
            }
            if (bgText.isNotEmpty()) {
                if (text.isNotEmpty()) ps.append(' ')
                ps.append("<span ttm:role=\"x-bg\">")
                if (sync == Sync.WORD && bgWords.isNotEmpty()) {
                    for ((k, w) in bgWords.withIndex()) {
                        val ws = w.startMs.coerceIn(start, end)
                        val wEnd = (w.endMs ?: bgWords.getOrNull(k + 1)?.startMs ?: end).coerceIn(ws, end)
                        ps.append("<span begin=\"").append(abs(ws)).append("\" end=\"").append(abs(wEnd)).append("\">")
                            .append(esc(w.text)).append("</span>")
                        if (w.spaceAfter && k < bgWords.size - 1) ps.append(' ')
                    }
                } else if (sync == Sync.WORD) {
                    ps.append("<span begin=\"").append(abs(start)).append("\" end=\"").append(abs(end)).append("\">")
                        .append(esc(bgText)).append("</span>")
                } else {
                    ps.append(esc(bgText))
                }
                ps.append("</span>")
            }
            if (trans.isNotEmpty()) ps.append("<span ttm:role=\"x-translation\">").append(esc(trans)).append("</span>")
            ps.append("</p>")
        }
        if (timed && first != null && last != null) {
            sb.append("<body dur=\"").append(abs(last)).append("\"><div begin=\"").append(abs(first)).append("\" end=\"").append(abs(last)).append("\">")
        } else sb.append("<body><div>")
        sb.append(ps).append("</div></body></tt>\n")
        val std = TtmlStandard.standardize(sb.toString().toByteArray(Charsets.UTF_8))
        return String(std.data, Charsets.UTF_8)
    }

    /** hh:mm:ss.fff, contado do início da música. */
    private fun abs(ms: Long): String {
        val m = ms.coerceAtLeast(0)
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d.%03d", m / 3_600_000, (m / 60_000) % 60, (m / 1000) % 60, m % 1000)
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
