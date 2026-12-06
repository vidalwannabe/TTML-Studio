package com.vidal.ttmldownloader.scan

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.JsonReader
import android.util.JsonWriter
import com.vidal.ttmldownloader.download.Downloader
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.model.Track
import java.io.File

/**
 * Procura as músicas nas pastas escolhidas e guarda o que leu em `scan_cache.json`.
 *
 * Da próxima vez, uma pasta sem subpastas (como a pasta de um álbum) só é lida de novo se a data
 * de modificação dela mudou, ou seja, se algum arquivo entrou, saiu ou mudou de nome. Pastas com
 * subpastas (como a de um artista) são sempre lidas, porque é nelas que aparece a data de cada
 * subpasta. Assim, numa biblioteca organizada por artista/álbum, o refresh lê só as pastas dos
 * artistas e as dos álbuns que mudaram.
 *
 * Com [ignoreCache] (botão Rescan), nada do que foi guardado é usado: todas as pastas são lidas de novo.
 */
class Scanner(private val ctx: Context, ignoreCache: Boolean = false) {

    private class Entry(val id: String, val name: String, val isDir: Boolean, val mtime: Long)
    private class Dir(val mtime: Long, val entries: List<Entry>) {
        // Pastas ignoradas (old_lyrics, ocultas) não contam: um álbum com backup continua sendo reaproveitado
        val hasSubdirs get() = entries.any { it.isDir && !skipDir(it.name) }
    }

    class Result(val tracks: List<Track>, val counts: Map<String, Int>, val read: Int, val reused: Int, val errors: List<String>)

    private val file = File(ctx.filesDir, "scan_cache.json")

    companion object {
        /** Nomes de capa procurados na pasta do álbum, nesta ordem. */
        /**
         * Pastas que o app ignora: as ocultas (começam com ".") e as de backup das letras
         * substituídas ([Downloader.BACKUP_DIR], "old_lyrics").
         */
        fun skipDir(name: String) = name.startsWith(".") || name.equals(Downloader.BACKUP_DIR, ignoreCase = true)

        /** No lugar do .ttml: o mesmo TTML com extensão .xml. */
        val TTML_ALT = listOf(".xml")
        val TTML_NEAR = listOf(".ttml", ".xml")
        /** No lugar do .lrc: LRC estendido, YRC, WebVTT, SRT e texto puro, nesta ordem. */
        val LRC_ALT = listOf(".elrc", ".yrc", ".vtt", ".srt", ".txt")
        val LRC_NEAR = listOf(".lrc", ".elrc")

        val COVER_NAMES = listOf("cover.jpg", "cover.jpeg", "cover.png", "folder.jpg", "folder.png", "front.jpg", "front.png", "album.jpg", "albumart.jpg")
    }
    private val old = if (ignoreCache) emptyMap() else load()
    private val fresh: MutableMap<String, Dir> = java.util.concurrent.ConcurrentHashMap()
    private val read = java.util.concurrent.atomic.AtomicInteger(0)
    private val reused = java.util.concurrent.atomic.AtomicInteger(0)
    /** Avisado a cada música achada, com o total até agora (para mostrar a contagem subindo). */
    private var onFound: ((Int) -> Unit)? = null
    /**
     * Pastas já lidas em paralelo por [prefetch] (chave = pasta mãe + id). A montagem da lista
     * ([walk]) usa estas e não lê nada do celular. Pastas que deram erro ficam em [failed].
     */
    private val prefetched: MutableMap<String, Dir> = java.util.concurrent.ConcurrentHashMap()
    private val failed: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()

    /**
     * [useCacheOnly]: monta a lista só com o que está guardado, sem ler o celular (abre o app na hora).
     * Devolve null nesse modo se faltar alguma pasta no que está guardado.
     */
    fun scan(folders: List<MusicFolder>, useCacheOnly: Boolean = false, onFound: ((Int) -> Unit)? = null): Result? {
        this.onFound = onFound
        val tracks = mutableListOf<Track>()
        val counts = mutableMapOf<String, Int>()
        val errors = mutableListOf<String>()
        // Lê todas as pastas antes, várias ao mesmo tempo; depois monta a lista na ordem de sempre
        if (!useCacheOnly) prefetch(folders)
        for (f in folders) {
            val before = tracks.size
            try {
                if (!walk(f.tree, f.docId, listOf(f.name), tracks, useCacheOnly, errors)) return null
            } catch (e: Exception) {
                errors += "${f.path}: ${e.message}"
            }
            // Pasta escolhida de onde cada música veio (para o filtro por pasta)
            for (i in before until tracks.size) tracks[i].root = f.docId
            counts[f.docId] = tracks.size - before
        }
        if (!useCacheOnly) save()
        return Result(tracks, counts, read.get(), reused.get(), errors)
    }

