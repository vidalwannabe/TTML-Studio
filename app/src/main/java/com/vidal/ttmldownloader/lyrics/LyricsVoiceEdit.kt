package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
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
        NONE, // Sem tag explícita (remove ttm:agent ou prefixo de voz; desfaz bg)
    }

    /** Lê a tag atual de cada linha na mesma ordem de [LyricsTimeline.parseText]. */
    fun readTags(name: String, text: String): List<VoiceTag> {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "ttml" || ext == "xml" || looksTtml(text) -> readTtmlTags(text)
            else -> readLrcTags(text)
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
            ext == "ttml" || ext == "xml" || looksTtml(text) -> editTtml(text, edits, bgEdits)
            else -> editLrc(text, edits, bgEdits)
        }
    }

    private fun looksTtml(text: String) = text.contains("<tt") && text.contains("</")

    // ---------------------------------------------------------------- TTML

    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val CDATA = Regex("""<!\[CDATA\[(.*?)\]\]>""", RegexOption.DOT_MATCHES_ALL)
    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(/?)>""")
    private val BEGIN = Regex("""\bbegin=(?:"([^"]+)"|'([^']+)')""")
    private val END = Regex("""\bend=(?:"([^"]+)"|'([^']+)')""")
    private val ROLE = Regex("""\bttm:role=(?:"([^"]+)"|'([^']+)')""")
    private val AGENT_ATTR = Regex("""\s*\bttm:agent=(?:"([^"]*)"|'([^']*)')""")
    private val AGENT_DECL = Regex("""<ttm:agent\b([^>]*)>""")
    private val XML_ID = Regex("""\bxml:id=(?:"([^"]+)"|'([^']+)')""")
    private val TYPE = Regex("""\btype=(?:"([^"]+)"|'([^']+)')""")
    private val ANY_TAG = Regex("""<[^>]+>""")
    private val SPACES = Regex("""\s+""")
    private val TT_OPEN = Regex("""<tt\b[^>]*>""")
    private val META_CLOSE = Regex("""</metadata\s*>""")
    private val HEAD_CLOSE = Regex("""</head\s*>""")
    private val BODY_OPEN = Regex("""<body\b""")
    private val XMLNS_TTM = Regex("""\bxmlns:ttm=""")

    private fun attrVal(m: MatchResult?): String? =
        m?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.takeIf { it.isNotEmpty() }

    private fun isGroupType(type: String?) = type == "group" || type == "other"

    private data class PBlock(
        val openStart: Int,
        val openEnd: Int,
        val closeStart: Int,
        val closeEnd: Int,
        val openTag: String,
        val attrs: String,
        val inner: String,
        val startMs: Long?,
        val agent: String?,
        val hasMain: Boolean,
        val hasBg: Boolean,
    )

    /** Mascara comentários e marcadores CDATA preservando exatamente os índices do texto original. */
    private fun maskCommentsAndCdata(text: String): String {
        if (!text.contains("<!--") && !text.contains("<![CDATA[")) return text
        val chars = text.toCharArray()
        if (text.contains("<!--")) {
            for (m in COMMENT.scan(text)) {
                for (k in m.range) chars[k] = ' '
            }
        }
        if (text.contains("<![CDATA[")) {
            for (m in CDATA.scan(text)) {
                val r = m.range
                val inner = m.groups[1]!!.range
                for (k in r.first until inner.first) chars[k] = ' '
                for (k in inner) if (chars[k] == '<' || chars[k] == '>') chars[k] = ' '
                for (k in (inner.last + 1)..r.last) chars[k] = ' '
            }
        }
        return String(chars)
    }

    /**
     * Localiza todos os `<p ...>...</p>` com conteúdo visível no TTML original e calcula o
     * `startMs` de cada um (respeitando layout absoluto, relativo ou misto e unidades do [TtmlPrep]),
     * para mapear com precisão o índice da [LyricsTimeline] ao bloco `<p>` exato no arquivo.
     */
    private fun findPBlocks(text: String): List<PBlock> {
        val rates = TtmlPrep.ratesOf(text)
        val layout = try {
            TtmlStandard.layout(TtmlPrep.prepare(text).removePrefix("\uFEFF"))
        } catch (_: Exception) {
            try { TtmlStandard.layout(text.removePrefix("\uFEFF")) } catch (_: Exception) { TtmlStandard.Layout.ABSOLUTE }
        }
        val relative = layout == TtmlStandard.Layout.RELATIVE
        val mixed = layout == TtmlStandard.Layout.UNKNOWN
        val scanText = maskCommentsAndCdata(text)

        data class Frame(val abs: Double, val end: Double?, val bg: Boolean, val skip: Boolean)
        val stack = ArrayDeque<Frame>().apply { addLast(Frame(0.0, null, false, false)) }

        val out = mutableListOf<PBlock>()
        var inP = false
        var pOpenStart = 0; var pOpenEnd = 0; var pOpenTag = ""; var pAttrs = ""
        var pStart: Double? = null; var pFirstWord: Double? = null; var pAgent: String? = null
        val mainBuf = StringBuilder(); val bgBuf = StringBuilder()
        var last = 0

        for (m in TAG.scan(scanText)) {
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
                    val main = TtmlInfo.unescape(mainBuf.toString()).replace(SPACES, " ").trim()
                    val bg = TtmlInfo.unescape(bgBuf.toString()).replace(SPACES, " ").trim()
                    if (main.isNotEmpty() || bg.isNotEmpty()) {
                        val s = (pStart ?: pFirstWord)?.let { Math.round(it * 1000) }
                        out += PBlock(
                            openStart = pOpenStart, openEnd = pOpenEnd,
                            closeStart = m.range.first, closeEnd = m.range.last + 1,
                            openTag = text.substring(pOpenStart, pOpenEnd), attrs = pAttrs,
                            inner = text.substring(pOpenEnd, m.range.first),
                            startMs = s, agent = pAgent,
                            hasMain = main.isNotEmpty(), hasBg = bg.isNotEmpty(),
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
            val role = attrVal(ROLE.find(attrs))
            val extra = role == "x-translation" || role == "x-roman"
            val skip = top.skip || extra
            val bg = top.bg || role == "x-bg"

            when (local) {
                "p" -> if (self.isEmpty()) {
                    inP = true
                    pOpenStart = m.range.first; pOpenEnd = m.range.last + 1
                    pOpenTag = m.value; pAttrs = attrs
                    pStart = if (b != null) abs else null
                    pFirstWord = null
                    pAgent = attrVal(AGENT_ATTR.find(attrs))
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

    private fun readAgents(text: String): Pair<MutableMap<String, String>, MutableList<String>> {
        val types = mutableMapOf<String, String>()
        val persons = mutableListOf<String>()
        for (m in AGENT_DECL.scan(text)) {
            val id = attrVal(XML_ID.find(m.groupValues[1])) ?: continue
            val type = attrVal(TYPE.find(m.groupValues[1])) ?: "person"
            types[id] = type
            if (!isGroupType(type) && id !in persons) persons += id
        }
        for (m in AGENT_ATTR.scan(text)) {
            val id = attrVal(m) ?: continue
            if (!isGroupType(types[id]) && id !in persons) persons += id
        }
        return types to persons
    }

    private fun readTtmlTags(text: String): List<VoiceTag> {
        val (types, persons) = readAgents(text)
        val blocks = findPBlocks(text)
        val ordered = blocks.sortedWith(compareBy(nullsLast()) { it.startMs })
        return ordered.map { p ->
            when {
                !p.hasMain && p.hasBg -> VoiceTag.BG
                p.agent == null -> VoiceTag.NONE
                isGroupType(types[p.agent]) -> VoiceTag.GP
                else -> when (val idx = persons.indexOf(p.agent)) {
                    0 -> VoiceTag.V1
                    1 -> VoiceTag.V2
                    2 -> VoiceTag.V3
                    3 -> VoiceTag.V4
                    4 -> VoiceTag.V5
                    else -> if (idx % 2 == 1) VoiceTag.V2 else VoiceTag.V1
                }
            }
        }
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
        val layout = try { TtmlStandard.layout(text.removePrefix("\uFEFF")) } catch (_: Exception) { TtmlStandard.Layout.ABSOLUTE }
        val relative = layout == TtmlStandard.Layout.RELATIVE
        val (types, persons) = readAgents(text)
        val blocks = findPBlocks(text)
        if (blocks.isEmpty()) return text

        // Mapeia índice na timeline (ordenado por startMs) → índice na lista de blocos <p> do arquivo
        val timelineToBlock = blocks.indices.sortedWith(compareBy(nullsLast()) { blocks[it].startMs })

        val blockEdits = HashMap<Int, VoiceTag>()
        for ((tIdx, tag) in edits) {
            if (tIdx in timelineToBlock.indices) blockEdits[timelineToBlock[tIdx]] = tag
        }
        val blockBgEdits = HashMap<Int, VoiceTag>()
        for ((tIdx, tag) in bgEdits) {
            if (tIdx in timelineToBlock.indices && tag != VoiceTag.BG) {
                blockBgEdits[timelineToBlock[tIdx]] = tag
            }
        }
        if (blockEdits.isEmpty() && blockBgEdits.isEmpty()) return text

        // Prioriza type="group" (ex.: v1000) antes de type="other" (ex.: v2000)
        val groupId = types.entries.firstOrNull { it.value == "group" }?.key
            ?: types.entries.firstOrNull { it.value == "other" }?.key
            ?: "v1000"
        val usedIds = HashSet<String>(persons)
        fun nextPersonId(preferred: String): String {
            if (preferred !in usedIds) { usedIds += preferred; return preferred }
            var n = 1
            while ("v$n" in usedIds) n++
            return "v$n".also { usedIds += it }
        }
        val person1 = persons.getOrNull(0) ?: nextPersonId("v1")
        val person2 = persons.getOrNull(1) ?: nextPersonId("v2")
        val person3 = persons.getOrNull(2) ?: nextPersonId("v3")
        val person4 = persons.getOrNull(3) ?: nextPersonId("v4")
        val person5 = persons.getOrNull(4) ?: nextPersonId("v5")

        val neededPersons = LinkedHashSet<String>()
        var needGroup = false
        var needTtmNs = false

        for (tag in blockEdits.values + blockBgEdits.values) {
            when (tag) {
                VoiceTag.V1 -> { neededPersons += person1; needTtmNs = true }
                VoiceTag.V2 -> { neededPersons += person1; neededPersons += person2; needTtmNs = true }
                VoiceTag.V3 -> { neededPersons += person1; neededPersons += person2; neededPersons += person3; needTtmNs = true }
                VoiceTag.V4 -> { neededPersons += person1; neededPersons += person2; neededPersons += person3; neededPersons += person4; needTtmNs = true }
                VoiceTag.V5 -> { neededPersons += person1; neededPersons += person2; neededPersons += person3; neededPersons += person4; neededPersons += person5; needTtmNs = true }
                VoiceTag.GP -> { needGroup = true; needTtmNs = true }
                VoiceTag.BG -> { needTtmNs = true }
                VoiceTag.NONE -> {}
            }
        }

        fun agentFor(tag: VoiceTag): String? = when (tag) {
            VoiceTag.V1 -> person1
            VoiceTag.V2 -> person2
            VoiceTag.V3 -> person3
            VoiceTag.V4 -> person4
            VoiceTag.V5 -> person5
            VoiceTag.GP -> groupId
            VoiceTag.NONE, VoiceTag.BG -> null
        }

        val newOpen = arrayOfNulls<String>(blocks.size)
        val newInner = arrayOfNulls<String>(blocks.size)
        val extraAfter = arrayOfNulls<String>(blocks.size)

        for (bIdx in (blockEdits.keys + blockBgEdits.keys)) {
            val p = blocks[bIdx]
            var curOpen = p.openTag
            var curInner = p.inner
            val tag = blockEdits[bIdx]
            val bgTag = blockBgEdits[bIdx]

            // Se o bg embutido foi promovido para uma voz própria (ou se o vocal principal virou bg
            // numa linha que já tinha bg embutido), extrai o <span ttm:role="x-bg"> para um <p> próprio
            if (p.hasMain && p.hasBg && (bgTag != null || tag == VoiceTag.BG)) {
                val (stripped, bgChunks) = extractBgSpans(curInner)
                if (bgChunks.isNotEmpty()) {
                    curInner = stripped
                    val bgAgent = bgTag?.let { agentFor(it) }
                    val built = StringBuilder()
                    for (chunk in bgChunks) {
                        val pAttrs = buildPromotedPAttrs(p.openTag, chunk, bgAgent, relative)
                        val body = if (bgTag != null) chunk.inner.trim() else "<span ttm:role=\"x-bg\">${chunk.inner.trim()}</span>"
                        built.append("<p").append(pAttrs).append(">").append(body).append("</p>")
                    }
                    extraAfter[bIdx] = built.toString()
                }
            }

            // Depois: aplica eventual edição na parte principal do bloco
            if (tag != null) {
                when (tag) {
                    VoiceTag.BG -> {
                        curOpen = setAgent(curOpen, null)
                        curInner = wrapBg(curInner)
                    }
                    VoiceTag.V1, VoiceTag.V2, VoiceTag.V3, VoiceTag.V4, VoiceTag.V5, VoiceTag.GP, VoiceTag.NONE -> {
                        curOpen = setAgent(curOpen, agentFor(tag))
                        if (!p.hasMain && p.hasBg) curInner = unwrapBg(curInner)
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
        var result = sb.toString()

        // Garante xmlns:ttm no <tt> se necessário
        if (needTtmNs && !XMLNS_TTM.containsMatchIn(result)) {
            val m = TT_OPEN.find(result)
            if (m != null) {
                val tag = m.value
                val injected = tag.dropLast(1) + " xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">"
                result = result.substring(0, m.range.first) + injected + result.substring(m.range.last + 1)
            }
        }

        // Declara agentes faltantes no <head><metadata>
        val missingDecls = StringBuilder()
        for (id in neededPersons) {
            if (id !in types) {
                missingDecls.append("<ttm:agent type=\"person\" xml:id=\"").append(id).append("\"/>")
            }
        }
        if (needGroup && groupId !in types) {
            missingDecls.append("<ttm:agent type=\"group\" xml:id=\"").append(groupId).append("\"/>")
        }
        if (missingDecls.isNotEmpty()) {
            val decls = missingDecls.toString()
            result = when {
                META_CLOSE.containsMatchIn(result) -> {
                    val m = META_CLOSE.find(result)!!
                    result.substring(0, m.range.first) + decls + result.substring(m.range.first)
                }
                HEAD_CLOSE.containsMatchIn(result) -> {
                    val m = HEAD_CLOSE.find(result)!!
                    result.substring(0, m.range.first) + "<metadata>" + decls + "</metadata>" + result.substring(m.range.first)
                }
                BODY_OPEN.containsMatchIn(result) -> {
                    val m = BODY_OPEN.find(result)!!
                    result.substring(0, m.range.first) + "<head><metadata>" + decls + "</metadata></head>" + result.substring(m.range.first)
                }
                else -> result
            }
        }
        return result
    }

    /** Define ou remove `ttm:agent="..."` na tag de abertura `<p ...>`. */
    private fun setAgent(openTag: String, agent: String?): String {
        val cleaned = AGENT_ATTR.replaceEach(openTag) { "" }
        if (agent == null) return cleaned
        return cleaned.dropLast(1) + " ttm:agent=\"$agent\">"
    }

    /** Envolve o conteúdo vocal do `<p>` em `<span ttm:role="x-bg">...</span>`, deixando extras fora. */
    private fun wrapBg(inner: String): String {
        // Se já existe um x-bg envolvendo o conteúdo vocal (sem texto vocal fora), mantém
        if (isWholeBg(inner)) return inner
        val (vocal, extras) = splitExtras(inner)
        if (vocal.isBlank()) return inner
        val flatVocal = unwrapBg(vocal)
        return "<span ttm:role=\"x-bg\">$flatVocal</span>$extras"
    }

    /** Remove o invólucro `<span ttm:role="x-bg">...</span>`, preservando os `<span>` internos. */
    private fun unwrapBg(inner: String): String {
        val sb = StringBuilder(inner.length)
        var last = 0
        val stack = ArrayDeque<Boolean>() // true = este <span> é um x-bg que deve ser removido
        for (m in TAG.scan(inner)) {
            sb.append(inner, last, m.range.first)
            last = m.range.last + 1
            val (closing, name, attrs, self) = m.destructured
            val local = name.substringAfter(':')
            if (closing.isNotEmpty()) {
                val drop = if (local == "span" && stack.isNotEmpty()) stack.removeLast() else false
                if (!drop) sb.append(m.value)
            } else if (local == "span" && self.isEmpty()) {
                val isBg = attrVal(ROLE.find(attrs)) == "x-bg"
                stack.addLast(isBg)
                if (!isBg) sb.append(m.value)
            } else {
                sb.append(m.value)
            }
        }
        sb.append(inner, last, inner.length)
        return sb.toString()
    }

    /** Verifica se todo o conteúdo vocal de [inner] já está dentro de `ttm:role="x-bg"`. */
    private fun isWholeBg(inner: String): Boolean {
        var sawBg = false
        var sawMain = false
        val stack = ArrayDeque<Pair<Boolean, Boolean>>() // (bg, extra)
        stack.addLast(false to false)
        var last = 0
        for (m in TAG.scan(inner)) {
            val between = inner.substring(last, m.range.first)
            last = m.range.last + 1
            val (bg, extra) = stack.last()
            if (between.isNotBlank() && !extra) {
                if (bg) sawBg = true else sawMain = true
            }
            val (closing, _, attrs, self) = m.destructured
            if (closing.isNotEmpty()) {
                if (stack.size > 1) stack.removeLast()
            } else if (self.isEmpty()) {
                val role = attrVal(ROLE.find(attrs))
                stack.addLast((bg || role == "x-bg") to (extra || role == "x-translation" || role == "x-roman"))
            }
        }
        if (last < inner.length && inner.substring(last).isNotBlank()) sawMain = true
        return sawBg && !sawMain
    }

    /** Separa conteúdo vocal de eventuais `<span ttm:role="x-translation|x-roman">...</span>`. */
    private fun splitExtras(inner: String): Pair<String, String> {
        val vocal = StringBuilder()
        val extras = StringBuilder()
        var extraDepth = 0
        var last = 0
        for (m in TAG.scan(inner)) {
            val between = inner.substring(last, m.range.first)
            last = m.range.last + 1
            (if (extraDepth > 0) extras else vocal).append(between)
            val (closing, _, attrs, self) = m.destructured
            if (closing.isNotEmpty()) {
                if (extraDepth > 0) {
                    extras.append(m.value)
                    extraDepth--
                } else {
                    vocal.append(m.value)
                }
            } else if (self.isEmpty()) {
                val role = attrVal(ROLE.find(attrs))
                val isExtra = role == "x-translation" || role == "x-roman"
                if (extraDepth > 0 || isExtra) {
                    extraDepth++
                    extras.append(m.value)
                } else {
                    vocal.append(m.value)
                }
            } else {
                (if (extraDepth > 0) extras else vocal).append(m.value)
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
    private fun extractBgSpans(inner: String): Pair<String, List<BgChunk>> {
        val rest = StringBuilder(inner.length)
        val extracted = mutableListOf<BgChunk>()
        var currentBg: StringBuilder? = null
        var currentBgAttrs = ""
        var bgDepth = 0
        var last = 0
        for (m in TAG.scan(inner)) {
            val between = inner.substring(last, m.range.first)
            last = m.range.last + 1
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
                        currentBg.append(m.value)
                    }
                } else if (currentBg != null) {
                    currentBg.append(m.value)
                } else {
                    rest.append(m.value)
                }
            } else if (local == "span" && self.isEmpty()) {
                val isBg = attrVal(ROLE.find(attrs)) == "x-bg"
                if (currentBg != null) {
                    bgDepth++
                    currentBg.append(m.value)
                } else if (isBg) {
                    currentBg = StringBuilder()
                    currentBgAttrs = attrs
                    bgDepth = 1
                } else {
                    rest.append(m.value)
                }
            } else {
                if (currentBg != null) currentBg.append(m.value) else rest.append(m.value)
            }
        }
        val tail = inner.substring(last)
        if (currentBg != null) {
            currentBg.append(tail)
            extracted += BgChunk(currentBgAttrs, currentBg.toString())
        } else {
            rest.append(tail)
        }
        return rest.toString() to extracted
    }

    /**
     * Monta os atributos de um `<p>` promovido a partir de um `x-bg` embutido: preserva o
     * `begin`/`end` do próprio `x-bg` (somando ao `begin` do `<p>` pai em TTML relativo, mantendo
     * os `<span>` internos exatamente válidos) e aplica o novo `ttm:agent`.
     */
    private fun buildPromotedPAttrs(parentOpenTag: String, chunk: BgChunk, agent: String?, relative: Boolean): String {
        val parentB = attrVal(BEGIN.find(parentOpenTag))
        val parentE = attrVal(END.find(parentOpenTag))
        val bgB = attrVal(BEGIN.find(chunk.openAttrs))
        val bgE = attrVal(END.find(chunk.openAttrs))
        val b: String?
        val e: String?
        if (relative) {
            if (bgB != null && parentB != null) {
                val pSec = try { TtmlStandard.secs(parentB) } catch (_: Exception) { null }
                val bSec = try { TtmlStandard.secs(bgB) } catch (_: Exception) { null }
                val eSec = bgE?.let { try { TtmlStandard.secs(it) } catch (_: Exception) { null } }
                if (pSec != null && bSec != null) {
                    b = TtmlStandard.fmt(pSec + bSec)
                    e = if (eSec != null) TtmlStandard.fmt(pSec + eSec) else parentE
                } else {
                    b = parentB
                    e = parentE
                }
            } else {
                b = parentB ?: bgB
                e = parentE ?: bgE
            }
        } else {
            b = bgB ?: attrVal(BEGIN.find(chunk.inner)) ?: parentB
            e = bgE ?: parentE ?: attrVal(END.find(chunk.inner))
        }
        val sb = StringBuilder()
        if (b != null) sb.append(" begin=\"").append(b).append("\"")
        if (e != null) sb.append(" end=\"").append(e).append("\"")
        if (agent != null) sb.append(" ttm:agent=\"").append(agent).append("\"")
        return sb.toString()
    }

    // ---------------------------------------------------------------- LRC

    private const val T = """\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?"""
    private val LRC_LINE = Regex("""^([ \t]*)((?:\[$T\])+)(.*)$""")
    private val LRC_STAMP = Regex("""\[(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?\]""")
    private val LRC_WORD = Regex("""<(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?>""")
    private val LRC_OFFSET = Regex("""^\s*\[offset:\s*([+-]?\d+)\s*\]""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val LRC_HEADER = Regex("""^\[[A-Za-z#][\w#]*:.*\]$""")
    private val LRC_BG = Regex("""^\[bg:\s*(.*)\]$""", RegexOption.IGNORE_CASE)
    private val LRC_VOICE = Regex("""^([ \t]*)(v\d+|M|F|D)\s*:\s*""")

    private fun lrcMs(m: MatchResult): Long {
        val (a, b, c, sep, frac) = m.destructured
        val fracMs = { f: String -> if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong() }
        return when {
            c.isNotEmpty() && sep == "." -> (a.toLong() * 3600 + b.toLong() * 60 + c.toLong()) * 1000 + fracMs(frac)
            c.isNotEmpty() -> (a.toLong() * 60 + b.toLong()) * 1000 + fracMs(c)
            else -> (a.toLong() * 60 + b.toLong()) * 1000 + fracMs(frac)
        }
    }

    private data class LrcEntry(
        val startMs: Long?,
        val stampRaw: String?,
        val voice: String?,
        val body: String,
        val cleanText: String,
        val rawLineIdx: Int,
        val isGap: Boolean,
        var hasBg: Boolean = false,
        var timelineIdx: Int? = null,
    )

    private data class LrcParsed(
        val rawLines: List<String>,
        val timelineEntries: List<LrcEntry>,
        val allEntries: List<LrcEntry>,
    )

    /** Expande linhas LRC com múltiplos timestamps (`[00:10.00][00:40.00]texto`) alinhado com [LyricsTimeline.fromLrc]. */
    private fun parseLrcEntries(text: String): LrcParsed {
        val clean = text.removePrefix("\uFEFF")
        val offset = -(LRC_OFFSET.find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: 0L)
        val rawLines = clean.lines()
        val all = mutableListOf<LrcEntry>()
        var prevEntries: List<LrcEntry> = emptyList()
        for ((idx, rawLine) in rawLines.withIndex()) {
            val raw = rawLine.trim().removePrefix("\uFEFF")
            if (LRC_BG.matches(raw)) {
                for (e in prevEntries) e.hasBg = true
                continue
            }
            val m = LRC_LINE.find(raw)
            if (m == null) {
                if (raw.isNotEmpty() && !LRC_HEADER.matches(raw)) {
                    val e = LrcEntry(null, null, null, raw, raw.replace(SPACES, " ").trim(), idx, isGap = false)
                    all += e
                    prevEntries = listOf(e)
                }
                continue
            }
            val stamps = LRC_STAMP.scan(m.groupValues[2]).toList()
            val bodyWithVoice = m.groupValues[3]
            val vm = LRC_VOICE.find(bodyWithVoice)
            val voice = vm?.groupValues?.get(2)
            val body = if (vm != null) bodyWithVoice.substring(vm.range.last + 1) else bodyWithVoice
            val textOnly = body.replace(LRC_WORD, "").replace(LRC_STAMP, "").replace(SPACES, " ").trim()
            val group = mutableListOf<LrcEntry>()
            for (s in stamps) {
                group += LrcEntry(lrcMs(s) + offset, s.value, voice, body, textOnly, idx, isGap = textOnly.isEmpty())
            }
            all += group
            prevEntries = group
        }
        // Reproduz exatamente a ordem e a regra de tradução de LyricsTimeline.fromLrc
        val timed = all.filter { it.startMs != null }.sortedBy { it.startMs }
        val timeline = mutableListOf<LrcEntry>()
        var i = 0
        while (i < timed.size) {
            val prevStart = timed.getOrNull(i - 1)?.startMs
            val a = timed[i]
            val b = timed.getOrNull(i + 1)
            val c = timed.getOrNull(i + 2)
            if (prevStart != a.startMs && b != null && b.startMs == a.startMs && c?.startMs != a.startMs &&
                a.cleanText.isNotEmpty() && b.cleanText.isNotEmpty() && a.cleanText != b.cleanText && !b.hasBg
            ) {
                a.timelineIdx = timeline.size
                timeline += a
                i += 2
            } else {
                a.timelineIdx = timeline.size
                timeline += a
                i++
            }
        }
        for (e in all) {
            if (e.startMs == null) {
                e.timelineIdx = timeline.size
                timeline += e
            }
        }
        return LrcParsed(rawLines, timeline, all)
    }

    private fun readLrcTags(text: String): List<VoiceTag> {
        val entries = parseLrcEntries(text).timelineEntries
        return entries.map { e ->
            when (e.voice) {
                null -> VoiceTag.NONE
                "D" -> VoiceTag.GP
                "v1", "M" -> VoiceTag.V1
                "v2", "F" -> VoiceTag.V2
                "v3" -> VoiceTag.V3
                "v4" -> VoiceTag.V4
                "v5" -> VoiceTag.V5
                else -> if ((e.voice.drop(1).toIntOrNull() ?: 1) % 2 == 0) VoiceTag.V2 else VoiceTag.V1
            }
        }
    }

    /** Soma [deltaMs] a um timestamp LRC `[mm:ss.xx]` / `[hh:mm:ss.xxx]` preservando o formato. */
    private fun bumpLrcStamp(stamp: String, deltaMs: Long): String {
        val m = LRC_STAMP.find(stamp) ?: return stamp
        val total = maxOf(0L, lrcMs(m) + deltaMs)
        val hasHours = m.groupValues[3].isNotEmpty() && m.groupValues[4] == "."
        val fracLen = if (hasHours) m.groupValues[5].length else m.groupValues[3].ifEmpty { m.groupValues[5] }.length
        val h = total / 3600000
        val useHours = hasHours || h > 0
        val min = if (useHours) (total / 60000) % 60 else total / 60000
        val sec = (total / 1000) % 60
        val ms = total % 1000
        val frac = if (fracLen >= 3) String.format(java.util.Locale.ROOT, ".%03d", ms)
        else String.format(java.util.Locale.ROOT, ".%02d", ms / 10)
        return if (useHours) String.format(java.util.Locale.ROOT, "[%02d:%02d:%02d%s]", h, min, sec, frac)
        else String.format(java.util.Locale.ROOT, "[%02d:%02d%s]", min, sec, frac)
    }

    /** Edita tags de voz em LRC preservando cabeçalhos, timestamps e word-sync (`<mm:ss.xx>`). */
    fun editLrc(
        text: String,
        edits: Map<Int, VoiceTag>,
        bgEdits: Map<Int, VoiceTag> = emptyMap(),
    ): String {
        if (edits.isEmpty() && bgEdits.isEmpty()) return text
        val bom = if (text.startsWith("\uFEFF")) "\uFEFF" else ""
        val nl = if ("\r\n" in text) "\r\n" else "\n"
        val parsed = parseLrcEntries(text)
        val rawLines = parsed.rawLines
        if (parsed.timelineEntries.isEmpty()) return text

        // Mapeia rawLineIdx → todas as entradas expandidas daquela linha bruta (mantendo também traduções descartadas da timeline)
        val byRaw = HashMap<Int, MutableList<LrcEntry>>()
        for (e in parsed.allEntries) {
            byRaw.getOrPut(e.rawLineIdx) { mutableListOf() } += e
        }

        // Associa cada linha `[bg: ...]` ao timelineIdx da linha anterior
        val bgRawToTimeline = HashMap<Int, Pair<Int, String?>>()
        var lastTIdx: Int? = null
        var lastStamp: String? = null
        for ((rawIdx, rawLine) in rawLines.withIndex()) {
            val raw = rawLine.trim().removePrefix("\uFEFF")
            if (LRC_BG.matches(raw)) {
                val tIdx = lastTIdx
                if (tIdx != null) bgRawToTimeline[rawIdx] = tIdx to lastStamp
                continue
            }
            val grp = byRaw[rawIdx]
            val active = grp?.lastOrNull { it.timelineIdx != null }
            if (active != null) {
                lastTIdx = active.timelineIdx
                lastStamp = active.stampRaw
            }
        }

        fun prefixFor(tag: VoiceTag): String = when (tag) {
            VoiceTag.V1 -> "v1: "
            VoiceTag.V2 -> "v2: "
            VoiceTag.V3 -> "v3: "
            VoiceTag.V4 -> "v4: "
            VoiceTag.V5 -> "v5: "
            VoiceTag.GP -> "D: "
            VoiceTag.NONE, VoiceTag.BG -> ""
        }

        val outLines = ArrayList<String>(rawLines.size + 4)
        var hasWrittenNonBgLine = false
        for ((rawIdx, rawLine) in rawLines.withIndex()) {
            val bgLink = bgRawToTimeline[rawIdx]
            if (bgLink != null) {
                val (tIdx, parentStamp) = bgLink
                val bgTag = bgEdits[tIdx]
                if (bgTag == null || bgTag == VoiceTag.BG) {
                    outLines += rawLine
                } else {
                    val m = LRC_BG.find(rawLine.trim().removePrefix("\uFEFF"))
                    val inner = m?.groupValues?.get(1)?.trim() ?: ""
                    val firstWord = LRC_WORD.find(inner)
                    val stamp = if (firstWord != null) {
                        "[" + firstWord.value.drop(1).dropLast(1) + "]"
                    } else if (parentStamp != null) {
                        // Avança +10 ms para não ter o mesmo timestamp da linha pai (que o leitor trataria como tradução)
                        bumpLrcStamp(parentStamp, 10L)
                    } else {
                        ""
                    }
                    outLines += stamp + prefixFor(bgTag) + inner
                    hasWrittenNonBgLine = true
                }
                continue
            }

            val group = byRaw[rawIdx]
            if (group == null || group.none { e -> e.timelineIdx?.let { it in edits } == true }) {
                outLines += rawLine
                if (group != null && group.isNotEmpty()) hasWrittenNonBgLine = true
                continue
            }
            // Se a linha tinha múltiplos timestamps e algum foi editado, expande preservando também eventuais timestamps de tradução
            for (e in group) {
                val tag = e.timelineIdx?.let { edits[it] }
                if (tag == null) {
                    val prefix = e.voice?.let { "$it: " } ?: ""
                    outLines += (e.stampRaw ?: "") + prefix + e.body
                    hasWrittenNonBgLine = true
                    continue
                }
                val cleanBody = e.body.trimStart()
                when (tag) {
                    VoiceTag.V1, VoiceTag.V2, VoiceTag.V3, VoiceTag.V4, VoiceTag.V5, VoiceTag.GP, VoiceTag.NONE -> {
                        outLines += (e.stampRaw ?: "") + prefixFor(tag) + cleanBody
                        hasWrittenNonBgLine = true
                    }
                    VoiceTag.BG -> {
                        // Primeira linha do LRC não pode virar [bg: ...] (não há linha anterior para anexar)
                        if (!hasWrittenNonBgLine) {
                            val prefix = e.voice?.let { "$it: " } ?: ""
                            outLines += (e.stampRaw ?: "") + prefix + e.body
                            hasWrittenNonBgLine = true
                        } else {
                            outLines += "[bg: $cleanBody]"
                        }
                    }
                }
            }
        }
        return bom + outLines.joinToString(nl)
    }
}
