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
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Carrega as capas dos álbuns para a lista, pequenas e em segundo plano. Usa a imagem da pasta
 * (cover.jpg e parecidas) e, se não houver, a capa embutida na primeira música do álbum.
 *
 * Por que as capas recarregavam ao rolar: o cache na memória era de cada tela e guardava a imagem
 * do tamanho que vinha (miniaturas do Android e capas decodificadas só reduzidas por potência de 2,
 * muitas vezes 4 a 10 vezes maiores que os 52 dp da lista). Poucos álbuns enchiam os 12 MB, as
 * capas mais antigas saíam e eram lidas de novo ao voltar a rolar; e reabrir o app recomeçava tudo.
 *
 * Agora cada capa é reduzida para o tamanho exato da lista (corte quadrado no centro), fica num
 * cache na memória de todo o app e também no disco (`cacheDir/covers/<hash>.jpg`), e não é lida
 * de novo nem depois de reabrir o app.
 */
class CoverLoader(private val ctx: Context, private val sizePx: Int) {

    companion object {
        /** Cache na memória de todo o app (sobrevive à tela recriada). */
        private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
        /** Álbuns sem capa nenhuma (para não tentar de novo a cada rolagem). */
        private val missing = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        private val pool = Executors.newFixedThreadPool(2)
    }

    private val main = Handler(Looper.getMainLooper())
    private val dir = File(ctx.cacheDir, "covers")

    /** Capa já carregada (na memória) para [key], ou null. */
    fun cached(key: String, coverId: String?): Bitmap? = cache.get(cacheKey(key, coverId))

    /** Mostra a capa em [view] (o [key] fica na tag, para não trocar a capa de uma linha reaproveitada). */
    fun load(key: String, tree: Uri, coverId: String?, firstTrackId: String, view: ImageView, placeholder: () -> Unit, show: (Bitmap) -> Unit) {
        val k = cacheKey(key, coverId)
        // Mesma capa já na linha: nada a fazer (evita o placeholder piscando a cada atualização)
        if (view.tag == k && view.getTag(R.id.cover_shown) == true) return
        view.tag = k
        view.setTag(R.id.cover_shown, false)
        cache.get(k)?.let { show(it); view.setTag(R.id.cover_shown, true); return }
        placeholder()
        if (k in missing) return
        pool.execute {
            val bmp = try { fromDisk(k) ?: (fromFile(tree, coverId) ?: embedded(tree, firstTrackId))?.let { square(it) }?.also { toDisk(k, it) } } catch (_: Exception) { null }
            main.post {
                if (bmp == null) { missing += k; return@post }
                cache.put(k, bmp)
                if (view.tag == k) { show(bmp); view.setTag(R.id.cover_shown, true) }
            }
        }
    }

    private fun cacheKey(key: String, coverId: String?) = "$key|${coverId ?: ""}|$sizePx"

    private fun file(k: String): File {
        val md = MessageDigest.getInstance("MD5").digest(k.toByteArray())
        return File(dir, md.joinToString("") { "%02x".format(it) } + ".jpg")
    }

    private fun fromDisk(k: String): Bitmap? {
        val f = file(k)
        return if (f.isFile) BitmapFactory.decodeFile(f.path) else null
    }

    private fun toDisk(k: String, bmp: Bitmap) {
        try {
            dir.mkdirs()
            val f = file(k)
            val tmp = File(f.path + ".part")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            tmp.renameTo(f)
        } catch (_: Exception) { }
    }

    /** Corte quadrado no centro, no tamanho exato da lista. */
    private fun square(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        if (side <= 0) return src
        val x = (src.width - side) / 2; val y = (src.height - side) / 2
        val cropped = if (src.width == side && src.height == side) src else Bitmap.createBitmap(src, x, y, side, side)
        return if (side == sizePx) cropped else Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true)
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
