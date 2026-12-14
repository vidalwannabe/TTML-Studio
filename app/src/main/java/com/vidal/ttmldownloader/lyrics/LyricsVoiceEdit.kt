package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsTimeline.Word
import com.vidal.ttmldownloader.util.scan

/**
 * Edita as tags de voz das linhas de uma letra (TTML ou LRC) preservando tempos, formatação,
 * word-sync, traduções, romanizações e marcas do app ([AppMark]). Não depende do Android, então
 * dá para testar no computador (`tools/pc-tests`) e no celular (`tools/device-check`).
 *
 * Os índices de [edits] seguem exatamente a ordem das linhas devolvidas por
 * [LyricsTimeline.parseText].
 */
object LyricsVoiceEdit {

    /** Tag de voz de uma linha no editor avançado. */
    enum class VoiceTag {
        V1,   // Cantor 1 (esquerda): ttm:agent="v1" / LRC "v1: "
        V2,   // Cantor 2 (direita): ttm:agent="v2" / LRC "v2: "
        V3,   // Cantor 3 (esquerda): ttm:agent="v3" / LRC "v3: "
        V4,   // Cantor 4 (direita): ttm:agent="v4" / LRC "v4: "
        V5,   // Cantor 5 (esquerda): ttm:agent="v5" / LRC "v5: "
        GP,   // Grupo (centro): ttm:agent="v1000" (ou grupo existente) / LRC "D: "
        BG,   // Vocal de fundo: <span ttm:role="x-bg">...</span> / LRC "[bg: ...]"
        EXTRA, // Identidade sem botão próprio no editor
        NONE, // Sem tag explícita (remove ttm:agent ou prefixo de voz; desfaz bg)
    }

    /** Lê a tag atual de cada linha na mesma ordem de [LyricsTimeline.parseText]. */
    fun readTags(name: String, text: String, lines: List<LyricsTimeline.Line>? = null): List<VoiceTag> {
        return (lines ?: LyricsTimeline.parseText(name, text)).map { line ->
            if (line.text.isEmpty() && line.bgText.isNotEmpty()) VoiceTag.BG
            else line.identity?.tag ?: VoiceTag.NONE
        }
    }

