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
    fun applyLrc(lrc: String, source: String): Uncensor.Result {
        val doc = Lrc.parse(lrc)
        val result = Uncensor.fix(lrc, lrcWords(doc), source, lrc = true)
        if (result.text == lrc) return result
        // O texto novo pode coincidir com uma tradução ou parecer um prefixo de voz.
        val after = Lrc.parse(result.text)
        if (doc.entries.size == after.entries.size && doc.entries.indices.all { i ->
            val a = doc.entries[i]
            val b = after.entries[i]
            a.row == b.row && a.rawMs == b.rawMs && a.voice == b.voice &&
                a.isTranslation == b.isTranslation && a.translation == b.translation
        }) return result
        return Uncensor.Result(lrc, result.censored, 0, result.similarity, emptyList())
    }

    /**
     * Palavras do .lrc com posições editáveis. Uma palavra censurada partida por tempos (um tempo
     * por letra, "<00:40.50>*<00:40.59>*") é editável: a palavra nova fica num tempo só, o do
     * primeiro asterisco. Outra palavra partida por tempos entra no alinhamento, mas não é
     * editável. As traduções identificadas pelo leitor comum ficam de fora.
     */
    private fun lrcWords(doc: LrcDocument): List<Uncensor.Word> {
        val words = mutableListOf<Uncensor.Word>()
        for ((i, line) in doc.rows.withIndex()) {
            val start = doc.starts[i]
            val raw = line.trim()
            val bg = LyricsText.LRC_BG.find(raw)
            if (bg != null) {
                val inner = bg.groups[1]!!.range
                val base = start + line.indexOf(raw)
                words += regionWords(doc.source, base + inner.first, base + inner.last + 1)
                continue
            }
            val group = doc.byRow[i] ?: continue
            if (group.any { it.isTranslation }) continue
            val end = start + line.trimEnd().length
            words += regionWords(doc.source, end - group.first().body.length, end)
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
