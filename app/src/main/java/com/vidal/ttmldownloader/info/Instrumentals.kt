package com.vidal.ttmldownloader.info

import android.content.Context
import com.vidal.ttmldownloader.model.Track
import java.io.File

/**
 * Músicas que o LRCLIB diz serem instrumentais (ou que só têm uma letra falsa de instrumental, veja
 * [Lrclib.placeholder]). Ficam guardadas em `instrumental.txt` (uma música por linha), para a pill
 * "Instrumental" continuar depois de um rescan ou de reabrir o app. Uma música sai da lista quando
 * ganha uma letra.
 */
object Instrumentals {
    private var keys: MutableSet<String>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "instrumental.txt")
    private fun key(t: Track) = t.key

    @Synchronized private fun all(ctx: Context): MutableSet<String> = keys ?: try {
        file(ctx).takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()
    } catch (_: Exception) { mutableSetOf() }.also { keys = it }

    /** Marca em cada música de [tracks] se ela é instrumental (pelo que foi guardado). */
    @Synchronized fun apply(ctx: Context, tracks: List<Track>) {
        val set = all(ctx)
        for (t in tracks) t.instrumental = key(t) in set
    }

    /** Guarda (ou tira) [t] da lista de instrumentais. */
    @Synchronized fun mark(ctx: Context, t: Track, on: Boolean) {
        t.instrumental = on
        val set = all(ctx)
        val changed = if (on) set.add(key(t)) else set.remove(key(t))
        if (!changed) return
        try {
            val f = file(ctx)
            val tmp = File(f.path + ".part")
            tmp.writeText(set.joinToString("\n"))
            tmp.renameTo(f)
        } catch (_: Exception) { }
    }
}
