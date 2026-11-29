package com.vidal.ttmldownloader

import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Contagem do que aconteceu na rodada, para o resumo no fim. */
class Counts {
    var ttml = 0; var lrcSynced = 0; var lrcPlain = 0; var none = 0; var hasLrc = 0
    var errors = 0; var keptLrc = 0; var uncensored = 0
    /** Fix censored words: letras corrigidas e as que ficaram como estavam ("couldn't fix"). */
    var fixed = 0; var notFixed = 0
}

/**
 * Estado do download, guardado fora da tela. O download roda no [DownloadService] e continua
 * mesmo com o app em segundo plano; a tela só mostra este estado quando está aberta.
 */
object Job {
    /** As músicas encontradas nas pastas (a tela e o download usam a mesma lista). */
    val tracks = mutableListOf<Track>()

    @Volatile var running = false
    @Volatile var stop = false
    @Volatile var finished = false
    /**
     * Download pausado. [pause] fecha as conexões abertas ([Net]) e acorda a thread do download,
     * que desiste da música atual na hora (sem esperar ela terminar), apaga os temporários dela
     * e espera [resume]; ao continuar, baixa de novo a música interrompida.
     */
    @Volatile var paused = false
    /** Gravando um arquivo agora ([SafeWrite]): a pausa não interrompe a thread no meio da gravação. */
    @Volatile var writing = false
    /** Thread do download (para a pausa acordá-la de uma espera). */
    @Volatile var worker: Thread? = null

    fun pause() {
        if (!running || paused) return
        paused = true
        Net.blocked = true
        Net.abortAll()
        if (!writing) worker?.interrupt()
    }

    fun resume() { paused = false; Net.blocked = false }
    /** Só estas músicas (chave = pasta mãe + id); null = todas. */
    @Volatile var only: Set<String>? = null
    /** A rodada é o "Fix censored words" (troca os asteriscos), não um download. */
    @Volatile var fixing = false
    /** Músicas puladas no download por já terem letra (para o relatório). */
    @Volatile var skippedHasLyrics = 0
    /**
     * Músicas da rodada, as puladas por já terem letra e as que tiveram asteriscos trocados: o
     * relatório mostra a lista de cada categoria (as outras saem do estado de cada música).
     */
    @Volatile var roundTracks: List<Track> = emptyList()
    @Volatile var skippedTracks: List<Track> = emptyList()
    val uncensoredTracks: MutableSet<Track> = java.util.Collections.synchronizedSet(LinkedHashSet())
    /**
     * Pastas escolhidas ou letras mudaram em outra tela (Settings ou a prévia): a tela principal
     * precisa reler as pastas quando voltar.
     */
    @Volatile var needsRescan = false
    /** Número de músicas em cada pasta escolhida (docId), contado na última procura. Settings mostra. */
    val folderCounts: MutableMap<String, Int> = java.util.concurrent.ConcurrentHashMap()
    @Volatile var done = 0
    @Volatile var total = 0
    @Volatile var current: Track? = null
    var counts = Counts()

    /** O que a tela faz quando algo muda. Fica null quando a tela está fechada. */
    interface Listener {
        fun onTrackChanged()
        fun onProgress()
    }
    var listener: Listener? = null
    var onNotify: (() -> Unit)? = null

    val main = Handler(Looper.getMainLooper())
}

/** O trabalho de baixar as letras, uma música por vez. Roda numa thread do [DownloadService]. */
class Downloader(private val ctx: Context) {

