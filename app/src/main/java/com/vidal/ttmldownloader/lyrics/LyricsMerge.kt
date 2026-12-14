package com.vidal.ttmldownloader.lyrics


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

    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val END = Regex("""\bend="([^"]+)"""")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}*]")

    /** Uma letra atual ([oldName], [old]); veja [mergeAll]. */
    fun merge(new: String, newTtml: Boolean, oldName: String, old: String): Result =
        mergeAll(new, newTtml, listOf(oldName to old))

    /**
     * [new]: a letra que vai ser gravada (TTML no padrão do app, ou LRC); [olds]: os arquivos de
     * letra que a música já tem (nome e texto). Os asteriscos da letra nova são trocados antes de
     * chamar esta função: o [Uncensor] não lê palavras de uma linha que já recebeu texto novo.
     */
    fun mergeAll(new: String, newTtml: Boolean, olds: List<Pair<String, String>>): Result {
        val parsed = olds.asSequence().mapNotNull { (name, text) ->
            try { LyricsTimeline.parseText(name, text).filter { it.text.isNotBlank() }.takeIf { it.isNotEmpty() } } catch (_: Exception) { null }
        }
        var text = new
        val added = linkedSetOf<String>()
        for (lines in parsed) {
            // Timing-only donors cannot enrich the chosen base. Avoid parsing it again.
            if (lines.none { it.identity != null || it.bgText.isNotBlank() ||
                    !it.translation.isNullOrBlank() || (newTtml && !it.roman.isNullOrBlank()) }) continue
            text = try { if (newTtml) intoTtml(text, lines, added) else intoLrc(text, lines, added) } catch (_: Exception) { text }
        }
        return Result(text, added.sortedBy { if (it == "singers") 0 else 1 })
    }

    /** Valida a saída já convertida e mesclada antes da gravação ou exclusão. */
    internal fun replacementRisk(out: String, ttml: Boolean, originals: List<Pair<String, String>>): String? {
        if (originals.isEmpty()) return null
        val final = LyricsTimeline.parseText(if (ttml) "x.ttml" else "x.lrc", out)
        val lines = final.filter { it.text.isNotBlank() }
        if (ttml && LyricsVoice.Catalog(out).invalid) return "invalid TTML agent references"
        for ((name, text) in originals) {
            val oldTtml = LyricsTimeline.looksTtml(text)
            if (oldTtml && LyricsVoice.Catalog(text).hasNestedAgents && text != out)
                return "cannot verify nested voice assignments"
            val old = LyricsTimeline.parseText(name, text)
            if (old.any { it.bgText.isNotBlank() } && final.none { it.bgText.isNotBlank() })
                return "background vocals would be lost"
            val main = old.filter { it.text.isNotBlank() }
            val matched = align(lines.map { it.text }, main.map { it.text }).associate { (n, o) -> o to lines[n] }
            for ((i, line) in main.withIndex()) {
                val current = matched[i]
                if (line.bgText.isNotBlank() && current?.bgText.isNullOrBlank()) return "background vocals would be lost"
                if (!line.translation.isNullOrBlank() && current?.translation.isNullOrBlank()) return "some existing lyrics would be lost"
                if (!line.roman.isNullOrBlank() && current?.roman.isNullOrBlank()) return "some existing lyrics would be lost"
                line.identity?.replacementRisk(current?.identity, oldTtml, ttml)?.let { return it }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- TTML

    private fun lang(value: String?) = value?.let { " xml:lang=\"${LyricsText.escapeXml(it)}\"" }.orEmpty()

    private fun intoTtml(ttml: String, old: List<LyricsTimeline.Line>, added: MutableCollection<String>): String {
        val agents = LyricsVoice.Catalog(ttml)
        val lines = findPBlocks(ttml, agents.markup).filter { it.hasMain }.sortedWith(compareBy(nullsLast()) { it.startMs })
        val pairs = align(lines.map { it.main }, old.map { it.text })
        if (pairs.isEmpty()) return ttml
        val isAbsolute = TtmlStandard.layout(ttml) == TtmlStandard.Layout.ABSOLUTE
        val edits = mutableListOf<Pair<IntRange, String>>()
        val changes = linkedSetOf<String>()
        val current = LyricsTimeline.fromTtml(ttml).filter { it.text.isNotBlank() }
        if (current.size != lines.size) return ttml
        for ((ni, oi) in pairs) {
            val p = lines[ni]
            val o = old[oi]
            val dest = current[ni]
            if (p.agent == null && o.identity != null && !agents.hasNestedAgents) {
                val id = agents.importVoice(o.identity)
                if (id != null) {
                    edits += (p.openStart until p.openEnd) to agents.markup.setAgent(p.openTag, id)
                    changes += "singers"
                }
            }
            val extra = buildString {
                if (!p.hasBg && o.bgText.isNotBlank()) {
                    append(bgSpan(p.openTag, p.inner, o.bgText, isAbsolute))
                    changes += "background vocals"
                }
                if (dest.translation.isNullOrBlank() && !o.translation.isNullOrBlank()) {
                    append("<span ttm:role=\"x-translation\"${lang(o.translationLanguage)}>${LyricsText.escapeXml(o.translation)}</span>")
                    changes += "translations"
                }
                if (dest.roman.isNullOrBlank() && !o.roman.isNullOrBlank()) {
                    append("<span ttm:role=\"x-roman\"${lang(o.romanLanguage)}>${LyricsText.escapeXml(o.roman)}</span>")
                    changes += "romanizations"
                }
            }
            if (extra.isNotEmpty()) edits += (p.closeStart until p.closeStart) to extra
        }
        if (edits.isEmpty()) return ttml
        val sb = StringBuilder(ttml)
        for ((r, replacement) in edits.sortedByDescending { it.first.first }) sb.replace(r.first, r.last + 1, replacement)
        val out = agents.finish(sb.toString())
        added += changes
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

    private fun clock(sec: Double) = LyricsText.formatClockSec(sec)

    // ---------------------------------------------------------------- LRC

    private fun intoLrc(lrc: String, old: List<LyricsTimeline.Line>, added: MutableCollection<String>): String {
        val doc = Lrc.parse(lrc)
        val lines = doc.timeline.filter { it.rawMs != null && it.text.isNotEmpty() }
        val matched = align(lines.map { it.text }, old.map { it.text }).associate { lines[it.first] to old[it.second] }
        if (matched.isEmpty()) return lrc
        val counts = doc.entries.groupingBy { it.rawMs }.eachCount()
        val split = doc.byRow.filterValues { group ->
            group.size > 1 && group.first().voice == null && group.none { it.isTranslation } &&
                group.map { matched[it]?.lrcVoice }.distinct().size > 1
        }.keys
        if (split.isNotEmpty()) {
            val expanded = LyricsVoiceEdit.separate(doc, split)
            val out = intoLrc(expanded.source, old, added)
            return if (out == expanded.source) lrc else out
        }
        val changes = mutableSetOf<String>()
        val after = mutableMapOf<Int, MutableList<String>>()
        val voices = mutableMapOf<Int, String>()
        for ((row, group) in doc.byRow) {
            // Uma linha física pode representar vários refrões. Só herda o que vale para todos.
            val sources = group.mapNotNull { matched[it] }
            if (sources.size != group.size) continue
            val stamp = group.joinToString("") { it.stamp.orEmpty() }
            if (group.first().voice == null) sources.map { it.lrcVoice }.distinct().singleOrNull()?.let { token ->
                voices[row] = token
                changes += "singers"
            }
            val last = group.first().backing.lastOrNull()?.row ?: row
            if (group.first().backing.isEmpty()) sources.map { it.bgText }.distinct().singleOrNull()?.takeIf { it.isNotBlank() }?.let {
                after.getOrPut(last) { mutableListOf() } += "[bg: $it]"
                changes += "background vocals"
            }
            if (group.all { counts[it.rawMs] == 1 }) {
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
            if (curr[0] + i < need) return false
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
        if (n == m && a.indices.all { sameLine(a[it], b[it]) }) return a.indices.map { it to it }
        // Com quantidades diferentes de refrões idênticos, a ordem sozinha não identifica o cantor.
        val newCount = a.groupingBy { it }.eachCount()
        val oldCount = b.groupingBy { it }.eachCount()
        // Store only the backtracking direction per cell and reuse two score rows.
        val direction = Array(n) { ByteArray(m) }
        var below = IntArray(m + 1)
        var row = IntArray(m + 1)
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                val same = (a[i] != b[j] || newCount[a[i]] == oldCount[b[j]]) && sameLine(a[i], b[j])
                when {
                    same -> { row[j] = below[j + 1] + 1; direction[i][j] = 1 }
                    below[j] >= row[j + 1] -> { row[j] = below[j]; direction[i][j] = 2 }
                    else -> row[j] = row[j + 1]
                }
            }
            val tmp = row
            row = below
            below = tmp
        }
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0; var j = 0
        while (i < n && j < m) {
            when {
                direction[i][j].toInt() == 1 -> { out += i to j; i++; j++ }
                direction[i][j].toInt() == 2 -> i++
                else -> j++
            }
        }
        return out
    }
}
