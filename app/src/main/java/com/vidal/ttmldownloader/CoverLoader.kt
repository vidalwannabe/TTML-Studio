package com.vidal.ttmldownloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors

/**
 * Carrega as capas dos álbuns para a lista, pequenas e em segundo plano, guardando as já carregadas
 * na memória. Usa a imagem da pasta (cover.jpg e parecidas) e, se não houver, a capa embutida na
 * primeira música do álbum.
 */
class CoverLoader(private val ctx: Context, private val sizePx: Int) {

    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    /** Álbuns sem capa nenhuma (para não tentar de novo a cada rolagem). */
    private val missing = mutableSetOf<String>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    /** Mostra a capa em [view] (o [key] fica na tag, para não trocar a capa de uma linha reaproveitada). */
    fun load(key: String, tree: Uri, coverId: String?, firstTrackId: String, view: ImageView, placeholder: () -> Unit, show: (Bitmap) -> Unit) {
        view.tag = key
        cache.get(key)?.let { show(it); return }
        placeholder()
        if (key in missing) return
        pool.execute {
            val bmp = try { fromFile(tree, coverId) ?: embedded(tree, firstTrackId) } catch (_: Exception) { null }
            main.post {
                if (bmp == null) { missing += key; return@post }
                cache.put(key, bmp)
                if (view.tag == key) show(bmp)
            }
        }
    }

    private fun fromFile(tree: Uri, id: String?): Bitmap? {
        if (id == null) return null
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        // Miniatura pronta do Android, quando houver; senão, decodifica reduzindo
        try {
            DocumentsContract.getDocumentThumbnail(ctx.contentResolver, uri, Point(sizePx, sizePx), null)?.let { return it }
        } catch (_: Exception) { }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }

    private fun embedded(tree: Uri, trackId: String): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, DocumentsContract.buildDocumentUriUsingTree(tree, trackId))
            val bytes = r.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            try { r.release() } catch (_: Exception) { }
        }
    }
}
