package com.vidal.ttmldownloader

import android.content.Context

/**
 * Converte as letras TTML que já existem para o formato Apple Music ou para o padrão TTML, sem
 * baixar de novo. Usado pelo botão "Convert TTML format" do cartão flutuante da tela inicial
 * (com o filtro TTML ligado).
 *
 * Lê cada .ttml, passa para o formato pedido ([TtmlStandard.convertTo]) e grava com [SafeWrite].
 * Os que já estão no formato ficam como estão. No fim, atualiza a lista guardada das pastas que
 * mudaram ([Scanner.refreshDirs]). Roda na thread de quem chamar (chame fora da thread principal).
 */
object TtmlConverter {

    class Result(val converted: Int, val same: Int, val errors: Int)

    /** [onProgress] recebe quantas já foram vistas (de tempos em tempos, na thread de leitura). */
    fun run(ctx: Context, list: List<Track>, toApple: Boolean, onProgress: (Int) -> Unit): Result {
        val resolver = ctx.contentResolver
        var converted = 0; var same = 0; var errors = 0
        val changed = mutableListOf<Track>()
        for ((i, t) in list.withIndex()) {
            val id = t.ttmlId
            if (id != null) {
                try {
                    val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(t.tree, id)
                    val raw = resolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }
                    val out = TtmlStandard.convertTo(toApple, raw)
                    if (out == null) same++ else {
                        val facts = t.ttmlFacts
                        val newId = SafeWrite.write(resolver, t.tree, t.dirId, t.base + ".ttml", out.toByteArray(Charsets.UTF_8), id)
                        if (newId != id) { t.ttmlId = newId; t.ttmlFacts = facts }
                        changed += t; converted++
                    }
                } catch (_: Exception) { errors++ }
            }
            if (i % 5 == 4 || i == list.size - 1) onProgress(i + 1)
        }
        try {
            val mtimes = Scanner(ctx.applicationContext).refreshDirs(changed.map { it.tree to it.dirId })
            for (t in changed) t.ttmlId?.let { id -> mtimes["${t.tree}|$id"]?.let { t.ttmlMtime = it } }
        } catch (_: Exception) { }
        return Result(converted, same, errors)
    }
}
