package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/**
 * "Download and replace": passa para a letra nova o que só a letra atual tem, em vez de perder.
 * A informação se soma:
 * - palavras censuradas da letra nova (TTML) que o LRCLIB não corrigiu: trocadas pelas da atual
 *   ([Uncensor], com as mesmas travas);
 * - quem canta e vozes de fundo, quando a nova não tem;
 * - traduções e romanizações, quando a nova não tem (o LRC só guarda tradução).
 *
 * As linhas das duas letras são alinhadas pelo texto, na ordem (maior sequência comum), e só
 * linhas que batem recebem algo. Os tempos da letra nova não mudam; o que entra não tem tempo
 * próprio. Não depende do Android, então dá para testar no computador.
 */
object LyricsMerge {

    /** [added]: o que entrou (em inglês, para a mensagem da música); [uncensored]: palavras trocadas. */
    class Result(val text: String, val added: List<String>, val uncensored: Int)

    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*"[^"]*")*)\s*(/?)>""")
    private val P = Regex("""(<p\b[^>]*>)(.*?)(</p>)""", RegexOption.DOT_MATCHES_ALL)
    private val ROLE = Regex("""\bttm:role="([^"]+)"""")
    private val AGENT = Regex("""\bttm:agent="([^"]+)"""")
    private val AGENT_DECL = Regex("""<ttm:agent\b[^>]*\bxml:id="([^"]+)"[^>]*>""")
    private val GROUP_DECL = Regex("""<ttm:agent\b[^>]*\btype="group"[^>]*>""")
    private val TT_OPEN = Regex("""<tt\b[^>]*>""")
    private val SPACES = Regex("\\s+")
    private val LRC_LINE = Regex("""^((?:\[\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?])+)(.*)$""")
    private val LRC_MARKS = Regex("""<[^>]*>|\[[^\]]*]""")
    private val LRC_VOICE = Regex("""^\s*(v\d+|M|F|D)\s*:\s*""")
    private val LRC_BG = Regex("""^\[bg:""", RegexOption.IGNORE_CASE)
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}*]")

    /** Linha da letra nova: o texto principal e onde ela está no arquivo. */
    private class NewLine(val text: String, val index: Int)

    /**
     * [new]: a letra que vai ser gravada (TTML no padrão do app, ou LRC); [oldName] e [old]: um
     * arquivo de letra que a música já tem. [voices] falso: quem canta e vozes de fundo não entram
     * (o usuário pediu LRC, que deixa isso de fora).
     */
    fun merge(new: String, newTtml: Boolean, oldName: String, old: String, voices: Boolean): Result {
        val oldLines = LyricsTimeline.parseText(oldName, old).filter { it.text.isNotBlank() }
        if (oldLines.isEmpty()) return Result(new, emptyList(), 0)
        var text = new
        var uncensored = 0
        // Primeiro os asteriscos: o Uncensor lê as palavras do TTML antes de entrar texto novo nele
        if (newTtml && Censor.count(text) > 0) {
            val r = Uncensor.apply(text, oldLines.joinToString("\n") { it.text })
            if (r.replaced > 0) { text = r.text; uncensored = r.replaced }
        }
        val added = mutableListOf<String>()
        if (uncensored > 0) added += "$uncensored censored " + if (uncensored == 1) "word" else "words"
        text = if (newTtml) intoTtml(text, oldLines, voices, added) else intoLrc(text, oldLines, voices, added)
        return Result(text, added, uncensored)
    }

    // ---------------------------------------------------------------- TTML

    private fun intoTtml(ttml: String, old: List<LyricsTimeline.Line>, voices: Boolean, added: MutableList<String>): String {
        val ps = P.scan(ttml).toList()
        val lines = ps.mapIndexed { i, m -> NewLine(mainText(m.groupValues[2]), i) }.filter { it.text.isNotBlank() }
        val pairs = align(lines.map { it.text }, old.map { it.text })
        if (pairs.isEmpty()) return ttml
        // O que a letra nova já tem não é tocado: só entra o tipo de informação que falta nela
        // (e só quando alguma linha que bateu tem o que passar)
        val matched = pairs.map { old[it.second] }
        val agents = AGENT.scan(ttml).map { it.groupValues[1] }.toSet()
        val addSides = voices && agents.size <= 1 && !GROUP_DECL.containsMatchIn(ttml) && matched.any { it.side != LyricsTimeline.Side.LEFT }
        val addBg = voices && !ttml.contains("ttm:role=\"x-bg\"") && matched.any { it.bgText.isNotBlank() }
        val addTrans = !ttml.contains("ttm:role=\"x-translation\"") && !ttml.contains("<translation") && matched.any { !it.translation.isNullOrBlank() }
        val addRoman = !ttml.contains("ttm:role=\"x-roman\"") && !ttml.contains("<transliteration") && matched.any { !it.roman.isNullOrBlank() }
        if (!addSides && !addBg && !addTrans && !addRoman) return ttml
        val edits = mutableListOf<Pair<IntRange, String>>()
        for ((ni, oi) in pairs) {
            val m = ps[lines[ni].index]
            val o = old[oi]
            var open = m.groupValues[1]
            var inner = ""
            if (addSides) {
                val id = when (o.side) { LyricsTimeline.Side.LEFT -> "v1"; LyricsTimeline.Side.RIGHT -> "v2"; LyricsTimeline.Side.CENTER -> "v1000" }
                open = if (AGENT.containsMatchIn(open)) AGENT.replace(open, "ttm:agent=\"$id\"") else open.dropLast(1) + " ttm:agent=\"$id\">"
            }
            if (addBg && o.bgText.isNotBlank()) inner += "<span ttm:role=\"x-bg\">${esc(o.bgText)}</span>"
            if (addTrans && !o.translation.isNullOrBlank()) inner += "<span ttm:role=\"x-translation\">${esc(o.translation)}</span>"
            if (addRoman && !o.roman.isNullOrBlank()) inner += "<span ttm:role=\"x-roman\">${esc(o.roman)}</span>"
            if (open != m.groupValues[1]) edits += m.groups[1]!!.range to open
            if (inner.isNotEmpty()) edits += IntRange(m.groups[3]!!.range.first, m.groups[3]!!.range.first - 1) to inner
        }
        if (edits.isEmpty()) return ttml
        val sb = StringBuilder(ttml)
        // Do fim para o começo: as posições de antes continuam valendo (inserção = faixa vazia)
        for ((r, s) in edits.sortedByDescending { it.first.first }) sb.replace(r.first, r.last + 1, s)
        var out = sb.toString()
        if (addSides) { out = declareAgents(out); added += "singers" }
        if (addBg) added += "background vocals"
        if (addTrans) added += "translations"
        if (addRoman) added += "romanizations"
        return out
    }

    /** Texto principal de um <p>: sem vozes de fundo, traduções e romanizações, sem as tags. */
    private fun mainText(body: String): String {
        val sb = StringBuilder()
        var skip = 0 // profundidade dentro de um span que não é o texto principal
        var last = 0
        for (m in TAG.scan(body)) {
            if (skip == 0) sb.append(body, last, m.range.first)
            last = m.range.last + 1
            val (closing, name, attrs, self) = m.destructured
            if (name.substringAfter(':') != "span" || self.isNotEmpty()) continue
            if (closing.isNotEmpty()) { if (skip > 0) skip--; continue }
            if (skip > 0) skip++
            else if (ROLE.find(attrs)?.groupValues?.get(1) in setOf("x-bg", "x-translation", "x-roman")) skip = 1
        }
        if (skip == 0) sb.append(body, last, body.length)
        return TtmlInfo.unescape(sb.toString()).replace(SPACES, " ").trim()
    }

    /** Declara no <head> os cantores usados (v1 e v2, pessoas, e v1000, o grupo), na ordem. */
    private fun declareAgents(ttml: String): String {
        val have = AGENT_DECL.scan(ttml).map { it.groupValues[1] }.toSet()
        val need = listOf("v1" to "person", "v2" to "person", "v1000" to "group").filter { (id, _) -> id !in have && ttml.contains("ttm:agent=\"$id\"") }
        var out = ttml
        // O namespace ttm, se a letra não tinha nenhum atributo dele
        TT_OPEN.find(out)?.let { tt -> if (!tt.value.contains("xmlns:ttm=")) out = out.replaceRange(tt.range, tt.value.dropLast(1) + " xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">") }
        if (need.isEmpty()) return out
        val decl = need.joinToString("") { (id, type) -> "<ttm:agent type=\"$type\" xml:id=\"$id\"/>" }
        return when {
            out.contains("</metadata>") -> out.replaceFirst("</metadata>", "$decl</metadata>")
            out.contains("<head>") -> out.replaceFirst("<head>", "<head><metadata>$decl</metadata>")
            out.contains("<head/>") -> out.replaceFirst("<head/>", "<head><metadata>$decl</metadata></head>")
            else -> TT_OPEN.find(out)?.let { tt -> out.replaceRange(tt.range, tt.value + "<head><metadata>$decl</metadata></head>") } ?: out
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    // ---------------------------------------------------------------- LRC

    private fun intoLrc(lrc: String, old: List<LyricsTimeline.Line>, voices: Boolean, added: MutableList<String>): String {
        val rows = lrc.split("\n").toMutableList()
        // Linhas com tempo e texto (a tradução, no mesmo tempo da linha de cima, não conta)
        val lines = mutableListOf<NewLine>()
        var prevTimes: String? = null
        var hasTrans = false; var hasVoices = false; var hasBg = false
        for ((i, row) in rows.withIndex()) {
            val r = row.trimEnd('\r')
            if (LRC_BG.containsMatchIn(r)) { hasBg = true; continue }
            val m = LRC_LINE.find(r) ?: continue
            val body = m.groupValues[2]
            if (LRC_VOICE.containsMatchIn(body)) hasVoices = true
            val text = body.replaceFirst(LRC_VOICE, "").replace(LRC_MARKS, " ").replace(SPACES, " ").trim()
            if (text.isEmpty()) { prevTimes = null; continue }
            if (m.groupValues[1] == prevTimes) { hasTrans = true; continue }
            prevTimes = m.groupValues[1]
            lines += NewLine(text, i)
        }
        val pairs = align(lines.map { it.text }, old.map { it.text })
        if (pairs.isEmpty()) return lrc
        val matched = pairs.map { old[it.second] }
        val addSides = voices && !hasVoices && matched.any { it.side != LyricsTimeline.Side.LEFT }
        val addBg = voices && !hasBg && matched.any { it.bgText.isNotBlank() }
        val addTrans = !hasTrans && matched.any { !it.translation.isNullOrBlank() }
        if (!addSides && !addBg && !addTrans) return lrc
        // Do fim para o começo, para os índices das linhas não andarem
        for ((ni, oi) in pairs.sortedByDescending { it.first }) {
            val i = lines[ni].index
            val o = old[oi]
            val m = LRC_LINE.find(rows[i].trimEnd('\r')) ?: continue
            val times = m.groupValues[1]
            val after = mutableListOf<String>()
            // Fundo logo abaixo da linha e, depois dele, a tradução (no mesmo tempo da linha)
            if (addBg && o.bgText.isNotBlank()) after += "[bg: ${o.bgText}]"
            if (addTrans && !o.translation.isNullOrBlank()) after += times + o.translation
            if (addSides) {
                val v = when (o.side) { LyricsTimeline.Side.LEFT -> "v1"; LyricsTimeline.Side.RIGHT -> "v2"; LyricsTimeline.Side.CENTER -> "D" }
                rows[i] = times + v + ": " + m.groupValues[2].trimStart()
            }
            rows.addAll(i + 1, after)
        }
        if (addSides) added += "singers"
        if (addBg) added += "background vocals"
        if (addTrans) added += "translations"
        return rows.joinToString("\n")
    }

    // ---------------------------------------------------------------- alinhamento

    private fun words(s: String) = s.lowercase().split(SPACES).map { it.replace(NOT_WORD, "") }.filter { it.isNotEmpty() }

    /** Palavra da letra nova que bate com a da atual; "f***" bate com qualquer palavra que começa com "f". */
    private fun sameWord(a: String, b: String): Boolean {
        if (a == b) return true
        if ('*' !in a) return false
        val pre = a.substringBefore('*')
        return b.length > pre.length && b.startsWith(pre) && '*' !in b
    }

    /** Duas linhas são a mesma: palavra por palavra ou, com pequenas diferenças, 80% das palavras em comum. */
    private fun sameLine(a: List<String>, b: List<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a.size == b.size && a.indices.all { sameWord(a[it], b[it]) }) return true
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed())
            dp[i][j] = if (sameWord(a[i], b[j])) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        return dp[0][0] >= 0.8 * maxOf(a.size, b.size)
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
