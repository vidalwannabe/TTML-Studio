package com.vidal.ttmldownloader.download.processing

import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.sources.SourceCollector
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.model.*
import com.vidal.ttmldownloader.net.Lrclib

/** Resultado da descensura de uma letra: o texto, quantas palavras foram trocadas de quantas censuradas e os pares. */
internal class Fixed(val text: String, val replaced: Int, val censored: Int, val records: List<WordFixRecord>, val onLrclib: Boolean)

/**
 * Etapa final de descensura: troca os asteriscos de [text]
 * (TTML ou .lrc, conforme [isTtml]) com estas fontes, em ordem, até não sobrar nenhum:
 * 1. [sources] (nome da fonte e texto): as letras atuais da música e a baixada na rodada;
 * 2. LRCLIB ([lib]): a letra achada e as outras versões do /api/search. Null com o toggle desligado.
 * [strictNet]: um erro de rede do LRCLIB sobe (no Fix); senão, o LRCLIB é opcional.
 */
internal fun SourceCollector.finalUncensor(
    t: Track,
    text: String,
    isTtml: Boolean,
    sources: List<Pair<String, String>>,
    lib: Lrclib?,
    strictNet: Boolean = false,
): Fixed {
    fun run(cur: String, src: String) = if (isTtml) Uncensor.apply(cur, src) else UncensorLrc.applyLrc(cur, src)
    val censored = if (censoredIn(text, isTtml) == 0) 0 else try { run(text, "").censored } catch (_: Exception) { 0 }
    if (censored == 0) return Fixed(text, 0, 0, emptyList(), false)
    var cur = text
    var replaced = 0
    var onLrclib = false
    val records = mutableListOf<WordFixRecord>()
    fun done() = replaced >= censored
    fun step(src: String, name: String) {
        if (src.isBlank() || done()) return
        val r = try { run(cur, src) } catch (_: Exception) { return }
        if (r.replaced <= 0) return
        records += r.pairs.map { WordFixRecord(it.first, it.second, name) }
        cur = r.text
        replaced += r.replaced
    }
    for ((name, src) in sources) step(src, name)
    if (lib != null && !done()) {
        val m = meta(t)
        if (!m.title.isNullOrBlank() && !m.artist.isNullOrBlank()) {
            val found = if (strictNet) lookup(t, lib) else optionalLrclib { lookup(t, lib) }
            val primary = (found as? Lrclib.Outcome.Found)?.lyrics?.let { it.plain ?: it.text }
            if (primary != null) { onLrclib = true; step(primary, "LRCLIB") }
            if (!done()) {
                // A 1ª versão do LRCLIB não trocou tudo (ex.: edição Clean): tenta as outras do /api/search
                val alts = (if (strictNet) lib.searchUncensorSources(m.title, m.artist, m.album, m.durationSec, alreadyTried = primary)
                    else optionalLrclib { lib.searchUncensorSources(m.title, m.artist, m.album, m.durationSec, alreadyTried = primary) }) ?: emptyList()
                if (alts.isNotEmpty()) onLrclib = true
                for (src in alts) { step(src, "LRCLIB"); if (done()) break }
            }
        }
    }
    return Fixed(cur, replaced, censored, records, onLrclib)
}

/** Quantas palavras censuradas a letra tem (no .lrc, também com um tempo por letra). */
internal fun censoredIn(text: String, isTtml: Boolean) = if (isTtml) Censor.count(text) else Censor.countLrc(text)

/** Texto de uma letra (sem tempos, com os vocais de fundo), para servir de fonte à descensura. */
internal fun plainOf(name: String, text: String): String = try {
    LyricsTimeline.parseText(name, text).filter { it.text.isNotBlank() }
        .joinToString("\n") { if (it.bgText.isBlank()) it.text else "${it.text} ${it.bgText}" }
} catch (_: Exception) { text }

private inline fun <T> optionalLrclib(block: () -> T): T? = try {
    block()
} catch (e: Exception) {
    if (Job.stop || Job.paused || e is InterruptedException) throw e
    null
}
