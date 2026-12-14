package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/**
 * Letra com os tempos em milissegundos (contados do início da música), para a tela de letra em
 * estilo karaokê. Lê:
 * - TTML (padrão ou formato Apple, de qualquer origem: [TtmlPrep] ajeita antes), com quem canta
 *   (ttm:agent), vocais de fundo, traduções e romanizações;
 * - LRC por linha ou por palavra (`<mm:ss.xx>` ou `[mm:ss.xx]` no meio da linha), com [offset:],
 *   tempos com horas, linhas `[bg: …]`, marcas de quem canta (v1:, v2:, M:, F:, D:), linha só com
 *   o tempo (fim da linha anterior) e duas linhas no mesmo tempo (a segunda é a tradução);
 * - SRT, WebVTT (com tempos de palavra `<00:00:01.000>`), YRC (por palavra) e texto puro.
 * Não depende do Android, então dá para testar no computador.
 */
object LyricsTimeline {

    /** Lado da linha na tela: quem canta à esquerda, o segundo cantor à direita, o grupo no meio. */
    enum class Side { LEFT, RIGHT, CENTER }

    /**
     * Palavra (ou sílaba) com o tempo dela. [spaceAfter]: o arquivo tem um espaço depois dela; sílabas da
     * mesma palavra vêm coladas, sem espaço.
     */
    data class Word(val text: String, val startMs: Long, val endMs: Long?, val background: Boolean, val spaceAfter: Boolean = true)

    /**
     * Linha da letra. [text] é o vocal principal; [bgText], o vocal de fundo (mostrado embaixo,
     * menor). Uma linha sem nenhum texto ([isGap]) marca um trecho sem letra (o fim da linha de antes).
     */
    class Line(
        val text: String, val startMs: Long?, val endMs: Long?, val words: List<Word>,
        val side: Side = Side.LEFT, val bgText: String = "", val translation: String? = null, val roman: String? = null,
        internal val identity: LyricsVoice.Identity? = null,
        /** Ordem física antes da ordenação por tempo. Inclui parágrafos vazios. */
        internal val paragraph: Int? = null,
        /** Posição de cada palavra em seu vocal, sem contar espaços normalizados. */
        internal val wordPositions: IntArray? = null,
        val translationLanguage: String? = null,
        val romanLanguage: String? = null,
    ) {
        internal val lrcVoice get() = identity?.lrc
        val isGap get() = text.isEmpty() && bgText.isEmpty()
    }

    /** Linhas em ordem de tempo; linhas sem tempo ficam com [Line.startMs] null. */
    fun parse(name: String, bytes: ByteArray): List<Line> = parseText(name, LyricsText.decode(bytes))

