package com.vidal.ttmldownloader.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.DocumentsContract
import com.vidal.ttmldownloader.info.Instrumentals
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.lyrics.AppMark
import com.vidal.ttmldownloader.lyrics.Censor
import com.vidal.ttmldownloader.lyrics.LrcInfo
import com.vidal.ttmldownloader.lyrics.LyricsConvert
import com.vidal.ttmldownloader.lyrics.LyricsMerge
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.lyrics.TtmlInfo
import com.vidal.ttmldownloader.lyrics.TtmlStandard
import com.vidal.ttmldownloader.lyrics.Uncensor
import com.vidal.ttmldownloader.lyrics.WordLrc
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.net.AppleIdCache
import com.vidal.ttmldownloader.net.HttpStatusException
import com.vidal.ttmldownloader.net.ItunesSearch
import com.vidal.ttmldownloader.net.LrcRedSearch
import com.vidal.ttmldownloader.net.Lrclib
import com.vidal.ttmldownloader.net.Net
import com.vidal.ttmldownloader.net.ZarzLyrics
import com.vidal.ttmldownloader.scan.Scanner
import com.vidal.ttmldownloader.scan.Tags
import com.vidal.ttmldownloader.util.SafeWrite
import java.io.IOException
import kotlin.math.abs

/** O trabalho de baixar as letras, uma música por vez. Roda numa thread do [DownloadService]. */
class Downloader(private val ctx: Context) {

