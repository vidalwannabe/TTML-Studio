package com.vidal.ttmldownloader.download.processing

import android.content.ContentResolver
import android.provider.DocumentsContract
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.output.LyricsWriter
import com.vidal.ttmldownloader.download.sources.SourceCollector
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.model.*
import com.vidal.ttmldownloader.net.Lrclib
import com.vidal.ttmldownloader.storage.readLyricsBytes

internal class ExistingLyrics(
    private val resolver: ContentResolver,
    private val collector: SourceCollector,
    private val writer: LyricsWriter,
    private val changed: MutableSet<Track>,
    private val update: (Track, State, String) -> Unit,
) {
    private fun readBytes(t: Track, id: String) = try {
        resolver.readLyricsBytes(DocumentsContract.buildDocumentUriUsingTree(t.tree, id))
    } catch (_: Exception) { null }
    private fun readDecoded(t: Track, id: String) = readBytes(t, id)?.let { LyricsText.decode(it) }

    fun read(t: Track, strict: Boolean): List<Pair<String, String>> = buildList {
        for ((name, id) in listOf(t.ttmlFile to t.ttmlId, t.lrcFile to t.lrcId)) {
            if (id == null) continue
            val body = readDecoded(t, id)
            if (body != null) add(name to body)
            else if (strict) throw LocalError("Could not verify the existing lyrics")
        }
    }

    /** As letras atuais da música (.ttml e .lrc), como fontes da descensura; [except] = a que está sendo corrigida. */
    private fun currentLyricsSources(t: Track, except: Boolean? = null): List<Pair<String, String>> = listOfNotNull(
        t.ttmlId?.takeIf { except != true }?.let { id -> readDecoded(t, id)?.let { "existing lyrics" to plainOf(t.ttmlFile, it) } },
        t.lrcId?.takeIf { except != false }?.let { id -> readDecoded(t, id)?.let { "existing lyrics" to plainOf(t.lrcFile, it) } },
    )

    /** O arquivo de letra atual que a descensura pode corrigir (.ttml/.xml ou .lrc/.elrc), ou null. */
    private fun fixableId(t: Track, isTtml: Boolean): String? {
        val id = (if (isTtml) t.ttmlId else t.lrcId) ?: return null
        val ext = (if (isTtml) t.ttmlFile else t.lrcFile).substringAfterLast('.', "").lowercase()
        return id.takeIf { ext in (if (isTtml) setOf("ttml", "xml") else setOf("lrc", "elrc")) }
    }

    /**
     * Grava no lugar a letra atual corrigida pela descensura, com a marca "Words fixed" (pill
     * "Uncensored") e sem a marca "by app": a letra em vigor continua a mesma.
     */
    private fun writeFixed(t: Track, isTtml: Boolean, fixed: Fixed, encoding: LyricsText.Encoding) {
        val id = (if (isTtml) t.ttmlId else t.lrcId) ?: return
        val name = if (isTtml) t.ttmlFile else t.lrcFile
        val out = if (isTtml) AppMark.markWordsFixedTtml(fixed.text) else AppMark.markWordsFixedLrc(fixed.text)
        val bytes = try { encoding.encode(out) } catch (e: IllegalStateException) {
            throw LocalError("Couldn't save $name (${e.message})", e)
        }
        val newId = writer.writeSafely(t, name, bytes, id)
        if (isTtml) {
            t.ttmlId = newId
            if (name != t.base + ".ttml") t.ttmlName = name
            t.ttmlFacts = TrackInfoReader.ttmlFacts(out)
        } else {
            t.lrcId = newId
            if (name != t.base + ".lrc") t.lrcName = name
            t.lrcFacts = TrackInfoReader.lrcFacts(out, name)
        }
        changed += t
        Job.updateCounts { it.uncensored += fixed.replaced }
        Job.uncensoredTracks += t
        Job.uncensoredPairs += fixed.records
    }

    private fun fixExisting(t: Track, lib: Lrclib): Pair<String, Boolean> {
        var replaced = 0
        var censored = 0
        var onLrclib = false
        for (isTtml in listOf(true, false)) {
            val id = fixableId(t, isTtml) ?: continue
            val bytes = readBytes(t, id) ?: continue
            val original = LyricsText.read(bytes)
            val text = original.text
            if (censoredIn(text, isTtml) == 0) continue
            val f = collector.finalUncensor(t, text, isTtml, currentLyricsSources(t, except = isTtml), lib, strictNet = true)
            onLrclib = onLrclib || f.onLrclib
            censored += f.censored
            if (f.replaced > 0) {
                val encoding = original.encodingForEdit(bytes)
                    ?: throw LocalError("Could not preserve the original character encoding.")
                writeFixed(t, isTtml, f, encoding)
                replaced += f.replaced
            }
        }
        return (if (replaced > 0) ", fixed $replaced of $censored censored words" else "") to onLrclib
    }

    fun fix(t: Track, lib: Lrclib) {
        if (fixableId(t, true) == null && fixableId(t, false) == null) {
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no TTML or LRC lyrics"); return
        }
        val hasCensored = listOf(true, false).any { isTtml -> fixableId(t, isTtml)?.let { readDecoded(t, it) }?.let { censoredIn(it, isTtml) > 0 } == true }
        if (!hasCensored) {
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no censored words"); return
        }
        val m = collector.meta(t)
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank()) {
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, "Couldn't fix: no title or artist in tags to search LRCLIB"); return
        }
        val (note, onLrclib) = fixExisting(t, lib)
        if (note.isEmpty()) {
            val msg = if (!onLrclib) "Couldn't fix: not on LRCLIB" else "Couldn't fix: LRCLIB has no matching uncensored words"
            Job.updateCounts { it.notFixed++ }; update(t, State.NOT_FIXED, msg); return
        }
        Job.updateCounts { it.fixed++ }
        update(t, if (t.ttmlId != null) State.TTML else State.LRC, "Fixed" + note.removePrefix(", fixed"))
    }

}
