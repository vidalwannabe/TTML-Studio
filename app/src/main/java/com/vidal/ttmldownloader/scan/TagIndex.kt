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
 * Tags de artista e álbum das músicas, lidas do MediaStore (o índice de músicas do Android) para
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
    fun path(t: Track): String? {
        val id = t.docId
        val i = id.indexOf(':')
        if (i <= 0) return null
        val volume = id.substring(0, i)
        val rest = id.substring(i + 1)
        return if (volume.equals("primary", ignoreCase = true)) "/storage/emulated/0/$rest" else "/storage/$volume/$rest"
    }

    private class Row(val artist: String?, val albumArtist: String?, val album: String?, val modifiedSec: Long)

    /** Tag de verdade (o MediaStore põe "<unknown>" quando falta). */
    private fun tag(s: String?) = s?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }

    /** Todas as músicas do índice, pelo caminho em minúsculas. */
    @Suppress("DEPRECATION")
    private fun query(ctx: Context): Map<String, Row> {
        val out = HashMap<String, Row>()
        val base = arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DATE_MODIFIED)
        // A coluna do artista do álbum nem sempre existe nos Androids antigos: sem ela, consulta sem
        val cursor = try {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, base + "album_artist", null, null, null)
        } catch (_: Exception) {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, base, null, null, null)
        } ?: return out
        cursor.use { c ->
            val data = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val artist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val album = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val modified = c.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
            val albumArtist = c.getColumnIndex("album_artist")
            while (c.moveToNext()) {
                val path = c.getString(data) ?: continue
                out[path.lowercase()] = Row(
                    c.getString(artist),
                    if (albumArtist >= 0) c.getString(albumArtist) else null,
                    c.getString(album),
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
        val left = CountDownLatch(paths.size)
        MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null) { _, _ -> left.countDown() }
        left.await(2, TimeUnit.MINUTES)
    }

    /**
     * Põe em cada música de [tracks] o artista (do álbum; sem ele, o da faixa) e o álbum das tags.
     * Com [refresh] (botão Rescan), antes pede ao Android que releia as músicas modificadas depois
     * de indexadas e as que ainda não estão no índice. Fora da thread principal. Devolve false sem
     * a permissão.
     */
    fun load(ctx: Context, tracks: List<Track>, refresh: Boolean): Boolean {
        if (!granted(ctx)) return false
        var rows = try { query(ctx) } catch (_: Exception) { return false }
        if (refresh) {
            val stale = tracks.mapNotNull { t ->
                val p = path(t) ?: return@mapNotNull null
                val r = rows[p.lowercase()]
                // Datas do MediaStore em segundos; 2 s de folga para arredondamentos
                if (r == null || t.mtime / 1000 > r.modifiedSec + 2) p else null
            }
            if (stale.isNotEmpty()) {
                try { rescanFiles(ctx, stale); rows = query(ctx) } catch (_: Exception) { }
            }
        }
        for (t in tracks) {
            val r = path(t)?.let { rows[it.lowercase()] }
            t.setTags(tag(r?.albumArtist) ?: tag(r?.artist), tag(r?.album))
        }
        return true
    }
}
