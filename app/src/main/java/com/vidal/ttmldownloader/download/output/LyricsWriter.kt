package com.vidal.ttmldownloader.download.output

import android.content.ContentResolver
import android.provider.DocumentsContract
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.storage.SafeWrite
import com.vidal.ttmldownloader.storage.removeLyricsFile
import java.io.IOException

internal class LyricsWriter(private val resolver: ContentResolver) {
    fun save(target: Track, result: DownloadResult, replace: Boolean, preview: PreviewWrites?) {
        val name = target.base + result.extension
        val current = if (result.ttml) target.ttmlId else target.lrcId
        val oldName = if (result.ttml) target.ttmlFile else target.lrcFile
        val oldId = current.takeIf { oldName == name }
        val id = writeSafely(target, name, result.text.toByteArray(Charsets.UTF_8), oldId, replace)
        preview?.replaced(id, name)
        fun remove(previous: String?, file: String): Boolean {
            if (!replace || previous == null || previous == id) return false
            if (file.substringAfterLast('.').lowercase() !in setOf("ttml", "xml", "lrc", "elrc")) return false
            return resolver.removeLyricsFile(DocumentsContract.buildDocumentUriUsingTree(target.tree, previous))
        }
        if (current != oldId) remove(current, oldName)
        if (result.ttml) {
            target.ttmlId = id
            target.ttmlFacts = TrackInfoReader.ttmlFacts(result.text)
            if (remove(target.lrcId, target.lrcFile)) target.lrcId = null
        } else {
            target.lrcId = id
            target.lrcFacts = TrackInfoReader.lrcFacts(result.text)
            if (remove(target.ttmlId, target.ttmlFile)) target.ttmlId = null
        }
    }

    /** Grava pelo [SafeWrite], na pasta da música. Devolve o id do arquivo novo. */
    fun writeSafely(t: Track, name: String, data: ByteArray, existingId: String?, replace: Boolean = true): String {
        // A pausa não interrompe a thread no meio da gravação (o arquivo nunca fica pela metade)
        Job.writing = true
        try { return SafeWrite.write(resolver, t.tree, t.dirId, name, data, existingId, replace) }
        catch (e: IOException) { throw LocalError("Couldn't save $name (${e.message})", e) }
        catch (e: IllegalStateException) { throw LocalError("Couldn't save $name (${e.message})", e) }
        catch (e: SecurityException) { throw LocalError("Couldn't save $name (${e.message})", e) }
        finally { Job.writing = false }
    }

}
