package com.vidal.ttmldownloader

/**
 * As regras que decidem entre o TTML do lrc.red, a letra do LRCLIB e o .lrc que a música já tem.
 * Não depende do Android, então dá para testar no computador (veja `tools/pc-tests`).
 *
 * 1. TTML com tempo por palavra: grava o TTML.
 * 2. TTML sem tempo: quem tiver ao menos sincronia por linha ganha (o .lrc que já existe ou o LRCLIB).
 * 3. TTML por linha e LRCLIB com tempo por palavra (conferido): grava o .lrc por palavra do LRCLIB.
 * 4. Os dois por linha: grava o TTML (o lrc.red é a fonte principal).
 * 5. A música já tem um .lrc por palavra: o TTML só entra se tiver mais vozes; senão, fica o .lrc.
 */
object Decision {

    sealed class Choice {
        /** Gravar o TTML. [how] vai na mensagem da música. */
        class Ttml(val how: String) : Choice()
        /** Gravar este .lrc do LRCLIB. */
        class Lrc(val text: String, val how: String) : Choice()
        /** Não gravar nada e manter o .lrc que já existe. */
        class Keep(val why: String) : Choice()
    }

    /** Regra 5: o .lrc por palavra fica, a menos que o TTML traga mais vozes (e pelo menos 2). */
    fun keepWordLrc(info: TtmlInfo, old: LrcInfo?): Boolean =
        old?.sync == Sync.WORD && !(info.voiceScore > old.voiceScore && info.voiceScore >= 2)

    /** O LRCLIB só é consultado quando ajuda: TTML sem tempo por palavra ou com asteriscos. */
    fun needsLrclib(info: TtmlInfo): Boolean = info.sync != Sync.WORD || info.censored > 0

    /**
     * Regras 1 a 4. [old] é o .lrc que a música já tem (null se não tem ou no "Download and replace").
     * [canWriteLrc]: pode gravar um .lrc (não existe nenhum, ou o "Download and replace" está ligado).
     * [label] e [note] completam a mensagem (o que a conversão fez, quantos asteriscos foram trocados).
     */
    fun choose(info: TtmlInfo, old: LrcInfo?, canWriteLrc: Boolean, lib: Lrclib.Lyrics?, title: String?, label: String, note: String): Choice =
        when (info.sync) {
            Sync.WORD -> Choice.Ttml(label + note)
            Sync.NONE -> when {
                old != null && old.sync != Sync.NONE -> Choice.Keep("The TTML has no timing; kept the synced LRC")
                lib != null && lib.synced && canWriteLrc -> {
                    val (lrc, word) = bestLrc(lib, WordLrc.lrcLineStarts(lib.text), title)
                    Choice.Lrc(lrc, if (word) "word-synced, the TTML had no timing" else "line-synced, the TTML had no timing")
                }
                else -> Choice.Ttml("no timing anywhere, saved the text$note")
            }
            Sync.LINE -> {
                val words = lib?.takeIf { it.hasWordSync && canWriteLrc }?.lyricsfile?.let { WordLrc.parse(it) }
                if (words != null && WordLrc.agrees(words, info.lineStarts)) {
                    Choice.Lrc(WordLrc.toLrc(words, title, null), "word-synced, better than the line-synced TTML")
                } else {
                    Choice.Ttml("$label, line-synced$note")
                }
            }
        }

    /**
     * O melhor .lrc do LRCLIB: por palavra, se os tempos baterem com a referência; senão, por linha.
     * Devolve o texto e se é por palavra.
     */
    fun bestLrc(lib: Lrclib.Lyrics, reference: List<Pair<String, Double>>, title: String?): Pair<String, Boolean> {
        val words = lib.takeIf { it.hasWordSync }?.lyricsfile?.let { WordLrc.parse(it) }
        if (words != null && WordLrc.agrees(words, reference)) return WordLrc.toLrc(words, title, null) to true
        return lib.text to false
    }
}
