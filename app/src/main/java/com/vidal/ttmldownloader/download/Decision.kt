package com.vidal.ttmldownloader.download

import com.vidal.ttmldownloader.lyrics.LrcInfo
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.lyrics.TtmlInfo
import com.vidal.ttmldownloader.lyrics.WordLrc
import com.vidal.ttmldownloader.net.Lrclib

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
        /**
         * Gravar o TTML. [how] completa a mensagem da música (por exemplo, quantos asteriscos foram
         * trocados), ou fica vazio. A sincronia não entra: a etiqueta da lista já mostra.
         */
        class Ttml(val how: String) : Choice()
        /** Gravar este .lrc do LRCLIB. */
        class Lrc(val text: String, val how: String) : Choice()
        /** Não gravar nada e manter o .lrc que já existe. */
        class Keep(val why: String) : Choice()
    }

    /** Regra 5: o .lrc por palavra fica, a menos que o TTML também seja por palavra e traga mais vozes (e pelo menos 2). */
    fun keepWordLrc(info: TtmlInfo, old: LrcInfo?): Boolean =
        old?.sync == Sync.WORD && !(info.sync == Sync.WORD && info.voiceScore > old.voiceScore && info.voiceScore >= 2)

    /**
     * Na escolha da letra, o LRCLIB só é consultado quando ajuda: TTML sem tempo por palavra. Os
     * asteriscos ficam para a etapa final de descensura do download, que faz a própria busca.
     */
    fun needsLrclib(info: TtmlInfo): Boolean = info.sync != Sync.WORD

    /**
     * Regras 1 a 4. [old] é o .lrc que a música já tem (null se não tem ou no "Download and replace").
     * [canWriteLrc]: pode gravar um .lrc (não existe nenhum, ou o "Download and replace" está ligado).
     * [note] completa a mensagem (quantos asteriscos foram trocados), ou fica vazio.
     */
    fun choose(
        info: TtmlInfo,
        old: LrcInfo?,
        canWriteLrc: Boolean,
        lib: Lrclib.Lyrics?,
        title: String?,
        note: String,
        sourceLabel: String = "lrc.red",
    ): Choice =
        when (info.sync) {
            Sync.WORD -> Choice.Ttml(note)
            Sync.NONE -> when {
                old != null && old.sync != Sync.NONE -> Choice.Keep("Kept the existing LRC (the TTML has no timing)")
                lib != null && lib.synced && canWriteLrc -> {
                    Choice.Lrc(bestLrc(lib, WordLrc.lrcLineStarts(lib.text), title).first, "the $sourceLabel TTML had no timing")
                }
                else -> Choice.Ttml(note)
            }
            Sync.LINE -> {
                val words = lib?.takeIf { it.hasWordSync && canWriteLrc }?.lyricsfile?.let { WordLrc.parse(it) }
                if (words != null && WordLrc.agrees(words, info.lineStarts)) {
                    Choice.Lrc(WordLrc.toLrc(words, title, null), "more precise timing than the $sourceLabel TTML")
                } else {
                    Choice.Ttml(note)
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