    fun parseText(name: String, text: String): List<Line> {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "ttml" || ext == "xml" -> fromTtml(text)
            ext == "srt" -> fromSrt(text)
            ext == "vtt" -> fromVtt(text)
            ext == "yrc" -> fromYrc(text)
            looksTtml(text) -> fromTtml(text)
            text.trimStart().startsWith("WEBVTT") -> fromVtt(text)
            SRT_TIME.containsMatchIn(text) && !LRC_ANY.containsMatchIn(text) -> fromSrt(text)
            YRC_LINE.containsMatchIn(text) -> fromYrc(text)
            else -> fromLrc(text, ext == "lrc" || ext == "elrc")
        }
    }

    internal fun looksLikeSubtitle(text: String) = text.trimStart().startsWith("WEBVTT") ||
        (SRT_TIME.containsMatchIn(text) && !LRC_ANY.containsMatchIn(text)) || YRC_LINE.containsMatchIn(text)

    internal fun looksTtml(text: String) = text.contains("<tt") && text.contains("</")

    /** Como a letra está sincronizada (para as etiquetas da lista). */
    fun syncOf(lines: List<Line>): Sync = when {
        lines.any { it.words.isNotEmpty() } -> Sync.WORD
        lines.any { it.startMs != null } -> Sync.LINE
        else -> Sync.NONE
    }

    /** Índice da linha tocando em [posMs]: a última que já começou. -1 antes da primeira. */
    fun currentLine(lines: List<Line>, posMs: Long): Int {
        // Todas as origens ordenam as linhas por início, deixando as sem tempo no fim.
        var low = 0
        var high = lines.size
        while (low < high) {
            val mid = (low + high) ushr 1
            val start = lines[mid].startMs
            if (start != null && start <= posMs) low = mid + 1 else high = mid
        }
        return low - 1
    }

    // ---------------------------------------------------------------- TTML

    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val END = Regex("""\bend="([^"]+)"""")
    private val KEY = Regex("""\b(?:[\w-]+:)?key="([^"]+)"""")
    private val LANGUAGE = Regex("""xml:lang="([^"]+)"""")
    private val HEAD_TRANSLATION = Regex("""<(translation|transliteration)\b[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
    private val HEAD_TEXT = Regex("""<text\b[^>]*\bfor="([^"]+)"[^>]*>(.*?)</text>""", RegexOption.DOT_MATCHES_ALL)
    private val ANY_TAG = Regex("<[^>]+>")

    private fun ms(sec: Double) = Math.round(sec * 1000)
    private fun clean(s: String) = TtmlInfo.unescape(s).replace(LyricsText.WS, " ").trim()

    /** Palavra em montagem (o espaço depois dela só se sabe quando aparece o texto seguinte). */
    private class WB(val text: String, val start: Long, val end: Long?, val bg: Boolean, var space: Boolean, val position: Int)

    /** TTML: passa para o padrão (tempos relativos) e soma os tempos de cima para baixo. */
    fun fromTtml(bytes: ByteArray): List<Line> = fromTtml(LyricsText.decode(bytes))

    fun fromTtml(raw: String): List<Line> {
        val prepared = TtmlPrep.prepare(raw)
        val text = String(TtmlStandard.standardize(prepared.toByteArray(Charsets.UTF_8)).data, Charsets.UTF_8)

        val agents = LyricsVoice.Catalog(text)

        // Traduções e romanizações do <head> (formato do Apple Music): texto de cada linha pela chave
        val headTrans = mutableMapOf<String, String>()
        val headRoman = mutableMapOf<String, String>()
        // Select one language per track. An incomplete translation must not borrow other languages.
        val languages = mutableMapOf<Int, String>()
        fun accepts(kind: Int, attrs: String): Boolean {
            val lang = LANGUAGE.find(attrs)?.groupValues?.get(1).orEmpty()
            return languages.getOrPut(kind) { lang }.equals(lang, true)
        }
        for (block in HEAD_TRANSLATION.scan(text)) {
            if (!accepts(if (block.groupValues[1] == "translation") 1 else 2, block.value.substringBefore('>'))) continue
            val target = if (block.groupValues[1] == "translation") headTrans else headRoman
            for (t in HEAD_TEXT.scan(block.groupValues[2])) {
                val key = t.groupValues[1]
                if (key !in target) clean(t.groupValues[2].replace(ANY_TAG, "")).takeIf { it.isNotEmpty() }?.let { target[key] = it }
            }
        }

        val lines = mutableListOf<Line>()
        // Pilha: início absoluto, é fundo, ignora o texto, e se é tradução (1) ou romanização (2)
        data class Frame(val abs: Double, val bg: Boolean, val skip: Boolean, val extra: Int)
        val stack = ArrayDeque<Frame>().apply { addLast(Frame(0.0, false, false, 0)) }
        var paragraph = -1
        var inP = false; var pStart: Double? = null; var pEnd: Double? = null
        var agent: String? = null; var key: String? = null
        val words = mutableListOf<WB>()
        val mainText = StringBuilder(); val bgText = StringBuilder(); val trans = StringBuilder(); val roman = StringBuilder()
        var wordStart: Double? = null; var wordEnd: Double? = null; var wordBg = false; var inWord = false; var wordSpanDepth = 0
        val wordText = StringBuilder()
        var mainChars = 0
        var bgChars = 0
        var wordPosition = 0
        var last = 0
        fun flushWord() {
            if (inWord && wordStart != null && wordText.isNotEmpty()) {
                val rawWord = TtmlInfo.unescape(wordText.toString())
                val t = rawWord.trim()
                if (t.isNotEmpty()) {
                    if (rawWord.first().isWhitespace()) words.lastOrNull()?.space = true
                    words += WB(t, ms(wordStart!!), wordEnd?.let { ms(it) }, wordBg, rawWord.last().isWhitespace(), wordPosition)
                } else words.lastOrNull()?.space = true
            }
            inWord = false; wordSpanDepth = 0; wordText.setLength(0)
        }
        for (m in LyricsText.TAG.scan(text)) {
            val between = text.substring(last, m.range.first)
            last = m.range.last + 1
            val top = stack.last()
            if (inP && between.isNotEmpty()) {
                when {
                    top.extra == 1 -> trans.append(between)
                    top.extra == 2 -> roman.append(between)
                    top.skip -> {}
                    else -> {
                        (if (top.bg) bgText else mainText).append(between)
                        val length = TtmlInfo.unescape(between).count { !it.isWhitespace() }
                        if (top.bg) bgChars += length else mainChars += length
                        if (inWord) wordText.append(between)
                        else if (between.any { it.isWhitespace() }) words.lastOrNull()?.space = true
                    }
                }
            }
            val (closing, name, attrs, self) = m.destructured
            val local = name.substringAfter(':')
            if (closing.isNotEmpty()) {
                if (local == "span" && wordSpanDepth > 0) {
                    wordSpanDepth--
                    if (wordSpanDepth == 0) flushWord()
                }
                if (local == "p" && inP) {
                    flushWord()
                    inP = false
                    val main = clean(mainText.toString())
                    val bg = clean(bgText.toString())
                    if (main.isNotEmpty() || bg.isNotEmpty()) {
                        val ws = words.map { Word(it.text, it.start, it.end, it.bg, it.space) }
                        // Linha sem tempo próprio: o da primeira palavra (e o fim, o da última)
                        val start = pStart?.let { ms(it) } ?: ws.minOfOrNull { it.startMs }
                        val end = pEnd?.let { ms(it) } ?: ws.mapNotNull { it.endMs }.maxOrNull()
                        val tr = clean(trans.toString()).ifEmpty { null } ?: key?.let { headTrans[it] }
                        val ro = clean(roman.toString()).ifEmpty { null } ?: key?.let { headRoman[it] }
                        val identity = agents.resolve(agent)
                        lines += Line(main, start, end, ws, identity?.side ?: Side.LEFT, bg, tr, ro, identity, paragraph, IntArray(words.size) { words[it].position },
                            languages[1]?.takeIf { tr != null && it.isNotEmpty() },
                            languages[2]?.takeIf { ro != null && it.isNotEmpty() })
                    }
                    words.clear(); mainText.setLength(0); bgText.setLength(0); trans.setLength(0); roman.setLength(0)
                }
                if (stack.size > 1) stack.removeLast()
                continue
            }
            val b = BEGIN.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
            val e = END.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
            val abs = if (b != null) top.abs + b else top.abs
            val role = agents.markup.role(attrs)
            val extra = when (role) {
                "x-translation" -> if (inP && accepts(1, attrs) && trans.isEmpty()) 1 else -1
                "x-roman" -> if (inP && accepts(2, attrs) && roman.isEmpty()) 2 else -1
                else -> top.extra
            }
            val skip = top.skip || extra != 0
            val bg = top.bg || role == "x-bg"
            when (local) {
                "p" -> if (self.isEmpty()) {
                    paragraph++
                    mainChars = 0; bgChars = 0
                    inP = true; pStart = if (b != null) abs else null; pEnd = e?.let { top.abs + it }
                    agent = agents.markup.agent(attrs); key = KEY.find(attrs)?.groupValues?.get(1)
                    words.clear(); mainText.setLength(0); bgText.setLength(0); trans.setLength(0); roman.setLength(0)
                }
                "span" -> if (inP && !skip && self.isEmpty()) {
                    if (b != null) {
                        flushWord(); inWord = true; wordSpanDepth = 1; wordStart = abs; wordEnd = e?.let { top.abs + it }; wordBg = bg
                        wordPosition = if (bg) bgChars else mainChars
                    } else if (inWord) {
                        wordSpanDepth++
                    }
                }
            }
            if (self.isEmpty()) stack.addLast(Frame(abs, bg, skip, extra))
        }
        return lines.sortedWith(compareBy(nullsLast()) { it.startMs })
    }

    // ---------------------------------------------------------------- LRC

    private val LRC_ANY = Regex("""^\[${LyricsText.LRC_T}\]""", RegexOption.MULTILINE)

    private fun Word.withSpace() = copy(spaceAfter = true)

    fun fromLrc(input: String): List<Line> = fromLrc(input, true)

    private fun fromLrc(input: String, plainVoices: Boolean): List<Line> {
        val timeline = Lrc.parse(input, plainVoices).timeline
        val identities = LyricsVoice.lrcIdentities(timeline.mapNotNull { it.voice }.toSet())
        var next = 0
        return timeline.mapIndexed { i, l ->
            // Vozes simultâneas compartilham o próximo fim, mesmo no início da faixa.
            if (i == next) while (next < timeline.size && timeline[next].start == l.start) next++
            val words = if (l.backing.isEmpty()) l.words else l.words + l.backing.flatMap { it.words }
            val positions = if (l.backing.isEmpty() || words.size == l.words.size) null else {
                val starts = IntArray(words.size) { -1 }
                var k = l.words.size
                var chars = 0
                for (part in l.backing) {
                    val prefix = part.body.substringBefore('<')
                    if (part.words.isNotEmpty()) starts[k] = chars + prefix.count { !it.isWhitespace() }
                    k += part.words.size
                    chars += part.text.count { !it.isWhitespace() }
                }
                starts
            }
            val identity = identities[l.voice]
            Line(l.text, l.start, timeline.getOrNull(next)?.start, words, identity?.side ?: Side.LEFT, l.bg, l.translation, identity = identity, wordPositions = positions)
        }
    }

    // ---------------------------------------------------------------- SRT, WebVTT, YRC

    private val SRT_TIME = Regex("""(\d+):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d+):(\d{2}):(\d{2})[,.](\d{1,3})""")
    private val VTT_TIME = Regex("""(?:(\d+):)?(\d{2}):(\d{2})\.(\d{3})\s*-->\s*(?:(\d+):)?(\d{2}):(\d{2})\.(\d{3})""")
    private val VTT_WORD = Regex("""<(?:(\d+):)?(\d{2}):(\d{2})\.(\d{3})>""")
    private val SUB_TAGS = Regex("""<[^>]*>|\{\\[^}]*\}""")
    private val YRC_LINE = Regex("""^\[(\d+),(\d+)\]""", RegexOption.MULTILINE)
    private val YRC_WORD = Regex("""\((\d+),(\d+),\d+\)(.*?)(?=\(\d+,\d+,\d+\)|$)""")

    private fun hmsMs(h: String, m: String, s: String, f: String) =
        ((h.toLongOrNull() ?: 0L) * 3600 + m.toLong() * 60 + s.toLong()) * 1000 + f.padEnd(3, '0').take(3).toLong()

    /** Blocos de legenda separados por linha em branco: (tempos, linhas de texto). */
    private fun cues(text: String, time: Regex): List<Triple<MatchResult, Int, List<String>>> {
        val out = mutableListOf<Triple<MatchResult, Int, List<String>>>()
        val all = text.removePrefix("﻿").lines()
        var i = 0
        while (i < all.size) {
            val m = time.find(all[i])
            if (m == null) { i++; continue }
            val body = mutableListOf<String>()
            var j = i + 1
            while (j < all.size && all[j].isNotBlank() && time.find(all[j]) == null) { body += all[j]; j++ }
            out += Triple(m, i, body)
            i = j
        }
        return out
    }

    fun fromSrt(text: String): List<Line> = cues(text, SRT_TIME).mapNotNull { (m, _, body) ->
        val g = m.groupValues
        val t = body.joinToString(" ").replace(SUB_TAGS, "").replace(LyricsText.WS, " ").trim()
        if (t.isEmpty()) null else Line(t, hmsMs(g[1], g[2], g[3], g[4]), hmsMs(g[5], g[6], g[7], g[8]), emptyList())
    }.sortedBy { it.startMs }

    fun fromVtt(text: String): List<Line> = cues(text, VTT_TIME).mapNotNull { (m, _, body) ->
        val g = m.groupValues
        val start = hmsMs(g[1], g[2], g[3], g[4]); val end = hmsMs(g[5], g[6], g[7], g[8])
        val joined = body.joinToString(" ")
        // Tempos de palavra (karaokê do WebVTT): <00:00:01.000> antes de cada palavra
        val words = mutableListOf<Word>()
        val marks = VTT_WORD.scan(joined).toList()
        if (marks.isNotEmpty()) {
            val first = joined.substring(0, marks[0].range.first).replace(SUB_TAGS, "")
            if (first.isNotBlank()) words += Word(first.trim(), start, hmsMs(marks[0].groupValues[1], marks[0].groupValues[2], marks[0].groupValues[3], marks[0].groupValues[4]), false, first.last().isWhitespace())
            for ((k, w) in marks.withIndex()) {
                val to = if (k + 1 < marks.size) marks[k + 1].range.first else joined.length
                val raw = joined.substring(w.range.last + 1, to).replace(SUB_TAGS, "")
                val s = hmsMs(w.groupValues[1], w.groupValues[2], w.groupValues[3], w.groupValues[4])
                val e = marks.getOrNull(k + 1)?.let { n -> hmsMs(n.groupValues[1], n.groupValues[2], n.groupValues[3], n.groupValues[4]) } ?: end
                if (raw.isNotEmpty() && raw.first().isWhitespace() && words.isNotEmpty()) words[words.size - 1] = words.last().withSpace()
                if (raw.isNotBlank()) words += Word(raw.trim(), s, e, false, raw.last().isWhitespace())
            }
        }
        val t = joined.replace(VTT_WORD, "").replace(SUB_TAGS, "").replace(LyricsText.WS, " ").trim()
        if (t.isEmpty()) null else Line(t, start, end, words)
    }.sortedBy { it.startMs }

    /** YRC (por palavra): `[início,duração](início,duração,0)palavra(…)palavra`, em milissegundos. */
    fun fromYrc(text: String): List<Line> {
        val out = mutableListOf<Line>()
        for (raw in text.removePrefix("﻿").lines()) {
            val m = YRC_LINE.find(raw.trim()) ?: continue
            val start = m.groupValues[1].toLong(); val dur = m.groupValues[2].toLong()
            val body = raw.trim().substring(m.range.last + 1)
            val words = mutableListOf<Word>()
            for (w in YRC_WORD.scan(body)) {
                val t = w.groupValues[3]
                if (t.isNotEmpty() && t.first().isWhitespace() && words.isNotEmpty()) words[words.size - 1] = words.last().withSpace()
                if (t.isNotBlank()) words += Word(t.trim(), w.groupValues[1].toLong(), w.groupValues[1].toLong() + w.groupValues[2].toLong(), false, t.last().isWhitespace())
            }
            val line = if (words.isNotEmpty()) words.joinToString("") { it.text + if (it.spaceAfter) " " else "" }.trim()
                else body.replace(YRC_WORD, "$3").replace(LyricsText.WS, " ").trim()
            if (line.isNotEmpty()) out += Line(line, start, start + dur, words)
        }
        return out.sortedBy { it.startMs }
    }
}
