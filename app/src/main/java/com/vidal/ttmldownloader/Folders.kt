package com.vidal.ttmldownloader

import android.content.ContentResolver
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Uma pasta de música escolhida no app.
 *
 * O seletor do Android dá acesso a uma pasta "mãe" ([tree]). As subpastas marcadas na tela
 * Add folders usam esse mesmo acesso, cada uma com o próprio [docId].
 */
data class MusicFolder(val tree: Uri, val docId: String) {

    /** Caminho dentro do armazenamento, como "Music/Albums". */
    val path: String get() = docId.substringAfter(':').ifEmpty { "/" }

    /** Nome da pasta, como "Albums". */
    val name: String get() = path.substringAfterLast('/').ifEmpty { "Storage" }

    fun encode(): String = tree.toString() + SEP + docId

    companion object {
        private const val SEP = "|"
        const val KEY = "folders"
        const val LAST_PARENT = "lastParent"

        /** Lê um item salvo. Itens antigos (só o endereço da pasta) valem como a própria pasta. */
        fun decode(s: String): MusicFolder? = try {
            if (SEP in s) {
                MusicFolder(Uri.parse(s.substringBefore(SEP)), s.substringAfter(SEP))
            } else {
                val tree = Uri.parse(s)
                MusicFolder(tree, DocumentsContract.getTreeDocumentId(tree))
            }
        } catch (_: Exception) { null }

        fun load(prefs: SharedPreferences): List<MusicFolder> =
            (prefs.getStringSet(KEY, emptySet()) ?: emptySet()).mapNotNull(::decode).distinctBy { it.docId }.sortedBy { it.path.lowercase() }

        /** Salva a lista. Uma pasta que já está dentro de outra da lista sai, para não contar músicas duas vezes. */
        fun save(prefs: SharedPreferences, folders: List<MusicFolder>) {
            val list = folders.distinctBy { it.docId }
            fun inside(f: MusicFolder, o: MusicFolder): Boolean {
                if (f.docId == o.docId) return false
                val prefix = if (o.docId.endsWith(":") || o.docId.endsWith("/")) o.docId else o.docId + "/"
                return f.docId.startsWith(prefix)
            }
            val kept = list.filter { f -> list.none { o -> inside(f, o) } }
            prefs.edit().putStringSet(KEY, kept.map { it.encode() }.toSet()).apply()
        }

        /** Larga o acesso às pastas mãe que nenhuma pasta escolhida usa mais. */
        fun releaseUnused(resolver: ContentResolver, prefs: SharedPreferences) {
            val used = load(prefs).map { it.tree.toString() }.toSet() + (prefs.getString(LAST_PARENT, null) ?: "")
            for (perm in resolver.persistedUriPermissions) {
                if (perm.uri.toString() !in used) {
                    try {
                        resolver.releasePersistableUriPermission(
                            perm.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    } catch (_: SecurityException) { }
                }
            }
        }
    }
}
