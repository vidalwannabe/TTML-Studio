package com.vidal.ttmldownloader.net

import android.content.Context
import java.io.File

/**
 * Cache persistente sob demanda de IDs do Apple Music (`trackKey -> trackId`) guardado em arquivo
 * interno do app (`apple_music_ids.tsv`), evitando repetir buscas no iTunes em rodadas futuras.
 */
class AppleIdCache(ctx: Context) {

    private val file = File(ctx.filesDir, "apple_music_ids.tsv")
    private val map: MutableMap<String, Long> by lazy { load() }
    private var dirty = false

    @Synchronized
    fun get(trackKey: String): Long? = map[trackKey]

    @Synchronized
    fun put(trackKey: String, trackId: Long) {
        if (trackId <= 0L) return
        if (map[trackKey] != trackId) {
            map[trackKey] = trackId
            dirty = true
        }
    }

    @Synchronized
    fun putAll(entries: Map<String, Long>) {
        for ((k, v) in entries) put(k, v)
    }

    @Synchronized
    fun flush() {
        if (!dirty) return
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.bufferedWriter(Charsets.UTF_8).use { w ->
                for ((k, v) in map) {
                    if ('\t' in k || '\n' in k) continue
                    w.write(k)
                    w.write('\t'.code)
                    w.write(v.toString())
                    w.write('\n'.code)
                }
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            dirty = false
        } catch (_: Exception) { }
    }

    private fun load(): MutableMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        if (!file.isFile) return out
        try {
            file.forEachLine(Charsets.UTF_8) { line ->
                val tab = line.indexOf('\t')
                if (tab > 0 && tab + 1 < line.length) {
                    val key = line.substring(0, tab)
                    val id = line.substring(tab + 1).trim().toLongOrNull()
                    if (id != null && id > 0L) out[key] = id
                }
            }
        } catch (_: Exception) { }
        return out
    }
}
