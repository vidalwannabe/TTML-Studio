package com.vidal.ttmldownloader.lyrics

/**
 * Troca as palavras censuradas de um .lrc ("n****", "****") pelas palavras de outra letra, com o
 * mesmo alinhamento e as mesmas travas do [Uncensor] (TTML). Só o texto muda: os tempos de linha
 * (`[mm:ss.xx]`), de palavra (`<mm:ss.xx>`), as etiquetas (`[ar:]`, `[#:]`), as vozes (`v1:`, `D:`)
 * e as linhas `[bg: …]` ficam como estão. Não depende do Android.
 */
object UncensorLrc {

    /**
     * [source] é a outra letra (texto puro, LRC ou TTML já lido; os tempos são ignorados). Regras do
     * .lrc: qualquer palavra serve se tiver o tamanho e as letras visíveis da censurada; uma fonte
     * com outra palavra no lugar do palavrão (versão clean) é descartada inteira
     * ([Uncensor.Result.cleanSource]); num trecho curto, as palavras que faltavam entram junto.
     */
    fun applyLrc(lrc: String, source: String): Uncensor.Result = Uncensor.fix(lrc, lrcWords(lrc), source, lrc = true)

    /**
     * Palavras do .lrc com posições editáveis. Uma palavra censurada partida por tempos (um tempo
     * por letra, "<00:40.50>*<00:40.59>*") é editável: a palavra nova fica num tempo só, o do
     * primeiro asterisco. Outra palavra partida por tempos entra no alinhamento, mas não é
     * editável. Uma linha com os mesmos tempos da anterior é tradução e fica de fora.
     */
    private fun lrcWords(lrc: String): List<Uncensor.Word> {
        val words = mutableListOf<Uncensor.Word>()
        var prevStamps = ""
        var lineStart = 0
        while (lineStart <= lrc.length) {
            val nl = lrc.indexOf('\n', lineStart).let { if (it < 0) lrc.length else it }
            var lineEnd = nl
            if (lineEnd > lineStart && lrc[lineEnd - 1] == '\r') lineEnd--
            val line = lrc.substring(lineStart, lineEnd)
            val lead = line.length - line.trimStart().length
            val trimmed = line.trim()
            val bg = LyricsText.LRC_BG.find(trimmed)
            when {
                trimmed.isEmpty() -> Unit
                bg != null -> {
                    val inner = bg.groups[1]!!.range
                    words += regionWords(lrc, lineStart + lead + inner.first, lineStart + lead + inner.last + 1)
                }
                LyricsText.LRC_HEADER.matches(trimmed) -> Unit
                else -> {
                    // Tempos no começo da linha
                    var pos = lead
                    while (true) {
                        val m = LyricsText.LRC_STAMP.find(line, pos) ?: break
                        if (m.range.first != pos) break
                        pos = m.range.last + 1
                        while (pos < line.length && line[pos].isWhitespace()) pos++
                    }
                    val stamps = line.substring(lead, pos).trim()
                    if (stamps.isNotEmpty() && stamps == prevStamps) {
                        // Tradução: mesmos tempos da linha anterior
                    } else {
                        if (stamps.isNotEmpty()) prevStamps = stamps
                        LyricsText.LRC_VOICE.find(line.substring(pos))?.let { pos += it.range.last + 1 }
                        words += regionWords(lrc, lineStart + pos, lineEnd)
                    }
                }
            }
            lineStart = nl + 1
        }
        return words
    }

    /** Palavras de [text] entre [from] e [to], pulando as marcas `[…]` e `<…>`. */
    private fun regionWords(text: String, from: Int, to: Int): List<Uncensor.Word> {
        val out = mutableListOf<Uncensor.Word>()
        val tok = StringBuilder()
        var tokStart = -1
        var tokEnd = -1
        var crossed = false
        val segments = mutableListOf<IntArray>() // pedaços da palavra entre os tempos
        var segStart = -1
        fun closeSegment() {
            if (segStart >= 0) segments += intArrayOf(segStart, tokEnd)
            segStart = -1
        }
        fun flush() {
            closeSegment()
            if (tok.isNotEmpty()) {
                val word = tok.toString()
                out += when {
                    !crossed -> Uncensor.Word(word, tokStart, tokEnd)
                    Censor.TOKEN.containsMatchIn(word) -> Uncensor.Word(word, tokStart, tokEnd, segments.toList())
                    else -> Uncensor.Word(word, -1, -1)
                }
            }
            tok.setLength(0); tokStart = -1; tokEnd = -1; crossed = false
            segments.clear()
        }
        var i = from
        while (i < to) {
            val c = text[i]
            val close = when (c) { '[' -> ']'; '<' -> '>'; else -> null }
            if (close != null) {
                val j = text.indexOf(close, i + 1)
                if (j in (i + 1) until to) {
                    // Uma marca no meio de uma palavra (sem espaço dos dois lados) a deixa não editável
                    if (tok.isNotEmpty() && j + 1 < to && !text[j + 1].isWhitespace()) { crossed = true; closeSegment() }
                    else flush()
                    i = j + 1
                    continue
                }
            }
            if (c.isWhitespace()) {
                flush()
            } else {
                if (tok.isEmpty()) tokStart = i
                if (segStart < 0) segStart = i
                tok.append(c)
                tokEnd = i + 1
            }
            i++
        }
        flush()
        return out
    }
}
