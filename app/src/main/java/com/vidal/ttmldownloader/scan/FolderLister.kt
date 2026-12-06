package com.vidal.ttmldownloader.scan

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * Leitura das pastas para a tela Add folders (seletor de pastas), sem interface: as subpastas de
 * uma pasta pelo SAF, com o que há dentro de cada uma, e o que já foi lido guardado em
 * [cacheFile] (`folder_cache.json`, sobrevive ao fechar a tela e o app). Saiu de
 * `FolderPickerActivity` no port para o Compose, sem mudar o funcionamento nem o formato do cache.
 */
class FolderLister(private val resolver: ContentResolver, cacheFile: File) {

    /** Uma subpasta: id, nome, data de modificação e o que há dentro dela. */
    data class Sub(val docId: String, val name: String, val mtime: Long, val folders: Int, val songs: Int, val files: Int)

    private class Child(val id: String, val name: String, val isDir: Boolean, val mtime: Long)

    private val disk = DiskCache(cacheFile)

    /** O que já foi lido de [dir] (nesta visita ou numa anterior), ou null. */
    fun cached(tree: Uri, dir: String): List<Sub>? = disk.get(key(tree, dir))

    /** Guarda a leitura de [dir] no arquivo. */
    fun remember(tree: Uri, dir: String, subs: List<Sub>) {
        disk.put(key(tree, dir), subs)
        disk.save()
    }

    private fun key(t: Uri, dir: String) = "$t|$dir"

    /**
     * Subpastas de uma pasta, com o que há dentro de cada uma, em ordem alfabética. Uma subpasta
     * que já estava em [previous] com a mesma data de modificação não é lida de novo (nada entrou
     * nem saiu dela). Lê o disco: chamar fora da thread da tela.
     */
    fun readLevel(t: Uri, dir: String, previous: List<Sub>?): List<Sub> {
        val prev = previous?.associateBy { it.docId }.orEmpty()
        return children(t, dir).filter { it.isDir }.map { c ->
            val old = prev[c.id]
            if (old != null && c.mtime > 0 && old.mtime == c.mtime) old.copy(name = c.name)
            else {
                val inside = children(t, c.id)
                Sub(
                    c.id, c.name, c.mtime,
                    folders = inside.count { it.isDir },
                    songs = inside.count { !it.isDir && Tags.isAudio(it.name) },
                    files = inside.count { !it.isDir },
                )
            }
        }.sortedBy { it.name.lowercase() }
    }

    /** Filhos de uma pasta: id, nome, se é pasta e data de modificação. */
    private fun children(t: Uri, id: String): List<Child> {
        val out = mutableListOf<Child>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        try {
            resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(t, id), cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (Scanner.skipDir(name)) continue
                    out.add(Child(c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, if (c.isNull(3)) 0 else c.getLong(3)))
                }
            }
        } catch (_: Exception) { }
        return out
    }

    /**
     * O cache em disco: um objeto JSON com uma lista por pasta ("árvore|pasta"), cada subpasta como
     * [id, nome, data, pastas, músicas, arquivos]. Carregado sob demanda (fora da thread da tela).
     */
    private class DiskCache(private val file: File) {
        private var map: MutableMap<String, List<Sub>>? = null

        @Synchronized
        private fun ensureLoaded(): MutableMap<String, List<Sub>> {
            map?.let { return it }
            val loaded = load()
            map = loaded
            return loaded
        }

        @Synchronized
        fun get(key: String): List<Sub>? = ensureLoaded()[key]
        @Synchronized
        fun put(key: String, subs: List<Sub>) { ensureLoaded()[key] = subs }

        private fun load(): MutableMap<String, List<Sub>> = try {
            val o = org.json.JSONObject(file.readText())
            val out = mutableMapOf<String, List<Sub>>()
            for (k in o.keys()) {
                val arr = o.getJSONArray(k)
                out[k] = (0 until arr.length()).map {
                    val e = arr.getJSONArray(it)
                    Sub(e.getString(0), e.getString(1), e.getLong(2), e.getInt(3), e.getInt(4), e.getInt(5))
                }
            }
            out
        } catch (_: Exception) { mutableMapOf() }

        @Synchronized
        fun save() {
            val cur = ensureLoaded()
            try {
                val o = org.json.JSONObject()
                for ((k, subs) in cur) {
                    val arr = org.json.JSONArray()
                    for (s in subs) arr.put(org.json.JSONArray().put(s.docId).put(s.name).put(s.mtime).put(s.folders).put(s.songs).put(s.files))
                    o.put(k, arr)
                }
                val tmp = File(file.path + ".part")
                tmp.writeText(o.toString())
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: Exception) { }
        }
    }

    companion object {
        /** [child] fica dentro de [parent] (ids como "primary:Music/Albums/50 Cent"). */
        fun inside(child: String, parent: String): Boolean {
            if (child == parent) return false
            val prefix = if (parent.endsWith(":") || parent.endsWith("/")) parent else "$parent/"
            return child.startsWith(prefix)
        }
    }
}
