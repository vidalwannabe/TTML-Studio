package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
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

    private val SPACES = Regex("\\s+")

    /** Lado da linha na tela: quem canta à esquerda, o segundo cantor à direita, o grupo no meio. */
    enum class Side { LEFT, RIGHT, CENTER }

    /**
     * Palavra (ou sílaba) com o tempo dela. [spaceAfter]: o arquivo tem um espaço depois dela; sílabas da
     * mesma palavra vêm coladas, sem espaço.
     */
    class Word(val text: String, val startMs: Long, val endMs: Long?, val background: Boolean, val spaceAfter: Boolean = true)

    /**
     * Linha da letra. [text] é o vocal principal; [bgText], o vocal de fundo (mostrado embaixo,
     * menor). Uma linha sem nenhum texto ([isGap]) marca um trecho sem letra (o fim da linha de antes).
     */
    class Line(
        val text: String, val startMs: Long?, val endMs: Long?, val words: List<Word>,
        val side: Side = Side.LEFT, val bgText: String = "", val translation: String? = null, val roman: String? = null,
    ) {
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
            else -> fromLrc(text)
        }
    }

    private fun looksTtml(text: String) = text.contains("<tt") && text.contains("</")

    /** Como a letra está sincronizada (para as etiquetas da lista). */
    fun syncOf(lines: List<Line>): Sync = when {
        lines.any { it.words.isNotEmpty() } -> Sync.WORD
        lines.any { it.startMs != null } -> Sync.LINE
        else -> Sync.NONE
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

    // ---------------------------------------------------------------- TTML

    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*"[^"]*")*)\s*(/?)>""")
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val END = Regex("""\bend="([^"]+)"""")
    private val ROLE = Regex("""\bttm:role="([^"]+)"""")
    private val AGENT_ATTR = Regex("""\bttm:agent="([^"]+)"""")
    private val KEY = Regex("""\b(?:[\w-]+:)?key="([^"]+)"""")
    private val AGENT_DECL = Regex("""<ttm:agent\b([^>]*)>""")
    private val XML_ID = Regex("""\bxml:id="([^"]+)"""")
    private val TYPE = Regex("""\btype="([^"]+)"""")
    private val HEAD_TRANSLATION = Regex("""<(translation|transliteration)\b[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
    private val HEAD_TEXT = Regex("""<text\b[^>]*\bfor="([^"]+)"[^>]*>(.*?)</text>""", RegexOption.DOT_MATCHES_ALL)
    private val ANY_TAG = Regex("<[^>]+>")

    private fun ms(sec: Double) = Math.round(sec * 1000)
    private fun clean(s: String) = TtmlInfo.unescape(s).replace(SPACES, " ").trim()

    /** Palavra em montagem (o espaço depois dela só se sabe quando aparece o texto seguinte). */
    private class WB(val text: String, val start: Long, val end: Long?, val bg: Boolean, var space: Boolean)

    /** TTML: passa para o padrão (tempos relativos) e soma os tempos de cima para baixo. */
    fun fromTtml(bytes: ByteArray): List<Line> = fromTtml(LyricsText.decode(bytes))

    fun fromTtml(raw: String): List<Line> {
        val prepared = TtmlPrep.prepare(raw)
        val text = String(TtmlStandard.standardize(prepared.toByteArray(Charsets.UTF_8)).data, Charsets.UTF_8)

        // Quem canta: tipo de cada agente do <head> e a ordem das pessoas (1ª à esquerda, 2ª à direita…).
        // Grupo: type="group" ou type="other" (o Apple Music usa "other", com o id v2000, para vozes
        // de várias pessoas): fica no meio, como o grupo
        fun isGroup(type: String?) = type == "group" || type == "other"
        val types = mutableMapOf<String, String>()
        val persons = mutableListOf<String>()
        for (m in AGENT_DECL.scan(text)) {
            val id = XML_ID.find(m.groupValues[1])?.groupValues?.get(1) ?: continue
            val type = TYPE.find(m.groupValues[1])?.groupValues?.get(1) ?: "person"
            types[id] = type
            if (!isGroup(type) && id !in persons) persons += id
        }
        for (m in AGENT_ATTR.scan(text)) { val id = m.groupValues[1]; if (!isGroup(types[id]) && id !in persons) persons += id }
        fun sideOf(agent: String?): Side = when {
            agent == null -> Side.LEFT
            isGroup(types[agent]) -> Side.CENTER
            else -> if (persons.indexOf(agent).coerceAtLeast(0) % 2 == 1) Side.RIGHT else Side.LEFT
        }

        // Traduções e romanizações do <head> (formato do Apple Music): texto de cada linha pela chave
        val headTrans = mutableMapOf<String, String>()
        val headRoman = mutableMapOf<String, String>()
        for (block in HEAD_TRANSLATION.scan(text)) {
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
        var inP = false; var pStart: Double? = null; var pEnd: Double? = null
        var agent: String? = null; var key: String? = null
        val words = mutableListOf<WB>()
        val mainText = StringBuilder(); val bgText = StringBuilder(); val trans = StringBuilder(); val roman = StringBuilder()
        var wordStart: Double? = null; var wordEnd: Double? = null; var wordBg = false; var inWord = false; var wordSpanDepth = 0
        val wordText = StringBuilder()
        var last = 0
        fun flushWord() {
            if (inWord && wordStart != null && wordText.isNotEmpty()) {
                val rawWord = TtmlInfo.unescape(wordText.toString())
                val t = rawWord.trim()
                if (t.isNotEmpty()) {
                    if (rawWord.first().isWhitespace()) words.lastOrNull()?.space = true
                    words += WB(t, ms(wordStart!!), wordEnd?.let { ms(it) }, wordBg, rawWord.last().isWhitespace())
                } else words.lastOrNull()?.space = true
            }
            inWord = false; wordSpanDepth = 0; wordText.setLength(0)
        }
        for (m in TAG.scan(text)) {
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
                        lines += Line(main, start, end, ws, sideOf(agent), bg, tr, ro)
                    }
                    words.clear(); mainText.setLength(0); bgText.setLength(0); trans.setLength(0); roman.setLength(0)
                }
                if (stack.size > 1) stack.removeLast()
                continue
            }
            val b = BEGIN.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
            val e = END.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
            val abs = if (b != null) top.abs + b else top.abs
            val role = ROLE.find(attrs)?.groupValues?.get(1)
            val extra = when (role) { "x-translation" -> 1; "x-roman" -> 2; else -> top.extra }
            val skip = top.skip || extra != 0
            val bg = top.bg || role == "x-bg"
            when (local) {
                "p" -> if (self.isEmpty()) {
                    inP = true; pStart = if (b != null) abs else null; pEnd = e?.let { top.abs + it }
                    agent = AGENT_ATTR.find(attrs)?.groupValues?.get(1); key = KEY.find(attrs)?.groupValues?.get(1)
                    words.clear(); mainText.setLength(0); bgText.setLength(0); trans.setLength(0); roman.setLength(0)
                }
                "span" -> if (inP && !skip && self.isEmpty()) {
                    if (b != null) {
                        flushWord(); inWord = true; wordSpanDepth = 1; wordStart = abs; wordEnd = e?.let { top.abs + it }; wordBg = bg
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

    private const val T = """\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?"""
    private val LRC_LINE = Regex("""^((?:\[$T])+)(.*)$""")
    private val LRC_TIME = Regex("""\[(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?]""")
    private val LRC_WORD = Regex("""<(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?>""")
    private val LRC_ANY = Regex("""^\[$T]""", RegexOption.MULTILINE)
    private val OFFSET = Regex("""^\s*\[offset:\s*([+-]?\d+)\s*]""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val HEADER = Regex("""^\[[A-Za-z#][\w#]*:.*]$""")
    private val BG_LINE = Regex("""^\[bg:\s*(.*)]$""", RegexOption.IGNORE_CASE)
    private val VOICE = Regex("""^\s*(v\d+|M|F|D)\s*:\s*""")

    /** Milissegundos de um tempo do LRC: mm:ss, mm:ss.xx, mm:ss:xx, hh:mm:ss.xx e hh:mm:ss:xx. */
    private fun lrcMs(m: MatchResult): Long {
        val (a, b, c, _, frac) = m.destructured
        val fracMs = { f: String -> if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong() }
        return when {
            c.isNotEmpty() && frac.isNotEmpty() -> (a.toLong() * 3600 + b.toLong() * 60 + c.toLong()) * 1000 + fracMs(frac)
            c.isNotEmpty() -> (a.toLong() * 60 + b.toLong()) * 1000 + fracMs(c)
            else -> (a.toLong() * 60 + b.toLong()) * 1000 + fracMs(frac)
        }
    }

    private fun sideOfVoice(v: String?): Side = when {
        v == null -> Side.LEFT
        v == "D" -> Side.CENTER
        v == "F" -> Side.RIGHT
        v == "M" -> Side.LEFT
        else -> if ((v.drop(1).toIntOrNull() ?: 1) % 2 == 0) Side.RIGHT else Side.LEFT
    }

    /** Palavras de um trecho com marcas de tempo (`<mm:ss.xx>`), a [shift] ms do tempo escrito. */
    private fun lrcWords(body: String, shift: Long, bg: Boolean): List<Word> {
        val marks = LRC_WORD.scan(body).toList()
        val out = mutableListOf<Word>()
        for ((i, w) in marks.withIndex()) {
            val textEnd = if (i + 1 < marks.size) marks[i + 1].range.first else body.length
            val raw = body.substring(w.range.last + 1, textEnd)
            val next = if (i + 1 < marks.size) (lrcMs(marks[i + 1]) + shift).coerceAtLeast(0L) else null
            // Espaço antes de uma palavra (ou um trecho só de espaço) conta como espaço depois da anterior
            if (raw.isNotEmpty() && raw.first().isWhitespace() && out.isNotEmpty()) out[out.size - 1] = out.last().withSpace()
            if (raw.isBlank()) continue
            out += Word(raw.trim(), (lrcMs(w) + shift).coerceAtLeast(0L), next, bg, raw.last().isWhitespace())
        }
        return out
    }

    private fun Word.withSpace() = Word(text, startMs, endMs, background, true)

    /** Linha em montagem (o vocal de fundo da linha seguinte `[bg: …]` entra nela). */
    private class LB(val text: String, val start: Long?, val words: MutableList<Word>, val side: Side, val hasVoice: Boolean = false, var bg: String = "", var translation: String? = null)

    /** LRC: cada [mm:ss.xx] vira uma linha; os <mm:ss.xx> dentro dela viram as palavras. */
    fun fromLrc(input: String): List<Line> {
        val text = input.removePrefix("﻿")
        // [offset:+500]: a letra aparece 500 ms antes (o padrão do LRC)
        val offset = -(OFFSET.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L)
        val out = mutableListOf<LB>()
        var previous: List<LB> = emptyList()
        for (rawLine in text.lines()) {
            val raw = rawLine.trim().removePrefix("﻿")
            val bgLine = BG_LINE.find(raw)
            if (bgLine != null) {
                // Vocal de fundo da linha de cima
                val body = bgLine.groupValues[1]
                val bgText = body.replace(LRC_WORD, "").replace(SPACES, " ").trim()
                for (lb in previous) {
                    val shift = (lb.start ?: 0L) - (previous.first().start ?: 0L)
                    lb.words += lrcWords(body, offset + shift, true)
                    if (bgText.isNotEmpty()) lb.bg = if (lb.bg.isEmpty()) bgText else "${lb.bg} $bgText"
                }
                continue
            }
            val m = LRC_LINE.find(raw)
            if (m == null) {
                // Linha sem tempo (letra só texto). Cabeçalhos como [ar:…] ficam de fora; [Chorus] fica
                if (raw.isNotEmpty() && !HEADER.matches(raw)) { out += LB(raw, null, mutableListOf(), Side.LEFT); previous = listOf(out.last()) }
                continue
            }
            var body = m.groupValues[2]
            val voice = VOICE.find(body)?.groupValues?.get(1)
            if (voice != null) body = body.replaceFirst(VOICE, "")
            // Tempos de palavra entre colchetes no meio da linha: como os <mm:ss.xx>
            if (!LRC_WORD.containsMatchIn(body) && LRC_TIME.containsMatchIn(body)) body = LRC_TIME.replaceEach(body) { "<" + it.value.drop(1).dropLast(1) + ">" }
            val rawTimes = LRC_TIME.scan(m.groupValues[1]).map { lrcMs(it) }.toList()
            val times = rawTimes.map { (it + offset).coerceAtLeast(0L) }
            // Texto antes da primeira marca de palavra: a primeira palavra, no tempo da linha
            LRC_WORD.find(body)?.let { first ->
                if (first.range.first > 0 && body.substring(0, first.range.first).isNotBlank()) {
                    val w = rawTimes.first()
                    body = String.format(java.util.Locale.ROOT, "<%02d:%02d.%03d>", w / 60000, (w / 1000) % 60, w % 1000) + body
                }
            }
            val clean = body.replace(LRC_WORD, "").replace(SPACES, " ").trim()
            val group = mutableListOf<LB>()
            for ((idx, t) in times.withIndex()) {
                // Linha só com o tempo: fim da linha de antes (trecho sem letra)
                val words = if (clean.isEmpty()) mutableListOf() else lrcWords(body, offset + (rawTimes[idx] - rawTimes.first()), false).toMutableList()
                group += LB(clean, t, words, sideOfVoice(voice), hasVoice = voice != null)
            }
            out += group
            previous = group
        }
        // Duas linhas no mesmo tempo (comum em LRC de apps chineses): a segunda é a tradução
        val timed = out.filter { it.start != null }.sortedBy { it.start }.toMutableList()
        val merged = mutableListOf<LB>()
        var i = 0
        while (i < timed.size) {
            val prevStart = timed.getOrNull(i - 1)?.start
            val a = timed[i]
            val b = timed.getOrNull(i + 1)
            val c = timed.getOrNull(i + 2)
            if (prevStart != a.start && b != null && b.start == a.start && c?.start != a.start &&
                a.text.isNotEmpty() && b.text.isNotEmpty() && a.text != b.text && b.bg.isEmpty() &&
                !b.hasVoice && b.side == Side.LEFT && b.words.isEmpty()
            ) {
                a.translation = b.text; merged += a; i += 2
            } else { merged += a; i++ }
        }
        // Fim de cada linha = início da próxima
        val withEnds = merged.mapIndexed { k, l -> Line(l.text, l.start, merged.getOrNull(k + 1)?.start, l.words.toList(), l.side, l.bg, l.translation) }
        return withEnds + out.filter { it.start == null }.map { Line(it.text, null, null, emptyList(), it.side, it.bg) }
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
        val t = body.joinToString(" ").replace(SUB_TAGS, "").replace(SPACES, " ").trim()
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
        val t = joined.replace(VTT_WORD, "").replace(SUB_TAGS, "").replace(SPACES, " ").trim()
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
                else body.replace(YRC_WORD, "$3").replace(SPACES, " ").trim()
            if (line.isNotEmpty()) out += Line(line, start, start + dur, words)
        }
        return out.sortedBy { it.startMs }
    }
}