    companion object {
        /** Pasta de backup das letras substituídas ("Backup instead of replacing"), ao lado delas. */
        const val BACKUP_DIR = "old_lyrics"
        const val LRCLIB_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader)"
        /** User-Agent fixo do lrc.red: identificação do app e um endereço de exemplo, igual para todos. */
        const val LRCRED_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader; your_email@example.com)"
    }

    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val resolver = ctx.contentResolver
    /** Toggle "lrc.red" em Settings. Desligado, o download vai só ao LRCLIB (se ele estiver ligado). */
    private val useLrcRed = prefs.getBoolean("lrcred", true)
    private val ua = LRCRED_UA
    /**
     * "Download and replace": baixa de novo e troca a letra que a música já tem, de qualquer tipo.
     * As decisões ignoram o .lrc antigo, e a letra nova toma o lugar das antigas (.ttml e .lrc)
     * depois de gravada. Desligado, a tela só manda músicas sem letra ([Job.only]).
     */
    private val force = prefs.getBoolean("force", false)
    /**
     * "Backup instead of replacing" (só com [force]): antes de gravar a letra nova, as letras antigas
     * da música (.ttml e .lrc) vão para a pasta "old_lyrics" ao lado delas, em vez de serem apagadas.
     */
    private val backup = force && prefs.getBoolean("backup", false)
    /** Pasta old_lyrics já achada ou criada, por pasta de música (chave = pasta mãe + id). */
    private val backupDirs = mutableMapOf<String, String>()
    /** Grava o TTML no formato do Apple Music (tempos absolutos), que o Symfonium entende. */
    private val apple = prefs.getBoolean("apple", false)
    // O LRCLIB pede só a identificação do app (nome, versão e endereço do projeto).
    private val lrclib = if (prefs.getBoolean("lrclib", true)) Lrclib(LRCLIB_UA) else null
    private val c = Job.counts
    private var last = 0L
    /** Músicas cujas letras foram gravadas ou apagadas nesta rodada. */
    private val changed = mutableSetOf<Track>()

    fun run() {
        val only = Job.only
        val list = Job.tracks.filter { only == null || "${it.tree}|${it.docId}" in only }
        eachPausable(list) { processWithRetry(it) }
        Job.current = null
        refreshCache()
    }

    /** A música foi interrompida pela pausa (não é um erro: ela é baixada de novo ao continuar). */
    private class Paused : RuntimeException("paused")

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
                val finished = try { work(t); true } catch (e: Exception) { if (Job.paused) false else throw e }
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
        val only = Job.only
        val list = Job.tracks.filter { only == null || "${it.tree}|${it.docId}" in only }
        // O Fix é pedido de propósito: usa o LRCLIB mesmo com o toggle dele desligado
        val lib = lrclib ?: Lrclib(LRCLIB_UA)
        eachPausable(list) { t ->
            var attempt = 0
            while (true) {
                try { fix(t, lib); break } catch (e: IOException) {
                    if (Job.paused) throw Paused()
                    if (Job.stop || ++attempt > 3) { c.errors++; update(t, State.ERROR, "Network error: ${e.message}"); break }
                    update(t, State.WORKING, "No connection, waiting for the network…")
                    waitForNetwork()
                    Thread.sleep(2000L * attempt)
                } catch (e: Exception) {
                    if (Job.paused) throw Paused()
                    c.errors++; update(t, State.ERROR, "Error: ${e.message}"); break
                }
            }
        }
        Job.current = null
        refreshCache()
    }

    private fun fix(t: Track, lib: Lrclib) {
        val id = t.ttmlId ?: run { c.notFixed++; update(t, State.NOT_FIXED, "Couldn't fix: no TTML lyrics"); return }
        val text = readText(t, id) ?: error("can't read the TTML file")
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) {
            c.notFixed++; update(t, State.NOT_FIXED, "Couldn't fix: no title or artist in tags to search LRCLIB"); return
        }
        update(t, State.WORKING, "Checking LRCLIB…")
        val found = (lib.find(m.title, m.artist, m.album, m.durationSec) as? Lrclib.Outcome.Found)?.lyrics
        if (found == null) { c.notFixed++; update(t, State.NOT_FIXED, "Couldn't fix: not on LRCLIB"); return }
        val r = Uncensor.apply(text, found.plain ?: found.text)
        if (r.replaced == 0) {
            c.notFixed++; update(t, State.NOT_FIXED, "Couldn't fix: LRCLIB has no matching uncensored words"); return
        }
        t.ttmlId = writeSafely(t, t.base + ".ttml", r.text.toByteArray(Charsets.UTF_8), id)
        t.ttmlFacts = TrackInfoReader.ttmlFacts(r.text)
        changed += t
        c.fixed++; c.uncensored += r.replaced; Job.uncensoredTracks += t
        update(t, State.TTML, "Fixed ${r.replaced} of ${r.censored} censored words with LRCLIB")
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
            } catch (e: IOException) {
                if (Job.paused) throw Paused()
                if (Job.stop || ++attempt > 3) {
                    c.errors++; update(t, State.ERROR, "Network error: ${e.message}")
                    return
                }
                update(t, State.WORKING, "No connection, waiting for the network…")
                waitForNetwork()
                Thread.sleep(2000L * attempt)
            } catch (e: Exception) {
                if (Job.paused) throw Paused()
                c.errors++; update(t, State.ERROR, "Error: ${e.message}")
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

    private fun process(t: Track) {
        if (!useLrcRed) { fallback(t, "LRCLIB only (lrc.red is off)"); return }
        val tagIsrc = t.isrc ?: Tags.isrc(t.name, resolver.openInputStream(doc(t, t.docId))!!) { n -> tail(doc(t, t.docId), n) }
        t.isrc = tagIsrc
        var via = ""
        var body: ByteArray
        if (tagIsrc == null) {
            // Sem ISRC nas tags: tenta achar a música no lrc.red pelo título e pelo artista
            val found = searchLrcRed(t) ?: run { fallback(t, "No ISRC in tags"); return }
            update(t, State.WORKING, "Downloading from lrc.red…")
            paceLrcRed()
            body = fromLrcRed(t, found) ?: return
            via = ", found by title (no ISRC in tags)"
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
        if (body.isEmpty()) { fallback(t, "Not on lrc.red"); return }
        decide(t, body, via)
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
                        if (!String(body, 0, minOf(body.size, 200), Charsets.UTF_8).contains("<tt")) {
                            c.errors++; update(t, State.ERROR, "Invalid response from lrc.red"); return null
                        }
                        return body
                    }
                    404 -> return ByteArray(0)
                    429 -> {
                        if (++tries > 3) { c.errors++; update(t, State.ERROR, "lrc.red rate limit"); return null }
                        update(t, State.WORKING, "lrc.red rate limit, waiting 60 s…"); Thread.sleep(60000)
                    }
                    else -> { c.errors++; update(t, State.ERROR, "HTTP error $code from lrc.red"); return null }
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
    private fun decide(t: Track, body: ByteArray, via: String = "") {
        // Formato padrão TTML (não converte de novo o que já está no padrão)
        val std = try {
            TtmlStandard.standardize(body)
        } catch (e: Exception) {
            c.errors++; update(t, State.ERROR, "Not saved: ${e.message}"); return
        }
        var ttml = String(std.data, Charsets.UTF_8)
        val info = TtmlInfo.of(ttml)
        val oldLrc = if (force) null else t.lrcId?.let { readText(t, it) }
        val oldInfo = oldLrc?.let { LrcInfo.of(it) }

        // Regra 5: o .lrc por palavra fica, a menos que o TTML traga mais vozes.
        if (Decision.keepWordLrc(info, oldInfo)) {
            c.keptLrc++
            update(t, State.HAS_LRC, "Kept the existing LRC (the TTML has no extra voices)")
            return
        }

        val lib = if (lrclib != null && Decision.needsLrclib(info)) lookup(t) else null

        var note = via
        if (info.censored > 0 && lib != null) {
            val r = Uncensor.apply(ttml, lib.plain ?: lib.text)
            if (r.replaced > 0) { ttml = r.text; c.uncensored += r.replaced; Job.uncensoredTracks += t; note += ", ${r.replaced} of ${r.censored} censored words fixed" }
        }

        // Regras 1 a 4 (Decision.kt)
        when (val ch = Decision.choose(info, oldInfo, t.lrcId == null || force, lib, t.title, note)) {
            is Decision.Choice.Ttml -> writeTtml(t, ttml, ch.how)
            is Decision.Choice.Lrc -> writeLrc(t, ch.text, ch.how)
            is Decision.Choice.Keep -> { c.keptLrc++; update(t, State.HAS_LRC, ch.why) }
        }
    }

    /** Busca no LRCLIB com as tags da música. Devolve null se não achar ou se faltar título ou artista. */
    private fun lookup(t: Track): Lrclib.Lyrics? {
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) return null
        update(t, State.WORKING, "Checking LRCLIB…")
        return (lrclib?.find(m.title, m.artist, m.album, m.durationSec) as? Lrclib.Outcome.Found)?.lyrics
    }

    private fun writeTtml(t: Track, ttml: String, how: String) {
        // As decisões usam o padrão TTML; o formato Apple é aplicado só na hora de gravar.
        // Marca do app ([AppMark]), para a lista mostrar que a letra foi baixada por ele
        val out = AppMark.markTtml(if (apple) TtmlStandard.toApple(ttml) else ttml)
        backupOld(t)
        t.ttmlId = writeSafely(t, t.base + ".ttml", out.toByteArray(Charsets.UTF_8), t.ttmlId)
        // A sincronia da letra gravada já é conhecida: marca sem ler o arquivo de novo
        t.ttmlFacts = TrackInfoReader.ttmlFacts(out)
        changed += t
        if (force) t.lrcId = deleteOld(t, t.lrcId) // a letra nova substitui o .lrc antigo
        c.ttml++
        // Mostra só o formato final do arquivo, sem a conversão intermediária para o padrão
        update(t, State.TTML, "Downloaded from lrc.red, saved in " + (if (apple) "Apple Music format" else "standard TTML format") + how)
    }

    private fun writeLrc(t: Track, lrc: String, how: String) {
        check(t.lrcId == null || force) { "an .lrc already exists" }
        val text = AppMark.markLrc(if (lrc.endsWith("\n")) lrc else lrc + "\n")
        backupOld(t)
        t.lrcId = writeSafely(t, t.base + ".lrc", text.toByteArray(Charsets.UTF_8), t.lrcId)
        t.lrcFacts = TrackInfoReader.lrcFacts(text)
        changed += t
        if (force) t.ttmlId = deleteOld(t, t.ttmlId) // a letra nova substitui o .ttml antigo
        c.lrcSynced++
        update(t, State.LRC, "Downloaded from LRCLIB" + if (how.isEmpty()) "" else ", $how")
    }

    /**
     * Quando o lrc.red não tem a letra (ou a música não tem ISRC), procura no LRCLIB e grava
     * "<nome da música>.lrc". Só troca um .lrc que já existe no "Download and replace".
     */
    private fun fallback(t: Track, reason: String) {
        val lib = lrclib
        if (lib == null) { c.none++; update(t, State.NONE, reason); return }
        if (t.lrcId != null && !force) { c.hasLrc++; update(t, State.HAS_LRC, "$reason; already has LRC (left as is)"); return }
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) {
            c.none++; update(t, State.NONE, "$reason; no title or artist in tags to search LRCLIB"); return
        }
        update(t, State.WORKING, "$reason; searching LRCLIB…")
        when (val r = lib.find(m.title, m.artist, m.album, m.durationSec)) {
            is Lrclib.Outcome.Found -> {
                val l = r.lyrics
                if (l.synced) {
                    writeLrc(t, Decision.bestLrc(l, WordLrc.lrcLineStarts(l.text), t.title).first, "")
                } else {
                    val plain = AppMark.markLrc(l.text.trimEnd() + "\n")
                    backupOld(t)
                    t.lrcId = writeSafely(t, t.base + ".lrc", plain.toByteArray(Charsets.UTF_8), t.lrcId)
                    t.lrcFacts = TrackInfoReader.lrcFacts(plain)
                    changed += t
                    if (force) t.ttmlId = deleteOld(t, t.ttmlId)
                    c.lrcPlain++
                    update(t, State.LRC, "Downloaded from LRCLIB")
                }
            }
            Lrclib.Outcome.Instrumental -> { c.none++; update(t, State.INSTRUMENTAL, "$reason; instrumental on LRCLIB") }
            Lrclib.Outcome.NotFound -> { c.none++; update(t, State.NONE, if (reason == "Not on lrc.red") "Not on lrc.red or LRCLIB" else "$reason; not on LRCLIB") }
        }
    }

    private class Meta(val title: String?, val artist: String?, val album: String?, val durationSec: Double?)

    /** Título, artista, álbum e duração, lidos pelo próprio Android. */
    private fun meta(t: Track): Meta {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, doc(t, t.docId))
            fun k(key: Int) = r.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            return Meta(
                k(MediaMetadataRetriever.METADATA_KEY_TITLE),
                k(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: k(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                k(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                k(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 },
            )
        } finally {
            try { r.release() } catch (_: IOException) { }
        }
    }

    private fun doc(t: Track, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(t.tree, id)

    /** Apaga uma letra antiga (no "Download and replace"). Devolve null para limpar o id da música. */
    /**
     * Com o backup ligado, move as letras que a música tem para "old_lyrics" (na pasta dela) antes
     * de a letra nova ser gravada: a gravação então não acha nada para substituir nem apagar. Uma
     * letra com o mesmo nome já na pasta de backup não é sobrescrita: a nova cópia ganha outro nome.
     */
    private fun backupOld(t: Track) {
        if (!backup || (t.ttmlId == null && t.lrcId == null)) return
        Job.writing = true
        try {
            val dir = backupDir(t)
            t.ttmlId?.let { id -> moveTo(t, id, t.base + ".ttml", dir); t.ttmlId = null }
            t.lrcId?.let { id -> moveTo(t, id, t.base + ".lrc", dir); t.lrcId = null }
            changed += t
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
     * arquivo com esse nome lá), copia com um nome livre e apaga o original.
     */
    private fun moveTo(t: Track, id: String, name: String, dir: String) {
        try {
            if (DocumentsContract.moveDocument(resolver, doc(t, id), doc(t, t.dirId), doc(t, dir)) != null) return
        } catch (_: Exception) { }
        val bytes = resolver.openInputStream(doc(t, id))?.use { it.readBytes() } ?: error("can't read $name for the backup")
        val copy = DocumentsContract.createDocument(resolver, doc(t, dir), "application/octet-stream", name) ?: error("can't back up $name")
        resolver.openOutputStream(copy, "wt")!!.use { it.write(bytes) }
        DocumentsContract.deleteDocument(resolver, doc(t, id))
    }

    private fun deleteOld(t: Track, id: String?): String? {
        if (id != null) try { DocumentsContract.deleteDocument(resolver, doc(t, id)) } catch (_: Exception) { }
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

    private fun readText(t: Track, id: String): String? = try {
        resolver.openInputStream(doc(t, id))?.use { String(it.readBytes(), Charsets.UTF_8) }
    } catch (_: Exception) { null }

    /** Grava pelo [SafeWrite], na pasta da música. Devolve o id do arquivo novo. */
    private fun writeSafely(t: Track, name: String, data: ByteArray, existingId: String?): String {
        // A pausa não interrompe a thread no meio da gravação (o arquivo nunca fica pela metade)
        Job.writing = true
        try { return SafeWrite.write(resolver, t.tree, t.dirId, name, data, existingId) } finally { Job.writing = false }
    }

    private fun update(t: Track, state: State, s: String) = Job.main.post {
        t.state = state; t.status = s
        Job.listener?.onTrackChanged()
    }

    private fun progress() = Job.main.post {
        Job.listener?.onProgress()
        Job.onNotify?.invoke()
    }
}

/** Gravação segura de arquivos numa pasta (usada pelo download e pelo ajuste de tempo da prévia). */
object SafeWrite {

    private fun doc(tree: Uri, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    /** Nomes e ids dos arquivos da pasta. */
    private fun children(resolver: ContentResolver, tree: Uri, dirId: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId), cols, null, null, null)?.use { c ->
            while (c.moveToNext()) out[c.getString(1) ?: continue] = c.getString(0)
        }
        return out
    }

    /** Apaga da pasta os arquivos com estes nomes, se existirem (temporários de uma gravação interrompida). */
    fun cleanup(resolver: ContentResolver, tree: Uri, dirId: String, names: List<String>) {
        val all = children(resolver, tree, dirId)
        for (n in names) all[n]?.let { DocumentsContract.deleteDocument(resolver, doc(tree, it)) }
    }

    private fun sizeOf(resolver: ContentResolver, uri: Uri): Long = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use {
        if (it.moveToFirst()) it.getLong(0) else -1
    } ?: -1

    /**
     * Grava um arquivo sem nunca deixar um pela metade:
     * 1. escreve tudo em "<nome>.part" na mesma pasta e confere o tamanho;
     * 2. se já existe "<nome>", renomeia o antigo para "<nome>.old";
     * 3. renomeia o ".part" para "<nome>" e apaga o ".old".
     * Se algo falhar no meio, o arquivo antigo continua lá (ou volta ao nome original).
     * Devolve o id do arquivo novo.
     */
    fun write(resolver: ContentResolver, tree: Uri, dirId: String, name: String, data: ByteArray, existingId: String?): String {
        val dir = doc(tree, dirId)
        val names = children(resolver, tree, dirId)
        // Sobras de uma gravação interrompida
        for (stale in listOf("$name.part", "$name.old")) names[stale]?.let { DocumentsContract.deleteDocument(resolver, doc(tree, it)) }

        val part = DocumentsContract.createDocument(resolver, dir, "application/octet-stream", "$name.part")
            ?: error("could not create $name.part")
        try {
            resolver.openOutputStream(part, "wt")!!.use { it.write(data) }
            val size = sizeOf(resolver, part)
            if (size != data.size.toLong()) error("$name.part has $size bytes, expected ${data.size}")
        } catch (e: Exception) {
            try { DocumentsContract.deleteDocument(resolver, part) } catch (_: Exception) { }
            throw e
        }

        val oldId = existingId ?: names[name]
        var oldUri: Uri? = null
        if (oldId != null) {
            oldUri = DocumentsContract.renameDocument(resolver, doc(tree, oldId), "$name.old") ?: error("could not rename the old $name")
        }
        val final = try {
            DocumentsContract.renameDocument(resolver, part, name) ?: error("could not rename $name.part")
        } catch (e: Exception) {
            oldUri?.let { try { DocumentsContract.renameDocument(resolver, it, name) } catch (_: Exception) { } }
            throw e
        }
        val finalName = resolver.query(final, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        if (finalName != name) error("saved as \"$finalName\" instead of \"$name\"")
        oldUri?.let { try { DocumentsContract.deleteDocument(resolver, it) } catch (_: Exception) { } }
        return DocumentsContract.getDocumentId(final)
    }
}
