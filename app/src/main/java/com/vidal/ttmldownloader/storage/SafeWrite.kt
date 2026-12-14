package com.vidal.ttmldownloader.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.OutputStream

/** Gravação segura de arquivos numa pasta (usada pelo download e pelo ajuste de tempo da prévia). */
object SafeWrite {

    data class DocChild(val id: String, val name: String, val isDir: Boolean, val mtime: Long)

    private fun doc(tree: Uri, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    fun listChildren(resolver: ContentResolver, tree: Uri, dirId: String): List<DocChild> {
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val cursor = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId), cols, null, null, null)
            ?: throw java.io.IOException("can't open folder")
        val out = mutableListOf<DocChild>()
        cursor.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                out += DocChild(
                    c.getString(0),
                    name,
                    c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                    if (c.isNull(3)) 0L else c.getLong(3),
                )
            }
        }
        return out
    }

    /** Grava um arquivo local via `<caminho>.part` e troca atomicamente ao concluir. */
    fun writeLocal(file: File, write: (File) -> Unit) {
        val tmp = File(file.path + ".part")
        try {
            write(tmp)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** Nomes e ids dos arquivos da pasta. */
    private fun children(resolver: ContentResolver, tree: Uri, dirId: String): Map<String, String> =
        runCatching { listChildren(resolver, tree, dirId).associate { it.name to it.id } }.getOrDefault(emptyMap())

    /** Apaga da pasta os arquivos com estes nomes, se existirem (temporários de uma gravação interrompida). */
    fun cleanup(resolver: ContentResolver, tree: Uri, dirId: String, names: List<String>) {
        val all = children(resolver, tree, dirId)
        for (n in names) all[n]?.let { DocumentsContract.deleteDocument(resolver, doc(tree, it)) }
    }

    private fun sizeOf(resolver: ContentResolver, uri: Uri): Long = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use {
        if (it.moveToFirst()) it.getLong(0) else -1
    } ?: -1

    /**
     * Grava um arquivo sem nunca deixar um pela metade:
     * 1. escreve tudo em "<nome>.part" na mesma pasta e confere o tamanho;
     * 2. se já existe "<nome>", renomeia o antigo para "<nome>.old";
     * 3. renomeia o ".part" para "<nome>" e apaga o ".old".
     * Se algo falhar no meio, o arquivo antigo continua lá (ou volta ao nome original).
     * Devolve o id do arquivo novo.
     */
    fun write(resolver: ContentResolver, tree: Uri, dirId: String, name: String, data: ByteArray, existingId: String?, replace: Boolean = true): String {
        return writeStream(
            resolver = resolver,
            tree = tree,
            dirId = dirId,
            name = name,
            existingId = existingId,
            replace = replace,
            writer = { out -> out.write(data) },
            verify = { part ->
                val size = sizeOf(resolver, part)
                if (size != data.size.toLong()) error("$name.part has $size bytes, expected ${data.size}")
                true
            },
        )
    }

    /**
     * Grava um arquivo em stream para `<nome>.part`, valida com [verify], renomeia o antigo para
     * `<nome>.old`, promove `<nome>.part` para `<nome>` e apaga `<nome>.old`.
     */
    fun writeStream(
        resolver: ContentResolver,
        tree: Uri,
        dirId: String,
        name: String,
        existingId: String?,
        writer: (OutputStream) -> Unit,
        replace: Boolean = true,
        verify: (Uri) -> Boolean = { true },
    ): String {
        val dir = doc(tree, dirId)
        var names = children(resolver, tree, dirId)
        fun findId(target: String): String? =
            names[target] ?: names.entries.firstOrNull { it.key.equals(target, ignoreCase = true) }?.value
        // Sobras de uma gravação interrompida. Um ".old" sem o arquivo original é a única cópia do
        // arquivo (a gravação anterior falhou e não conseguiu devolver o nome): volta ao nome original
        findId("$name.part")?.let { DocumentsContract.deleteDocument(resolver, doc(tree, it)) }
        findId("$name.old")?.let { oldId ->
            if (findId(name) == null) DocumentsContract.renameDocument(resolver, doc(tree, oldId), name)
            else DocumentsContract.deleteDocument(resolver, doc(tree, oldId))
            names = children(resolver, tree, dirId)
        }

        if (!replace) check(findId(name) == null) { "$name already exists" }
        val part = DocumentsContract.createDocument(resolver, dir, "application/octet-stream", "$name.part")
            ?: error("could not create $name.part")
        try {
            val out = resolver.openOutputStream(part, "wt") ?: throw java.io.IOException("could not open output stream for $name.part")
            out.use { writer(it) }
            val size = sizeOf(resolver, part)
            if (size <= 0L) error("$name.part is empty")
            if (!verify(part)) error("verification failed for $name.part")
        } catch (e: Exception) {
            try { DocumentsContract.deleteDocument(resolver, part) } catch (_: Exception) { }
            throw e
        }

        // O id guardado pode ser de um arquivo que não existe mais (apagado na tela de letra, por
        // exemplo): vale só se ainda estiver na pasta. Busca também ignorando maiúsculas/minúsculas,
        // pois o armazenamento do Android (FUSE) é case-insensitive.
        val oldId = existingId?.takeIf { it in names.values } ?: findId(name)
        var oldUri: Uri? = null
        if (oldId != null) {
            oldUri = try {
                DocumentsContract.renameDocument(resolver, doc(tree, oldId), "$name.old") ?: error("could not rename the old $name")
            } catch (e: Exception) {
                try { DocumentsContract.deleteDocument(resolver, part) } catch (_: Exception) { }
                throw e
            }
        }
        val final = try {
            DocumentsContract.renameDocument(resolver, part, name) ?: error("could not rename $name.part")
        } catch (e: Exception) {
            try { DocumentsContract.deleteDocument(resolver, part) } catch (_: Exception) { }
            oldUri?.let { try { DocumentsContract.renameDocument(resolver, it, name) } catch (_: Exception) { } }
            throw e
        }
        val finalName = resolver.query(final, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        if (finalName == null || !finalName.equals(name, ignoreCase = true)) {
            try { DocumentsContract.deleteDocument(resolver, final) } catch (_: Exception) { }
            oldUri?.let { try { DocumentsContract.renameDocument(resolver, it, name) } catch (_: Exception) { } }
            error("saved as \"$finalName\" instead of \"$name\"")
        }
        oldUri?.let { try { DocumentsContract.deleteDocument(resolver, it) } catch (_: Exception) { } }
        return DocumentsContract.getDocumentId(final)
    }
}
