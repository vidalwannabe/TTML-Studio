package com.vidal.ttmldownloader

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Procura as músicas nas pastas escolhidas e guarda o que leu em `scan_cache.json`.
 *
 * Da próxima vez, uma pasta sem subpastas (como a pasta de um álbum) só é lida de novo se a data
 * de modificação dela mudou, ou seja, se algum arquivo entrou, saiu ou mudou de nome. Pastas com
 * subpastas (como a de um artista) são sempre lidas, porque é nelas que aparece a data de cada
 * subpasta. Assim, numa biblioteca organizada por artista/álbum, o refresh lê só as pastas dos
 * artistas e as dos álbuns que mudaram.
 */
class Scanner(private val ctx: Context) {

    private class Entry(val id: String, val name: String, val isDir: Boolean, val mtime: Long)
    private class Dir(val mtime: Long, val entries: List<Entry>) {
        val hasSubdirs get() = entries.any { it.isDir }
    }

    class Result(val tracks: List<Track>, val counts: Map<String, Int>, val read: Int, val reused: Int, val errors: List<String>)

    private val file = File(ctx.filesDir, "scan_cache.json")
    private val old = load()
    private val fresh = mutableMapOf<String, Dir>()
    private var read = 0
    private var reused = 0

    /**
     * [useCacheOnly]: monta a lista só com o que está guardado, sem ler o celular (abre o app na hora).
     * Devolve null nesse modo se faltar alguma pasta no que está guardado.
     */
    fun scan(folders: List<MusicFolder>, useCacheOnly: Boolean = false): Result? {
        val tracks = mutableListOf<Track>()
        val counts = mutableMapOf<String, Int>()
        val errors = mutableListOf<String>()
        for (f in folders) {
            val before = tracks.size
            try {
                if (!walk(f.tree, f.docId, null, listOf(f.name), tracks, useCacheOnly)) return null
            } catch (e: Exception) {
                errors += "${f.path}: ${e.message}"
            }
            counts[f.docId] = tracks.size - before
        }
        if (!useCacheOnly) save()
        return Result(tracks, counts, read, reused, errors)
    }

    private fun key(tree: Uri, id: String) = tree.toString() + "|" + id

    /** Lê uma pasta (ou usa a cópia guardada) e desce nas subpastas. Devolve false se faltar cache. */
    private fun walk(tree: Uri, dirId: String, mtime: Long?, path: List<String>, out: MutableList<Track>, cacheOnly: Boolean): Boolean {
        val k = key(tree, dirId)
        val cached = old[k]
        val dir = when {
            cacheOnly -> cached ?: return false
            // Pasta sem subpastas e com a mesma data: nada mudou dentro dela
            cached != null && mtime != null && mtime > 0 && cached.mtime == mtime && !cached.hasSubdirs -> { reused++; cached }
            else -> { read++; list(tree, dirId, mtime ?: 0) }
        }
        fresh[k] = dir
        val files = dir.entries.filter { !it.isDir }
        fun byExt(ext: String) = files.filter { it.name.endsWith(ext, true) }.associate { it.name.substringBeforeLast('.') to it.id }
        val ttml = byExt(".ttml")
        val lrc = byExt(".lrc")
        val folder = path.takeLast(2).joinToString("  ·  ")
        for (e in dir.entries.sortedBy { it.name.lowercase() }) {
            if (e.isDir) {
                if (e.name.startsWith(".")) continue
                if (!walk(tree, e.id, e.mtime, path + e.name, out, cacheOnly)) return false
            } else if (e.name.endsWith(".flac", true) || e.name.endsWith(".mp3", true)) {
                val base = e.name.substringBeforeLast('.')
                out.add(Track(tree, dirId, e.id, e.name, folder, ttml[base], lrc[base]))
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
        ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId), cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                entries += Entry(c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, if (c.isNull(3)) 0 else c.getLong(3))
            }
        }
        return Dir(mtime, entries)
    }

    private fun load(): Map<String, Dir> = try {
        val o = JSONObject(file.readText())
        o.keys().asSequence().associateWith { k ->
            val d = o.getJSONObject(k)
            val arr = d.getJSONArray("e")
            Dir(d.getLong("m"), (0 until arr.length()).map {
                val e = arr.getJSONArray(it)
                Entry(e.getString(0), e.getString(1), e.getInt(2) == 1, e.getLong(3))
            })
        }
    } catch (_: Exception) { emptyMap() }

    private fun save() {
        val o = JSONObject()
        for ((k, d) in fresh) {
            val arr = JSONArray()
            for (e in d.entries) arr.put(JSONArray().put(e.id).put(e.name).put(if (e.isDir) 1 else 0).put(e.mtime))
            o.put(k, JSONObject().put("m", d.mtime).put("e", arr))
        }
        val tmp = File(file.path + ".part")
        tmp.writeText(o.toString())
        tmp.renameTo(file)
    }
}
