package com.vidal.ttmldownloader.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.vidal.ttmldownloader.model.Track

/** One directory listing per source folder and download, including multi-album batches. */
internal class ExportFolders(ctx: Context, private val tree: Uri, tracks: List<Track>) {
    private val resolver = ctx.contentResolver
    private val names = ctx.getSharedPreferences("exportFolders", Context.MODE_PRIVATE)
    private val root = DocumentsContract.getTreeDocumentId(tree)
    private val sources = tracks.map { it.tree.authority to it.dirId }.toSet()
    private val albums = mutableMapOf<String, Album>()
    private class Album(val id: String, val files: MutableMap<String, String>)

    private fun children(id: String) = SafeWrite.listChildren(resolver, tree, id)
    private fun folder(parent: String, name: String, existing: SafeWrite.DocChild?): String {
        if (existing != null) {
            check(existing.isDir) { "$name is not a folder" }
            return existing.id
        }
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, parent)
        return DocumentsContract.createDocument(resolver, dir, DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?.let(DocumentsContract::getDocumentId) ?: error("Cannot create $name")
    }

    private val studio by lazy { folder(root, "ttml_studio", children(root).firstOrNull { it.name == "ttml_studio" }) }
    private val directories by lazy { children(studio).associateBy { it.name } }

    private fun album(t: Track): Album {
        val source = "${t.tree.authority}|${t.dirId}"
        return albums.getOrPut(source) {
            val key = "${tree.authority}|$studio|"
            val raw = t.folder.substringAfterLast("  ·  ").takeUnless { it.isBlank() || it == "." || it == ".." } ?: "Album"
            val label = names.getString("source:$key$source", null) ?: run {
                val chosen = uniqueFolder(raw) { candidate ->
                    names.getString("name:$key${candidate.lowercase()}", null)?.let { it != source } == true
                }
                check(names.edit().putString("source:$key$source", chosen)
                    .putString("name:$key${chosen.lowercase()}", source).commit())
                chosen
            }
            val dir = folder(studio, label, directories[label])
            check((tree.authority to dir) !in sources) { "Choose a destination outside the original album" }
            Album(dir, children(dir).filterNot { it.isDir }.associateTo(java.util.TreeMap(String.CASE_INSENSITIVE_ORDER)) { it.name to it.id })
        }
    }

    fun target(t: Track): Track {
        val album = album(t)
        return Track(tree, album.id, t.docId, t.name, t.folder, album.files["${t.base}.ttml"], album.files["${t.base}.lrc"])
    }

    fun saved(t: Track, target: Track) {
        val files = album(t).files
        for ((name, id) in listOf(target.ttmlFile to target.ttmlId, target.lrcFile to target.lrcId)) {
            if (id == null) files.remove(name) else files[name] = id
        }
    }
}

internal fun uniqueFolder(name: String, taken: (String) -> Boolean): String {
    var candidate = name
    var index = 2
    while (taken(candidate)) candidate = "$name (${index++})"
    return candidate
}
