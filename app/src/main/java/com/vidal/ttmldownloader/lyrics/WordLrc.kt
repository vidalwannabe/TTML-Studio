package com.vidal.ttmldownloader.lyrics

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
    private val LRC_LINE = Regex("""^\[(\d{1,2}):(\d{2}(?:[.:]\d{1,3})?)]\s*(.*)$""", RegexOption.MULTILINE)
    private val ANGLE_TAG = Regex("<[^>]*>")

    class Word(val text: String, val startMs: Long)
    class Line(val text: String, val startMs: Long, val endMs: Long?, val words: List<Word>)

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
        var inLines = false; var x = -1
        fun closeWord() { val t = wText; val s = wStart; if (t != null && s != null) words += Word(t, s); wText = null; wStart = null }
        fun closeLine() {
            closeWord()
            val t = lText; val s = lStart
            if (t != null && s != null) lines += Line(t, s, lEnd, words)
            lText = null; lStart = null; lEnd = null; words = mutableListOf()
        }
        fun lineField(f: String) {
            val key = f.substringBefore(':').trim(); val v = f.substringAfter(':', "")
            when (key) { "text" -> lText = scalar(v); "start_ms" -> lStart = v.trim().toLong(); "end_ms" -> lEnd = v.trim().toLongOrNull() }
        }
        fun wordField(f: String) {
            val key = f.substringBefore(':').trim(); val v = f.substringAfter(':', "")
            when (key) { "text" -> wText = scalar(v); "start_ms" -> wStart = v.trim().toLong() }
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
                dash && indent == x -> { closeLine(); lineField(s.removePrefix("- ")) }
                dash && indent == x + 2 -> { closeWord(); wordField(s.removePrefix("- ")) }
                indent == x + 2 -> lineField(s)
                indent >= x + 4 -> wordField(s)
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
            s.length >= 2 && s.startsWith("\"") && s.endsWith("\"") -> s.substring(1, s.length - 1)
                .replace("\\\"", "\"").replace("\\n", " ").replace("\\\\", "\\")
            else -> s
        }
    }

    private fun ts(ms: Long): String {
        val m = ms / 60000; val s = (ms % 60000) / 1000; val r = ms % 1000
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
        val diffs = mutableListOf<Double>()
        var from = 0
        for (l in lines) {
            val key = norm(l.text)
            if (key.isEmpty()) continue
            val k = (from until reference.size).firstOrNull { norm(reference[it].first) == key } ?: continue
            diffs += abs(l.startMs / 1000.0 - reference[k].second)
            from = k + 1
        }
        val withText = lines.count { norm(it.text).isNotEmpty() }
        if (diffs.size * 2 < withText || diffs.isEmpty()) return false
        diffs.sort()
        return diffs[diffs.size / 2] <= 1.0
    }

    /** Linhas de um LRC por linha: (texto, início em segundos). */
    fun lrcLineStarts(lrc: String): List<Pair<String, Double>> =
        LRC_LINE.scan(lrc).map {
            it.groupValues[3].replace(ANGLE_TAG, "").trim() to
                (it.groupValues[1].toInt() * 60 + it.groupValues[2].replace(':', '.').toDouble())
        }.filter { it.first.isNotEmpty() }.toList()
}