    /** Aplica as edições de voz ([edits]: índice na [LyricsTimeline] → nova tag; [bgEdits]: edições no vocal de fundo embutido da linha). */
    fun apply(
        name: String,
        text: String,
        edits: Map<Int, VoiceTag>,
        bgEdits: Map<Int, VoiceTag> = emptyMap(),
    ): String {
        if (edits.isEmpty() && bgEdits.isEmpty()) return text
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "ttml" || ext == "xml" || LyricsTimeline.looksTtml(text) -> editTtml(text, edits, bgEdits)
            else -> editLrc(text, edits, bgEdits)
        }
    }

    // ---------------------------------------------------------------- TTML

    /** O leitor de letras tolera XML incompleto. Antes de gravar, exija XML bem formado. */
    internal fun validateTtml(text: String) {
        check("<!DOCTYPE" !in text) { "Editing TTML with a document type declaration is unsupported." }
        val parser = javax.xml.parsers.SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
        val source = org.xml.sax.InputSource(java.io.StringReader(text.removePrefix("\uFEFF")))
        parser.parse(source, org.xml.sax.helpers.DefaultHandler())
        check(!LyricsFormat.ttmlUnknown(text)) { "The edited TTML has unreadable timing." }
    }

    private val DURATION = Regex("""\s+dur\s*=""")
    private val BEGIN = Regex("""\s+begin\s*=\s*(?:"([^"]+)"|'([^']+)')""")
    private val END = Regex("""\s+end\s*=\s*(?:"([^"]+)"|'([^']+)')""")

    private fun attrVal(m: MatchResult?): String? =
        m?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.takeIf { it.isNotEmpty() }

    internal class PBlock(
        val paragraph: Int,
        val openStart: Int,
        val openEnd: Int,
        val closeStart: Int,
        val closeEnd: Int,
        val openTag: String,
        val inner: String,
        val startMs: Long?,
        val agent: String?,
        val main: String,
        val hasBg: Boolean,
    ) {
        val hasMain get() = main.isNotEmpty()
    }

    /**
     * Localiza todos os `<p ...>...</p>` com conteúdo visível no TTML original e calcula o
     * `startMs` de cada um (respeitando layout absoluto, relativo ou misto e unidades do [TtmlPrep]),
     * para mapear com precisão o índice da [LyricsTimeline] ao bloco `<p>` exato no arquivo.
     */
    internal fun findPBlocks(text: String, markup: LyricsVoice.Markup): List<PBlock> {
        val rates = TtmlPrep.ratesOf(text)
        val layout = try {
            TtmlStandard.layout(TtmlPrep.prepare(text, absolutize = false).removePrefix("\uFEFF"))
        } catch (_: Exception) {
            try { TtmlStandard.layout(text.removePrefix("\uFEFF")) } catch (_: Exception) { TtmlStandard.Layout.ABSOLUTE }
        }
        val relative = layout == TtmlStandard.Layout.RELATIVE
        val mixed = layout == TtmlStandard.Layout.UNKNOWN
        val scanText = LyricsText.maskCommentsAndCdata(text)

        data class Frame(val abs: Double, val end: Double?, val bg: Boolean, val skip: Boolean)
        val stack = ArrayDeque<Frame>().apply { addLast(Frame(0.0, null, false, false)) }

        val out = mutableListOf<PBlock>()
        var paragraph = -1
        var inP = false
        var pOpenStart = 0; var pOpenEnd = 0
        var pStart: Double? = null; var pFirstWord: Double? = null; var pAgent: String? = null
        val mainBuf = StringBuilder(); val bgBuf = StringBuilder()
        var last = 0

        for (m in LyricsText.TAG.scan(scanText)) {
            val between = scanText.substring(last, m.range.first)
            last = m.range.last + 1
            val top = stack.last()
            if (inP && between.isNotEmpty() && !top.skip) {
                (if (top.bg) bgBuf else mainBuf).append(between)
            }
            val (closing, name, attrs, self) = m.destructured
            val local = name.substringAfter(':')
            if (closing.isNotEmpty()) {
                if (local == "p" && inP) {
                    inP = false
                    val main = TtmlInfo.unescape(mainBuf.toString()).replace(LyricsText.WS, " ").trim()
                    val bg = TtmlInfo.unescape(bgBuf.toString()).replace(LyricsText.WS, " ").trim()
                    if (main.isNotEmpty() || bg.isNotEmpty()) {
                        val s = (pStart ?: pFirstWord)?.let { Math.round(it * 1000) }
                        out += PBlock(
                            paragraph = paragraph, openStart = pOpenStart, openEnd = pOpenEnd,
                            closeStart = m.range.first, closeEnd = m.range.last + 1,
                            openTag = text.substring(pOpenStart, pOpenEnd),
                            inner = text.substring(pOpenEnd, m.range.first),
                            startMs = s, agent = pAgent,
                            main = main, hasBg = bg.isNotEmpty(),
                        )
                    }
                    mainBuf.setLength(0); bgBuf.setLength(0)
                }
                if (stack.size > 1) stack.removeLast()
                continue
            }
            val bStr = attrVal(BEGIN.find(attrs))
            val b = bStr?.let { TtmlPrep.seconds(it, rates) }
            val eStr = attrVal(END.find(attrs))
            val e = eStr?.let { TtmlPrep.seconds(it, rates) }
            val abs = when {
                b == null -> top.abs
                mixed -> {
                    val inside = b >= top.abs - 0.05 && (top.end == null || (e ?: b) <= top.end + 0.05)
                    if (inside || top.abs == 0.0) b else top.abs + b
                }
                relative -> top.abs + b
                else -> b
            }
            val absEnd = when {
                e == null -> null
                mixed -> {
                    val inside = b != null && b >= top.abs - 0.05 && (top.end == null || e <= top.end + 0.05)
                    if (inside || top.abs == 0.0) e else top.abs + e
                }
                relative -> top.abs + e
                else -> e
            }
            val role = markup.role(attrs)
            val extra = role == "x-translation" || role == "x-roman"
            val skip = top.skip || extra
            val bg = top.bg || role == "x-bg"

            when (local) {
                "p" -> if (self.isEmpty()) {
                    paragraph++
                    inP = true
                    pOpenStart = m.range.first; pOpenEnd = m.range.last + 1
                    pStart = if (b != null) abs else null
                    pFirstWord = null
                    pAgent = markup.agent(attrs)
                    mainBuf.setLength(0); bgBuf.setLength(0)
                }
                "span" -> if (inP && !skip && b != null) {
                    val pf = pFirstWord
                    if (pf == null || abs < pf) pFirstWord = abs
                }
            }
            if (self.isEmpty()) stack.addLast(Frame(abs, absEnd, bg, skip))
        }
        return out
    }

    /**
     * Edita tags de voz em um TTML preservando tempos (relativos ou absolutos), word-sync,
     * comentários, [AppMark] e formatação original. Com [bgEdits], permite promover um
     * `<span ttm:role="x-bg">` embutido dentro de um `<p>` para um `<p>` próprio com a nova voz.
     */
    fun editTtml(
        text: String,
        edits: Map<Int, VoiceTag>,
        bgEdits: Map<Int, VoiceTag> = emptyMap(),
    ): String {
        if (edits.isEmpty() && bgEdits.isEmpty()) return text
        val layout = try {
            TtmlStandard.layout(TtmlPrep.prepare(text, absolutize = false).removePrefix("\uFEFF"))
        } catch (_: Exception) {
            try { TtmlStandard.layout(text.removePrefix("\uFEFF")) } catch (_: Exception) { TtmlStandard.Layout.ABSOLUTE }
        }
        val relative = layout == TtmlStandard.Layout.RELATIVE || layout == TtmlStandard.Layout.SAME
        val agents = LyricsVoice.Catalog(text)
        val blocks = findPBlocks(text, agents.markup)
        // Um span vazio pode ter tempo sem gerar palavra. Nunca reordene os blocos por
        // uma segunda estimativa do início: use o parágrafo que produziu a linha na prévia.
        val lines = LyricsTimeline.fromTtml(text)
        val byParagraph = blocks.indices.associateBy { blocks[it].paragraph }
        fun blockIndex(index: Int): Int {
            val line = lines.getOrNull(index)
            return checkNotNull(line?.paragraph?.let(byParagraph::get)) { "Could not locate the selected TTML line." }
        }
        val blockEdits = edits.mapKeys { blockIndex(it.key) }
        val blockBgEdits = bgEdits.filterValues { it != VoiceTag.BG }.mapKeys { blockIndex(it.key) }
        val rates = TtmlPrep.ratesOf(text)

        val newOpen = arrayOfNulls<String>(blocks.size)
        val newInner = arrayOfNulls<String>(blocks.size)
        val extraAfter = arrayOfNulls<String>(blocks.size)

        for (bIdx in (blockEdits.keys + blockBgEdits.keys)) {
            val p = blocks[bIdx]
            var curOpen = p.openTag
            var curInner = p.inner
            val tag = blockEdits[bIdx]?.takeUnless { p.hasMain && agents.resolve(p.agent)?.tag == it }
            val bgTag = blockBgEdits[bIdx]

            // Se o bg embutido foi promovido para uma voz própria (ou se o vocal principal virou bg
            // numa linha que já tinha bg embutido), extrai o <span ttm:role="x-bg"> para um <p> próprio
            if (p.hasMain && p.hasBg && (bgTag != null || tag == VoiceTag.BG)) {
                val (stripped, bgChunks) = agents.markup.extractBgSpans(curInner)
                check(bgChunks.isNotEmpty()) { "Could not isolate the background vocal." }
                curInner = stripped
                val bgAgent = bgTag?.let { agents.forEdit(it) }
                val name = p.openTag.drop(1).takeWhile { !it.isWhitespace() && it != '>' }
                extraAfter[bIdx] = buildString {
                    for (chunk in bgChunks) {
                        val attrs = agents.markup.buildPromotedPAttrs(p.openTag, chunk, bgAgent, relative, rates)
                        val body = if (bgTag != null) chunk.inner else "<span ttm:role=\"x-bg\">${chunk.inner}</span>"
                        append("<$name$attrs>$body</$name>")
                    }
                }
            }

            // Depois: aplica eventual edição na parte principal do bloco
            if (tag != null) {
                when (tag) {
                    VoiceTag.BG -> {
                        curOpen = agents.markup.setAgent(curOpen, null)
                        curInner = agents.markup.wrapBg(curInner)
                    }
                    else -> {
                        curOpen = agents.markup.setAgent(curOpen, agents.forEdit(tag))
                        if (!p.hasMain && p.hasBg) {
                            curOpen = agents.markup.withoutBackground(curOpen)
                            curInner = agents.markup.unwrapBg(curInner)
                        }
                    }
                }
            }

            if (curOpen != p.openTag) newOpen[bIdx] = curOpen
            if (curInner != p.inner) newInner[bIdx] = curInner
        }

        // Reconstrói o texto substituindo apenas os blocos <p> alterados (na ordem física do arquivo)
        val sb = StringBuilder(text.length + 256)
        var cursor = 0
        for ((i, p) in blocks.withIndex()) {
            val changed = newOpen[i] != null || newInner[i] != null || extraAfter[i] != null
            if (!changed) continue
            sb.append(text, cursor, p.openStart)
            sb.append(newOpen[i] ?: p.openTag)
            sb.append(newInner[i] ?: p.inner)
            sb.append(text, p.closeStart, p.closeEnd)
            extraAfter[i]?.let { sb.append(it) }
            cursor = p.closeEnd
        }
        sb.append(text, cursor, text.length)
        return agents.finish(sb.toString())
    }

    /** Envolve o conteúdo vocal do `<p>` em `<span ttm:role="x-bg">...</span>`, deixando extras fora. */
    private fun LyricsVoice.Markup.wrapBg(inner: String): String {
        // Se já existe um x-bg envolvendo o conteúdo vocal (sem texto vocal fora), mantém
        if (isWholeBg(inner)) return inner
        val (vocal, extras) = splitExtras(inner)
        if (vocal.isBlank()) return inner
        val flatVocal = unwrapBg(vocal)
        return "<span ttm:role=\"x-bg\">$flatVocal</span>$extras"
    }

    /** Remove só o papel de fundo. Os spans continuam sendo referências de tempo,
     * estilo e idioma, inclusive quando há vários trechos de apoio independentes. */
    private fun LyricsVoice.Markup.unwrapBg(inner: String): String {
        val scan = LyricsText.maskCommentsAndCdata(inner)
        return buildString {
            var cursor = 0
            for (m in LyricsText.TAG.scan(scan)) {
                if (m.groupValues[2].substringAfter(':') != "span" || role(m.groupValues[3]) != "x-bg") continue
                append(inner, cursor, m.range.first)
                append(withoutBackground(m.value))
                cursor = m.range.last + 1
            }
            append(inner, cursor, inner.length)
        }
    }

    /** Verifica se todo o conteúdo vocal de [inner] já está dentro de `ttm:role="x-bg"`. */
    private fun LyricsVoice.Markup.isWholeBg(inner: String): Boolean {
        val scan = LyricsText.maskCommentsAndCdata(inner)
        var sawBg = false
        var sawMain = false
        val stack = ArrayDeque<Pair<Boolean, Boolean>>() // (bg, extra)
        stack.addLast(false to false)
        var last = 0
        for (m in LyricsText.TAG.scan(scan)) {
            val between = scan.substring(last, m.range.first)
            last = m.range.last + 1
            val (bg, extra) = stack.last()
            if (between.isNotBlank() && !extra) {
                if (bg) sawBg = true else sawMain = true
            }
            val (closing, _, attrs, self) = m.destructured
            if (closing.isNotEmpty()) {
                if (stack.size > 1) stack.removeLast()
            } else if (self.isEmpty()) {
                val role = role(attrs)
                stack.addLast((bg || role == "x-bg") to (extra || role == "x-translation" || role == "x-roman"))
            }
        }
        if (last < scan.length && scan.substring(last).isNotBlank()) sawMain = true
        return sawBg && !sawMain
    }

    /** Separa conteúdo vocal de eventuais `<span ttm:role="x-translation|x-roman">...</span>`. */
    private fun LyricsVoice.Markup.splitExtras(inner: String): Pair<String, String> {
        val scan = LyricsText.maskCommentsAndCdata(inner)
        val vocal = StringBuilder()
        val extras = StringBuilder()
        var extraDepth = 0
        var last = 0
        for (m in LyricsText.TAG.scan(scan)) {
            val between = inner.substring(last, m.range.first)
            last = m.range.last + 1
            val orig = inner.substring(m.range.first, m.range.last + 1)
            (if (extraDepth > 0) extras else vocal).append(between)
            val (closing, _, attrs, self) = m.destructured
            if (closing.isNotEmpty()) {
                if (extraDepth > 0) {
                    extras.append(orig)
                    extraDepth--
                } else {
                    vocal.append(orig)
                }
            } else if (self.isEmpty()) {
                val role = role(attrs)
                val isExtra = role == "x-translation" || role == "x-roman"
                if (extraDepth > 0 || isExtra) {
                    extraDepth++
                    extras.append(orig)
                } else {
                    vocal.append(orig)
                }
            } else {
                (if (extraDepth > 0) extras else vocal).append(orig)
            }
        }
        val tail = inner.substring(last)
        (if (extraDepth > 0) extras else vocal).append(tail)
        return vocal.toString() to extras.toString()
    }

    private data class BgChunk(val openAttrs: String, val inner: String)

    /**
     * Extrai os blocos `<span ttm:role="x-bg">...</span>` de [inner], devolvendo o [inner] sem
     * eles e os trechos extraídos (com os atributos do próprio `x-bg` e os `<span>` internos).
     */
    private fun LyricsVoice.Markup.extractBgSpans(inner: String): Pair<String, List<BgChunk>> {
        val scan = LyricsText.maskCommentsAndCdata(inner)
        val rest = StringBuilder(inner.length)
        val extracted = mutableListOf<BgChunk>()
        var currentBg: StringBuilder? = null
        var currentBgAttrs = ""
        var outerDepth = 0
        var bgDepth = 0
        var last = 0
        for (m in LyricsText.TAG.scan(scan)) {
            val between = inner.substring(last, m.range.first)
            last = m.range.last + 1
            val orig = inner.substring(m.range.first, m.range.last + 1)
            if (currentBg != null) currentBg.append(between) else rest.append(between)
            val (closing, name, attrs, self) = m.destructured
            val local = name.substringAfter(':')
            if (closing.isNotEmpty()) {
                if (currentBg != null && local == "span") {
                    bgDepth--
                    if (bgDepth == 0) {
                        extracted += BgChunk(currentBgAttrs, currentBg.toString())
                        currentBg = null
                        currentBgAttrs = ""
                    } else {
                        currentBg.append(orig)
                    }
                } else if (currentBg != null) {
                    currentBg.append(orig)
                } else {
                    if (local == "span") outerDepth--
                    rest.append(orig)
                }
            } else if (local == "span" && self.isEmpty()) {
                val isBg = role(attrs) == "x-bg"
                if (currentBg != null) {
                    bgDepth++
                    currentBg.append(orig)
                } else if (isBg) {
                    check(outerDepth == 0) { "This nested background vocal inherits its parent’s timing and style." }
                    currentBg = StringBuilder()
                    currentBgAttrs = attrs
                    bgDepth = 1
                } else {
                    outerDepth++
                    rest.append(orig)
                }
            } else {
                if (currentBg != null) currentBg.append(orig) else rest.append(orig)
            }
        }
        check(currentBg == null) { "Incomplete background span." }
        rest.append(inner, last, inner.length)
        return rest.toString() to extracted
    }

    /**
     * Monta os atributos de um `<p>` promovido a partir de um `x-bg` embutido: preserva o
     * `begin`/`end` do próprio `x-bg` (somando ao `begin` do `<p>` pai em TTML relativo, mantendo
     * os `<span>` internos exatamente válidos) e aplica o novo `ttm:agent`.
     */
    private fun LyricsVoice.Markup.buildPromotedPAttrs(
        parentOpenTag: String, chunk: BgChunk, agent: String?, relative: Boolean, rates: TtmlPrep.Rates,
    ): String {
        val parentB = attrVal(BEGIN.find(parentOpenTag))
        val parentE = attrVal(END.find(parentOpenTag))
        val bgB = attrVal(BEGIN.find(chunk.openAttrs))
        val bgE = attrVal(END.find(chunk.openAttrs))
        fun seconds(value: String) = checkNotNull(TtmlPrep.seconds(value, rates)) { "Unreadable TTML time: $value" }
        fun time(value: String?, fallback: String?): String? = when {
            value == null -> fallback
            relative && parentB != null -> TtmlStandard.fmt(seconds(parentB) + seconds(value))
            else -> value
        }
        val b = time(bgB, parentB)
        val e = time(bgE, parentE.takeUnless { DURATION.containsMatchIn(chunk.openAttrs) })
        return buildString {
            if (b != null) append(" begin=\"$b\"")
            if (e != null) append(" end=\"$e\"")
            append(LyricsVoice.attribute(agent))
            val extra = withoutBackground(setAgent(chunk.openAttrs, null))
            append(END.replace(BEGIN.replace(extra, ""), ""))
        }
    }

    // ---------------------------------------------------------------- LRC

    // Validar na ordem física preserva inclusive a identidade de ocorrências empatadas.
    private data class Vocal(val text: String, val words: List<Word>)
    private data class Occurrence(
        val start: Long?, val voice: String?, val main: Vocal, val translation: String?, val backing: List<Vocal>,
    )

    private fun LrcEntry.original() = Occurrence(start, voice, Vocal(text, words), translation,
        backing.map { Vocal(it.text, it.words) })

    /** Converte também o início implícito da primeira palavra, pois [bg:] não tem marca de linha. */
    private fun LrcEntry.asBacking(): String {
        val inner = Lrc.wordBody(LyricsShift.moveMarks(body.trimStart(), deltaMs), stamp)
        val timed = if (stamp != null && words.isEmpty()) "<${stamp.drop(1).dropLast(1)}>$inner" else inner
        return "[bg: $timed]"
    }

    private fun Occurrence.shifted(ms: Long): Occurrence {
        if (ms == 0L) return this
        fun shift(t: Long) = (t + ms).coerceAtLeast(0L)
        fun move(part: Vocal) = part.copy(words = part.words.map {
            it.copy(startMs = shift(it.startMs), endMs = it.endMs?.let(::shift))
        })
        return copy(start = start?.let(::shift), main = move(main), backing = backing.map(::move))
    }

    /** Cada ocorrência é deslocada uma única vez, antes do ajuste global de timing da tela. */
    fun editLrc(
        text: String,
        edits: Map<Int, VoiceTag>,
        bgEdits: Map<Int, VoiceTag> = emptyMap(),
        shiftMs: Long = 0L,
        approvedOffset: Long? = null,
    ): String {
        if (edits.isEmpty() && bgEdits.isEmpty() && shiftMs == 0L) return text
        var doc = Lrc.parse(text)
        // Uma promoção pode criar tempos novos. Planejar o ajuste sobre as vozes já validadas.
        if (edits.isNotEmpty() || bgEdits.isNotEmpty()) doc = edit(doc, edits, bgEdits, 0L, null)
        if (shiftMs != 0L) doc = edit(doc, emptyMap(), emptyMap(), shiftMs, approvedOffset)
        return doc.source
    }

    /** A mesclagem pode atribuir vozes diferentes às repetições da mesma linha física. */
    internal fun separate(doc: LrcDocument, rows: Set<Int>) =
        edit(doc, emptyMap(), emptyMap(), 0L, null, rows)

    private fun edit(
        doc: LrcDocument, edits: Map<Int, VoiceTag>, bgEdits: Map<Int, VoiceTag>,
        shiftMs: Long, approvedOffset: Long?, separateRows: Set<Int> = emptySet(),
    ): LrcDocument {
        val timing = LrcTiming.plan(doc, shiftMs, approvedOffset)
        val mainTags = mutableMapOf<LrcEntry, VoiceTag>()
        val promotions = mutableMapOf<LrcEntry, VoiceTag>()
        val attached = mutableMapOf<LrcEntry, MutableList<LrcEntry>>()
        var parent: LrcEntry? = null
        for ((i, entry) in doc.timeline.withIndex()) {
            val tag = edits[i]
            val bgTag = if (entry.text.isEmpty()) tag else bgEdits[i]
            if (bgTag != null && bgTag != VoiceTag.BG && entry.backing.isNotEmpty()) {
                promotions[entry] = bgTag
            }
            if (entry.text.isEmpty()) continue
            // O pai é a linha cantada anterior na tela, que pode estar em outra linha física.
            if (tag == VoiceTag.BG && parent != null) {
                check(entry.translation == null) { "A background vocal can't keep its own translation in LRC." }
                attached.getOrPut(parent) { mutableListOf() } += entry
                mainTags[entry] = tag
            } else {
                if (tag != null && tag != VoiceTag.BG) mainTags[entry] = tag
                parent = entry
            }
        }
        if (mainTags.isEmpty() && promotions.isEmpty() && shiftMs == 0L && separateRows.isEmpty()) return doc

        val expected = mutableListOf<Occurrence>()
        val output = mutableListOf<String>()
        val consumed = mutableSetOf<Int>()

        fun emitBacking(e: LrcEntry, parts: MutableList<Vocal>) {
            if (e in promotions) return
            for (bg in e.backing) {
                output += LyricsShift.moveMarks(doc.rows[bg.row], e.deltaMs, LyricsText.LRC_WORD)
                parts += Vocal(bg.text, bg.words)
            }
        }

        fun emitPromotions(e: LrcEntry) {
            val tag = promotions[e] ?: return
            for (bg in e.backing) {
                val inner = LyricsShift.moveMarks(bg.body, e.deltaMs, LyricsText.LRC_WORD)
                val first = LyricsText.LRC_WORD.find(inner)
                val firstMs = first?.let { LyricsText.parseLrcMs(it) }
                val stamp = first?.let { "[" + it.value.drop(1).dropLast(1) + "]" } ?: e.stamp.orEmpty()
                val start = firstMs?.let { Lrc.audible(it, doc.offset) } ?: e.start
                val voice = LyricsVoice.prefix(tag)
                // Sem prefixo, duas linhas com a mesma marca parecem uma tradução.
                // A marca de palavra explícita distingue o vocal sem inventar um atraso.
                val mark = if (voice == null && first == null && stamp.isNotEmpty() && e.text.isNotEmpty())
                    "<${stamp.drop(1).dropLast(1)}>" else ""
                output += stamp + Lrc.withVoice(voice, mark + inner)
                val words = if (mark.isEmpty()) bg.words.map { it.copy(background = false) }
                    else listOf(Word(bg.text, checkNotNull(start), null, false, false))
                expected += Occurrence(start, voice, Vocal(bg.text, words), null, emptyList())
            }
        }

        fun emit(row: Int, raw: String) {
            if (row in consumed) return
            val group = doc.byRow[row]
            if (group == null) {
                output += raw
                return
            }
            val uniform = mainTags[group.first()]
            // Se o limite em zero altera as distâncias, separar antes de mover as palavras.
            val split = row in separateRows || timing.needsSplit(group) || group.any { it in promotions || it in attached ||
                mainTags[it] == VoiceTag.BG || mainTags[it] != uniform }
            if (!split) {
                // Mantém os timestamps agrupados quando todas as ocorrências têm a mesma edição.
                if (uniform == null) output += raw
                else {
                    val stamps = group.joinToString("") { it.stamp.orEmpty() }
                    val voice = LyricsVoice.prefix(uniform)
                    output += Lrc.formatRow(raw, stamps, Lrc.withVoice(voice, group.first().body))
                }
                for (e in group) if (!e.isTranslation) {
                    val old = e.original()
                    expected += if (uniform == null) old else old.copy(voice = LyricsVoice.prefix(uniform))
                }
                return
            }

            // As linhas BG compartilhadas são emitidas junto de cada ocorrência, não ao fim do grupo.
            for (bg in group.first().backing) consumed += bg.row
            for (e in group) {
                val tag = mainTags[e]
                if (tag != VoiceTag.BG) {
                    val voice = if (tag == null) e.voice else LyricsVoice.prefix(tag)
                    val body = LyricsShift.moveMarks(e.body, e.deltaMs)
                    val content = if (tag == null) e.voicePrefix + body else Lrc.withVoice(voice, body)
                    output += Lrc.formatRow(raw, e.stamp.orEmpty(), content)
                    val parts = mutableListOf<Vocal>()
                    emitBacking(e, parts)
                    for (child in attached[e].orEmpty()) {
                        output += child.asBacking()
                        val words = if (child.words.isEmpty() && child.start != null)
                            listOf(Word(child.text, child.start, null, true, false))
                        else child.words.map { it.copy(background = true) }
                        parts += Vocal(child.text, words)
                        emitBacking(child, parts)
                    }
                    if (!e.isTranslation) expected += Occurrence(e.start, voice, Vocal(e.text, e.words), e.translation, parts)
                }
                emitPromotions(e)
            }
        }

        val result = doc.rewrite(timing.insert) { row, raw ->
            output.clear()
            emit(row, raw)
            output.map { timing.render(row, it) }
        }
        val actual = Lrc.parse(result)
        check(actual.entries.filterNot { it.isTranslation }.map { it.original() } == expected.map { it.shifted(shiftMs) }) {
            "This LRC edit would change lyrics or timing. The original file was kept."
        }
        return actual
    }
}
