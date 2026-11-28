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

    private fun process(t: Track) {
        if (!hasContact) { fallback(t, "LRCLIB only (no contact for lrc.red)"); return }
        val isrc = t.isrc ?: Tags.isrc(t.name, resolver.openInputStream(doc(t, t.docId))!!)
        t.isrc = isrc
        if (isrc == null) {
            fallback(t, "No ISRC in tags")
            return
        }
        update(t, State.WORKING, "Downloading from lrc.red…")
        val wait = 1050 - (System.currentTimeMillis() - last)
        if (wait > 0) Thread.sleep(wait)
        last = System.currentTimeMillis()
        val body = fromLrcRed(t, isrc) ?: return
        if (body.isEmpty()) { fallback(t, "Not on lrc.red"); return }
        decide(t, body)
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
    private fun decide(t: Track, body: ByteArray) {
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
        if (oldInfo?.sync == Sync.WORD && !(info.voiceScore > oldInfo.voiceScore && info.voiceScore >= 2)) {
            c.keptLrc++
            update(t, State.HAS_LRC, "Kept the word-synced LRC (the TTML has no extra voices)")
            return
        }

        // O LRCLIB só é consultado quando ajuda: TTML sem tempo por palavra ou com asteriscos.
        val lib = if (lrclib != null && (info.sync != Sync.WORD || info.censored > 0)) lookup(t) else null

        var note = ""
        if (info.censored > 0 && lib != null) {
            val r = Uncensor.apply(ttml, lib.plain ?: lib.text)
            if (r.replaced > 0) { ttml = r.text; c.uncensored += r.replaced; note = ", ${r.replaced} of ${r.censored} censored words fixed" }
        }

        when (info.sync) {
            Sync.WORD -> writeTtml(t, ttml, std.action.label + note)
            Sync.NONE -> when {
                // Regra 2: quem tem tempo ganha
                oldInfo != null && oldInfo.sync != Sync.NONE -> {
                    c.keptLrc++; update(t, State.HAS_LRC, "The TTML has no timing; kept the synced LRC")
                }
                lib != null && lib.synced && (t.lrcId == null || force) -> {
                    val (lrc, word) = bestLrc(lib, WordLrc.lrcLineStarts(lib.text), t)
                    writeLrc(t, lrc, if (word) "word-synced, the TTML had no timing" else "line-synced, the TTML had no timing")
                }
                else -> writeTtml(t, ttml, "no timing anywhere, saved the text$note")
            }
            Sync.LINE -> {
                // Regra 3: LRCLIB por palavra, se os tempos baterem com as linhas do TTML
                val words = lib?.takeIf { it.hasWordSync && (t.lrcId == null || force) }?.lyricsfile?.let { WordLrc.parse(it) }
                if (words != null && WordLrc.agrees(words, info.lineStarts)) {
                    writeLrc(t, WordLrc.toLrc(words, t.title, null), "word-synced, better than the line-synced TTML")
                } else {
                    writeTtml(t, ttml, std.action.label + ", line-synced" + note) // Regra 4
                }
            }
        }
    }

    /** Busca no LRCLIB com as tags da música. Devolve null se não achar ou se faltar título ou artista. */
    private fun lookup(t: Track): Lrclib.Lyrics? {
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) return null
        update(t, State.WORKING, "Checking LRCLIB…")
        return (lrclib?.find(m.title, m.artist, m.album, m.durationSec) as? Lrclib.Outcome.Found)?.lyrics
    }

    /**
     * O melhor .lrc do LRCLIB: por palavra, se os tempos baterem com a referência; senão, por linha.
     * Devolve o texto e se é por palavra.
     */
    private fun bestLrc(lib: Lrclib.Lyrics, reference: List<Pair<String, Double>>, t: Track): Pair<String, Boolean> {
        val words = lib.takeIf { it.hasWordSync }?.lyricsfile?.let { WordLrc.parse(it) }
        if (words != null && WordLrc.agrees(words, reference)) return WordLrc.toLrc(words, t.title, null) to true
        return lib.text to false
    }

    private fun writeTtml(t: Track, ttml: String, how: String) {
        // As decisões usam o padrão TTML; o formato Apple é aplicado só na hora de gravar.
        val out = if (apple) TtmlStandard.toApple(ttml) else ttml
        t.ttmlId = writeSafely(t, t.base + ".ttml", out.toByteArray(Charsets.UTF_8), t.ttmlId)
        if (force) t.lrcId = deleteOld(t, t.lrcId) // a letra nova substitui o .lrc antigo
        c.ttml++
        update(t, State.TTML, "Downloaded from lrc.red, " + (if (apple) "saved in Apple Music format, " else "") + how)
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
                    val (lrc, word) = bestLrc(l, WordLrc.lrcLineStarts(l.text), t)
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
