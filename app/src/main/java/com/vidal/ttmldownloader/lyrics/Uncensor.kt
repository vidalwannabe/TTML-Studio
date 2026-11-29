package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/**
 * Troca as palavras censuradas do TTML ("n****", "****") pelas palavras da letra do LRCLIB.
 *
 * É a mesma lógica do `lrclib_fill.py` da sessão "music metadata 4 - ttml": as duas letras são
 * alinhadas palavra por palavra, e uma palavra só é trocada quando as palavras dos dois lados
 * dela batem. A palavra nova precisa ser um palavrão conhecido e combinar com as letras visíveis
 * ("n****" só vira uma palavra que começa com "n"). Os tempos do TTML não mudam.
 */
object Uncensor {

    class Result(val text: String, val censored: Int, val replaced: Int, val similarity: Double, val pairs: List<Pair<String, String>>)

    private val PROF = Regex(
        "(?i)nigg|fuck|shit|bitch|motherf|pussy|dick|cock|cunt|ass|hoe|whore|damn|hell|" +
            "piss|bastard|slut|fag|tit|crack|weed|dope|blunt|cum|jizz|wank|twat|prick",
    )
    private val SPAN = Regex("""(<span\b[^>]*>)([^<]*)(</span>)""")
    private val P = Regex("""(<p\b[^>]*>)(.*?)(</p>)""", RegexOption.DOT_MATCHES_ALL)
    private val NO_TEXT_ROLE = Regex("""ttm:role="x-(translation|roman)"""")
    private val NON_WORD_STAR = Regex("[^\\w*']")
    private val NON_WORD = Regex("[^\\w']")
    private val NON_SPACE = Regex("\\S+")
    private val SPACES = Regex("\\s+")
    private val LETTERS = Regex("[A-Za-z']+")
    private val CENSORED_TOKEN = Regex("""^([^\w*]*)([A-Za-z]*)(\*+)([A-Za-z']*)([^\w*']*)$""")
    private val LRC_MARKS = Regex("""\[[^\]]*]|<[^>]*>""")

    private class Word(val tok: String, val start: Int, val end: Int) // start/end = trecho de texto que contém só esta palavra (-1 = não editável)

    private fun core(tok: String) = tok.lowercase().replace(NON_WORD_STAR, "").trim('\'')

    /** Palavras do TTML, com a posição do texto quando a palavra está sozinha num trecho. */
    private fun ttmlWords(t: String): List<Word> {
        val words = mutableListOf<Word>()
        for (pm in P.scan(t)) {
            val body = pm.groups[2]!!.value
            val base = pm.groups[2]!!.range.first
            val spans = SPAN.scan(body).filter { !NO_TEXT_ROLE.containsMatchIn(it.groupValues[1]) }.toList()
            if (spans.isEmpty()) {
                // Letra só por linha: o texto fica direto no <p>. Cada palavra tem a própria posição.
                if (body.contains('<')) continue
                for (m in NON_SPACE.scan(body)) words += Word(m.value, base + m.range.first, base + m.range.last + 1)
                continue
            }
            // Sílabas coladas (spans sem espaço entre elas) formam uma palavra só.
            val groups = mutableListOf<MutableList<MatchResult>>()
            for ((k, s) in spans.withIndex()) {
                if (k > 0 && body.substring(spans[k - 1].range.last + 1, s.range.first).isEmpty()) groups.last() += s
                else groups += mutableListOf(s)
            }
            for (g in groups) {
                val text = g.joinToString("") { it.groupValues[2] }
                val pieces = text.split(SPACES).filter { it.isNotEmpty() }
                val single = g.size == 1 && pieces.size == 1
                val r = g[0].groups[2]!!.range
                for (piece in pieces) words += if (single) Word(piece, base + r.first, base + r.last + 1) else Word(piece, -1, -1)
            }
        }
        return words
    }

    private fun replacement(tok: String, word: String): String? {
        val m2 = CENSORED_TOKEN.find(tok) ?: return null
        var base = word.replace(NON_WORD, "").trim('\'')
        if ('*' in word || !LETTERS.matches(base)) return null
        val pre = m2.groupValues[2]; val suf = m2.groupValues[4]
        if (pre.isNotEmpty() && !base.lowercase().startsWith(pre.lowercase())) return null
        if (suf.isNotEmpty() && !base.lowercase().endsWith(suf.lowercase().trim('\''))) return null
        if (!PROF.containsMatchIn(base)) return null
        if (pre.isNotEmpty()) base = pre + base.substring(pre.length)
        return m2.groupValues[1] + base + m2.groupValues[5]
    }

    /** Diferenças entre duas listas, no formato do difflib: (operação, i1, i2, j1, j2). */
    private fun opcodes(a: List<String>, b: List<String>): List<IntArray> {
        // Maior subsequência comum (LCS) por programação dinâmica.
        val n = a.size; val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            dp[i][j] = if (a[i] == b[j] && a[i] != "\u0000") dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val ops = mutableListOf<IntArray>() // 0 equal, 1 replace, 2 delete, 3 insert
        var i = 0; var j = 0
        var si = 0; var sj = 0
        fun flush(ei: Int, ej: Int) {
            if (ei > si || ej > sj) ops += intArrayOf(if (ei > si && ej > sj) 1 else if (ei > si) 2 else 3, si, ei, sj, ej)
        }
        while (i < n && j < m) {
            if (a[i] == b[j] && a[i] != "\u0000") {
                flush(i, j)
                val ei = i; val ej = j
                while (i < n && j < m && a[i] == b[j] && a[i] != "\u0000" && dp[i][j] == dp[i + 1][j + 1] + 1) { i++; j++ }
                ops += intArrayOf(0, ei, i, ej, j)
                si = i; sj = j
            } else if (dp[i + 1][j] >= dp[i][j + 1]) i++ else j++
        }
        flush(n, m)
        return ops
    }

    /** [source] é a letra do LRCLIB (texto puro ou LRC; os tempos são ignorados). */
    fun apply(ttml: String, source: String): Result {
        val words = ttmlWords(ttml)
        val a = words.map { if ('*' in it.tok) "\u0000" else core(it.tok) }
        val censored = a.count { it == "\u0000" }
        val srcText = source.lines().joinToString(" ") { it.replace(LRC_MARKS, " ") }
        val src = srcText.split(SPACES).filter { it.isNotEmpty() }
        val b = src.map { core(it) }
        if (censored == 0 || src.isEmpty()) return Result(ttml, censored, 0, 0.0, emptyList())
        val ops = opcodes(a, b)
        val clean = a.count { it != "\u0000" }
        val same = ops.filter { it[0] == 0 }.sumOf { it[2] - it[1] }
        val similarity = same.toDouble() / maxOf(1, clean)
        if (similarity < 0.8) return Result(ttml, censored, 0, similarity, emptyList())

        val edits = mutableListOf<Triple<Word, String, String>>()
        for ((k, op) in ops.withIndex()) {
            val (code, i1, i2, j1, j2) = op.toList()
            if (code != 1 || (i1 until i2).none { a[it] == "\u0000" }) continue
            val beforeOk = k == 0 || ops[k - 1][0] == 0
            val afterOk = k == ops.size - 1 || ops[k + 1][0] == 0
            if (!(beforeOk && afterOk)) continue
            val pairs: List<Pair<Int, Int>> = when {
                i2 - i1 == j2 - j1 && (i1 until i2).all { a[it] == "\u0000" } -> (i1 until i2).zip(j1 until j2)
                i2 - i1 <= 4 && j2 - j1 <= 4 && (i1 until i2).count { a[it] == "\u0000" } == 1 -> {
                    // Trecho curto com 1 palavra censurada: usa o único palavrão do LRCLIB
                    // que não aparece nas palavras visíveis do TTML nesse trecho.
                    val seen = (i1 until i2).map { a[it] }.filter { it != "\u0000" }
                    val cands = (j1 until j2).filter { j -> PROF.containsMatchIn(b[j]) && '*' !in src[j] && seen.none { b[j] in it } }
                    if (cands.size != 1) continue
                    listOf((i1 until i2).first { a[it] == "\u0000" } to cands[0])
                }
                else -> continue
            }
            for ((i, j) in pairs) {
                val w = words[i]
                if (w.start < 0) continue
                val new = replacement(w.tok, src[j]) ?: continue
                edits += Triple(w, w.tok, new)
            }
        }
        var out = ttml
        for ((w, tok, new) in edits.sortedByDescending { it.first.start }) {
            val piece = out.substring(w.start, w.end)
            out = out.substring(0, w.start) + piece.replaceFirst(tok, new) + out.substring(w.end)
        }
        return Result(out, censored, edits.size, similarity, edits.map { it.second to it.third })
    }
}
