package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
import com.vidal.ttmldownloader.util.scan
import java.util.Locale
import kotlin.math.abs

/**
 * Lê a sincronia por palavra do LRCLIB (o "Lyricsfile", em YAML) e escreve um .lrc por palavra
 * (formato "enhanced LRC", o mesmo dos .lrc antigos da biblioteca):
 * `[00:42.207]<00:42.207>When <00:42.387>this <00:42.607>began<00:43.276>`
 */
object WordLrc {

    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]")
    private const val T = """\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?"""
    private val LRC_LINE = Regex("""^((?:\[$T\])+)\s*(.*)$""", RegexOption.MULTILINE)
    private val LRC_TIME = Regex("""\[(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?\]""")
    private val OFFSET = Regex("""^\s*\[offset:\s*([+-]?\d+)\s*\]""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val ANGLE_TAG = Regex("<[^>]*>")
    private val VOICE_PREFIX = Regex("""^\s*(?:v\d+|M|F|D)\s*:\s*""")
    private val DOUBLE_ESCAPE = Regex("""\\([nrt"\\]|u([0-9a-fA-F]{4}))""")

    class Word(val text: String, val startMs: Long)
    class Line(val text: String, val startMs: Long, val endMs: Long?, val words: List<Word>)

    private fun msLong(v: String): Long? = v.trim().let { s -> s.toLongOrNull() ?: s.toDoubleOrNull()?.let { Math.round(it) } }

    /** Lê o Lyricsfile. Devolve null se não conseguir ou se não houver palavras com tempo. */
    fun parse(yaml: String): List<Line>? = try {
        // Estrutura esperada (recuo X = recuo dos itens de "lines:"):
        //   - text: ...        (X)    nova linha
        //     start_ms: ...    (X+2)  campo da linha
        //     words:           (X+2)
        //     - text: 'Take '  (X+2)  nova palavra
        //       start_ms: ...  (X+4)  campo da palavra
        val lines = mutableListOf<Line>()
        var lText: String? = null; var lStart: Long? = null; var lEnd: Long? = null
        var words = mutableListOf<Word>()
        var wText: String? = null; var wStart: Long? = null
        var inLines = false; var x = -1; var wordDashIndent = -1
        fun closeWord() { val t = wText; val s = wStart; if (t != null && s != null) words += Word(t, s); wText = null; wStart = null }
        fun closeLine() {
            closeWord()
            val t = lText; val s = lStart
            if (t != null && s != null) lines += Line(t, s, lEnd, words)
            lText = null; lStart = null; lEnd = null; words = mutableListOf()
        }
        fun lineField(f: String) {
            val key = f.substringBefore(':').trim(); val v = f.substringAfter(':', "")
            when (key) { "text" -> lText = scalar(v); "start_ms" -> lStart = msLong(v); "end_ms" -> lEnd = msLong(v) }
        }
        fun wordField(f: String) {
            val key = f.substringBefore(':').trim(); val v = f.substringAfter(':', "")
            when (key) { "text" -> wText = scalar(v); "start_ms" -> wStart = msLong(v) }
        }
        for (raw in yaml.lines()) {
            if (raw.isBlank()) continue
            val indent = raw.length - raw.trimStart().length
            val s = raw.trim()
            val dash = s.startsWith("- ")
            if (!inLines) { if (indent == 0 && s == "lines:") inLines = true; continue }
            if (indent == 0 && !dash) { closeLine(); inLines = false; continue } // outra chave do topo
            if (x < 0 && dash) x = indent
            when {
                dash && indent == x -> { closeLine(); wordDashIndent = -1; lineField(s.removePrefix("- ")) }
                dash && indent > x -> { if (wordDashIndent < 0) wordDashIndent = indent; closeWord(); wordField(s.removePrefix("- ")) }
                wordDashIndent >= 0 && indent > wordDashIndent -> wordField(s)
                else -> { if (indent <= x + 2) wordDashIndent = -1; lineField(s) }
            }
        }
        closeLine()
        lines.takeIf { l -> l.isNotEmpty() && l.any { it.words.isNotEmpty() } }
    } catch (_: Exception) { null }

    /** Valor de texto do YAML: 'aspas simples' (com '' dentro), "aspas duplas" ou sem aspas. */
    private fun scalar(v: String): String {
        val s = v.trim()
        return when {
            s.length >= 2 && s.startsWith("'") && s.endsWith("'") -> s.substring(1, s.length - 1).replace("''", "'")
            s.length >= 2 && s.startsWith("\"") && s.endsWith("\"") -> DOUBLE_ESCAPE.replaceEach(s.substring(1, s.length - 1)) { m ->
                val hex = m.groupValues[2]
                if (hex.isNotEmpty()) hex.toInt(16).toChar().toString()
                else when (m.groupValues[1]) {
                    "n" -> " "; "r" -> ""; "t" -> " "; "\"" -> "\""; "\\" -> "\\"
                    else -> m.value
                }
            }
            else -> s
        }
    }

    private fun ts(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val m = safe / 60000; val s = (safe % 60000) / 1000; val r = safe % 1000
        return String.format(Locale.ROOT, "%02d:%02d.%03d", m, s, r)
    }

    /** .lrc por palavra a partir das linhas do Lyricsfile. Linhas sem palavras ficam só com o tempo da linha. */
    fun toLrc(lines: List<Line>, title: String?, artist: String?): String = buildString {
        if (!title.isNullOrBlank()) append("[ti:").append(title).append("]\n")
        if (!artist.isNullOrBlank()) append("[ar:").append(artist).append("]\n")
        append("[by:LRCLIB]\n")
        for (l in lines) {
            append('[').append(ts(l.startMs)).append(']')
            if (l.words.isEmpty()) append(l.text)
            else {
                for (w in l.words) append('<').append(ts(w.startMs)).append('>').append(w.text)
                if (l.endMs != null) append('<').append(ts(l.endMs)).append('>')
            }
            append('\n')
        }
    }

    private fun norm(s: String) = s.lowercase().replace(NON_ALNUM, "")

    /**
     * Confere se os tempos do Lyricsfile batem com uma referência confiável (as linhas do TTML do
     * lrc.red ou o LRC por linha do próprio LRCLIB). Às vezes o Lyricsfile é de outra versão da
     * música e fica vários segundos adiantado ou atrasado; nesse caso, não serve.
     * Exige que pelo menos metade das linhas tenha par e que a diferença típica seja até 1 s.
     */
    fun agrees(lines: List<Line>, reference: List<Pair<String, Double>>): Boolean {
        if (reference.isEmpty()) return false
        val src = lines.mapNotNull { l -> norm(l.text).takeIf { it.isNotEmpty() }?.let { it to l.startMs / 1000.0 } }
        if (src.isEmpty()) return false
        val ref = reference.map { norm(it.first) to it.second }
        val n = src.size
        val m = ref.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (src[i].first == ref[j].first) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val matched = dp[0][0]
        if (matched * 2 < n || matched == 0) return false
        val diffs = mutableListOf<Double>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                src[i].first == ref[j].first && dp[i][j] == dp[i + 1][j + 1] + 1 -> {
                    diffs += abs(src[i].second - ref[j].second)
                    i++; j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        if (diffs.size * 2 < n || diffs.isEmpty()) return false
        diffs.sort()
        return diffs[diffs.size / 2] <= 1.0
    }

    private fun timeSec(m: MatchResult): Double {
        val (a, b, c, _, frac) = m.destructured
        val fracSec = if (frac.isEmpty()) 0.0 else frac.padEnd(3, '0').take(3).toDouble() / 1000.0
        return when {
            c.isNotEmpty() && frac.isNotEmpty() -> a.toInt() * 3600 + b.toInt() * 60 + c.toInt() + fracSec
            c.isNotEmpty() -> a.toInt() * 60 + b.toInt() + c.padEnd(3, '0').take(3).toDouble() / 1000.0
            else -> a.toInt() * 60 + b.toInt() + fracSec
        }
    }

    /** Linhas de um LRC por linha: (texto, início em segundos), aceitando horas, [offset:] e vários tempos por linha. */
    fun lrcLineStarts(lrc: String): List<Pair<String, Double>> {
        val offsetSec = -(OFFSET.find(lrc.removePrefix("\uFEFF"))?.groupValues?.get(1)?.toLongOrNull() ?: 0L) / 1000.0
        val out = mutableListOf<Pair<String, Double>>()
        for (m in LRC_LINE.scan(lrc.removePrefix("\uFEFF"))) {
            val text = m.groupValues[2].replaceFirst(VOICE_PREFIX, "").replace(ANGLE_TAG, "").replace(LRC_TIME, "").trim()
            if (text.isEmpty()) continue
            for (t in LRC_TIME.scan(m.groupValues[1])) out += text to (timeSec(t) + offsetSec)
        }
        return out.sortedBy { it.second }
    }
}