    /** Leituras de pasta ao mesmo tempo. Cada leitura é um pedido ao Android que passa a maior parte do tempo esperando. */
    private val threads = 6

    /**
     * Lê as pastas escolhidas e todas as de dentro, [threads] por vez, e guarda em [prefetched].
     * Usa a mesma regra de [walk] para reaproveitar o que foi guardado: uma pasta sem subpastas
     * e com a mesma data de modificação não é lida de novo. Avisa [onFound] com o número de
     * músicas achadas até agora (a ordem da lista é montada depois, por [walk]).
     */
    private fun prefetch(folders: List<MusicFolder>) {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(threads)
        val pending = java.util.concurrent.atomic.AtomicInteger(0)
        val lock = Object()
        val found = java.util.concurrent.atomic.AtomicInteger(0)
        fun submit(tree: Uri, dirId: String, mtime: Long?) {
            pending.incrementAndGet()
            pool.execute {
                try {
                    val k = key(tree, dirId)
                    val cached = old[k]
                    val dir = if (cached != null && mtime != null && mtime > 0 && cached.mtime == mtime && !cached.hasSubdirs) {
                        reused.incrementAndGet(); cached
                    } else {
                        read.incrementAndGet(); list(tree, dirId, mtime ?: 0)
                    }
                    prefetched[k] = dir
                    val songs = dir.entries.count { !it.isDir && Tags.isAudio(it.name) }
                    if (songs > 0) {
                        val n = found.addAndGet(songs)
                        onFound?.let { cb -> synchronized(lock) { cb(n) } }
                    }
                    for (e in dir.entries) if (e.isDir && !skipDir(e.name)) submit(tree, e.id, e.mtime)
                } catch (e: Exception) {
                    failed[key(tree, dirId)] = e.message ?: e.javaClass.simpleName
                } finally {
                    if (pending.decrementAndGet() == 0) synchronized(lock) { lock.notifyAll() }
                }
            }
        }
        for (f in folders) submit(f.tree, f.docId, null)
        synchronized(lock) { while (pending.get() > 0) lock.wait(200) }
        pool.shutdown()
    }

    /**
     * Depois de um download: lê de novo só as pastas onde letras foram gravadas ou apagadas e
     * atualiza a lista guardada, para o app abrir com as letras novas sem procurar em tudo.
     * Devolve a data de modificação de cada arquivo dessas pastas (chave = pasta mãe + id).
     * Uma pasta que não dá para ler sai da lista guardada (o app então procura de novo ao abrir).
     */
    fun refreshDirs(dirs: Collection<Pair<Uri, String>>): Map<String, Long> {
        val mtimes = mutableMapOf<String, Long>()
        if (old.isEmpty() || dirs.isEmpty()) return mtimes
        fresh.putAll(old)
        for ((tree, dirId) in dirs.toSet()) {
            val k = key(tree, dirId)
            val cached = old[k] ?: continue
            try {
                // Mantém a data antiga da pasta: a próxima procura vê que ela mudou e lê de novo
                val d = list(tree, dirId, cached.mtime)
                fresh[k] = d
                for (e in d.entries) if (!e.isDir) mtimes[key(tree, e.id)] = e.mtime
            } catch (_: Exception) {
                fresh.remove(k)
            }
        }
        try { save() } catch (_: Exception) { }
        return mtimes
    }

    private fun key(tree: Uri, id: String) = tree.toString() + "|" + id

    /**
     * Letra com outro nome, quando falta o "<música>.ttml" ou "<música>.lrc": primeiro o mesmo nome
     * com outra extensão ([exts], na ordem); depois um nome que só acrescenta algo antes da extensão
     * ("Música.en.lrc", "Música.flac.lrc", com uma das [near]), desde que não seja o nome de outra
     * música da pasta.
     */
    private fun alternate(files: List<Entry>, base: String, audioBases: Set<String>, exts: List<String>, near: List<String>): Entry? {
        for (ext in exts) files.firstOrNull { it.name.equals(base + ext, ignoreCase = true) }?.let { return it }
        val baseLower = base.lowercase()
        var best: Entry? = null
        for (f in files) {
            val n = f.name
            if (n.length <= base.length + 1 || n[base.length] != '.') continue
            if (best != null && n.length >= best.name.length) continue
            if (!n.startsWith(base, ignoreCase = true)) continue
            if (near.none { n.endsWith(it, ignoreCase = true) }) continue
            val stem = n.substringBeforeLast('.').lowercase()
            if (stem in audioBases || audioBases.any { other -> other != baseLower && stem.startsWith("$other.") }) continue
            best = f
        }
        return best
    }

