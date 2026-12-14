package com.vidal.ttmldownloader.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.vidal.ttmldownloader.download.output.*
import com.vidal.ttmldownloader.download.processing.*
import com.vidal.ttmldownloader.download.sources.SourceCollector
import com.vidal.ttmldownloader.info.Instrumentals
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.lyrics.LrcInfo
import com.vidal.ttmldownloader.lyrics.LyricsMerge
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.TtmlInfo
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.net.HttpStatusException
import com.vidal.ttmldownloader.net.Lrclib
import com.vidal.ttmldownloader.scan.Scanner
import com.vidal.ttmldownloader.storage.ExportFolders
import com.vidal.ttmldownloader.storage.SafeWrite
import java.io.IOException

/** O trabalho de baixar as letras, uma música por vez. Roda numa thread do [DownloadService]. */
class Downloader(private val ctx: Context) {

    companion object {
        const val LRCLIB_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader)"
        /** User-Agent fixo do lrc.red: identificação do app e um endereço de exemplo, igual para todos. */
        const val LRCRED_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader; your_email@example.com)"
    }

    private val resolver = ctx.contentResolver
    private val options = Job.request.options
    private val destination = Job.request.destination
    private val album = destination == Destination.Album
    private val previewWrites = Job.previewWrites.takeIf { album }
    private val lrclib = if (options.lrclib) Lrclib(LRCLIB_UA) else null
    private val collector = SourceCollector(ctx, options) { t, state, text -> update(t, state, text) }
    private val writer = LyricsWriter(resolver)
    private val export by lazy {
        (destination as? Destination.Elsewhere)?.let { ExportFolders(ctx, it.tree, Job.tracksSnapshot()) }
    }

    /** Músicas cujas letras foram gravadas ou apagadas nesta rodada. */
    private val skipped = Job.skippedTracks.toMutableList()
    private val changed = mutableSetOf<Track>()

    private val existing = ExistingLyrics(resolver, collector, writer, changed) { t, state, text -> update(t, state, text) }

    fun run() {
        val list = Job.roundList()
        try {
            eachPausable(list) { t -> runSafely(t) { process(t) } }
        } finally {
            Job.skippedTracks = skipped
            collector.flush()
        }
        Job.current = null
        refreshCache()
    }

    /** A música foi interrompida pela pausa (não é um erro: ela é baixada de novo ao continuar). */
    private class Paused : RuntimeException("paused")

    /** A música foi interrompida pelo Stop (não é um erro: ela fica como estava). */
    private class Stopped : RuntimeException("stopped")




    /**
     * Passa por [list] uma música por vez, com pausa: se a pausa interromper uma música, os
     * temporários dela são apagados e, ao continuar ([Job.resume]), ela é feita de novo.
     */
    private fun eachPausable(list: List<Track>, work: (Track) -> Unit) {
        for (t in list) {
            while (true) {
                if (Job.stop) return
                waitWhilePaused()
                if (Job.stop) return
                Job.current = t
                progress()
                val finished = try { work(t); true } catch (e: Exception) {
                    // Stop no meio da música (de uma espera ou de uma conexão fechada): ela fica como estava
                    if (Job.stop && e !is LocalError) { Thread.interrupted(); cleanupTemp(t); update(t, State.PENDING, "Stopped"); return }
                    if (e is Paused || e is InterruptedException || Job.paused) false else throw e
                }
                Thread.interrupted() // limpa o aviso da pausa, se ele chegou depois da música terminar
                if (finished) break
                cleanupTemp(t)
                update(t, State.PENDING, "Paused")
            }
            Job.done++
            progress()
        }
    }

    /** Espera enquanto o download estiver pausado (ou até o Stop). */
    private fun waitWhilePaused() {
        if (!Job.paused) return
        progress()
        while (Job.paused && !Job.stop) {
            try { Thread.sleep(300) } catch (_: InterruptedException) { }
        }
        Thread.interrupted()
    }

    /** Apaga os temporários (.part) que uma música interrompida pode ter deixado na pasta. */
    private fun cleanupTemp(t: Track) {
        if (!album) return
        try { SafeWrite.cleanup(resolver, t.tree, t.dirId, listOf(t.base + ".ttml.part", t.base + ".lrc.part")) } catch (_: Exception) { }
    }

    private fun runSafely(t: Track, work: () -> Unit): Boolean {
        var attempt = 0
        while (true) {
            try { work(); return true } catch (e: HttpStatusException) {
                if (Job.stop) throw Stopped()
                if (Job.paused) throw Paused()
                Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Server error: ${e.message}"); return false
            } catch (e: IOException) {
                if (Job.stop) throw Stopped()
                if (Job.paused) throw Paused()
                if (++attempt > 3) { Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Network error: ${e.message}"); return false }
                update(t, State.WORKING, "No connection, waiting for the network…")
                waitForNetwork()
                Thread.sleep(2000L * attempt)
            } catch (e: Exception) {
                if (Job.stop && e !is LocalError) throw Stopped()
                if (Job.paused || e is InterruptedException) throw Paused()
                Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Error: ${e.message}"); return false
            }
        }
    }

    /**
     * "Fix censored words": para cada música, troca as palavras com asteriscos do .ttml e do .lrc
     * pela etapa final de descensura ([finalUncensor]), que mexe só no texto (os tempos não mudam).
     * Quando nenhuma fonte tem as palavras, a letra fica como está ("couldn't fix").
     */
    fun runFix() {
        val list = Job.roundList()
        // O Fix é pedido de propósito: usa o LRCLIB mesmo com o toggle dele desligado
        val lib = lrclib ?: Lrclib(LRCLIB_UA)
        eachPausable(list) { t -> runSafely(t) { existing.fix(t, lib) } }
        Job.current = null
        refreshCache()
    }

    /**
     * Atualiza a lista guardada pelo [Scanner] só nas pastas que mudaram (o app abre com a lista
     * guardada, sem procurar de novo) e guarda a data dos arquivos novos nas músicas, para o cache
     * de sincronia ([TrackInfoReader]) poder guardar o que o download já marcou.
     */
    private fun refreshCache() {
        if (changed.isEmpty()) return
        try {
            val mtimes = Scanner(ctx).refreshDirs(changed.map { it.tree to it.dirId })
            for (t in changed) {
                t.ttmlId?.let { id -> mtimes["${t.tree}|$id"]?.let { t.ttmlMtime = it } }
                t.lrcId?.let { id -> mtimes["${t.tree}|$id"]?.let { t.lrcMtime = it } }
            }
        } catch (_: Exception) { }
    }

    /** Espera até 2 minutos por uma conexão com internet. */
    private fun waitForNetwork() {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val until = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < until && !Job.stop) {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            ) return
            Thread.sleep(2000)
        }
    }

    private fun process(t: Track) {
        val target = try { export?.target(t) ?: t }
            catch (e: Exception) { throw LocalError("Cannot open destination: ${e.message}", e) }
        if (shouldSkip(destination, options.replace, target.hasLyrics)) {
            skipped.add(t)
            Job.skippedHasLyrics++
            update(t, State.HAS_LRC, "Skipped existing lyrics")
            return
        }
        val sources = collector.collect(t, lrclib)
        val primary = sources.lyrics.firstOrNull()
        if (primary == null) {
            when {
                destination != Destination.Clipboard && target.hasLyrics -> preserve(t, "no new lyrics found")
                sources.instrumental -> {
                    Job.updateCounts { it.instrumental++ }
                    if (album) Instrumentals.mark(ctx, t, true)
                    update(t, State.INSTRUMENTAL, "Instrumental on LRCLIB")
                }
                else -> {
                    Job.updateCounts { it.none++ }
                    update(t, State.NONE, "No lyrics found")
                }
            }
            return
        }
        val originals = if (options.smart && destination != Destination.Clipboard) existing.read(target, true) else emptyList()
        val local = if (options.smart && !album) originals + existing.read(t, false) else originals
        val before = primary.info?.sync ?: LrcInfo.of(primary.text).sync
        for ((name, text) in originals) {
            val old = LyricsTimeline.syncOf(LyricsTimeline.parseText(name, text))
            if (syncRank(before) < minOf(syncRank(old), requestedSync(options.sync)))
                return preserve(t, "the new lyrics have less sync")
        }
        val fixed = if (options.smart && censoredIn(primary.text, primary.info != null) > 0) {
            val other = sources.lyrics.drop(1).map { it.name to plainOf(it.file, it.text) }
            collector.finalUncensor(t, primary.text, primary.info != null,
                local.map { "existing lyrics" to plainOf(it.first, it.second) } + other, lrclib)
        } else null
        val result = prepareLyrics(options, sources, fixed, local)
        LyricsMerge.replacementRisk(result.text, result.ttml, originals)?.let { return preserve(t, it) }
        if (Job.stop || Job.paused) throw InterruptedException()
        if (destination == Destination.Clipboard) {
            copyLyrics(ctx, result.text)
        } else {
            writer.save(target, result, options.replace, previewWrites)
            if (album) changed += t else export?.saved(t, target)
        }
        if (!album) {
            val sync = if (result.ttml) target.ttmlFacts?.sync else target.lrcFacts?.sync
            Job.outputSync[t.key] = if (export != null && sync != null) sync
                else if (result.ttml) TtmlInfo.of(result.text).sync else LrcInfo.of(result.text).sync
        }
        if (fixed != null && fixed.replaced > 0) {
            Job.updateCounts { it.uncensored += fixed.replaced }
            Job.uncensoredTracks += t
            Job.uncensoredPairs += fixed.records
        }
        Job.updateCounts { if (result.ttml) it.ttml++ else it.lrc++ }
        val action = when (destination) {
            Destination.Album -> "Downloaded"
            Destination.Clipboard -> "Copied"
            is Destination.Elsewhere -> "Exported"
        }
        update(t, if (result.ttml) State.TTML else State.LRC, "$action from ${primary.name}${result.note}")
    }

    private fun requestedSync(value: String) = when (value) {
        "plain" -> 0
        "line" -> 1
        else -> 2
    }

    private fun preserve(t: Track, reason: String) {
        Job.updateCounts { it.kept++ }
        update(t, State.HAS_LRC, "Kept the existing lyrics ($reason)")
    }

    private fun update(t: Track, state: State, s: String): Boolean {
        // Ganhou letra: deixa de ser instrumental
        if (album && t.instrumental && (state == State.TTML || state == State.LRC)) Instrumentals.mark(ctx, t, false)
        return post(t, state, s)
    }

    private fun post(t: Track, state: State, s: String) = Job.main.post {
        t.state = state; t.status = s
        Job.notifyTrackChanged()
    }

    private fun progress() = Job.main.post {
        Job.notifyProgress()
        Job.onNotify?.invoke()
    }
}

internal class LocalError(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
