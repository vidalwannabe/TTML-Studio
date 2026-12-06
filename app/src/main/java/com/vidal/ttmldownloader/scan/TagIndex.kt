package com.vidal.ttmldownloader.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.provider.MediaStore
import com.vidal.ttmldownloader.model.Track
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Dados das músicas lidos do MediaStore (tags, duração e id no índice) (o índice de músicas do Android) para
 * o "Group using tags". Uma consulta só traz as tags da biblioteca inteira, sem abrir os arquivos.
 *
 * Cada música do app (achada pelas pastas escolhidas) é ligada à linha do MediaStore pelo caminho
 * do arquivo, montado a partir do id do documento ("primary:Music/…" → /storage/emulated/0/Music/…;
 * cartão SD "1234-5678:Music/…" → /storage/1234-5678/Music/…). Músicas fora do índice (pastas com
 * .nomedia, ainda não indexadas ou de outro provedor) ficam sem tags e são agrupadas pela pasta.
 */
object TagIndex {

    /** Permissão de leitura das músicas: "Músicas e áudio" no Android 13+, armazenamento antes. */
    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun granted(ctx: Context) = ctx.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED

    /** Caminho do arquivo da música, ou null se o documento não for do armazenamento do aparelho. */
    @Suppress("DEPRECATION")
    fun path(t: Track): String? {
        val id = t.docId
        val i = id.indexOf(':')
        if (i <= 0) return null
        val volume = id.substring(0, i)
        val rest = id.substring(i + 1).trimStart('/')
        return when {
            volume.equals("primary", ignoreCase = true) ->
                android.os.Environment.getExternalStorageDirectory().absolutePath + "/" + rest
            volume.equals("home", ignoreCase = true) ->
                android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS).absolutePath + "/" + rest
            else -> "/storage/$volume/$rest"
        }
    }

    private class Row(val media: Track.Media, val modifiedSec: Long)

    /** Tag de verdade (o MediaStore põe "<unknown>" quando falta). */
    private fun tag(s: String?) = s?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }

    /** Todas as músicas do índice, pelo caminho em minúsculas. */
    @Suppress("DEPRECATION")
    private fun query(ctx: Context): Map<String, Row> {
        val out = HashMap<String, Row>()
        val base = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_MODIFIED,
        )
        // A coluna do artista do álbum nem sempre existe nos Androids antigos: sem ela, consulta sem
        val cursor = try {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, base + "album_artist", null, null, null)
        } catch (_: Exception) {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, base, null, null, null)
        } ?: return out
        cursor.use { c ->
            val id = c.getColumnIndex(MediaStore.Audio.Media._ID)
            val data = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val title = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val album = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val track = c.getColumnIndex(MediaStore.Audio.Media.TRACK)
            val duration = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
            val modified = c.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
            val albumArtist = c.getColumnIndex("album_artist")
            while (c.moveToNext()) {
                val path = c.getString(data) ?: continue
                // Sem a tag de título, o MediaStore usa o nome do arquivo: só descarta se não houver outras tags
                val fileBase = path.substringAfterLast('/').substringBeforeLast('.')
                val artistVal = tag(c.getString(artist))
                val albumArtistVal = if (albumArtist >= 0) tag(c.getString(albumArtist)) else null
                val albumVal = tag(c.getString(album))
                val trackVal = if (c.isNull(track)) null else c.getInt(track).takeIf { it > 0 }
                val hasOtherTags = artistVal != null || albumArtistVal != null || albumVal != null || trackVal != null
                out[path.lowercase()] = Row(
                    Track.Media(
                        c.getLong(id),
                        tag(c.getString(title))?.takeIf { hasOtherTags || it != fileBase },
                        artistVal,
                        albumArtistVal,
                        albumVal,
                        trackVal,
                        if (c.isNull(duration)) null else c.getLong(duration).takeIf { it > 0 },
                    ),
                    c.getLong(modified),
                )
            }
        }
        return out
    }

    /**
     * Pede ao Android que releia [paths] e espera ele terminar (até 2 minutos). Fora da thread
     * principal.
     */
    private fun rescanFiles(ctx: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        for (batch in paths.chunked(200)) {
            val left = CountDownLatch(batch.size)
            MediaScannerConnection.scanFile(ctx, batch.toTypedArray(), null) { _, _ -> left.countDown() }
            left.await(2, TimeUnit.MINUTES)
        }
    }

    /** Uma leitura em andamento: o download espera ela terminar ([awaitIdle]). */
    private val lock = Object()
    @Volatile private var running = 0

    private class Prefetch(val atMs: Long, val latch: CountDownLatch, @Volatile var rows: Map<String, Row>? = null)
    @Volatile private var prefetched: Prefetch? = null
    private val prefetchLock = Any()

    /** Pré-carrega o índice do MediaStore em paralelo ao scan do cache na abertura do app. */
    fun prefetch(ctx: Context) {
        if (!granted(ctx)) return
        val now = android.os.SystemClock.uptimeMillis()
        synchronized(prefetchLock) {
            val cur = prefetched
            if (cur != null && now - cur.atMs < 15_000L) return
            val p = Prefetch(now, CountDownLatch(1))
            prefetched = p
            val app = ctx.applicationContext
            Thread {
                try {
                    p.rows = query(app)
                } catch (_: Exception) {
                } finally {
                    p.latch.countDown()
                }
            }.start()
        }
    }

    /** Espera a leitura em andamento terminar (até [timeoutMs]). Fora da thread principal. */
    fun awaitIdle(timeoutMs: Long = 30_000) {
        val until = System.currentTimeMillis() + timeoutMs
        synchronized(lock) {
            while (running > 0) {
                val left = until - System.currentTimeMillis()
                if (left <= 0) return
                lock.wait(left)
            }
        }
    }

    /** Resultado de [load]: se leu, e as músicas que o Android releu (as capas delas são lidas de novo). */
    class Result(val ok: Boolean, val reread: List<Track>)

    /**
     * Põe em cada música de [tracks] os dados do MediaStore (id, título, artista, artista do álbum,
     * álbum, faixa e duração). Com [refresh] (botão Rescan), antes pede ao Android que releia as
     * músicas modificadas depois de indexadas e as que ainda não estão no índice. Fora da thread
     * principal. Sem a permissão, não lê nada.
     */
    private fun load(ctx: Context, tracks: List<Track>, refresh: Boolean): Result {
        try {
            if (!granted(ctx)) return Result(false, emptyList())
            val p = synchronized(prefetchLock) {
                if (refresh) {
                    prefetched = null
                    null
                } else {
                    val cur = prefetched
                    if (cur != null && android.os.SystemClock.uptimeMillis() - cur.atMs < 15_000L) {
                        prefetched = null
                        cur
                    } else null
                }
            }
            var rows = if (p != null) {
                try { p.latch.await(15, TimeUnit.SECONDS) } catch (_: InterruptedException) { }
                p.rows ?: try { query(ctx) } catch (_: Exception) { return Result(false, emptyList()) }
            } else {
                try { query(ctx) } catch (_: Exception) { return Result(false, emptyList()) }
            }
            val reread = ArrayList<Track>()
            if (refresh) {
                val stale = tracks.mapNotNull { t ->
                    val p = path(t) ?: return@mapNotNull null
                    val r = rows[p.lowercase()]
                    // Datas do MediaStore em segundos; 2 s de folga para arredondamentos
                    if (r == null || t.mtime / 1000 > r.modifiedSec + 2) t to p else null
                }
                if (stale.isNotEmpty()) {
                    try { rescanFiles(ctx, stale.map { it.second }); rows = query(ctx); stale.mapTo(reread) { it.first } } catch (_: Exception) { }
                }
            }
            for (t in tracks) t.setMedia(path(t)?.let { rows[it.lowercase()] }?.media)
            return Result(true, reread)
        } finally {
            synchronized(lock) { running--; lock.notifyAll() }
        }
    }

    /**
     * Lê em segundo plano ([load]) e chama [done] na thread principal. A leitura conta como "em
     * andamento" desde já: um download que comece logo depois espera por ela.
     */
    fun loadAsync(ctx: Context, tracks: List<Track>, refresh: Boolean, done: (Result) -> Unit) {
        synchronized(lock) { running++ }
        val app = ctx.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            val r = try { load(app, tracks, refresh) } catch (_: Exception) { Result(false, emptyList()) } // load() já descontou a leitura
            main.post { done(r) }
        }.start()
    }
}