    /** Lê uma pasta (ou usa a cópia guardada) e desce nas subpastas. Devolve false se faltar cache. */
    private fun walk(
        tree: Uri,
        dirId: String,
        path: List<String>,
        out: MutableList<Track>,
        cacheOnly: Boolean,
        errors: MutableList<String>,
    ): Boolean {
        val k = key(tree, dirId)
        val cached = old[k]
        val dir = if (cacheOnly) {
            cached ?: return false
        } else {
            // Já lida em paralelo por prefetch; em erro de subpasta, preserva o cache antigo e segue para as irmãs
            prefetched[k] ?: run {
                if (cached != null) fresh[k] = cached
                errors += "${path.joinToString("/")}: ${failed[k] ?: "can't read the folder"}"
                return true
            }
        }
        fresh[k] = dir
        val files = dir.entries.filter { !it.isDir }
        fun byExt(ext: String) = files.filter { it.name.endsWith(ext, true) }.associateBy { it.name.substringBeforeLast('.').lowercase() }
        val ttml = byExt(".ttml")
        val lrc = byExt(".lrc")
        val audioBases = files.filter { Tags.isAudio(it.name) }.map { it.name.substringBeforeLast('.').lowercase() }.toSet()
        val folder = path.takeLast(2).joinToString("  ·  ")
        // Capa do álbum: uma imagem comum na pasta (as capas animadas .webp ficam de fora, são pesadas)
        val names = files.associateBy { it.name.lowercase() }
        val cover = COVER_NAMES.firstNotNullOfOrNull { names[it]?.id }
        for (e in dir.entries.sortedBy { it.name.lowercase() }) {
            if (e.isDir) {
                if (skipDir(e.name)) continue
                if (!walk(tree, e.id, path + e.name, out, cacheOnly, errors)) return false
            } else if (Tags.isAudio(e.name)) {
                val base = e.name.substringBeforeLast('.')
                val baseKey = base.lowercase()
                val t = ttml[baseKey] ?: alternate(files, base, audioBases, TTML_ALT, TTML_NEAR)
                val l = lrc[baseKey] ?: alternate(files, base, audioBases, LRC_ALT, LRC_NEAR)
                out.add(Track(tree, dirId, e.id, e.name, folder, t?.id, l?.id, cover, e.mtime, t?.mtime ?: 0, l?.mtime ?: 0).apply {
                    if (t != null && t.name != "$base.ttml") ttmlName = t.name
                    if (l != null && l.name != "$base.lrc") lrcName = l.name
                })
            }
        }
        return true
    }

    private fun list(tree: Uri, dirId: String, mtime: Long): Dir {
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val entries = mutableListOf<Entry>()
        val cursor = ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId), cols, null, null, null)
            ?: throw java.io.IOException("can't open folder")
        cursor.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                entries += Entry(c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, if (c.isNull(3)) 0 else c.getLong(3))
            }
        }
        return Dir(mtime, entries)
    }

    private fun load(): Map<String, Dir> {
        if (!file.isFile) return emptyMap()
        return try {
            JsonReader(file.bufferedReader(Charsets.UTF_8)).use { r ->
                val out = HashMap<String, Dir>(1024)
                r.beginObject()
                while (r.hasNext()) {
                    val k = r.nextName()
                    var mtime = 0L
                    var entries: List<Entry> = emptyList()
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "m" -> mtime = r.nextLong()
                            "e" -> {
                                val list = ArrayList<Entry>()
                                r.beginArray()
                                while (r.hasNext()) {
                                    r.beginArray()
                                    val id = r.nextString()
                                    val name = r.nextString()
                                    val isDir = r.nextInt() == 1
                                    val em = r.nextLong()
                                    while (r.hasNext()) r.skipValue()
                                    r.endArray()
                                    list += Entry(id, name, isDir, em)
                                }
                                r.endArray()
                                entries = list
                            }
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    out[k] = Dir(mtime, entries)
                }
                r.endObject()
                out
            }
        } catch (_: Exception) { emptyMap() }
    }

    private fun save() {
        val tmp = File(file.path + ".part")
        JsonWriter(tmp.bufferedWriter(Charsets.UTF_8)).use { w ->
            w.beginObject()
            for ((k, d) in fresh) {
                w.name(k).beginObject()
                w.name("m").value(d.mtime)
                w.name("e").beginArray()
                for (e in d.entries) {
                    w.beginArray()
                        .value(e.id)
                        .value(e.name)
                        .value(if (e.isDir) 1 else 0)
                        .value(e.mtime)
                        .endArray()
                }
                w.endArray().endObject()
            }
            w.endObject()
        }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
