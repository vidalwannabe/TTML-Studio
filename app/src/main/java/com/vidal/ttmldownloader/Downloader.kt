package com.vidal.ttmldownloader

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
    var noIsrc = 0; var errors = 0; var skipped = 0; var keptLrc = 0; var uncensored = 0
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
        const val LRCLIB_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader)"
    }

    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val resolver = ctx.contentResolver
    /** Sem e-mail e link, o lrc.red não é usado (ele exige um contato); só o LRCLIB. */
    private val hasContact = prefs.getString("email", "")!!.contains('@') && prefs.getString("link", "")!!.isNotBlank()
    private val ua = if (hasContact) "TtmlDownloader/1.0 (+${prefs.getString("link", "")}; ${prefs.getString("email", "")})"
        else "TtmlDownloader/1.0"
    /**
     * "Download and replace" (Force download): baixa de novo e substitui as letras que a música já tem. As decisões ignoram
     * o .lrc antigo, e a letra nova toma o lugar das antigas (.ttml e .lrc) depois de gravada.
     */
    private val force = prefs.getBoolean("force", false)
    private val skip = prefs.getBoolean("skip", true) && !force
    /** Grava o TTML no formato do Apple Music (tempos absolutos), que o Symfonium entende. */
    private val apple = prefs.getBoolean("apple", false)
    // O LRCLIB pede só a identificação do app (nome, versão e link do projeto), não o contato de quem usa.
    private val lrclib = if (prefs.getBoolean("lrclib", true)) Lrclib(LRCLIB_UA) else null
    private val c = Job.counts
    private var last = 0L

    fun run() {
        val list = Job.tracks.toList()
        for (t in list) {
            if (Job.stop) break
            if (skip && t.ttmlId != null) {
                c.skipped++; update(t, State.SKIPPED, "Already has TTML, skipped")
            } else {
                Job.current = t
                progress()
                processWithRetry(t)
            }
            Job.done++
            progress()
        }
        Job.current = null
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
                if (Job.stop || ++attempt > 3) {
                    c.errors++; update(t, State.ERROR, "Network error: ${e.message}")
                    return
                }
                update(t, State.WORKING, "No connection, waiting for the network…")
                waitForNetwork()
                Thread.sleep(2000L * attempt)
            } catch (e: Exception) {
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
        if (!hasContact) { fallback(t, "LRCLIB only (no contact for lrc.red)"); return }
        val tagIsrc = t.isrc ?: Tags.isrc(t.name, resolver.openInputStream(doc(t, t.docId))!!)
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
            val con = URL("https://lrc.red/s/$isrc.ttml").openConnection() as HttpURLConnection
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
                con.disconnect()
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
     * O .lrc que já existe nunca é apagado nem trocado, a não ser no Force download.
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
            update(t, State.HAS_LRC, "Kept the word-synced LRC (the TTML has no extra voices)")
            return
        }

        val lib = if (lrclib != null && Decision.needsLrclib(info)) lookup(t) else null

        var note = via
        if (info.censored > 0 && lib != null) {
            val r = Uncensor.apply(ttml, lib.plain ?: lib.text)
            if (r.replaced > 0) { ttml = r.text; c.uncensored += r.replaced; note += ", ${r.replaced} of ${r.censored} censored words fixed" }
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
        val out = if (apple) TtmlStandard.toApple(ttml) else ttml
        t.ttmlId = writeSafely(t, t.base + ".ttml", out.toByteArray(Charsets.UTF_8), t.ttmlId)
        if (force) t.lrcId = deleteOld(t, t.lrcId) // a letra nova substitui o .lrc antigo
        c.ttml++
        // Mostra só o formato final do arquivo, sem a conversão intermediária para o padrão
        update(t, State.TTML, "Downloaded from lrc.red, saved in " + (if (apple) "Apple Music format" else "standard TTML format") + how)
    }

    private fun writeLrc(t: Track, lrc: String, how: String) {
        check(t.lrcId == null || force) { "an .lrc already exists" }
        val text = if (lrc.endsWith("\n")) lrc else lrc + "\n"
        t.lrcId = writeSafely(t, t.base + ".lrc", text.toByteArray(Charsets.UTF_8), t.lrcId)
        if (force) t.ttmlId = deleteOld(t, t.ttmlId) // a letra nova substitui o .ttml antigo
        c.lrcSynced++
        update(t, State.LRC, "Downloaded from LRCLIB, $how")
    }

    /**
     * Quando o lrc.red não tem a letra (ou a música não tem ISRC), procura no LRCLIB e grava
     * "<nome da música>.lrc". Nunca mexe num .lrc que já existe.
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
                    val (lrc, word) = Decision.bestLrc(l, WordLrc.lrcLineStarts(l.text), t.title)
                    writeLrc(t, lrc, if (word) "word-synced" else "line-synced")
                } else {
                    t.lrcId = writeSafely(t, t.base + ".lrc", (l.text.trimEnd() + "\n").toByteArray(Charsets.UTF_8), t.lrcId)
                    if (force) t.ttmlId = deleteOld(t, t.ttmlId)
                    c.lrcPlain++
                    update(t, State.LRC, "Downloaded from LRCLIB, plain text, no timing")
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

    /** Apaga uma letra antiga (no Force download). Devolve null para limpar o id da música. */
    private fun deleteOld(t: Track, id: String?): String? {
        if (id != null) try { DocumentsContract.deleteDocument(resolver, doc(t, id)) } catch (_: Exception) { }
        return null
    }

    private fun readText(t: Track, id: String): String? = try {
        resolver.openInputStream(doc(t, id))?.use { String(it.readBytes(), Charsets.UTF_8) }
    } catch (_: Exception) { null }

    /** Nomes e ids dos arquivos da pasta da música. */
    private fun children(t: Track): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(t.tree, t.dirId), cols, null, null, null)?.use { c ->
            while (c.moveToNext()) out[c.getString(1) ?: continue] = c.getString(0)
        }
        return out
    }

    private fun sizeOf(uri: Uri): Long = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use {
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
    private fun writeSafely(t: Track, name: String, data: ByteArray, existingId: String?): String {
        val dir = doc(t, t.dirId)
        val names = children(t)
        // Sobras de uma gravação interrompida
        for (stale in listOf("$name.part", "$name.old")) names[stale]?.let { DocumentsContract.deleteDocument(resolver, doc(t, it)) }

        val part = DocumentsContract.createDocument(resolver, dir, "application/octet-stream", "$name.part")
            ?: error("could not create $name.part")
        try {
            resolver.openOutputStream(part, "wt")!!.use { it.write(data) }
            val size = sizeOf(part)
            if (size != data.size.toLong()) error("$name.part has $size bytes, expected ${data.size}")
        } catch (e: Exception) {
            try { DocumentsContract.deleteDocument(resolver, part) } catch (_: Exception) { }
            throw e
        }

        val oldId = existingId ?: names[name]
        var oldUri: Uri? = null
        if (oldId != null) {
            oldUri = DocumentsContract.renameDocument(resolver, doc(t, oldId), "$name.old") ?: error("could not rename the old $name")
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

    private fun update(t: Track, state: State, s: String) = Job.main.post {
        t.state = state; t.status = s
        Job.listener?.onTrackChanged()
    }

    private fun progress() = Job.main.post {
        Job.listener?.onProgress()
        Job.onNotify?.invoke()
    }
}
