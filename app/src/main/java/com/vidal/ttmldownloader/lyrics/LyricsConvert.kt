package com.vidal.ttmldownloader.lyrics

/**
 * Conversões das opções Sync preference e Lyrics type (Settings › Downloads). Não depende do
 * Android (dá para testar no computador).
 *
 * - Sincronia para baixo, no mesmo formato: por palavra → por linha → sem tempos. No TTML, só os
 *   tempos saem: as vozes (cantores, grupo, vozes de fundo) ficam.
 * - Formato: LRC → TTML (nada se perde) e TTML → LRC (vozes de fundo e a separação entre cantores
 *   não têm lugar no LRC e saem; [LrcResult] diz o que saiu).
 *
 * Os TTML de entrada e de saída estão no padrão do app ([TtmlStandard]).
 */
object LyricsConvert {

    private val SPAN_OPEN = Regex("""<span\b[^>]*>""")
    private val ANY_OPEN = Regex("""<(?!/)(?![?!])[A-Za-z_][\w:.-]*\b[^>]*>""")
    private val TIME_ATTR = Regex("""\s+(?:begin|end|dur)="[^"]*"""")
    private val LRC_WORD = Regex("""<\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?>""")
    private val LRC_STAMP = Regex("""\[\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?]""")
    private val HEADER = Regex("""^\[[A-Za-z#][\w#]*:.*]$""")
    private val SPACES = Regex("""[ \t]{2,}""")
    private val BLANKS = Regex("""\n{3,}""")

    // ------------------------------------------------------------------ sincronia, no mesmo formato

    /** TTML por palavra → por linha: os tempos das palavras saem, os das linhas e as vozes ficam. */
    fun ttmlToLine(ttml: String): String = SPAN_OPEN.replace(ttml) { it.value.replace(TIME_ATTR, "") }

    /**
     * TTML → sem tempos: todos os tempos saem; o texto e as vozes ficam. Antes, as linhas vão para a
     * ordem de tempo (a mesma da letra sincronizada): sem tempos, a ordem é a do arquivo, e linhas
     * que se cruzam (duetos, vozes de fundo em linha própria) às vezes vêm fora de ordem nele.
     */
    fun ttmlToPlain(ttml: String): String = ANY_OPEN.replace(inTimeOrder(ttml)) { it.value.replace(TIME_ATTR, "") }

    private val DIV = Regex("""<div\b([^>]*)>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val P = Regex("""<p\b([^>]*)>.*?</p>""", RegexOption.DOT_MATCHES_ALL)
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")

    /** As linhas (<p>) de todos os <div> num <div> só, na ordem de tempo (padrão: p conta do div). */
    private fun inTimeOrder(ttml: String): String {
        val divs = DIV.findAll(ttml).toList()
        if (divs.isEmpty()) return ttml
        val ps = ArrayList<Pair<Double, String>>()
        for (d in divs) {
            val db = BEGIN.find(d.groupValues[1])?.let { secs(it.groupValues[1]) } ?: 0.0
            for (p in P.findAll(d.groupValues[2])) ps += (db + (BEGIN.find(p.groupValues[1])?.let { secs(it.groupValues[1]) } ?: 0.0)) to p.value
        }
        val sorted = ps.sortedBy { it.first } // estável: o que começa junto fica na ordem do arquivo
        if (sorted.map { it.second } == ps.map { it.second }) return ttml
        val first = divs.first(); val last = divs.last()
        return ttml.substring(0, first.range.first) + "<div" + first.groupValues[1] + ">" + sorted.joinToString("") { it.second } + "</div>" + ttml.substring(last.range.last + 1)
    }

    /** Segundos de um tempo do padrão (hh:mm:ss.fff) ou parecido (mm:ss.fff, ss.fff). */
    private fun secs(t: String): Double = t.trim().removeSuffix("s").split(':').fold(0.0) { acc, part -> acc * 60 + (part.toDoubleOrNull() ?: 0.0) }

    /** LRC por palavra → por linha: só os tempos de cada palavra (<mm:ss.xx>) saem. */
    fun lrcToLine(lrc: String): String = lrc.lines().joinToString("\n") { line ->
        if (!LRC_WORD.containsMatchIn(line)) line else line.replace(LRC_WORD, "").replace(SPACES, " ").trimEnd()
    }

    /** LRC → letra sem tempos: tira os tempos e as etiquetas ([ar:], [offset:]…); mantém as estrofes. */
    fun lrcToPlain(lrc: String): String {
        val out = lrc.lines().mapNotNull { raw ->
            val line = raw.trim()
            if (HEADER.matches(line) && !LRC_STAMP.containsMatchIn(line)) return@mapNotNull null
            line.replace(LRC_STAMP, "").replace(LRC_WORD, "").replace(SPACES, " ").trim()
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
     * TTML → LRC na sincronia que o TTML tem (por palavra só com [words]). Fica o vocal principal de
     * cada linha; as linhas sem texto viram uma marca de tempo vazia (o fim da linha de antes).
     */
    fun ttmlToLrc(ttml: String, words: Boolean): LrcResult {
        val lines = LyricsTimeline.parseText("x.ttml", ttml)
        val sync = LyricsTimeline.syncOf(lines)
        val lostBg = lines.any { it.bgText.isNotBlank() }
        val lostSingers = lines.any { it.side != LyricsTimeline.Side.LEFT }
        val sb = StringBuilder()
        // Duas linhas no mesmo instante (ou no mesmo centésimo): no LRC, a segunda seria lida como
        // tradução da primeira. Cada linha começa pelo menos um centésimo depois da de antes
        var lastCs = -1L
        fun stamp(ms: Long): String { val cs = maxOf((ms.coerceAtLeast(0) + 5) / 10, lastCs + 1); lastCs = cs; return csTs(cs) }
        for (l in lines) {
            val main = l.words.filter { !it.background }
            val text = if (main.isNotEmpty()) joinWords(main) else l.text
            when {
                sync == Sync.NONE || l.startMs == null -> if (text.isNotBlank()) sb.append(text.trim()).append('\n')
                words && main.isNotEmpty() -> {
                    sb.append('[').append(stamp(l.startMs)).append(']')
                    for (w in main) sb.append('<').append(ts(w.startMs)).append('>').append(w.text).append(if (w.spaceAfter) " " else "")
                    val end = l.endMs ?: main.last().endMs
                    if (end != null) sb.append('<').append(ts(end)).append('>')
                    sb.append('\n')
                }
                else -> sb.append('[').append(stamp(l.startMs)).append(']').append(text.trim()).append('\n')
            }
        }
        return LrcResult(sb.toString(), lostBg, lostSingers)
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
     * O segundo cantor (v2:) vira a voz v2. O TTML é escrito com tempos contados do início da
     * música (como o do Apple Music) e passa pelo [TtmlStandard], que o deixa no padrão.
     */
    fun lrcToTtml(lrc: String): String {
        val lines = LyricsTimeline.parseText("x.lrc", lrc)
        val sync = LyricsTimeline.syncOf(lines)
        val timed = sync != Sync.NONE
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"")
        sb.append(" itunes:timing=\"").append(when (sync) { Sync.WORD -> "Word"; Sync.LINE -> "Line"; Sync.NONE -> "None" }).append("\">")
        sb.append("<head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/><ttm:agent type=\"person\" xml:id=\"v2\"/></metadata></head>")
        val ps = StringBuilder()
        var first: Long? = null
        var last: Long? = null
        for ((i, l) in lines.withIndex()) {
            val main = l.words.filter { !it.background }
            val text = (if (main.isNotEmpty()) joinWords(main) else l.text).trim()
            if (text.isEmpty()) continue
            val agent = if (l.side == LyricsTimeline.Side.RIGHT) "v2" else "v1"
            if (!timed || l.startMs == null) {
                ps.append("<p ttm:agent=\"").append(agent).append("\">").append(esc(text)).append("</p>")
                continue
            }
            val start = l.startMs
            val nextStart = lines.drop(i + 1).firstNotNullOfOrNull { it.startMs }
            // A linha vai pelo menos até a última palavra (no LRC, o fim marcado pode vir antes dela)
            val wordsEnd = main.maxOfOrNull { maxOf(it.startMs, it.endMs ?: it.startMs) } ?: 0L
            val end = maxOf(start + 1, wordsEnd, l.endMs ?: main.lastOrNull()?.endMs ?: nextStart ?: (start + 4000))
            if (first == null) first = start
            last = maxOf(last ?: end, end)
            ps.append("<p begin=\"").append(abs(start)).append("\" end=\"").append(abs(end)).append("\" ttm:agent=\"").append(agent).append("\">")
            if (sync == Sync.WORD && main.isNotEmpty()) {
                for ((k, w) in main.withIndex()) {
                    val ws = w.startMs.coerceIn(start, end)
                    val wEnd = (w.endMs ?: main.getOrNull(k + 1)?.startMs ?: end).coerceIn(ws, end)
                    ps.append("<span begin=\"").append(abs(ws)).append("\" end=\"").append(abs(wEnd)).append("\">")
                        .append(esc(w.text)).append("</span>")
                    if (w.spaceAfter && k < main.size - 1) ps.append(' ')
                }
            } else ps.append(esc(text))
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
