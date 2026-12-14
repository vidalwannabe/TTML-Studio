package com.vidal.ttmldownloader.download.sources

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.model.*
import com.vidal.ttmldownloader.net.*
import com.vidal.ttmldownloader.preferences.DownloadPreferences
import com.vidal.ttmldownloader.scan.Tags
import java.io.IOException
import kotlin.math.abs

internal class Meta(val title: String?, val artist: String?, val album: String?, val durationSec: Double?)

internal data class SourceLyrics(val name: String, val text: String, val info: TtmlInfo? = null, val zarz: ZarzLyrics.Result? = null) {
    val file get() = if (info != null) "source.ttml" else "source.lrc"
}

internal class Sources(
    val lyrics: List<SourceLyrics>,
    val instrumental: Boolean,
)

internal class SourceCollector(
    private val ctx: Context, private val options: DownloadPreferences,
    private val update: (Track, State, String) -> Unit,
) {
    private val resolver = ctx.contentResolver
    private val ua = Downloader.LRCRED_UA
    private val apple = AppleTrackResolver(ctx, update)
    private val zarz = ZarzLyrics(Downloader.LRCLIB_UA)
    private val extras = options.extras
    private val lrcRedPace = Net.pacer(1050L)
    private val lrcRedSearch = LrcRedSearch(ua, lrcRedPace)
    private val metaCache = HashMap<String, Meta>()
    private var lastLookup: Pair<String, Lrclib.Outcome>? = null

    fun flush() = apple.flush()

    fun lookup(t: Track, lib: Lrclib): Lrclib.Outcome {
        lastLookup?.takeIf { it.first == t.key }?.let { return it.second }
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) return Lrclib.Outcome.NotFound
        update(t, State.WORKING, "Checking LRCLIB…")
        return lib.find(m.title, m.artist, m.album, m.durationSec).also { lastLookup = t.key to it }
    }

    fun collect(t: Track, lib: Lrclib?): Sources {
        var failure: Exception? = null
        fun <T> attempt(action: () -> T): T? = try {
            if (Job.stop || Job.paused) throw InterruptedException()
            action()
        } catch (e: Exception) {
            if (Job.stop || Job.paused || e is InterruptedException) throw e
            failure = e
            null
        }
        fun prepare(name: String, bytes: ByteArray, result: ZarzLyrics.Result? = null): SourceLyrics {
            val text = TtmlStandard.prepare(bytes, options.apple).data.decodeToString()
            val info = TtmlInfo.of(text)
            require(info.lines > 0) { "Empty response from $name" }
            return SourceLyrics(name, text, info, result)
        }
        val sources = Decision.collect(options, t.title,
            red = { attempt { red(t)?.let { prepare("lrc.red", it) } } },
            apple = { attempt { fromZarz(t)?.let { prepare("Apple Music (Zarz)", it.ttml, it) } } },
            library = { attempt { lib?.let { lookup(t, it) } } },
        )
        if (sources.lyrics.isEmpty()) failure?.let { throw it }
        return sources
    }

    private fun searchLrcRed(t: Track): String? {
        val m = meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) return null
        update(t, State.WORKING, "Searching lrc.red by title…")
        return lrcRedSearch.find(m.title, m.artist, m.durationSec)
    }

    private fun red(t: Track): ByteArray? {
        var body: ByteArray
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
                return null
            } else {
                update(t, State.WORKING, "Downloading from lrc.red…")
                body = fromLrcRed(t, found)
            }
        } else {
            update(t, State.WORKING, "Downloading from lrc.red…")
            body = fromLrcRed(t, tagIsrc)
            if (body.isEmpty()) {
                // O ISRC das tags não está no lrc.red: a música pode estar lá com outro ISRC
                val found = searchLrcRed(t)
                if (found != null && found != tagIsrc) {
                    update(t, State.WORKING, "Downloading from lrc.red…")
                    body = fromLrcRed(t, found)
                }
            }
        }
        return body.takeIf { it.isNotEmpty() }
    }

    private fun fromLrcRed(t: Track, isrc: String): ByteArray {
        val body =
            Net.get(
                url = "https://lrc.red/s/$isrc.ttml",
                userAgent = ua,
                label = "lrc.red",
                pace = lrcRedPace,
                retryAfter = { 60L },
                on429 = { update(t, State.WORKING, "lrc.red rate limit, waiting 60 s…") },
            ) ?: return ByteArray(0)
        // A tag <tt pode vir depois de um comentário ou cabeçalho longo
        if (!String(body, 0, minOf(body.size, 65536), Charsets.UTF_8).contains("<tt")) {
            error("Invalid response from lrc.red")
        }
        return body
    }

    private fun fromZarz(t: Track): ZarzLyrics.Result? {
        val m = meta(t)
        val trackId = apple.resolve(t, m) ?: return null
        update(t, State.WORKING, "Downloading from Apple Music (Zarz)…")
        val res = zarz.fetch(trackId, false,
            extras.translation.language.takeIf { extras.translation.enabled }.orEmpty(), extras.romanization.script) ?: return null
        if (m.durationSec != null && res.durationSec != null && abs(res.durationSec - m.durationSec) > 3.0) {
            return null
        }
        return res
    }

    /**
     * Título, artista, álbum e duração. Com "Group using tags", vêm do MediaStore (sem abrir o
     * arquivo; se a leitura dele estiver em andamento, espera ela terminar); sem a opção, ou com a
     * música fora do índice, são lidos do arquivo pelo próprio Android.
     */
    fun meta(t: Track): Meta = metaCache.getOrPut(t.key) {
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

}
