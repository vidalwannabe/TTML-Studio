package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/**
 * Letra com os tempos em milissegundos (contados do início da música), para a prévia em estilo
 * karaokê. Lê TTML (padrão ou formato Apple) e LRC (por linha ou por palavra). Não depende do
 * Android, então dá para testar no computador.
 */
object LyricsTimeline {

    private val SPACES = Regex("\\s+")
    private val VOICE_PREFIX = Regex("""^v\d+:""")

    class Word(val text: String, val startMs: Long, val endMs: Long?, val background: Boolean)
    class Line(val text: String, val startMs: Long?, val endMs: Long?, val words: List<Word>)

    /** Linhas em ordem de tempo; linhas sem tempo ficam com [Line.startMs] null. */
    fun parse(name: String, bytes: ByteArray): List<Line> =
        if (name.endsWith(".ttml", true)) fromTtml(bytes) else fromLrc(String(bytes, Charsets.UTF_8))

    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*"[^"]*")*)\s*(/?)>""")
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val END = Regex("""\bend="([^"]+)"""")
    private val ROLE = Regex("""\bttm:role="([^"]+)"""")

    private fun ms(sec: Double) = Math.round(sec * 1000)

    /** TTML: passa para o padrão (tempos relativos) e soma os tempos de cima para baixo. */
    fun fromTtml(bytes: ByteArray): List<Line> {
        val text = String(TtmlStandard.standardize(bytes).data, Charsets.UTF_8)
        val lines = mutableListOf<Line>()
        // Pilha: (início absoluto, é fundo, ignora o texto (tradução/romanização))
        data class Frame(val abs: Double, val bg: Boolean, val skip: Boolean)
        val stack = ArrayDeque<Frame>().apply { addLast(Frame(0.0, false, false)) }
        var inP = false; var pStart: Double? = null; var pEnd: Double? = null
        val words = mutableListOf<Word>(); val lineText = StringBuilder()
        var wordStart: Double? = null; var wordEnd: Double? = null; var wordBg = false; var inWord = false
        val wordText = StringBuilder()
        var last = 0
        fun flushWord() {
            if (inWord && wordStart != null && wordText.isNotEmpty()) words += Word(TtmlInfo.unescape(wordText.toString()), ms(wordStart!!), wordEnd?.let { ms(it) }, wordBg)
            inWord = false; wordText.setLength(0)
        }
        for (m in TAG.scan(text)) {
            val between = text.substring(last, m.range.first)
            last = m.range.last + 1
            val top = stack.last()
            if (inP && !top.skip && between.isNotEmpty()) {
                lineText.append(between)
                if (inWord) wordText.append(between)
            }
            val (closing, name, attrs, self) = m.destructured
            val local = name.substringAfter(':')
            if (closing.isNotEmpty()) {
                if (local == "span") flushWord()
                if (local == "p" && inP) {
                    inP = false
                    val t = TtmlInfo.unescape(lineText.toString()).replace(SPACES, " ").trim()
                    if (t.isNotEmpty()) lines += Line(t, pStart?.let { ms(it) }, pEnd?.let { ms(it) }, words.toList())
                    words.clear(); lineText.setLength(0)
                }
                if (stack.size > 1) stack.removeLast()
                continue
            }
            val b = BEGIN.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
            val e = END.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
            val abs = if (b != null) top.abs + b else top.abs
            val role = ROLE.find(attrs)?.groupValues?.get(1)
            val skip = top.skip || role == "x-translation" || role == "x-roman"
            val bg = top.bg || role == "x-bg"
            when (local) {
                "p" -> { inP = true; pStart = if (b != null) abs else null; pEnd = e?.let { top.abs + it }; words.clear(); lineText.setLength(0) }
                "span" -> if (inP && !skip && b != null) {
                    flushWord(); inWord = true; wordStart = abs; wordEnd = e?.let { top.abs + it }; wordBg = bg
                }
            }
            if (self.isEmpty()) stack.addLast(Frame(abs, bg, skip))
        }
        return lines.sortedWith(compareBy(nullsLast()) { it.startMs })
    }

    private val LRC_LINE = Regex("""^((?:\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?])+)(.*)$""")
    private val LRC_TIME = Regex("""\[(\d{1,3}):(\d{2}(?:[.:]\d{1,3})?)]""")
    private val LRC_WORD = Regex("""<(\d{1,3}):(\d{2}(?:[.:]\d{1,3})?)>""")

    private fun lrcMs(min: String, sec: String) = Math.round((min.toInt() * 60 + sec.replace(':', '.').toDouble()) * 1000)

    /** LRC: cada [mm:ss.xx] vira uma linha; os <mm:ss.xx> dentro dela viram as palavras. */
    fun fromLrc(text: String): List<Line> {
        val out = mutableListOf<Line>()
        for (raw in text.lines()) {
            val m = LRC_LINE.find(raw.trim())
            if (m == null) {
                // Linha sem tempo (letra só texto); cabeçalhos como [ar:...] ficam de fora
                val s = raw.trim()
                if (s.isNotEmpty() && !s.startsWith("[")) out += Line(s, null, null, emptyList())
                continue
            }
            val body = m.groupValues[2].replace(VOICE_PREFIX, "")
            val marks = LRC_WORD.scan(body).toList()
            val words = mutableListOf<Word>()
            for ((i, w) in marks.withIndex()) {
                val textEnd = if (i + 1 < marks.size) marks[i + 1].range.first else body.length
                val t = body.substring(w.range.last + 1, textEnd)
                val next = if (i + 1 < marks.size) lrcMs(marks[i + 1].groupValues[1], marks[i + 1].groupValues[2]) else null
                if (t.isNotBlank()) words += Word(t, lrcMs(w.groupValues[1], w.groupValues[2]), next, false)
            }
            val clean = body.replace(LRC_WORD, "").replace(SPACES, " ").trim()
            for (tm in LRC_TIME.scan(m.groupValues[1])) {
                if (clean.isEmpty()) continue
                out += Line(clean, lrcMs(tm.groupValues[1], tm.groupValues[2]), null, words)
            }
        }
        val timed = out.filter { it.startMs != null }.sortedBy { it.startMs }
        // Fim de cada linha = início da próxima
        val withEnds = timed.mapIndexed { i, l -> Line(l.text, l.startMs, timed.getOrNull(i + 1)?.startMs, l.words) }
        return withEnds + out.filter { it.startMs == null }
    }

    /** Índice da linha tocando em [posMs]: a última que já começou. -1 antes da primeira. */
    fun currentLine(lines: List<Line>, posMs: Long): Int {
        var idx = -1
        for ((i, l) in lines.withIndex()) {
            val s = l.startMs ?: break
            if (s <= posMs) idx = i else break
        }
        return idx
    }
}
