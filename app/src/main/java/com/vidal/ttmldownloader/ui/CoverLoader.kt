package com.vidal.ttmldownloader.ui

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
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.model.Track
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
        /**
         * Grande o bastante para todas as capas da biblioteca (elas são carregadas de uma vez no
         * scan, em [prefetch]): um oitavo da memória do app, no mínimo 16 MB. Cada capa tem 52 dp
         * em RGB_565 (sem transparência), cerca de 50 KB.
         */
        private val cache = object : LruCache<String, Bitmap>(maxOf(16 * 1024 * 1024, (Runtime.getRuntime().maxMemory() / 8).toInt())) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
        /** Álbuns sem capa nenhuma (para não tentar de novo a cada rolagem). */
        private val missing = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        private val pool = Executors.newFixedThreadPool(2)

        /** Tamanho das capas da lista (52 dp), o mesmo da MainActivity. */
        fun listSize(ctx: Context) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 52f, ctx.resources.displayMetrics).toInt()

        /**
         * Carrega na memória a capa de todos os álbuns de [tracks] (do disco ou, na primeira vez,
         * da pasta ou da música), para a lista não mostrar capas carregando ao abrir um artista ou
         * rolar. Roda no scan, fora da thread principal; volta quando terminar.
         */
        fun prefetch(ctx: Context, tracks: List<Track>) {
            val loader = CoverLoader(ctx.applicationContext, listSize(ctx))
            val albums = tracks.groupBy { it.albumKey }.values.map { it.first() }
            val workers = Executors.newFixedThreadPool(4)
            for (t in albums) workers.execute { try { loader.fetch(t.albumKey, t.tree, t.coverId, t.docId, if (Track.useTags) t.media?.id else null) } catch (_: Throwable) { } }
            workers.shutdown()
            workers.awaitTermination(2, java.util.concurrent.TimeUnit.MINUTES)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val dir = File(ctx.cacheDir, "covers")

    /** Capa já carregada (na memória) para [key], ou null. */
    fun cached(key: String, coverId: String?): Bitmap? = cache.get(cacheKey(key, coverId))

    /**
     * Mostra a capa em [view] (o [key] fica na tag, para não trocar a capa de uma linha
     * reaproveitada). Com [mediaId] (id da música no MediaStore, com "Group using tags"), a capa
     * embutida vem da miniatura que o Android já guarda, sem abrir o arquivo.
     */
    fun load(key: String, tree: Uri, coverId: String?, firstTrackId: String, view: ImageView, mediaId: Long? = null, placeholder: () -> Unit, show: (Bitmap) -> Unit) {
        val k = cacheKey(key, coverId)
        // Mesma capa já na linha: nada a fazer (evita o placeholder piscando a cada atualização)
        if (view.tag == k && view.getTag(R.id.cover_shown) == true) return
        view.tag = k
        view.setTag(R.id.cover_shown, false)
        cache.get(k)?.let { show(it); view.setTag(R.id.cover_shown, true); return }
        placeholder()
        if (k in missing) return
        pool.execute {
            val bmp = try { fetch(key, tree, coverId, firstTrackId, mediaId) } catch (_: Throwable) { null }
            main.post {
                if (bmp != null && view.tag == k) {
                    show(bmp); view.setTag(R.id.cover_shown, true)
                    // Capa que chegou depois (lida do disco ou do arquivo): aparece com um fade de 180 ms
                    // por cima do placeholder, em vez de trocar de uma vez
                    if (view.isAttachedToWindow) { view.alpha = 0f; view.animate().alpha(1f).setDuration(180).start() }
                }
            }
        }
    }

    /**
     * Como [load], sem View (telas em Compose): [done] recebe a capa, ou null sem capa, na thread
     * principal (na hora, se ela já está na memória).
     */
    fun loadBitmap(key: String, tree: Uri, coverId: String?, firstTrackId: String, mediaId: Long? = null, done: (Bitmap?) -> Unit) {
        val k = cacheKey(key, coverId)
        cache.get(k)?.let { done(it); return }
        if (k in missing) { done(null); return }
        pool.execute {
            val bmp = try { fetch(key, tree, coverId, firstTrackId, mediaId) } catch (_: Throwable) { null }
            main.post { done(bmp) }
        }
    }

    /**
     * Carrega na memória, por trás, a capa do álbum de cada música de [tracks] e chama [done] na
     * thread principal quando todas chegarem (ou depois de 3 s, no máximo).
     */
    fun preload(tracks: List<Track>, done: () -> Unit) {
        val albums = tracks.distinctBy { it.albumKey }
        val tags = Track.useTags
        Thread {
            val workers = Executors.newFixedThreadPool(4)
            for (t in albums) workers.execute { try { fetch(t.albumKey, t.tree, t.coverId, t.docId, if (tags) t.media?.id else null) } catch (_: Throwable) { } }
            workers.shutdown()
            try { workers.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS) } catch (_: InterruptedException) { }
            main.post(done)
        }.start()
    }

    /** Lê a capa (memória, disco ou arquivo) e guarda na memória; null sem capa. Fora da thread principal. */
    private fun fetch(key: String, tree: Uri, coverId: String?, firstTrackId: String, mediaId: Long? = null): Bitmap? {
        val k = cacheKey(key, coverId)
        cache.get(k)?.let { return it }
        if (k in missing) return null
        val bmp = fromDisk(k) ?: (fromFile(tree, coverId) ?: mediaThumb(mediaId) ?: embedded(tree, firstTrackId))?.let { square(it) }?.also { toDisk(k, it) }?.let { compact(it) }
        if (bmp == null) missing += k else cache.put(k, bmp)
        return bmp
    }

    /** Capa sem transparência: metade da memória (cabem todas as capas no cache). */
    private fun compact(b: Bitmap): Bitmap = if (b.config == Bitmap.Config.RGB_565) b else b.copy(Bitmap.Config.RGB_565, false) ?: b

    private fun cacheKey(key: String, coverId: String?) = "$key|${coverId ?: ""}|$sizePx"

    private fun file(k: String): File {
        val md = MessageDigest.getInstance("MD5").digest(k.toByteArray())
        return File(dir, md.joinToString("") { "%02x".format(it) } + ".jpg")
    }

    private fun fromDisk(k: String): Bitmap? {
        val f = file(k)
        return if (f.isFile) BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) else null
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
        // Tamanho desconhecido: não decodifica a imagem inteira (podia ocupar centenas de MB)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }

    /** Miniatura da capa guardada pelo Android (MediaStore, Android 10+), sem abrir a música. */
    private fun mediaThumb(mediaId: Long?): Bitmap? {
        if (mediaId == null || mediaId < 0 || android.os.Build.VERSION.SDK_INT < 29) return null
        return try {
            val uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
            ctx.contentResolver.loadThumbnail(uri, android.util.Size(sizePx, sizePx), null)
        } catch (_: Exception) { null }
    }

    /**
     * Esquece a capa de [key] (na memória e no disco), para ser lida de novo na próxima vez (o
     * Android releu a música e a capa embutida pode ter mudado).
     */
    fun forget(key: String, coverId: String?) {
        val k = cacheKey(key, coverId)
        cache.remove(k)
        missing.remove(k)
        try { file(k).delete() } catch (_: Exception) { }
    }

    private fun embedded(tree: Uri, trackId: String): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, DocumentsContract.buildDocumentUriUsingTree(tree, trackId))
            val bytes = r.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            try { r.release() } catch (_: Exception) { }
        }
    }
}
