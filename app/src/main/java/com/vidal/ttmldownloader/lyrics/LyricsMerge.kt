package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan
import java.util.Locale

/**
 * "Download and replace": passa para a letra nova o que só a letra atual tem, em vez de perder.
 * A informação se soma (as palavras censuradas já foram trocadas antes, na etapa final de
 * descensura do download):
 * - quem canta e vozes de fundo, quando a nova não tem;
 * - traduções e romanizações, quando a nova não tem (o LRC só guarda tradução).
 *
 * As linhas das duas letras são alinhadas pelo texto, na ordem (maior sequência comum), e só
 * linhas que batem recebem algo. Os tempos da letra nova não mudam. Não depende do Android,
 * então dá para testar no computador.
 */
object LyricsMerge {

    /** [added]: o que entrou (em inglês, para a mensagem da música). */
    class Result(val text: String, val added: List<String>)

    private val P = Regex("""(<p\b[^>]*?(?<!/)>)(.*?)(</p>)""", RegexOption.DOT_MATCHES_ALL)
    private val ROLE = Regex("""\bttm:role="([^"]+)"""")
    private val AGENT = Regex("""\bttm:agent="([^"]+)"""")
    private val AGENT_DECL_ANY = Regex("""<ttm:agent\b[^>]*/>|<ttm:agent\b[^>]*>.*?</ttm:agent>""", RegexOption.DOT_MATCHES_ALL)
    private val XML_ID = Regex("""\bxml:id="([^"]+)"""")
    /** Agente de grupo declarado: type="group" ou "other" (o do Apple Music), como em [LyricsTimeline]. */
    private val GROUP_DECL = Regex("""<ttm:agent\b[^>]*\btype="(?:group|other)"[^>]*>""")
    private val TT_OPEN = Regex("""<tt\b[^>]*>""")
    private val META_OPEN = Regex("""<metadata\b[^>]*?(?<!/)>""")
    private val META_EMPTY = Regex("""<metadata\b[^>]*/>""")
    private val HEAD_OPEN = Regex("""<head\b[^>]*?(?<!/)>""")
    private val HEAD_EMPTY = Regex("""<head\b[^>]*/>""")
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val END = Regex("""\bend="([^"]+)"""")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}*]")

    /** Linha da letra nova: o texto principal, onde ela está no arquivo. */
    private class NewLine(val text: String, val index: Int)

    /** Uma letra atual ([oldName], [old]); veja [mergeAll]. */
    fun merge(new: String, newTtml: Boolean, oldName: String, old: String): Result =
        mergeAll(new, newTtml, listOf(oldName to old))

    /**
     * [new]: a letra que vai ser gravada (TTML no padrão do app, ou LRC); [olds]: os arquivos de
     * letra que a música já tem (nome e texto). Os asteriscos da letra nova são trocados antes de
     * chamar esta função: o [Uncensor] não lê palavras de uma linha que já recebeu texto novo.
     */
    fun mergeAll(new: String, newTtml: Boolean, olds: List<Pair<String, String>>): Result {
        val parsed = olds.mapNotNull { (name, text) ->
            try { LyricsTimeline.parseText(name, text).filter { it.text.isNotBlank() }.takeIf { it.isNotEmpty() } } catch (_: Exception) { null }
        }
        var text = new
        val added = linkedSetOf<String>()
        for (lines in parsed) {
            text = try { if (newTtml) intoTtml(text, lines, added) else intoLrc(text, lines, added) } catch (_: Exception) { text }
        }
        return Result(text, added.toList())
    }

    // ---------------------------------------------------------------- TTML

    private fun intoTtml(ttml: String, old: List<LyricsTimeline.Line>, added: MutableCollection<String>): String {
        val ps = P.scan(ttml).toList()
        val lines = ps.mapIndexed { i, m -> NewLine(mainText(m.groupValues[2]), i) }.filter { it.text.isNotBlank() }
        val pairs = align(lines.map { it.text }, old.map { it.text })
        if (pairs.isEmpty()) return ttml
        // O que a letra nova já tem não é tocado: só entra o tipo de informação que falta nela
        // (e só quando alguma linha que bateu tem o que passar)
        val matched = pairs.map { old[it.second] }
        val agents = AGENT.scan(ttml).map { it.groupValues[1] }.toSet()
        val addSides = agents.size <= 1 && !GROUP_DECL.containsMatchIn(ttml) && matched.any { it.side != LyricsTimeline.Side.LEFT }
        val addBg = !ttml.contains("ttm:role=\"x-bg\"") && matched.any { it.bgText.isNotBlank() }
        val addTrans = !ttml.contains("ttm:role=\"x-translation\"") && !ttml.contains("<translation") && matched.any { !it.translation.isNullOrBlank() }
        val addRoman = !ttml.contains("ttm:role=\"x-roman\"") && !ttml.contains("<transliteration") && matched.any { !it.roman.isNullOrBlank() }
        if (!addSides && !addBg && !addTrans && !addRoman) return ttml
        val isAbsolute = TtmlStandard.layout(ttml) == TtmlStandard.Layout.ABSOLUTE
        val oldOf = pairs.associate { (ni, oi) -> lines[ni].index to old[oi] }
        // O primeiro cantor fica com o id que a letra nova já usava (e o nome dele, se tiver)
        val leftId = agents.firstOrNull() ?: "v1"
        val rightId = listOf("v2", "v3", "v4").first { it != leftId }
        val groupId = listOf("v1000", "v2000", "g1").first { it != leftId && it != rightId }
        val edits = mutableListOf<Pair<IntRange, String>>()
        for ((pi, m) in ps.withIndex()) {
            val o = oldOf[pi]
            var open = m.groupValues[1]
            if (addSides) {
                // Todas as linhas ganham o cantor: as que bateram, o da letra atual; as outras, o
                // primeiro (a letra nova tinha um cantor só, ou nenhum)
                val id = when (o?.side) { LyricsTimeline.Side.RIGHT -> rightId; LyricsTimeline.Side.CENTER -> groupId; else -> leftId }
                open = if (AGENT.containsMatchIn(open)) AGENT.replace(open, "ttm:agent=\"$id\"") else open.dropLast(1) + " ttm:agent=\"$id\">"
            }
            if (open != m.groupValues[1]) edits += m.groups[1]!!.range to open
            if (o == null) continue
            var inner = ""
            if (addBg && o.bgText.isNotBlank()) inner += bgSpan(m.groupValues[1], m.groupValues[2], o.bgText, isAbsolute)
            if (addTrans && !o.translation.isNullOrBlank()) inner += "<span ttm:role=\"x-translation\">${LyricsText.escapeXml(o.translation)}</span>"
            if (addRoman && !o.roman.isNullOrBlank()) inner += "<span ttm:role=\"x-roman\">${LyricsText.escapeXml(o.roman)}</span>"
            if (inner.isNotEmpty()) edits += IntRange(m.groups[3]!!.range.first, m.groups[3]!!.range.first - 1) to inner
        }
        if (edits.isEmpty()) return ttml
        val sb = StringBuilder(ttml)
        // Do fim para o começo: as posições de antes continuam valendo (inserção = faixa vazia)
        for ((r, s) in edits.sortedByDescending { it.first.first }) sb.replace(r.first, r.last + 1, s)
        var out = withTtmNamespace(sb.toString())
        if (addSides) { out = declareAgents(out, leftId, rightId, groupId); added += "singers" }
        if (addBg) added += "background vocals"
        if (addTrans) added += "translations"
        if (addRoman) added += "romanizations"
        return out
    }

    /**
     * Vozes de fundo para um <p>. Numa linha por palavra, o texto vai num span com o tempo da linha
     * inteira (como as palavras, para os players destacarem); numa linha sem tempo de palavra, sem
     * tempo (um span com tempo faria a letra parecer sincronizada por palavra).
     */
    private fun bgSpan(open: String, body: String, text: String, isAbsolute: Boolean): String {
        val b = BEGIN.find(open)?.groupValues?.get(1)
        val e = END.find(open)?.groupValues?.get(1)
        val times = if (b != null && e != null && BEGIN.containsMatchIn(body)) try {
            val bs = TtmlStandard.secs(b)
            val es = TtmlStandard.secs(e)
            if (es > bs) bs to es else null
        } catch (_: Exception) { null } else null
        return if (times != null) {
            val (bs, es) = times
            val bgBegin = if (isAbsolute) clock(bs) else "00:00:00.000"
            val bgEnd = if (isAbsolute) clock(es) else clock(es - bs)
            "<span ttm:role=\"x-bg\"><span begin=\"$bgBegin\" end=\"$bgEnd\">${LyricsText.escapeXml(text)}</span></span>"
        } else "<span ttm:role=\"x-bg\">${LyricsText.escapeXml(text)}</span>"
    }

    private fun clock(sec: Double): String {
        val ms = Math.round(sec * 1000)
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
    }

    /** Texto principal de um <p>: sem vozes de fundo, traduções e romanizações, sem as tags (<br/> vira espaço). */
    private fun mainText(body: String): String {
        val sb = StringBuilder()
        var skip = 0 // profundidade dentro de um span que não é o texto principal
        var last = 0
        for (m in LyricsText.TAG.scan(body)) {
            if (skip == 0) sb.append(body, last, m.range.first)
            last = m.range.last + 1
            val (closing, name, attrs, self) = m.destructured
            val local = name.substringAfter(':')
            if (local == "br") { if (skip == 0) sb.append(' '); continue }
            if (local != "span" || self.isNotEmpty()) continue
            if (closing.isNotEmpty()) { if (skip > 0) skip--; continue }
            if (skip > 0) skip++
            else if (ROLE.find(attrs)?.groupValues?.get(1) in setOf("x-bg", "x-translation", "x-roman")) skip = 1
        }
        if (skip == 0) sb.append(body, last, body.length)
        return TtmlInfo.unescape(sb.toString()).replace(LyricsText.WS, " ").trim()
    }

    /** O namespace ttm no <tt>, se a letra não tinha (os atributos inseridos usam o prefixo ttm:). */
    private fun withTtmNamespace(ttml: String): String {
        val tt = TT_OPEN.find(ttml) ?: return ttml
        if (tt.value.contains("xmlns:ttm=")) return ttml
        return ttml.replaceRange(tt.range, tt.value.dropLast(1) + " xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">")
    }

    /**
     * Declara os cantores no <head>, nesta ordem: o primeiro ([left]), o segundo ([right]) e o grupo
     * ([group]), quando usados; a ordem das pessoas decide o lado esquerdo e o direito. As
     * declarações que já existiam ficam (com o nome do cantor, se tiverem), depois dessas.
     */
    private fun declareAgents(ttml: String, left: String, right: String, group: String): String {
        val existing = AGENT_DECL_ANY.scan(ttml).map { it.value }.toList()
        fun idOf(decl: String) = XML_ID.find(decl)?.groupValues?.get(1)
        fun declOf(id: String, type: String) = existing.firstOrNull { idOf(it) == id } ?: "<ttm:agent type=\"$type\" xml:id=\"$id\"/>"
        var out = AGENT_DECL_ANY.replace(ttml, "")
        val first = buildList {
            add(declOf(left, "person"))
            if (out.contains("ttm:agent=\"$right\"")) add(declOf(right, "person"))
            if (out.contains("ttm:agent=\"$group\"")) add(declOf(group, "group"))
        }
        val ids = first.mapNotNull { idOf(it) }.toSet()
        val decl = (first + existing.filter { idOf(it) !in ids }).joinToString("")
        out = META_OPEN.find(out)?.let { out.replaceRange(it.range, it.value + decl) }
            ?: META_EMPTY.find(out)?.let { out.replaceRange(it.range, it.value.dropLast(2) + ">$decl</metadata>") }
            ?: HEAD_OPEN.find(out)?.let { out.replaceRange(it.range, it.value + "<metadata>$decl</metadata>") }
            ?: HEAD_EMPTY.find(out)?.let { out.replaceRange(it.range, it.value.dropLast(2) + "><metadata>$decl</metadata></head>") }
            ?: TT_OPEN.find(out)?.let { tt -> out.replaceRange(tt.range, tt.value + "<head><metadata>$decl</metadata></head>") }
            ?: out
        return out
    }

    // ---------------------------------------------------------------- LRC

    private fun intoLrc(lrc: String, old: List<LyricsTimeline.Line>, added: MutableCollection<String>): String {
        val doc = Lrc.parse(lrc)
        val lines = doc.timeline.filter { it.rawMs != null && it.text.isNotEmpty() }
        val matched = align(lines.map { it.text }, old.map { it.text }).associate { lines[it.first] to old[it.second] }
        if (matched.isEmpty()) return lrc
        val counts = doc.entries.groupingBy { it.rawMs }.eachCount()
        val addSides = doc.entries.none { it.voice != null } && matched.values.any { it.side != LyricsTimeline.Side.LEFT }
        val addBg = doc.entries.none { it.backing.isNotEmpty() }
        val addTrans = lines.count { it.translation != null } < maxOf(2, lines.size / 4)
        val changes = mutableSetOf<String>()
        val after = mutableMapOf<Int, MutableList<String>>()
        val voices = mutableMapOf<Int, String>()
        for ((row, group) in doc.byRow) {
            // Uma linha física pode representar vários refrões. Só herda o que vale para todos.
            val sources = group.mapNotNull { matched[it] }
            if (sources.size != group.size) continue
            val stamp = group.joinToString("") { it.stamp.orEmpty() }
            if (addSides) sources.map { it.side }.distinct().singleOrNull()?.let { side ->
                voices[row] = when (side) {
                    LyricsTimeline.Side.LEFT -> "v1"
                    LyricsTimeline.Side.RIGHT -> "v2"
                    LyricsTimeline.Side.CENTER -> "D"
                }
                changes += "singers"
            }
            val last = group.first().backing.lastOrNull()?.row ?: row
            if (addBg) sources.map { it.bgText }.distinct().singleOrNull()?.takeIf { it.isNotBlank() }?.let {
                after.getOrPut(last) { mutableListOf() } += "[bg: $it]"
                changes += "background vocals"
            }
            if (addTrans && group.all { counts[it.rawMs] == 1 }) {
                val trans = sources.map { it.translation }.distinct().singleOrNull()
                if (!trans.isNullOrBlank() && trans != group.first().text) {
                    after.getOrPut(last) { mutableListOf() } += stamp + trans
                    changes += "translations"
                }
            }
        }
        if (changes.isEmpty()) return lrc
        val out = doc.rewrite { row, raw ->
            val voice = voices[row]
            val line = if (voice == null) raw else Lrc.mapTimed(raw) { body, _ -> Lrc.withVoice(voice, body) }
            listOf(line) + after[row].orEmpty()
        }
        // Um texto importado parecido com uma marca de voz ou de tempo não pode virar outra linha.
        val reopened = Lrc.parse(out).timeline
        if (reopened.size != doc.timeline.size || reopened.indices.any { i ->
            val original = doc.timeline[i]
            val current = reopened[i]
            current.rawMs != original.rawMs || current.text != original.text ||
                (original.translation != null && original.translation != current.translation)
        }) return lrc
        added += changes
        return out
    }

    // ---------------------------------------------------------------- alinhamento

    private fun words(s: String) = s.lowercase().split(LyricsText.WS).map { it.replace(NOT_WORD, "") }.filter { it.isNotEmpty() }

    /** Palavras que batem; "f***" (de qualquer lado) bate com uma palavra sem censura que começa com "f". */
    private fun sameWord(a: String, b: String): Boolean {
        if (a == b) return true
        fun fits(censored: String, word: String): Boolean {
            val pre = censored.substringBefore('*')
            return word.length > pre.length && word.startsWith(pre) && '*' !in word
        }
        return ('*' in a && fits(a, b)) || ('*' in b && fits(b, a))
    }

    /**
     * Duas linhas são a mesma: palavra por palavra ou, em linhas longas com pequenas diferenças,
     * 85% das palavras em comum (linhas de 5 palavras ou menos precisam bater inteiras).
     */
    private fun sameLine(a: List<String>, b: List<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a.size == b.size && a.indices.all { sameWord(a[it], b[it]) }) return true
        val maxLen = maxOf(a.size, b.size)
        if (maxLen <= 5) return false
        val need = kotlin.math.ceil(0.85 * maxLen).toInt()
        if (minOf(a.size, b.size) < need) return false
        var prev = IntArray(b.size + 1)
        var curr = IntArray(b.size + 1)
        for (i in a.indices.reversed()) {
            curr[b.size] = 0
            for (j in b.indices.reversed()) {
                curr[j] = if (sameWord(a[i], b[j])) prev[j + 1] + 1 else maxOf(prev[j], curr[j + 1])
            }
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[0] >= 0.85 * maxLen
    }

    /** Pares (linha nova, linha atual) da maior sequência de linhas iguais, na ordem. */
    private fun align(new: List<String>, old: List<String>): List<Pair<Int, Int>> {
        val a = new.map { words(it) }
        val b = old.map { words(it) }
        val n = a.size; val m = b.size
        if (n == 0 || m == 0) return emptyList()
        val same = Array(n) { i -> BooleanArray(m) { j -> sameLine(a[i], b[j]) } }
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            dp[i][j] = if (same[i][j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0; var j = 0
        while (i < n && j < m) {
            when {
                same[i][j] && dp[i][j] == dp[i + 1][j + 1] + 1 -> { out += i to j; i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return out
    }
}