    companion object {
        /** Pasta de backup das letras substituídas ("Backup instead of replacing"), ao lado delas. */
        const val BACKUP_DIR = "old_lyrics"
        const val SYNC_PREF = "syncPref"
        const val TYPE_PREF = "lyricsType"
        const val LRCLIB_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader)"
        /** User-Agent fixo do lrc.red: identificação do app e um endereço de exemplo, igual para todos. */
        const val LRCRED_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader; your_email@example.com)"
    }

    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val resolver = ctx.contentResolver
    /** Toggle "lrc.red" em Settings. */
    private val useLrcRed = prefs.getBoolean("lrcred", true)
    /** Toggle "Apple Music (Zarz)" em Settings. */
    private val useZarz = prefs.getBoolean("zarz", true)
    private val ua = LRCRED_UA
    /**
     * Modo da rodada:
     * - [DownloadMode.SMART]: baixa só letras faltando, descensurando com LRCLIB.
     * - [DownloadMode.SMART_REPLACE]: substitui sem downgrade de sincronia/vozes, descensura e faz merge da letra atual.
     * - [DownloadMode.CLEAN]: substitui com a letra crua da fonte, sem scripts de correção além de Standard/Apple Music.
     */
    private val mode = Job.mode
    private val clean = mode == DownloadMode.CLEAN
    private val smart = !clean
    private val force = mode == DownloadMode.SMART_REPLACE || mode == DownloadMode.CLEAN || Job.forceReplace || prefs.getBoolean("force", false)
    /**
     * "Backup instead of replacing" (só com [force]): antes de gravar a letra nova, as letras antigas
     * da música (.ttml e .lrc) vão para a pasta "old_lyrics" ao lado delas, em vez de serem apagadas.
     */
    private val backup = force && prefs.getBoolean("backup", false)
    /** Pasta old_lyrics já achada ou criada, por pasta de música (chave = pasta mãe + id). */
    private val backupDirs = mutableMapOf<String, String>()
    /** Sync preference (Settings › Downloads): "word" (padrão), "line" ou "plain". */
    private val syncPref = prefs.getString(SYNC_PREF, "word") ?: "word"
    /** Lyrics type (Settings › Downloads): "both" (padrão), "ttml" ou "lrc". */
    private val typePref = prefs.getString(TYPE_PREF, "both") ?: "both"
    /** Grava o TTML no formato do Apple Music (tempos absolutos), que o Symfonium entende. */
    private val apple = prefs.getBoolean("apple", false)
    // O LRCLIB pede só a identificação do app (nome, versão e endereço do projeto).
    private val lrclib = if (prefs.getBoolean("lrclib", true)) Lrclib(LRCLIB_UA) else null
    private val appleIds = AppleIdCache(ctx)
    private val itunes = ItunesSearch(LRCLIB_UA)
    private val zarz = ZarzLyrics(LRCLIB_UA)
    private var albumQueueCounts: Map<String, Int> = emptyMap()
    private val checkedAlbumKeys = mutableSetOf<String>()
    private val roundAlbumTracks = mutableMapOf<String, List<ItunesSearch.ItunesTrack>>()
    private var last = 0L
    /** Músicas cujas letras foram gravadas ou apagadas nesta rodada. */
    private val changed = mutableSetOf<Track>()

    fun run() {
        val list = Job.roundList()
        albumQueueCounts = list.groupingBy { it.albumKey }.eachCount()
        try {
            eachPausable(list) { processWithRetry(it) }
        } finally {
            appleIds.flush()
        }
        Job.current = null
        refreshCache()
    }

    /** A música foi interrompida pela pausa (não é um erro: ela é baixada de novo ao continuar). */
    private class Paused : RuntimeException("paused")

    /** A música foi interrompida pelo Stop (não é um erro: ela fica como estava). */
    private class Stopped : RuntimeException("stopped")

    /** Erro ao ler ou gravar um arquivo do aparelho (não é queda de rede: não espera a rede nem tenta de novo). */
    private class LocalError(message: String, cause: Throwable) : RuntimeException(message, cause)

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
        try { SafeWrite.cleanup(resolver, t.tree, t.dirId, listOf(t.base + ".ttml.part", t.base + ".lrc.part")) } catch (_: Exception) { }
    }

    /**
     * "Fix censored words": para cada música (só .ttml), busca a letra no LRCLIB e troca as
     * palavras com asteriscos pelo [Uncensor], que mexe só no texto (os tempos não mudam, no
     * formato Apple ou no padrão). Quando o LRCLIB não tem a música, ou a letra dele também está
     * censurada, a letra fica como está ("couldn't fix").
     */
    fun runFix() {
        val list = Job.roundList()
        // O Fix é pedido de propósito: usa o LRCLIB mesmo com o toggle dele desligado
        val lib = lrclib ?: Lrclib(LRCLIB_UA)
        eachPausable(list) { t ->
            var attempt = 0
            while (true) {
                try { fix(t, lib); break } catch (e: HttpStatusException) {
                    if (Job.stop) throw Stopped()
                    if (Job.paused) throw Paused()
                    Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Server error: ${e.message}"); break
                } catch (e: IOException) {
                    if (Job.stop) throw Stopped()
                    if (Job.paused) throw Paused()
                    if (Job.stop || ++attempt > 3) { Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Network error: ${e.message}"); break }
                    update(t, State.WORKING, "No connection, waiting for the network…")
                    waitForNetwork()
                    Thread.sleep(2000L * attempt)
                } catch (e: Exception) {
                    if (Job.stop && e !is LocalError) throw Stopped()
                    if (Job.paused || e is InterruptedException) throw Paused()
                    Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Error: ${e.message}"); break
                }
            }
        }
        Job.current = null
        refreshCache()
    }

    private fun fix(t: Track, lib: Lrclib) {
        val id = t.ttmlId ?: run { Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no TTML lyrics"); return }
        val text = readDecoded(t, id) ?: error("can't read the TTML file")
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) {
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no title or artist in tags to search LRCLIB"); return
        }
        update(t, State.WORKING, "Checking LRCLIB…")
        val found = (lib.find(m.title, m.artist, m.album, m.durationSec) as? Lrclib.Outcome.Found)?.lyrics
        val primary = found?.let { it.plain ?: it.text }
        var anyOnLrclib = primary != null
        var cur = text
        var totalReplaced = 0
        var initialCensored = 0
        val allPairs = mutableListOf<Pair<String, String>>()
        if (primary != null) {
            val r = Uncensor.apply(cur, primary)
            initialCensored = r.censored
            if (r.replaced > 0) { cur = r.text; totalReplaced += r.replaced; allPairs += r.pairs }
        }
        // Se a 1ª versão do LRCLIB não descensurou tudo (ex.: edição Clean), tenta outras versões do /api/search
        if (primary == null || totalReplaced < initialCensored) {
            val alts = lib.searchUncensorSources(m.title, m.artist, m.album, m.durationSec, alreadyTried = primary)
            if (alts.isNotEmpty()) anyOnLrclib = true
            for (src in alts) {
                val r = Uncensor.apply(cur, src)
                if (initialCensored == 0) initialCensored = r.censored
                if (r.replaced > 0) {
                    cur = r.text; totalReplaced += r.replaced; allPairs += r.pairs
                    if (totalReplaced >= initialCensored) break
                }
            }
        }
        if (totalReplaced == 0) {
            val msg = if (!anyOnLrclib) "Couldn't fix: not on LRCLIB" else "Couldn't fix: LRCLIB has no matching uncensored words"
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, msg); return
        }
        val oldTtmlName = t.ttmlFile
        val prevAltTtmlId = t.ttmlId.takeIf { t.ttmlName != null }
        val backed = backupOld(t, includeLrc = false)
        val newId = try {
            writeSafely(t, t.base + ".ttml", cur.toByteArray(Charsets.UTF_8), t.ttmlId.takeIf { t.ttmlName == null })
        } catch (e: Exception) {
            restoreBackup(t, backed)
            throw e
        }
        t.ttmlId = newId
        if (backed.none { it.isTtml }) deleteOld(t, prevAltTtmlId, oldTtmlName)
        t.ttmlFacts = TrackInfoReader.ttmlFacts(cur)
        changed += t
        Job.updateCounts {
            it.fixed++
            it.uncensored += totalReplaced
        }
        Job.uncensoredTracks += t
        Job.uncensoredPairs += allPairs.map { WordFixRecord(it.first, it.second, "LRCLIB") }
        update(t, State.TTML, "Fixed $totalReplaced of $initialCensored censored words with LRCLIB")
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

    /**
     * Se a rede falhar (sem internet, troca de Wi-Fi para dados, DNS fora do ar), espera a conexão
     * voltar e tenta a mesma música de novo, até 3 vezes, em vez de marcar erro na hora.
     */
    private fun processWithRetry(t: Track) {
        var attempt = 0
        while (true) {
            try {
                process(t)
                return
            } catch (e: HttpStatusException) {
                if (Job.stop) throw Stopped()
                if (Job.paused) throw Paused()
                Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Server error: ${e.message}")
                return
            } catch (e: IOException) {
                if (Job.stop) throw Stopped()
                if (Job.paused) throw Paused()
                if (++attempt > 3) {
                    Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Network error: ${e.message}")
                    return
                }
                update(t, State.WORKING, "No connection, waiting for the network…")
                waitForNetwork()
                Thread.sleep(2000L * attempt)
            } catch (e: Exception) {
                if (Job.stop && e !is LocalError) throw Stopped()
                if (Job.paused || e is InterruptedException) throw Paused()
                Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Error: ${e.message}")
                return
            }
        }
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

    /** No máximo 1 pedido por segundo ao lrc.red (TTML e busca). */
    private fun paceLrcRed() {
        val wait = 1050 - (System.currentTimeMillis() - last)
        if (wait > 0) Thread.sleep(wait)
        last = System.currentTimeMillis()
    }

    private val lrcRedSearch = LrcRedSearch(ua) { paceLrcRed() }

    /**
     * ISRC que o lrc.red usa para esta música, achado pela busca por título e artista
     * (com a duração conferida). Null se não achar ou se faltar título, artista ou duração.
     */
    private fun searchLrcRed(t: Track): String? {
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) return null
        update(t, State.WORKING, "Searching lrc.red by title…")
        return lrcRedSearch.find(m.title, m.artist, m.durationSec)
    }

    private fun syncRank(s: Sync) = when (s) {
        Sync.WORD -> 2
        Sync.LINE -> 1
        else -> 0
    }

    private inline fun <T> optionalZarz(allowNetworkFail: Boolean = true, block: () -> T): T? = try {
        block()
    } catch (e: HttpStatusException) {
        if (Job.stop) throw Stopped()
        if (Job.paused) throw Paused()
        if (!allowNetworkFail) throw e
        null
    } catch (e: IOException) {
        if (Job.stop) throw Stopped()
        if (Job.paused) throw Paused()
        if (!allowNetworkFail) throw e
        null
    } catch (e: Exception) {
        if (Job.stop && e !is LocalError) throw Stopped()
        if (Job.paused || e is InterruptedException) throw Paused()
        if (e is LocalError) throw e
        null
    }

    /**
     * Obtém o `trackId` do Apple Music para [t] sob demanda:
     * 1. Cache persistente do app (`apple_music_ids.tsv`);
     * 2. Lista de faixas já buscada para o mesmo álbum nesta rodada;
     * 3. Se houver 2+ faixas do álbum na fila, busca o `collectionId` e grava os IDs de todas as faixas casadas;
     * 4. Busca isolada pela música (ou quando a faixa não bateu na edição do álbum).
     */
    private fun resolveAppleTrackId(t: Track, m: Meta): Long? {
        appleIds.get(t.key)?.let { return it }
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank() || m.durationSec == null) return null

        roundAlbumTracks[t.albumKey]?.let { alb ->
            ItunesSearch.pickTrack(alb, m.title, m.artist, m.album, m.durationSec)?.let { hit ->
                appleIds.put(t.key, hit.trackId)
                appleIds.flush()
                return hit.trackId
            }
        }

        fun cacheAlbumSiblings(albTracks: List<ItunesSearch.ItunesTrack>) {
            if (albTracks.isEmpty()) return
            roundAlbumTracks[t.albumKey] = albTracks
            val locals = Job.tracksSnapshot().filter { it.albumKey == t.albumKey }
            for (sib in locals) {
                if (appleIds.get(sib.key) != null) continue
                val sibTitle: String
                val sibArtist: String
                val sibAlbum: String?
                val sibDur: Double?
                if (sib.key == t.key) {
                    sibTitle = m.title
                    sibArtist = m.artist
                    sibAlbum = m.album
                    sibDur = m.durationSec
                } else {
                    val sm = sib.media ?: continue
                    sibTitle = sm.title?.takeIf { it.isNotBlank() } ?: continue
                    sibArtist = (sm.artist ?: sm.albumArtist)?.takeIf { it.isNotBlank() } ?: continue
                    sibAlbum = sm.album
                    sibDur = sm.durationMs?.takeIf { it > 0L }?.let { it / 1000.0 } ?: continue
                }
                ItunesSearch.pickTrack(albTracks, sibTitle, sibArtist, sibAlbum, sibDur)?.let { hit ->
                    appleIds.put(sib.key, hit.trackId)
                }
            }
            appleIds.flush()
        }

        val inAlbumBatch = (albumQueueCounts[t.albumKey] ?: 1) >= 2
        if (inAlbumBatch && t.albumKey !in checkedAlbumKeys) {
            val albName = m.album?.takeIf { it.isNotBlank() }
            if (albName != null) {
                val localCount = Job.tracksSnapshot().count { it.albumKey == t.albumKey }
                update(t, State.WORKING, "Searching Apple Music album…")
                val albTracks = itunes.searchAlbumTracks(m.artist, albName, localCount.takeIf { it > 0 })
                checkedAlbumKeys += t.albumKey
                cacheAlbumSiblings(albTracks)
                appleIds.get(t.key)?.let { return it }
            }
        }

        update(t, State.WORKING, "Searching Apple Music…")
        val hit = itunes.searchTrack(m.title, m.artist, m.album, m.durationSec) ?: return null
        appleIds.put(t.key, hit.trackId)
        if (inAlbumBatch && hit.collectionId != null && roundAlbumTracks[t.albumKey].isNullOrEmpty()) {
            val albTracks = runCatching { itunes.lookupAlbumTracks(hit.collectionId) }.getOrDefault(emptyList())
            cacheAlbumSiblings(albTracks)
        } else {
            appleIds.flush()
        }
        return hit.trackId
    }

    private fun fromZarz(t: Track, syllableOnly: Boolean): ByteArray? {
        val m = meta(t)
        val trackId = resolveAppleTrackId(t, m) ?: return null
        update(t, State.WORKING, "Downloading from Apple Music (Zarz)…")
        val res = zarz.fetch(trackId, syllableOnly = syllableOnly) ?: return null
        if (m.durationSec != null && res.durationSec != null && abs(res.durationSec - m.durationSec) > 3.0) {
            return null
        }
        return res.ttml
    }

    private fun process(t: Track) {
        if (!useLrcRed && !useZarz) { fallback(t, "LRCLIB only (lrc.red and Apple Music (Zarz) are off)"); return }

        var lrcRedMissReason = "Not on lrc.red"
        var via = ""
        var body = ByteArray(0)

        if (useLrcRed) {
            val tagIsrc = t.isrc ?: try {
                Tags.isrc(t.name, resolver.openInputStream(doc(t, t.docId)) ?: throw java.io.FileNotFoundException(t.name)) { n -> tail(doc(t, t.docId), n) }
            } catch (e: IOException) {
                // Música movida ou pasta sem permissão: erro do arquivo, não da rede
                throw LocalError("Couldn't read the song file (${e.message})", e)
            }
            t.isrc = tagIsrc
            if (tagIsrc == null) {
                // Sem ISRC nas tags: tenta achar a música no lrc.red pelo título e pelo artista
                val found = searchLrcRed(t)
                if (found == null) {
                    lrcRedMissReason = "No ISRC in tags"
                } else {
                    update(t, State.WORKING, "Downloading from lrc.red…")
                    paceLrcRed()
                    body = fromLrcRed(t, found) ?: return
                    via = ", found by title (no ISRC in tags)"
                }
            } else {
                update(t, State.WORKING, "Downloading from lrc.red…")
                paceLrcRed()
                body = fromLrcRed(t, tagIsrc) ?: return
                if (body.isEmpty()) {
                    // O ISRC das tags não está no lrc.red: a música pode estar lá com outro ISRC
                    val found = searchLrcRed(t)
                    if (found != null && found != tagIsrc) {
                        update(t, State.WORKING, "Downloading from lrc.red…")
                        paceLrcRed()
                        body = fromLrcRed(t, found) ?: return
                        via = ", found by title (lrc.red uses another ISRC)"
                    }
                }
            }
        }

        if (body.isNotEmpty()) {
            val std = try {
                TtmlStandard.prepare(body, apple)
            } catch (e: Exception) {
                Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Not saved: ${e.message}"); return
            }
            val info = TtmlInfo.of(String(std.data, Charsets.UTF_8))
            if (useZarz && info.sync != Sync.WORD && (clean || syncPref == "word" || (syncPref == "line" && info.sync == Sync.NONE))) {
                val zarzBody = optionalZarz(allowNetworkFail = true) { fromZarz(t, syllableOnly = info.sync == Sync.LINE) }
                if (zarzBody != null) {
                    val zStd = runCatching { TtmlStandard.prepare(zarzBody, apple) }.getOrNull()
                    if (zStd != null) {
                        val zInfo = TtmlInfo.of(String(zStd.data, Charsets.UTF_8))
                        if (syncRank(zInfo.sync) > syncRank(info.sync)) {
                            decide(t, zarzBody, via = "", sourceName = "Apple Music (Zarz)")
                            return
                        }
                    }
                }
            }
            decide(t, body, via = via, sourceName = "lrc.red")
            return
        }

        if (useZarz) {
            val zarzBody = optionalZarz(allowNetworkFail = lrclib != null) { fromZarz(t, syllableOnly = false) }
            if (zarzBody != null) {
                decide(t, zarzBody, via = "", sourceName = "Apple Music (Zarz)")
                return
            }
        }

        val reason = when {
            !useLrcRed -> "Not on Apple Music (Zarz)"
            !useZarz -> lrcRedMissReason
            lrcRedMissReason == "No ISRC in tags" -> "No ISRC in tags; not on Apple Music (Zarz)"
            else -> "Not on lrc.red or Apple Music (Zarz)"
        }
        fallback(t, reason)
    }

    /**
     * Baixa o TTML do lrc.red. Devolve os bytes, um array vazio se o lrc.red não tem a letra (404)
     * ou null se deu erro (já marcado na música). Erros de rede sobem como IOException.
     */
    private fun fromLrcRed(t: Track, isrc: String): ByteArray? {
        var tries = 0
        while (true) {
            val con = Net.open("https://lrc.red/s/$isrc.ttml")
            con.setRequestProperty("User-Agent", ua)
            con.connectTimeout = 30000; con.readTimeout = 60000
            try {
                when (val code = con.responseCode) {
                    200 -> {
                        val body = con.inputStream.use { it.readBytes() }
                        // A tag <tt pode vir depois de um comentário ou cabeçalho longo
                        if (!String(body, 0, minOf(body.size, 65536), Charsets.UTF_8).contains("<tt")) {
                            Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Invalid response from lrc.red"); return null
                        }
                        return body
                    }
                    404 -> return ByteArray(0)
                    429 -> {
                        if (++tries > 3) { Job.updateCounts { it.errors++ }; update(t, State.ERROR, "lrc.red rate limit"); return null }
                        update(t, State.WORKING, "lrc.red rate limit, waiting 60 s…"); Thread.sleep(60000)
                    }
                    else -> { Job.updateCounts { it.errors++ }; update(t, State.ERROR, "HTTP error $code from lrc.red"); return null }
                }
            } finally {
                Net.release(con)
            }
        }
    }

    /**
     * Decide entre o TTML do lrc.red, a letra do LRCLIB e o .lrc que a música já tem:
     * 1. TTML com tempo por palavra: grava o TTML.
     * 2. TTML sem tempo: quem tiver ao menos sincronia por linha ganha (LRCLIB ou o .lrc que já existe).
     * 3. TTML por linha e LRCLIB com tempo por palavra (conferido): grava o .lrc por palavra do LRCLIB.
     * 4. Os dois por linha: grava o TTML (o lrc.red é a fonte principal).
     * 5. A música já tem um .lrc por palavra: o TTML só entra se tiver mais vozes; senão, fica o .lrc.
     * Com asteriscos no TTML, troca as palavras censuradas pelas do LRCLIB, quando batem.
     * O .lrc que já existe nunca é apagado nem trocado, a não ser no "Download and replace".
     */
    private fun decide(t: Track, body: ByteArray, via: String = "", sourceName: String = "lrc.red") {
        // Prepara o TTML diretamente para o formato de destino (Apple Music ou padrão)
        val std = try {
            TtmlStandard.prepare(body, apple)
        } catch (e: Exception) {
            Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Not saved: ${e.message}"); return
        }
        var ttml = String(std.data, Charsets.UTF_8)
        val info = TtmlInfo.of(ttml)
        val oldLrc = if (force) null else t.lrcId?.let { readDecoded(t, it) }
        val oldInfo = oldLrc?.let { LrcInfo.of(it) }

        // Regra 5: o .lrc por palavra fica, a menos que o TTML traga mais vozes.
        if (Decision.keepWordLrc(info, oldInfo)) {
            Job.updateCounts { it.keptLrc++ }
            update(t, State.HAS_LRC, "Kept the existing LRC (the TTML has no extra voices)")
            return
        }

        // No download principal (smart), consulta LRCLIB quando falta word-sync ou há asteriscos;
        // no Clean download, só consulta LRCLIB quando o TTML não é word-sync (para escolher melhor fonte).
        val needsLib = if (smart) Decision.needsLrclib(info) else info.sync != Sync.WORD
        val lib = if (lrclib != null && needsLib) optionalLrclib { lookup(t) } else null

        var note = via
        val uncensorRecords = mutableListOf<WordFixRecord>()
        if (smart && info.censored > 0 && lrclib != null) {
            val primary = lib?.let { it.plain ?: it.text }
            var replaced = 0
            val pairs = mutableListOf<Pair<String, String>>()
            if (primary != null) {
                val r = Uncensor.apply(ttml, primary)
                if (r.replaced > 0) { ttml = r.text; replaced += r.replaced; pairs += r.pairs }
            }
            if (replaced < info.censored) {
                val m = meta(t)
                if (!m.title.isNullOrBlank() && !m.artist.isNullOrBlank()) {
                    val alts = optionalLrclib {
                        lrclib.searchUncensorSources(m.title, m.artist, m.album, m.durationSec, alreadyTried = primary)
                    } ?: emptyList()
                    for (src in alts) {
                        val r = Uncensor.apply(ttml, src)
                        if (r.replaced > 0) {
                            ttml = r.text; replaced += r.replaced; pairs += r.pairs
                            if (replaced >= info.censored) break
                        }
                    }
                }
            }
            if (replaced > 0) {
                uncensorRecords += pairs.map { WordFixRecord(it.first, it.second, "LRCLIB") }
                note += ", $replaced of ${info.censored} censored words fixed"
            }
        }

        // Regras 1 a 4 (Decision.kt)
        when (val ch = Decision.choose(info, oldInfo, t.lrcId == null || force, lib, t.title, note, sourceLabel = sourceName)) {
            is Decision.Choice.Ttml -> writeTtml(t, ttml, ch.how, uncensorRecords, sourceName)
            is Decision.Choice.Lrc -> writeLrc(t, ch.text, ch.how)
            is Decision.Choice.Keep -> { Job.updateCounts { it.keptLrc++ }; update(t, State.HAS_LRC, ch.why) }
        }
    }

        // Busca opcional no LRCLIB (enriquecimento/descensura) não deve descartar um TTML válido do lrc.red nem a letra atual
    private inline fun <T> optionalLrclib(block: () -> T): T? = try {
        block()
    } catch (e: Exception) {
        if (Job.stop) throw Stopped()
        if (Job.paused || e is InterruptedException) throw Paused()
        null
    }

    /** Busca no LRCLIB com as tags da música. Devolve null se não achar ou se faltar título ou artista. */
    private fun lookup(t: Track): Lrclib.Lyrics? {
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) return null
        update(t, State.WORKING, "Checking LRCLIB…")
        return (lrclib?.find(m.title, m.artist, m.album, m.durationSec) as? Lrclib.Outcome.Found)?.lyrics
    }

    private fun writeTtml(t: Track, ttml: String, how: String, uncensorRecords: List<WordFixRecord> = emptyList(), sourceName: String = "lrc.red") =
        save(t, ttml, isTtml = true, "Downloaded from $sourceName", how, uncensorRecords)

    private fun writeLrc(t: Track, lrc: String, how: String) =
        save(t, lrc, isTtml = false, "Downloaded from LRCLIB", if (how.isEmpty()) "" else ", $how")

    /**
     * Grava a letra escolhida no formato e na sincronia de Settings › Downloads:
     * 1. Sync preference: com "line", a letra por palavra vira por linha (no TTML, as vozes ficam);
     *    com "plain", os tempos saem. Uma letra com menos sincronia que a pedida fica como está.
     * 2. Lyrics type: com "ttml", um .lrc vira .ttml; com "lrc", um .ttml vira .lrc (cantores e
     *    vozes de fundo ficam; numa letra sem tempos saem, e a mensagem da música diz). "both": como veio.
     * [text]: o TTML no padrão do app ou o texto do .lrc. Uma letra que a música já tem no formato
     * final só é trocada no "Download and replace".
     */
    private fun save(
        t: Track,
        text: String,
        isTtml: Boolean,
        from: String,
        how: String,
        uncensorRecords: List<WordFixRecord> = emptyList(),
    ) {
        var body = text
        var ttml = isTtml
        val before = syncOf(body, ttml)
        var note = ""
        var converted = false
        var after = before
        if (!clean) {
            when (syncPref) {
                "line" -> if (before == Sync.WORD) body = if (ttml) LyricsConvert.ttmlToLine(body) else LyricsConvert.lrcToLine(body)
                "plain" -> if (before != Sync.NONE) body = if (ttml) LyricsConvert.ttmlToPlain(body) else LyricsConvert.lrcToPlain(body)
            }
            after = syncOf(body, ttml)
            if (after != before) note += ", converted to " + (if (after == Sync.LINE) "line synced" else "plain lyrics")
            if (typePref == "ttml" && !ttml) {
                body = LyricsConvert.lrcToTtml(body); ttml = true; converted = true
                note += ", converted to TTML"
            } else if (typePref == "lrc" && ttml) {
                val r = LyricsConvert.ttmlToLrc(body, words = after == Sync.WORD)
                body = r.text; ttml = false; converted = true
                note += ", converted to LRC" + if (r.lost.isEmpty()) "" else " (${r.lost} left out)"
            }
        }
        // A música já tem uma letra no formato final: só quando force está ligado troca
        if (!force && (if (ttml) t.ttmlId != null && converted else t.lrcId != null)) {
            Job.updateCounts { it.keptLrc++ }
            update(t, State.HAS_LRC, "Kept the existing " + (if (ttml) "TTML" else "LRC") + " (it would be replaced$note)")
            return
        }
        // Download principal (smart): não substitui por uma letra pior (menos sincronia ou menos vozes)
        // e transfere da letra atual o que faltar na nova (vozes, fundo, traduções, palavras sem censura).
        if (smart && force) worseThanExisting(t, text, isTtml, before)?.let { why ->
            if (tryUncensorExisting(t, text, isTtml, from, why)) return
            Job.updateCounts { it.keptLrc++ }
            update(t, State.HAS_LRC, "Kept the existing lyrics ($why)")
            return
        }
        var extraUncensor = emptyList<WordFixRecord>()
        if (smart && force) mergeExisting(t, body, ttml).let { (merged, kept, pairs) ->
            if (kept.isNotEmpty()) note += ", kept " + kept.joinToString(", ") + " from the current lyrics"
            body = merged
            extraUncensor = pairs
        }
        val allUncensor = uncensorRecords + extraUncensor
        fun recordUncensored() {
            if (allUncensor.isEmpty()) return
            Job.updateCounts { it.uncensored += allUncensor.size }
            Job.uncensoredTracks += t
            Job.uncensoredPairs += allUncensor
        }
        val oldTtmlName = t.ttmlFile
        val oldLrcName = t.lrcFile
        if (ttml) {
            // Se o destino é Apple e o TTML veio relativo (ex.: convertido de LRC), converte uma vez só.
            // Marca do app ([AppMark]), para a lista mostrar que a letra foi baixada por ele
            val finalBody = if (apple && TtmlStandard.layout(body) != TtmlStandard.Layout.ABSOLUTE) TtmlStandard.toApple(body) else body
            val out = AppMark.markTtml(finalBody, converted)
            val prevAltTtmlId = t.ttmlId.takeIf { t.ttmlName != null }
            val backed = backupOld(t)
            val newId = try {
                writeSafely(t, t.base + ".ttml", out.toByteArray(Charsets.UTF_8), t.ttmlId.takeIf { t.ttmlName == null })
            } catch (e: Exception) {
                restoreBackup(t, backed)
                throw e
            }
            t.ttmlId = newId
            if (backed.none { it.isTtml }) deleteOld(t, prevAltTtmlId, oldTtmlName)
            // A sincronia da letra gravada já é conhecida: marca sem ler o arquivo de novo
            t.ttmlFacts = TrackInfoReader.ttmlFacts(out)
            changed += t
            if (force && deleteOld(t, t.lrcId, oldLrcName) == null) t.lrcId = null // a letra nova substitui o .lrc antigo
            recordUncensored()
            Job.updateCounts { it.ttml++ }
            // Mostra só o formato final do arquivo, sem a conversão intermediária para o padrão
            update(t, State.TTML, "$from, saved in " + (if (apple) "Apple Music format" else "standard TTML format") + how + note)
        } else {
            val out = AppMark.markLrc(if (body.endsWith("\n")) body else body + "\n", converted)
            val prevAltLrcId = t.lrcId.takeIf { t.lrcName != null }
            val backed = backupOld(t)
            val newId = try {
                writeSafely(t, t.base + ".lrc", out.toByteArray(Charsets.UTF_8), t.lrcId.takeIf { t.lrcName == null })
            } catch (e: Exception) {
                restoreBackup(t, backed)
                throw e
            }
            t.lrcId = newId
            if (backed.none { !it.isTtml }) deleteOld(t, prevAltLrcId, oldLrcName)
            t.lrcFacts = TrackInfoReader.lrcFacts(out)
            changed += t
            if (force && deleteOld(t, t.ttmlId, oldTtmlName) == null) t.ttmlId = null // a letra nova substitui o .ttml antigo
            recordUncensored()
            Job.updateCounts { if (after == Sync.NONE) it.lrcPlain++ else it.lrcSynced++ }
            update(t, State.LRC, from + how + note)
        }
    }

    /**
     * No "Download and replace": diz por que a letra nova é pior que a melhor que a música já tem,
     * ou null se ela pode entrar. Compara a sincronia da letra nova antes da conversão de Sync
     * preference ([newSync]) com a dos arquivos atuais e, com a mesma sincronia, as vozes.
     */
    private fun worseThanExisting(t: Track, text: String, isTtml: Boolean, newSync: Sync): String? {
        fun rank(s: Sync) = when (s) { Sync.WORD -> 2; Sync.LINE -> 1; else -> 0 }
        val oldTtml = t.ttmlId?.takeIf { t.ttmlFile.endsWith(".ttml", true) || t.ttmlFile.endsWith(".xml", true) }?.let { readDecoded(t, it) }
        val oldLrc = t.lrcId?.let { if (t.lrcFile.endsWith(".lrc", true) || t.lrcFile.endsWith(".elrc", true)) readDecoded(t, it) else null }
        // No padrão do app (como a letra nova), para as vozes de um TTML no formato Apple contarem igual
        val oldTtmlInfo = oldTtml?.let { o ->
            try { TtmlInfo.of(String(TtmlStandard.standardize(o.toByteArray(Charsets.UTF_8)).data, Charsets.UTF_8)) }
            catch (_: Exception) { try { TtmlInfo.of(o) } catch (_: Exception) { null } }
        }
        val oldLrcInfo = oldLrc?.let { try { LrcInfo.of(it) } catch (_: Exception) { null } }
        val oldBest = maxOf(oldTtmlInfo?.let { rank(it.sync) } ?: -1, oldLrcInfo?.let { rank(it.sync) } ?: -1)
        if (oldBest < 0) return null
        if (rank(newSync) < oldBest) return "the new lyrics have less sync"
        if (rank(newSync) == oldBest) {
            val oldBestVoices = maxOf(
                if (oldTtmlInfo != null && rank(oldTtmlInfo.sync) == oldBest) oldTtmlInfo.voiceScore else -1,
                if (oldLrcInfo != null && rank(oldLrcInfo.sync) == oldBest) oldLrcInfo.voiceScore else -1,
            )
            val newVoices = try {
                if (isTtml) TtmlInfo.of(text).voiceScore else LrcInfo.of(text).voiceScore
            } catch (_: Exception) { return null }
            if (newVoices < oldBestVoices) return "the new lyrics have fewer singers or background vocals"
        }
        return null
    }

    /**
     * Quando o Smart replace decide manter a letra existente (por menos sincronia ou menos vozes),
     * mas o TTML atual tem palavras censuradas, tenta descensurar o TTML atual usando a letra
     * recém-baixada (e fontes extras do LRCLIB, se ainda sobrarem asteriscos).
     */
    private fun tryUncensorExisting(
        t: Track,
        candidateText: String,
        candidateIsTtml: Boolean,
        candidateFrom: String,
        why: String,
    ): Boolean {
        val id = t.ttmlId ?: return false
        val oldTtml = readDecoded(t, id) ?: return false
        if (Censor.count(oldTtml) == 0) return false
        val candidateSource = when {
            candidateFrom.contains("LRCLIB") -> "LRCLIB"
            candidateFrom.contains("Zarz") -> "Apple Music (Zarz)"
            else -> "lrc.red"
        }
        val candidatePlain = if (candidateIsTtml) {
            try {
                LyricsTimeline.parseText("x.ttml", candidateText)
                    .filter { it.text.isNotBlank() }
                    .joinToString("\n") { it.text }
            } catch (_: Exception) { candidateText }
        } else {
            candidateText
        }
        var cur = oldTtml
        var totalReplaced = 0
        var initialCensored = 0
        val records = mutableListOf<WordFixRecord>()
        if (candidatePlain.isNotBlank()) {
            val r = try { Uncensor.apply(cur, candidatePlain) } catch (_: Exception) { null }
            if (r != null) {
                initialCensored = r.censored
                if (r.replaced > 0) {
                    cur = r.text
                    totalReplaced += r.replaced
                    records += r.pairs.map { WordFixRecord(it.first, it.second, candidateSource) }
                }
            }
        }
        if ((initialCensored == 0 || totalReplaced < initialCensored) && lrclib != null) {
            val m = meta(t)
            if (!m.title.isNullOrBlank() && !m.artist.isNullOrBlank()) {
                val tried = if (!candidateIsTtml) candidateText else null
                val alts = optionalLrclib {
                    lrclib.searchUncensorSources(m.title, m.artist, m.album, m.durationSec, alreadyTried = tried)
                } ?: emptyList()
                for (src in alts) {
                    val r = try { Uncensor.apply(cur, src) } catch (_: Exception) { continue }
                    if (initialCensored == 0) initialCensored = r.censored
                    if (r.replaced > 0) {
                        cur = r.text
                        totalReplaced += r.replaced
                        records += r.pairs.map { WordFixRecord(it.first, it.second, "LRCLIB") }
                        if (totalReplaced >= initialCensored) break
                    }
                }
            }
        }
        if (totalReplaced == 0) return false
        val oldTtmlName = t.ttmlFile
        val prevAltTtmlId = t.ttmlId.takeIf { t.ttmlName != null }
        val backed = backupOld(t, includeLrc = false)
        val newId = try {
            writeSafely(t, t.base + ".ttml", cur.toByteArray(Charsets.UTF_8), t.ttmlId.takeIf { t.ttmlName == null })
        } catch (e: Exception) {
            restoreBackup(t, backed)
            throw e
        }
        t.ttmlId = newId
        if (backed.none { it.isTtml }) deleteOld(t, prevAltTtmlId, oldTtmlName)
        t.ttmlFacts = TrackInfoReader.ttmlFacts(cur)
        changed += t
        Job.updateCounts {
            it.ttml++
            it.uncensored += totalReplaced
        }
        Job.uncensoredTracks += t
        Job.uncensoredPairs += records
        update(t, State.TTML, "Kept the existing lyrics ($why), fixed $totalReplaced of $initialCensored censored words")
        return true
    }

    /**
     * Junta à letra nova ([text], no formato final) o que os arquivos de letra atuais da música têm
     * e ela não ([LyricsMerge]). Devolve a letra, o que entrou e os pares descensurados (para o caller
     * registrar após gravar com sucesso).
     */
    private fun mergeExisting(t: Track, text: String, ttml: Boolean): Triple<String, List<String>, List<WordFixRecord>> {
        val olds = listOfNotNull(
            t.ttmlId?.let { id -> readDecoded(t, id)?.let { t.ttmlFile to it } },
            t.lrcId?.let { id -> readDecoded(t, id)?.let { t.lrcFile to it } },
        )
        if (olds.isEmpty()) return Triple(text, emptyList(), emptyList())
        val r = try { LyricsMerge.mergeAll(text, ttml, olds) } catch (_: Exception) { return Triple(text, emptyList(), emptyList()) }
        val kept = r.added.toMutableList()
        val pairs = if (r.uncensored > 0) {
            kept += "${r.uncensored} uncensored " + if (r.uncensored == 1) "word" else "words"
            r.uncensoredPairs.map { WordFixRecord(it.first, it.second, "existing lyrics") }
        } else {
            emptyList()
        }
        return Triple(r.text, kept, pairs)
    }

    private fun syncOf(text: String, isTtml: Boolean): Sync =
        if (isTtml) TtmlInfo.of(text).sync else LrcInfo.of(text).sync

    /**
     * Quando o lrc.red não tem a letra (ou a música não tem ISRC), procura no LRCLIB e grava
     * "<nome da música>.lrc". Só troca um .lrc que já existe no "Download and replace".
     */
    private fun fallback(t: Track, reason: String) {
        val lib = lrclib
        if (lib == null) {
            if (t.hasLyrics) { Job.updateCounts { it.keptLrc++ }; update(t, State.HAS_LRC, "Kept the existing lyrics ($reason)") }
            else { Job.updateCounts { it.none++ }; update(t, State.NONE, reason) }
            return
        }
        if (t.lrcId != null && !force) { Job.updateCounts { it.hasLrc++ }; update(t, State.HAS_LRC, "$reason; already has LRC (left as is)"); return }
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) {
            if (t.hasLyrics) { Job.updateCounts { it.keptLrc++ }; update(t, State.HAS_LRC, "Kept the existing lyrics ($reason; no title or artist in tags)") }
            else { Job.updateCounts { it.none++ }; update(t, State.NONE, "$reason; no title or artist in tags to search LRCLIB") }
            return
        }
        update(t, State.WORKING, "$reason; searching LRCLIB…")
        when (val r = lib.find(m.title, m.artist, m.album, m.durationSec)) {
            is Lrclib.Outcome.Found -> {
                val l = r.lyrics
                if (l.synced) {
                    writeLrc(t, Decision.bestLrc(l, WordLrc.lrcLineStarts(l.text), t.title).first, "")
                } else {
                    writeLrc(t, l.text.trimEnd() + "\n", "")
                }
            }
            // A música já tem letra (Download and replace): nada melhor foi achado, a letra fica e
            // não conta como instrumental nem como letra faltando no relatório
            Lrclib.Outcome.Instrumental -> if (t.hasLyrics) { Job.updateCounts { it.keptLrc++ }; update(t, State.HAS_LRC, "Kept the existing lyrics (LRCLIB lists it as instrumental)") }
                else { Job.updateCounts { it.instrumental++ }; Instrumentals.mark(ctx, t, true); update(t, State.INSTRUMENTAL, "$reason; instrumental on LRCLIB") }
            Lrclib.Outcome.NotFound -> if (t.hasLyrics) { Job.updateCounts { it.keptLrc++ }; update(t, State.HAS_LRC, "Kept the existing lyrics (nothing better found)") }
                else {
                    val msg = when (reason) {
                        "Not on lrc.red" -> "Not on lrc.red or LRCLIB"
                        "Not on lrc.red or Apple Music (Zarz)" -> "Not on lrc.red, Apple Music (Zarz) or LRCLIB"
                        "Not on Apple Music (Zarz)" -> "Not on Apple Music (Zarz) or LRCLIB"
                        else -> "$reason; not on LRCLIB"
                    }
                    Job.updateCounts { it.none++ }; update(t, State.NONE, msg)
                }
        }
    }

    private class Meta(val title: String?, val artist: String?, val album: String?, val durationSec: Double?)

    /**
     * Título, artista, álbum e duração. Com "Group using tags", vêm do MediaStore (sem abrir o
     * arquivo; se a leitura dele estiver em andamento, espera ela terminar); sem a opção, ou com a
     * música fora do índice, são lidos do arquivo pelo próprio Android.
     */
    private fun meta(t: Track): Meta {
        var msTitle: String? = null
        var msArtist: String? = null
        var msAlbum: String? = null
        var msDur: Double? = null
        if (Track.useTags) {
            com.vidal.ttmldownloader.scan.TagIndex.awaitIdle()
            val m = t.media
            msTitle = m?.title?.takeIf { it.isNotBlank() }
            msArtist = (m?.artist ?: m?.albumArtist)?.takeIf { it.isNotBlank() }
            msAlbum = m?.album?.takeIf { it.isNotBlank() }
            msDur = m?.durationMs?.takeIf { it > 0L }?.let { it / 1000.0 }
            if (msTitle != null && msArtist != null && msDur != null) return Meta(msTitle, msArtist, msAlbum, msDur)
        }
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, doc(t, t.docId))
            fun k(key: Int) = r.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            Meta(
                msTitle ?: k(MediaMetadataRetriever.METADATA_KEY_TITLE),
                msArtist ?: k(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: k(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                msAlbum ?: k(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                msDur ?: k(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0L }?.let { it / 1000.0 },
            )
        } catch (_: Exception) {
            Meta(msTitle, msArtist, msAlbum, msDur)
        } finally {
            try { r.release() } catch (_: IOException) { }
        }
    }

    private fun doc(t: Track, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(t.tree, id)

    /** Apaga uma letra antiga (no "Download and replace"). Devolve null para limpar o id da música. */
    private class BackedFile(
        val backupId: String,
        val backupDirId: String,
        val isTtml: Boolean,
        val originalName: String,
        val defaultName: String,
        val facts: Track.Facts?,
        val mtime: Long,
    )

    /**
     * Com o backup ligado, move as letras que a música tem para "old_lyrics" (na pasta dela) antes
     * de a letra nova ser gravada: a gravação então não acha nada para substituir nem apagar. Uma
     * letra com o mesmo nome já na pasta de backup não é sobrescrita: a nova cópia ganha outro nome.
     */
    private fun backupOld(t: Track, includeLrc: Boolean = true): List<BackedFile> {
        val hasTtml = t.ttmlId != null
        val hasLrc = includeLrc && t.lrcId != null && t.lrcFile.substringAfterLast('.', "").lowercase() in setOf("lrc", "elrc")
        if (!backup || (!hasTtml && !hasLrc)) return emptyList()
        val moved = mutableListOf<BackedFile>()
        Job.writing = true
        try {
            val dir = backupDir(t)
            if (hasTtml) t.ttmlId?.let { id ->
                val name = t.ttmlFile
                val customName = t.ttmlName
                val facts = t.ttmlFacts
                val mtime = t.ttmlMtime
                val movedId = moveTo(t, id, name, dir)
                moved += BackedFile(movedId, dir, isTtml = true, originalName = customName ?: name, defaultName = name, facts = facts, mtime = mtime)
                t.ttmlId = null
            }
            // Um .txt, .srt ou .vtt alternativo não é letra baixada pelo app: fica onde está
            if (hasLrc) t.lrcId?.let { id ->
                val name = t.lrcFile
                val customName = t.lrcName
                val facts = t.lrcFacts
                val mtime = t.lrcMtime
                val movedId = moveTo(t, id, name, dir)
                moved += BackedFile(movedId, dir, isTtml = false, originalName = customName ?: name, defaultName = name, facts = facts, mtime = mtime)
                t.lrcId = null
            }
            if (moved.isNotEmpty()) changed += t
            return moved
        } catch (e: Exception) {
            restoreBackup(t, moved)
            if (e is LocalError) throw e
            throw LocalError("Couldn't back up lyrics (${e.message})", e)
        } finally { Job.writing = false }
    }

    /** Restaura letras movidas para "old_lyrics" se a gravação da nova letra falhar. */
    private fun restoreBackup(t: Track, backed: List<BackedFile>) {
        if (backed.isEmpty()) return
        Job.writing = true
        try {
            for (b in backed) {
                var restoredId = try {
                    DocumentsContract.moveDocument(resolver, doc(t, b.backupId), doc(t, b.backupDirId), doc(t, t.dirId))
                        ?.let { DocumentsContract.getDocumentId(it) }
                } catch (_: Exception) { null } ?: continue
                val restoredName = resolver.query(doc(t, restoredId), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
                if (restoredName != null && restoredName != b.originalName) {
                    try {
                        DocumentsContract.renameDocument(resolver, doc(t, restoredId), b.originalName)?.let { renamed ->
                            restoredId = DocumentsContract.getDocumentId(renamed)
                        }
                    } catch (_: Exception) { }
                }
                if (b.isTtml) {
                    t.ttmlId = restoredId
                    if (b.originalName != t.base + ".ttml") t.ttmlName = b.originalName
                    t.ttmlFacts = b.facts
                    t.ttmlMtime = b.mtime
                } else {
                    t.lrcId = restoredId
                    if (b.originalName != t.base + ".lrc") t.lrcName = b.originalName
                    t.lrcFacts = b.facts
                    t.lrcMtime = b.mtime
                }
            }
        } catch (_: Exception) {
        } finally { Job.writing = false }
    }

    /** Id da pasta "old_lyrics" dentro da pasta da música (criada se ainda não existir). */
    private fun backupDir(t: Track): String {
        val k = "${t.tree}|${t.dirId}"
        backupDirs[k]?.let { return it }
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        var id: String? = null
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(t.tree, t.dirId), cols, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == BACKUP_DIR && c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) { id = c.getString(0); break }
        }
        val dir = id ?: DocumentsContract.createDocument(resolver, doc(t, t.dirId), DocumentsContract.Document.MIME_TYPE_DIR, BACKUP_DIR)
            ?.let { DocumentsContract.getDocumentId(it) } ?: error("could not create the $BACKUP_DIR folder")
        backupDirs[k] = dir
        return dir
    }

    /**
     * Move o arquivo [id] para a pasta [dir]. Se mover não der (o Android não move, ou já existe um
     * arquivo com esse nome lá), copia com um nome livre e apaga o original. Devolve o id no backup.
     */
    private fun moveTo(t: Track, id: String, name: String, dir: String): String {
        try {
            DocumentsContract.moveDocument(resolver, doc(t, id), doc(t, t.dirId), doc(t, dir))?.let {
                return DocumentsContract.getDocumentId(it)
            }
        } catch (_: Exception) { }
        val bytes = resolver.openInputStream(doc(t, id))?.use { it.readBytes() } ?: error("can't read $name for the backup")
        val copy = DocumentsContract.createDocument(resolver, doc(t, dir), "application/octet-stream", name) ?: error("can't back up $name")
        try {
            val out = resolver.openOutputStream(copy, "wt") ?: error("can't write $name for the backup")
            out.use { it.write(bytes) }
        } catch (e: Exception) {
            try { DocumentsContract.deleteDocument(resolver, copy) } catch (_: Exception) { }
            throw e
        }
        DocumentsContract.deleteDocument(resolver, doc(t, id))
        return DocumentsContract.getDocumentId(copy)
    }

    /**
     * Apaga a letra antiga [id] (de nome [name]) no "Download and replace". Só apaga .ttml, .xml,
     * .lrc e .elrc: um .txt, .srt ou .vtt com o nome da música (que o Scanner aceita como
     * alternativo) fica. Devolve o id que continua valendo (null se apagou).
     */
    private fun deleteOld(t: Track, id: String?, name: String): String? {
        if (id == null) return null
        if (name.substringAfterLast('.', "").lowercase() !in setOf("ttml", "xml", "lrc", "elrc")) return id
        try { DocumentsContract.deleteDocument(resolver, doc(t, id)) } catch (_: Exception) { }
        return null
    }

    /** Os últimos [n] bytes do arquivo (para a tag APE no fim do .mp3), ou null se não der para ler. */
    private fun tail(uri: Uri, n: Int): ByteArray? = try {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            java.io.FileInputStream(pfd.fileDescriptor).channel.use { ch ->
                val size = ch.size()
                val k = minOf(n.toLong(), size).toInt()
                val buf = java.nio.ByteBuffer.allocate(k)
                ch.position(size - k)
                while (buf.hasRemaining() && ch.read(buf) > 0) { }
                buf.array()
            }
        }
    } catch (_: Exception) { null }

    /** Texto de um arquivo de letra em qualquer codificação que o app lê (UTF-16, Latin-1, GBK…). */
    private fun readDecoded(t: Track, id: String): String? = try {
        resolver.openInputStream(doc(t, id))?.use { com.vidal.ttmldownloader.lyrics.LyricsText.decode(it.readBytes()) }
    } catch (_: Exception) { null }

    /** Grava pelo [SafeWrite], na pasta da música. Devolve o id do arquivo novo. */
    private fun writeSafely(t: Track, name: String, data: ByteArray, existingId: String?): String {
        // A pausa não interrompe a thread no meio da gravação (o arquivo nunca fica pela metade)
        Job.writing = true
        try { return SafeWrite.write(resolver, t.tree, t.dirId, name, data, existingId) }
        catch (e: IOException) { throw LocalError("Couldn't save $name (${e.message})", e) }
        catch (e: IllegalStateException) { throw LocalError("Couldn't save $name (${e.message})", e) }
        catch (e: SecurityException) { throw LocalError("Couldn't save $name (${e.message})", e) }
        finally { Job.writing = false }
    }

    private fun update(t: Track, state: State, s: String): Boolean {
        // Ganhou letra: deixa de ser instrumental
        if (t.instrumental && (state == State.TTML || state == State.LRC)) Instrumentals.mark(ctx, t, false)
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
