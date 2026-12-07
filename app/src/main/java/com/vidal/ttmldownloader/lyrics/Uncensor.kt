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
        "(?i)nigg|fuck|shit|bitch|motherf|" +
            "\\bpuss(?:y|ies)\\b|\\bdick(?:s|head|heads)?\\b|\\bcock(?:s|suckers?|sucking)?\\b|" +
            "\\bcunts?\\b|\\b(?:bad|dumb|jack|smart|fat|kick|kiss)?ass(?:es|holes?)?\\b|" +
            "\\bhoes?\\b|\\bwhores?\\b|\\b(?:god)?damn(?:ed|it|s)?\\b|\\bhells?\\b|" +
            "\\bpiss(?:ed|ing|es|er)?\\b|\\bbastards?\\b|\\bslut(?:s|ty)?\\b|" +
            "\\bfag(?:s|gots?|gy)?\\b|\\btit(?:s|ty|ties)?\\b|" +
            "\\bcrack(?:s|ed|ing|heads?|ers?)?\\b|\\bweeds?\\b|\\bdope[sy]?\\b|\\bblunts?\\b|" +
            "\\bcum(?:s|ming|shot)?\\b|\\bjizz(?:ed|ing)?\\b|\\bwank(?:ers?|ing|s)?\\b|" +
            "\\btwat(?:s|ty)?\\b|\\bpricks?\\b",
    )
    private val P = Regex("""(<p\b[^>]*?(?<!/)>)(.*?)(</p>)""", RegexOption.DOT_MATCHES_ALL)
    private val NO_TEXT_ROLE = Regex("""ttm:role=(?:"x-(?:translation|roman)"|'x-(?:translation|roman)')""")
    private val BG_ROLE = Regex("""ttm:role=(?:"x-bg"|'x-bg')""")
    private val NON_WORD_STAR = Regex("[^\\w*']")
    private val NON_WORD = Regex("[^\\w']")
    private val NON_SPACE = Regex("\\S+")
    private val LETTERS = Regex("[A-Za-z']+")
    private val CENSORED_TOKEN = Regex("""^([^\w*]*)([A-Za-z]*)(\*+)([A-Za-z']*)([^\w*']*)$""")
    private val LRC_MARKS = Regex("""\[[^\]]*]|<[^>]*>""")

    /**
     * Uma palavra da letra: start/end = trecho de texto que contém só esta palavra (-1 = não editável).
     * [segments]: numa palavra partida por tempos ("<t>*<t>*"), os pedaços de texto entre eles
     * (início e fim de cada um); a palavra nova é distribuída por eles ([distribute]).
     */
    internal class Word(val tok: String, val start: Int, val end: Int, val segments: List<IntArray>? = null)

    /**
     * Divide [new] pelos pedaços de uma palavra partida por tempos: cada pedaço, menos o último,
     * fica com o mesmo número de letras que tinha; o último fica com o resto. Se [new] acabar antes,
     * os pedaços que sobram ficam vazios (os tempos continuam).
     */
    internal fun distribute(new: String, lengths: List<Int>): List<String> {
        val out = ArrayList<String>(lengths.size)
        var pos = 0
        for ((i, len) in lengths.withIndex()) {
            val end = if (i == lengths.lastIndex) new.length else minOf(new.length, pos + len)
            out += new.substring(pos, end)
            pos = end
        }
        return out
    }

    private fun core(tok: String): String {
        val u = if ('&' in tok) TtmlInfo.unescape(tok) else tok
        return u.lowercase().replace(NON_WORD_STAR, "").trim('\'')
    }

    /**
     * Palavras do TTML com posições editáveis: aceita texto direto em `<p>` (com `<br/>`,
     * `x-bg` misto ou `x-translation`/`x-roman` aninhados) e sílabas coladas em `<span>`.
     */
    private fun ttmlWords(t: String): List<Word> {
        val words = mutableListOf<Word>()
        for (pm in P.scan(t)) {
            val body = pm.groups[2]!!.value
            val base = pm.groups[2]!!.range.first
            var skipDepth = 0
            var spanDepth = 0
            val spanRoles = ArrayDeque<Boolean>() // true = invólucro x-bg transparente
            var curSpanTextStart = 0
            val curSpanText = StringBuilder()
            val spanGroup = mutableListOf<Triple<String, Int, Int>>() // text, innerStart, innerEnd
            var lastSpanEnd = -1
            var last = 0

            fun flushSpanGroup() {
                if (spanGroup.isEmpty()) return
                val first = spanGroup[0]
                if (spanGroup.size == 1 && first.first.length == first.third - first.second) {
                    for (wm in NON_SPACE.scan(first.first)) {
                        words += Word(wm.value, base + first.second + wm.range.first, base + first.second + wm.range.last + 1)
                    }
                    spanGroup.clear()
                    return
                }
                val text = spanGroup.joinToString("") { it.first }
                val pieces = text.split(LyricsText.WS).filter { it.isNotEmpty() }
                val single = spanGroup.size == 1 && pieces.size == 1
                for (piece in pieces) {
                    words += if (single) Word(piece, base + first.second, base + first.third) else Word(piece, -1, -1)
                }
                spanGroup.clear()
            }

            fun emitPlain(seg: String, segStart: Int) {
                if (seg.isEmpty()) return
                if (seg.isNotBlank()) flushSpanGroup()
                for (m in NON_SPACE.scan(seg)) {
                    words += Word(m.value, base + segStart + m.range.first, base + segStart + m.range.last + 1)
                }
            }

            for (m in LyricsText.TAG.scan(body)) {
                val between = body.substring(last, m.range.first)
                if (skipDepth == 0) {
                    if (spanDepth > 0) curSpanText.append(between)
                    else emitPlain(between, last)
                }
                last = m.range.last + 1
                val (closing, name, attrs, self) = m.destructured
                val local = name.substringAfter(':')
                if (closing.isNotEmpty()) {
                    if (skipDepth > 0) {
                        if (local == "span") skipDepth--
                    } else if (local == "span") {
                        val isBgWrapper = if (spanRoles.isNotEmpty()) spanRoles.removeLast() else false
                        if (isBgWrapper) {
                            flushSpanGroup()
                        } else if (spanDepth > 0) {
                            spanDepth--
                            if (spanDepth == 0) {
                                spanGroup += Triple(curSpanText.toString(), curSpanTextStart, m.range.first)
                                lastSpanEnd = m.range.last + 1
                                curSpanText.setLength(0)
                            }
                        }
                    }
                    continue
                }
                if (skipDepth > 0) {
                    if (local == "span" && self.isEmpty()) skipDepth++
                    continue
                }
                if (local == "span") {
                    if (NO_TEXT_ROLE.containsMatchIn(attrs)) {
                        if (self.isEmpty()) skipDepth = 1
                    } else if (self.isEmpty()) {
                        if (spanDepth == 0 && BG_ROLE.containsMatchIn(attrs)) {
                            flushSpanGroup()
                            spanRoles.addLast(true)
                        } else {
                            spanRoles.addLast(false)
                            if (spanDepth == 0) {
                                if (spanGroup.isNotEmpty() && lastSpanEnd != m.range.first) flushSpanGroup()
                                curSpanTextStart = m.range.last + 1
                                curSpanText.setLength(0)
                            }
                            spanDepth++
                        }
                    }
                } else if (local == "br" && spanDepth == 0) {
                    flushSpanGroup()
                }
            }
            if (skipDepth == 0 && last < body.length) {
                val tail = body.substring(last)
                if (spanDepth > 0) curSpanText.append(tail) else emitPlain(tail, last)
            }
            flushSpanGroup()
        }
        return words
    }

    private fun replacement(tok: String, word: String): String? {
        val m2 = CENSORED_TOKEN.find(tok) ?: return null
        val keepTrailingApos = m2.groupValues[4].endsWith("'")
        var base = word.replace(NON_WORD, "").trim('\'')
        if ('*' in word || !LETTERS.matches(base)) return null
        val pre = m2.groupValues[2]; val suf = m2.groupValues[4]
        if (pre.isNotEmpty() && !base.lowercase().startsWith(pre.lowercase())) return null
        if (suf.isNotEmpty() && !base.lowercase().endsWith(suf.lowercase().trim('\''))) return null
        if (!PROF.containsMatchIn(base)) return null
        if (pre.isNotEmpty()) base = pre + base.substring(pre.length)
        if (keepTrailingApos && !base.endsWith("'")) base += "'"
        return m2.groupValues[1] + base + m2.groupValues[5]
    }

    /** Diferenças entre duas listas usando LCS em espaço O(N + M) (Hirschberg), no formato do difflib. */
    private fun opcodes(a: List<String>, b: List<String>): List<IntArray> {
        val n = a.size; val m = b.size
        var p0 = 0; var q0 = 0
        var p1 = n; var q1 = m
        while (p0 < p1 && q0 < q1 && a[p0] == b[q0] && a[p0] != "\u0000") { p0++; q0++ }
        while (p1 > p0 && q1 > q0 && a[p1 - 1] == b[q1 - 1] && a[p1 - 1] != "\u0000") { p1--; q1-- }

        val matches = ArrayList<Pair<Int, Int>>(minOf(n, m))
        for (k in 0 until p0) matches += k to (q0 - p0 + k)

        fun lcsRow(iStart: Int, iEnd: Int, jStart: Int, jEnd: Int, reverse: Boolean): IntArray {
            val lenB = jEnd - jStart
            var prev = IntArray(lenB + 1)
            var curr = IntArray(lenB + 1)
            if (!reverse) {
                for (i in iStart until iEnd) {
                    val ai = a[i]
                    curr[0] = 0
                    for (j in 0 until lenB) {
                        curr[j + 1] = if (ai == b[jStart + j] && ai != "\u0000") prev[j] + 1
                        else maxOf(prev[j + 1], curr[j])
                    }
                    val tmp = prev; prev = curr; curr = tmp
                }
            } else {
                for (i in iEnd - 1 downTo iStart) {
                    val ai = a[i]
                    curr[lenB] = 0
                    for (j in lenB - 1 downTo 0) {
                        curr[j] = if (ai == b[jStart + j] && ai != "\u0000") prev[j + 1] + 1
                        else maxOf(prev[j + 1], curr[j])
                    }
                    val tmp = prev; prev = curr; curr = tmp
                }
            }
            return prev
        }

        fun hirschberg(i0: Int, i1: Int, j0: Int, j1: Int) {
            val lenA = i1 - i0; val lenB = j1 - j0
            if (lenA <= 0 || lenB <= 0) return
            if (lenA == 1) {
                val ai = a[i0]
                if (ai == "\u0000") return
                for (j in j0 until j1) {
                    if (ai == b[j]) { matches += i0 to j; return }
                }
                return
            }
            val mid = i0 + lenA / 2
            val top = lcsRow(i0, mid, j0, j1, reverse = false)
            val bot = lcsRow(mid, i1, j0, j1, reverse = true)
            var split = 0
            var best = -1
            for (k in 0..lenB) {
                val score = top[k] + bot[k]
                if (score > best) { best = score; split = k }
            }
            hirschberg(i0, mid, j0, j0 + split)
            hirschberg(mid, i1, j0 + split, j1)
        }

        hirschberg(p0, p1, q0, q1)
        for (k in 0 until (n - p1)) matches += (p1 + k) to (q1 + k)

        val ops = mutableListOf<IntArray>() // 0 equal, 1 replace, 2 delete, 3 insert
        var si = 0; var sj = 0
        fun flush(ei: Int, ej: Int) {
            if (ei > si || ej > sj) ops += intArrayOf(if (ei > si && ej > sj) 1 else if (ei > si) 2 else 3, si, ei, sj, ej)
        }
        var idx = 0
        while (idx < matches.size) {
            val (mi, mj) = matches[idx]
            flush(mi, mj)
            val ei = mi; val ej = mj
            var i = mi; var j = mj
            while (idx < matches.size && matches[idx].first == i && matches[idx].second == j) {
                i++; j++; idx++
            }
            ops += intArrayOf(0, ei, i, ej, j)
            si = i; sj = j
        }
        flush(n, m)
        return ops
    }

    /** Troca os asteriscos de um TTML. [source] é a outra letra (texto puro, LRC ou TTML já lido; os tempos são ignorados). */
    fun apply(ttml: String, source: String): Result = fix(ttml, ttmlWords(ttml), source)

    /**
     * Núcleo comum ao TTML e ao .lrc ([UncensorLrc]): alinha [words] (lidas de [ttml], que pode ser um .lrc) com as
     * palavras de [source] e troca só as censuradas cujos vizinhos batem.
     */
    internal fun fix(ttml: String, words: List<Word>, source: String): Result {
        val a = words.map { if (Censor.TOKEN.containsMatchIn(it.tok)) "\u0000" else core(it.tok) }
        val censored = a.count { it == "\u0000" }
        val srcText = source.lines().joinToString(" ") { it.replace(LRC_MARKS, " ") }
        val src = srcText.split(LyricsText.WS).filter { it.isNotEmpty() }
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
                    val cands = (j1 until j2).filter { j -> PROF.containsMatchIn(b[j]) && '*' !in src[j] && seen.none { it == b[j] } }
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
            val segs = w.segments
            if (segs != null) {
                // Palavra partida por tempos: troca cada pedaço, do último para o primeiro (os índices não mudam).
                // Pedaços finais só de pontuação (", " com tempo próprio) ficam como estão.
                val texts = segs.map { out.substring(it[0], it[1]) }
                var keep = segs.size
                var body = new
                while (keep > 1 && texts[keep - 1].none { it.isLetterOrDigit() || it == '*' } && body.endsWith(texts[keep - 1])) {
                    body = body.dropLast(texts[keep - 1].length)
                    keep--
                }
                val parts = distribute(body, segs.take(keep).map { it[1] - it[0] }) + texts.drop(keep)
                for (k in segs.indices.reversed()) {
                    out = out.substring(0, segs[k][0]) + parts[k] + out.substring(segs[k][1])
                }
                continue
            }
            val piece = out.substring(w.start, w.end)
            out = out.substring(0, w.start) + piece.replaceFirst(tok, new) + out.substring(w.end)
        }
        return Result(out, censored, edits.size, similarity, edits.map { it.second to it.third })
    }
}
