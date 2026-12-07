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
import com.vidal.ttmldownloader.lyrics.UncensorLrc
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
    private val metaCache = HashMap<String, Meta>()
    private val lrcRedPace = Net.pacer(1050L)
    private val lrcRedSearch = LrcRedSearch(ua, lrcRedPace)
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
        eachPausable(list) { t -> runSafely(t) { fix(t, lib) } }
        Job.current = null
        refreshCache()
    }

    /** Resultado da descensura de uma letra: o texto, quantas palavras foram trocadas de quantas censuradas e os pares. */
    private class Fixed(val text: String, val replaced: Int, val censored: Int, val records: List<WordFixRecord>, val onLrclib: Boolean)

    /**
     * Etapa final de descensura (nunca roda no Clean download): troca os asteriscos de [text]
     * (TTML ou .lrc, conforme [isTtml]) com estas fontes, em ordem, até não sobrar nenhum:
     * 1. [sources] (nome da fonte e texto): as letras atuais da música e a baixada na rodada;
     * 2. LRCLIB ([lib]): a letra achada e as outras versões do /api/search. Null com o toggle desligado.
     * [strictNet]: um erro de rede do LRCLIB sobe (no Fix); senão, o LRCLIB é opcional.
     */
    private fun finalUncensor(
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
                val primary = found?.let { it.plain ?: it.text }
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
    private fun censoredIn(text: String, isTtml: Boolean) = if (isTtml) Censor.count(text) else Censor.countLrc(text)

    /** Texto de uma letra (sem tempos, com os vocais de fundo), para servir de fonte à descensura. */
    private fun plainOf(name: String, text: String): String = try {
        LyricsTimeline.parseText(name, text).filter { it.text.isNotBlank() }
            .joinToString("\n") { if (it.bgText.isBlank()) it.text else "${it.text} ${it.bgText}" }
    } catch (_: Exception) { text }

    /** As letras atuais da música (.ttml e .lrc), como fontes da descensura; [except] = a que está sendo corrigida. */
    private fun currentLyricsSources(t: Track, except: Boolean? = null): List<Pair<String, String>> = listOfNotNull(
        t.ttmlId?.takeIf { except != true }?.let { id -> readDecoded(t, id)?.let { "existing lyrics" to plainOf(t.ttmlFile, it) } },
        t.lrcId?.takeIf { except != false }?.let { id -> readDecoded(t, id)?.let { "existing lyrics" to plainOf(t.lrcFile, it) } },
    )

    /** O arquivo de letra atual que a descensura pode corrigir (.ttml/.xml ou .lrc/.elrc), ou null. */
    private fun fixableId(t: Track, isTtml: Boolean): String? {
        val id = (if (isTtml) t.ttmlId else t.lrcId) ?: return null
        val ext = (if (isTtml) t.ttmlFile else t.lrcFile).substringAfterLast('.', "").lowercase()
        return id.takeIf { ext in (if (isTtml) setOf("ttml", "xml") else setOf("lrc", "elrc")) }
    }

    /**
     * Grava no lugar a letra atual corrigida pela descensura, com a marca "Words fixed" (pill
     * "Uncensored") e sem a marca "by app": a letra em vigor continua a mesma.
     */
    private fun writeFixed(t: Track, isTtml: Boolean, fixed: Fixed) {
        val id = (if (isTtml) t.ttmlId else t.lrcId) ?: return
        val name = if (isTtml) t.ttmlFile else t.lrcFile
        val out = if (isTtml) AppMark.markWordsFixedTtml(fixed.text) else AppMark.markWordsFixedLrc(fixed.text)
        val backed = backupOld(t, includeTtml = isTtml, includeLrc = !isTtml)
        val newId = try {
            writeSafely(t, name, out.toByteArray(Charsets.UTF_8), if (backed.isEmpty()) id else null)
        } catch (e: Exception) {
            restoreBackup(t, backed)
            throw e
        }
        if (isTtml) {
            t.ttmlId = newId
            if (name != t.base + ".ttml") t.ttmlName = name
            t.ttmlFacts = TrackInfoReader.ttmlFacts(out)
        } else {
            t.lrcId = newId
            if (name != t.base + ".lrc") t.lrcName = name
            t.lrcFacts = TrackInfoReader.lrcFacts(out, name)
        }
        changed += t
        Job.updateCounts { it.uncensored += fixed.replaced }
        Job.uncensoredTracks += t
        Job.uncensoredPairs += fixed.records
    }

    /**
     * Corrige os asteriscos das letras atuais da música (.ttml e .lrc) e grava só as que mudaram.
     * [downloaded]: a letra baixada na rodada (mesmo descartada), como fonte. Devolve o trecho da
     * mensagem (", fixed X of Y censored words"), ou vazio, e se o LRCLIB tinha a música.
     */
    private fun fixExisting(t: Track, downloaded: List<Pair<String, String>>, lib: Lrclib?, strictNet: Boolean = false): Pair<String, Boolean> {
        var replaced = 0
        var censored = 0
        var onLrclib = false
        for (isTtml in listOf(true, false)) {
            val id = fixableId(t, isTtml) ?: continue
            val text = readDecoded(t, id) ?: continue
            if (censoredIn(text, isTtml) == 0) continue
            val f = finalUncensor(t, text, isTtml, currentLyricsSources(t, except = isTtml) + downloaded, lib, strictNet)
            onLrclib = onLrclib || f.onLrclib
            censored += f.censored
            if (f.replaced > 0) { writeFixed(t, isTtml, f); replaced += f.replaced }
        }
        return (if (replaced > 0) ", fixed $replaced of $censored censored words" else "") to onLrclib
    }

    /**
     * A música fica com as letras que já tem ([msg] diz por quê). Fora do Clean download, a etapa
     * final de descensura corrige os asteriscos delas com a letra baixada na rodada ([downloaded])
     * e com o LRCLIB (se o toggle dele estiver ligado).
     */
    private fun keepExisting(t: Track, state: State, msg: String, downloaded: List<Pair<String, String>> = emptyList()) {
        val note = if (smart) fixExisting(t, downloaded, lrclib).first else ""
        Job.updateCounts { it.kept++ }
        update(t, state, msg + note)
    }

    private fun fix(t: Track, lib: Lrclib) {
        if (fixableId(t, true) == null && fixableId(t, false) == null) {
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no TTML or LRC lyrics"); return
        }
        val hasCensored = listOf(true, false).any { isTtml -> fixableId(t, isTtml)?.let { readDecoded(t, it) }?.let { censoredIn(it, isTtml) > 0 } == true }
        if (!hasCensored) {
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no censored words"); return
        }
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) {
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no title or artist in tags to search LRCLIB"); return
        }
        val (note, onLrclib) = fixExisting(t, emptyList(), lib, strictNet = true)
        if (note.isEmpty()) {
            val msg = if (!onLrclib) "Couldn't fix: not on LRCLIB" else "Couldn't fix: LRCLIB has no matching uncensored words"
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, msg); return
        }
        Job.updateCounts { it.fixed++ }
        update(t, if (t.ttmlId != null) State.TTML else State.LRC, "Fixed" + note.removePrefix(", fixed"))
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
        runSafely(t) { process(t) }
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
                    body = fromLrcRed(t, found) ?: return
                    via = ", found by title (no ISRC in tags)"
                }
            } else {
                update(t, State.WORKING, "Downloading from lrc.red…")
                body = fromLrcRed(t, tagIsrc) ?: return
                if (body.isEmpty()) {
                    // O ISRC das tags não está no lrc.red: a música pode estar lá com outro ISRC
                    val found = searchLrcRed(t)
                    if (found != null && found != tagIsrc) {
                        update(t, State.WORKING, "Downloading from lrc.red…")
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
                            decide(t, zarzBody, via = "", sourceName = "Apple Music (Zarz)", preStd = zStd, preInfo = zInfo)
                            return
                        }
                    }
                }
            }
            decide(t, body, via = via, sourceName = "lrc.red", preStd = std, preInfo = info)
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
        val body = try {
            Net.get(
                url = "https://lrc.red/s/$isrc.ttml",
                userAgent = ua,
                label = "lrc.red",
                pace = lrcRedPace,
                retryAfter = { 60L },
                on429 = { update(t, State.WORKING, "lrc.red rate limit, waiting 60 s…") },
            ) ?: return ByteArray(0)
        } catch (e: HttpStatusException) {
            val msg = if (e.code == 429) "lrc.red rate limit" else "HTTP error ${e.code} from lrc.red"
            Job.updateCounts { it.errors++ }; update(t, State.ERROR, msg); return null
        }
        // A tag <tt pode vir depois de um comentário ou cabeçalho longo
        if (!String(body, 0, minOf(body.size, 65536), Charsets.UTF_8).contains("<tt")) {
            Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Invalid response from lrc.red"); return null
        }
        return body
    }

    private fun decide(
        t: Track,
        body: ByteArray,
        via: String = "",
        sourceName: String = "lrc.red",
        preStd: TtmlStandard.Result? = null,
        preInfo: TtmlInfo? = null,
    ) {
        // Prepara o TTML diretamente para o formato de destino (Apple Music ou padrão)
        val std = preStd ?: try {
            TtmlStandard.prepare(body, apple)
        } catch (e: Exception) {
            Job.updateCounts { it.errors++ }; update(t, State.ERROR, "Not saved: ${e.message}"); return
        }
        val ttml = String(std.data, Charsets.UTF_8)
        val info = preInfo ?: TtmlInfo.of(ttml)
        val oldLrc = if (force) null else t.lrcId?.let { readDecoded(t, it) }
        val oldInfo = oldLrc?.let { LrcInfo.of(it) }

        // A letra baixada, como fonte da descensura quando a letra gravada ou mantida é outra
        val downloaded by lazy { listOf(sourceName to plainOf("x.ttml", ttml)) }

        // Regra 5: o .lrc por palavra fica, a menos que o TTML traga mais vozes.
        if (Decision.keepWordLrc(info, oldInfo)) {
            keepExisting(t, State.HAS_LRC, "Kept the existing LRC (the TTML has no extra voices)", downloaded)
            return
        }

        // O LRCLIB só entra na escolha quando o TTML não tem tempo por palavra; os asteriscos ficam
        // para a etapa final de descensura ([finalUncensor]), que reaproveita esta busca.
        val lib = if (lrclib != null && Decision.needsLrclib(info)) optionalLrclib { lookup(t) } else null

        // Regras 1 a 4 (Decision.kt)
        when (val ch = Decision.choose(info, oldInfo, t.lrcId == null || force, lib, t.title, via, sourceLabel = sourceName)) {
            is Decision.Choice.Ttml -> writeTtml(t, ttml, ch.how, sourceName)
            is Decision.Choice.Lrc -> writeLrc(t, ch.text, ch.how, downloaded)
            is Decision.Choice.Keep -> keepExisting(t, State.HAS_LRC, ch.why, downloaded)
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

    /** Última busca no LRCLIB (chave da música e resultado): a escolha e a descensura não pedem duas vezes. */
    private var lastLookup: Pair<String, Lrclib.Lyrics?>? = null

    /** Busca no LRCLIB com as tags da música. Devolve null se não achar ou se faltar título ou artista. */
    private fun lookup(t: Track, lib: Lrclib? = lrclib): Lrclib.Lyrics? {
        lastLookup?.let { (k, v) -> if (k == t.key) return v }
        if (lib == null) return null
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) return null
        update(t, State.WORKING, "Checking LRCLIB…")
        val found = (lib.find(m.title, m.artist, m.album, m.durationSec) as? Lrclib.Outcome.Found)?.lyrics
        lastLookup = t.key to found
        return found
    }

    private fun writeTtml(t: Track, ttml: String, how: String, sourceName: String = "lrc.red") =
        save(t, ttml, isTtml = true, "Downloaded from $sourceName", how)

    /** [sources]: outras letras da rodada (o TTML descartado), como fontes da descensura. */
    private fun writeLrc(t: Track, lrc: String, how: String, sources: List<Pair<String, String>> = emptyList()) =
        save(t, lrc, isTtml = false, "Downloaded from LRCLIB", if (how.isEmpty()) "" else ", $how", sources)

    /**
     * Grava a letra escolhida no formato e na sincronia de Settings › Downloads:
     * 1. Sync preference: com "line", a letra por palavra vira por linha (no TTML, as vozes ficam);
     *    com "plain", os tempos saem. Uma letra com menos sincronia que a pedida fica como está.
     * 2. Lyrics type: com "ttml", um .lrc vira .ttml; com "lrc", um .ttml vira .lrc (cantores e
     *    vozes de fundo ficam; numa letra sem tempos saem, e a mensagem da música diz). "both": como veio.
     * [text]: o TTML no padrão do app ou o texto do .lrc. Uma letra que a música já tem no formato
     * final só é trocada no "Download and replace"; quando ela fica, [keepExisting] corrige os
     * asteriscos dela. Fora do Clean download, a letra nova passa pela etapa final de descensura
     * ([finalUncensor]) antes de gravar; [sources] são fontes extras para ela.
     */
    private fun save(
        t: Track,
        text: String,
        isTtml: Boolean,
        from: String,
        how: String,
        sources: List<Pair<String, String>> = emptyList(),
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
        // A letra baixada, como fonte da descensura das letras atuais quando elas ficam
        val downloaded = listOf(sourceOf(from) to plainOf(if (isTtml) "x.ttml" else "x.lrc", text))
        // A música já tem uma letra no formato final: só quando force está ligado troca
        if (!force && (if (ttml) t.ttmlId != null && converted else t.lrcId != null)) {
            keepExisting(t, State.HAS_LRC, "Kept the existing " + (if (ttml) "TTML" else "LRC") + " (it would be replaced$note)", downloaded)
            return
        }
        // Download principal (smart): não substitui por uma letra pior (menos sincronia ou menos vozes)
        if (smart && force) worseThanExisting(t, text, isTtml, before)?.let { why ->
            keepExisting(t, State.HAS_LRC, "Kept the existing lyrics ($why)", downloaded)
            return
        }
        // Etapa final de descensura da letra nova (antes do merge: o Uncensor não lê palavras de uma
        // linha que já recebeu texto novo), com as letras atuais e o LRCLIB como fontes
        val fixed = if (smart) finalUncensor(t, body, ttml, currentLyricsSources(t) + sources, lrclib) else null
        if (fixed != null && fixed.replaced > 0) {
            body = fixed.text
            note += ", fixed ${fixed.replaced} of ${fixed.censored} censored words"
        }
        // Transfere da letra atual o que faltar na nova (vozes, fundo, traduções)
        if (smart && force) mergeExisting(t, body, ttml).let { (merged, kept) ->
            if (kept.isNotEmpty()) note += ", kept " + kept.joinToString(", ") + " from the current lyrics"
            body = merged
        }
        val wordsFixed = fixed != null && fixed.replaced > 0
        fun recordUncensored() {
            if (!wordsFixed) return
            Job.updateCounts { it.uncensored += fixed!!.replaced }
            Job.uncensoredTracks += t
            Job.uncensoredPairs += fixed!!.records
        }
        val oldTtmlName = t.ttmlFile
        val oldLrcName = t.lrcFile
        if (ttml) {
            // Se o destino é Apple e o TTML veio relativo (ex.: convertido de LRC), converte uma vez só.
            // Marca do app ([AppMark]), para a lista mostrar que a letra foi baixada por ele
            val finalBody = if (apple && TtmlStandard.layout(body) != TtmlStandard.Layout.ABSOLUTE) TtmlStandard.toApple(body) else body
            val out = AppMark.markTtml(finalBody, converted).let { if (wordsFixed) AppMark.markWordsFixedTtml(it) else it }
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
            val out = AppMark.markLrc(if (body.endsWith("\n")) body else body + "\n", converted).let { if (wordsFixed) AppMark.markWordsFixedLrc(it) else it }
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
            Job.updateCounts { it.lrc++ }
            update(t, State.LRC, from + how + note)
        }
    }

    /**
     * No "Download and replace": diz por que a letra nova é pior que a melhor que a música já tem,
     * ou null se ela pode entrar. Compara a sincronia da letra nova antes da conversão de Sync
     * preference ([newSync]) com a dos arquivos atuais e, com a mesma sincronia, as vozes.
     */
    private fun worseThanExisting(t: Track, text: String, isTtml: Boolean, newSync: Sync): String? {
        val oldTtml = t.ttmlId?.takeIf { t.ttmlFile.endsWith(".ttml", true) || t.ttmlFile.endsWith(".xml", true) }?.let { readDecoded(t, it) }
        val oldLrc = t.lrcId?.let { if (t.lrcFile.endsWith(".lrc", true) || t.lrcFile.endsWith(".elrc", true)) readDecoded(t, it) else null }
        // No padrão do app (como a letra nova), para as vozes de um TTML no formato Apple contarem igual
        val oldTtmlInfo = oldTtml?.let { o ->
            try { TtmlInfo.of(String(TtmlStandard.standardize(o.toByteArray(Charsets.UTF_8)).data, Charsets.UTF_8)) }
            catch (_: Exception) { try { TtmlInfo.of(o) } catch (_: Exception) { null } }
        }
        val oldLrcInfo = oldLrc?.let { try { LrcInfo.of(it) } catch (_: Exception) { null } }
        val oldBest = maxOf(oldTtmlInfo?.let { syncRank(it.sync) } ?: -1, oldLrcInfo?.let { syncRank(it.sync) } ?: -1)
        if (oldBest < 0) return null
        if (syncRank(newSync) < oldBest) return "the new lyrics have less sync"
        if (syncRank(newSync) == oldBest) {
            val oldBestVoices = maxOf(
                if (oldTtmlInfo != null && syncRank(oldTtmlInfo.sync) == oldBest) oldTtmlInfo.voiceScore else -1,
                if (oldLrcInfo != null && syncRank(oldLrcInfo.sync) == oldBest) oldLrcInfo.voiceScore else -1,
            )
            val newVoices = try {
                if (isTtml) TtmlInfo.of(text).voiceScore else LrcInfo.of(text).voiceScore
            } catch (_: Exception) { return null }
            if (newVoices < oldBestVoices) return "the new lyrics have fewer singers or background vocals"
        }
        return null
    }

    /** Nome da fonte de uma letra baixada, a partir da mensagem ("Downloaded from …"). */
    private fun sourceOf(from: String) = when {
        from.contains("LRCLIB") -> "LRCLIB"
        from.contains("Zarz") -> "Apple Music (Zarz)"
        else -> "lrc.red"
    }

    /**
     * Junta à letra nova ([text], no formato final) o que os arquivos de letra atuais da música têm
     * e ela não ([LyricsMerge]). Devolve a letra e o que entrou.
     */
    private fun mergeExisting(t: Track, text: String, ttml: Boolean): Pair<String, List<String>> {
        val olds = listOfNotNull(
            t.ttmlId?.let { id -> readDecoded(t, id)?.let { t.ttmlFile to it } },
            t.lrcId?.let { id -> readDecoded(t, id)?.let { t.lrcFile to it } },
        )
        if (olds.isEmpty()) return text to emptyList()
        val r = try { LyricsMerge.mergeAll(text, ttml, olds) } catch (_: Exception) { return text to emptyList() }
        return r.text to r.added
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
            if (t.hasLyrics) keepExisting(t, State.HAS_LRC, "Kept the existing lyrics ($reason)")
            else { Job.updateCounts { it.none++ }; update(t, State.NONE, reason) }
            return
        }
        if (t.lrcId != null && !force) { keepExisting(t, State.HAS_LRC, "$reason; kept the existing LRC"); return }
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) {
            if (t.hasLyrics) keepExisting(t, State.HAS_LRC, "Kept the existing lyrics ($reason; no title or artist in tags)")
            else { Job.updateCounts { it.none++ }; update(t, State.NONE, "$reason; no title or artist in tags to search LRCLIB") }
            return
        }
        update(t, State.WORKING, "$reason; searching LRCLIB…")
        val r = lib.find(m.title, m.artist, m.album, m.durationSec)
        lastLookup = t.key to (r as? Lrclib.Outcome.Found)?.lyrics
        when (r) {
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
            Lrclib.Outcome.Instrumental -> if (t.hasLyrics) keepExisting(t, State.HAS_LRC, "Kept the existing lyrics (LRCLIB lists it as instrumental)")
                else { Job.updateCounts { it.instrumental++ }; Instrumentals.mark(ctx, t, true); update(t, State.INSTRUMENTAL, "$reason; instrumental on LRCLIB") }
            Lrclib.Outcome.NotFound -> if (t.hasLyrics) keepExisting(t, State.HAS_LRC, "Kept the existing lyrics (nothing better found)")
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
    private fun meta(t: Track): Meta = metaCache.getOrPut(t.key) {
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
            if (msTitle != null && msArtist != null && msDur != null) return@getOrPut Meta(msTitle, msArtist, msAlbum, msDur)
        }
        val r = MediaMetadataRetriever()
        try {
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
    private fun backupOld(t: Track, includeLrc: Boolean = true, includeTtml: Boolean = true): List<BackedFile> {
        val hasTtml = includeTtml && t.ttmlId != null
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
        val id = runCatching { SafeWrite.listChildren(resolver, t.tree, t.dirId) }.getOrDefault(emptyList())
            .firstOrNull { it.name == BACKUP_DIR && it.isDir }?.id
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
