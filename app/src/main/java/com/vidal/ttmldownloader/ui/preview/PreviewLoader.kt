package com.vidal.ttmldownloader.ui.preview

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.em
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.lyrics.AppMark
import com.vidal.ttmldownloader.lyrics.KaraokeTimeline
import com.vidal.ttmldownloader.lyrics.LyricsFormat
import com.vidal.ttmldownloader.lyrics.LyricsText
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.scan.EmbeddedLyrics
import com.vidal.ttmldownloader.storage.readLyricsBytes
import com.vidal.ttmldownloader.ui.download.*

/** Título da tag da música (TITLE), quando o arquivo tem um; sem tag, fica o do nome do arquivo. */
internal fun LyricsPreviewActivity.loadTagTitle(audio: Uri) {
    Thread {
        val tag = try {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(this, audio)
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
            } finally { r.release() }
        } catch (_: Exception) { null }
        runOnUiThread { if (!isDestroyed) { if (tag != null) title = tag; titleReady = true } }
    }.start()
}

/** Capa do álbum (a mesma da lista, num tamanho maior); sem capa, o ícone de música. */
internal fun LyricsPreviewActivity.loadCover() {
    val key = intent.getStringExtra("albumKey") ?: run { coverMissing = true; coverReady = true; return }
    val px = (LyricsPreviewActivity.COVER_DP * resources.displayMetrics.density).toInt()
    CoverLoader(this, px).loadBitmap(key, tree, intent.getStringExtra("coverId"), audioId,
        mediaId = intent.getLongExtra("mediaId", -1L).takeIf { it >= 0 && Track.useTags }) { bmp ->
        if (isDestroyed) return@loadBitmap
        if (bmp != null) cover = bmp else coverMissing = true
        coverReady = true
    }
}

// ---------------------------------------------------------------- letra

/** Preparado integralmente em segundo plano. Só a tela usa os buffers após a entrega. */
internal class Loaded(
    val hasFile: Boolean, val text: String?, val isTtml: Boolean, val unreadable: Boolean,
    val format: String, val lines: List<LyricsTimeline.Line>, val shiftName: String?,
    val encoding: LyricsText.Encoding?,
) {
    val synced = lines.any { it.startMs != null }
    val words = lines.any { it.words.isNotEmpty() }
    val kind = when {
        unreadable -> "Unknown format"
        words -> "Word"
        synced -> "Line"
        else -> "Plain"
    }
    val tags = if (text != null && shiftName != null) {
        try { LyricsVoiceEdit.readTags(shiftName, text, lines) } catch (_: Exception) { emptyList() }
    } else emptyList()
    val models = lines.map { LineModel.of(it) }
    val fingerprint = if (text != null && shiftName != null)
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()) else null
    val selection = EditorSelection(models)
    val karaoke = KaraokeTimeline(lines, shiftName == "x.lrc")
    val embeddedFacts = if (!hasFile && text != null) TrackInfoReader.embeddedFacts(text) else null
    val converted = hasFile && text != null && if (isTtml) AppMark.convertedTtml(text) else AppMark.convertedLrc(text)
    val byApp = hasFile && text != null && if (isTtml) AppMark.inTtml(text) else AppMark.inLrc(text)
    val edited = text != null && if (isTtml) AppMark.editedTtml(text) else AppMark.editedLrc(text)
    val wordsFixed = hasFile && text != null && if (isTtml) AppMark.wordsFixedTtml(text) else AppMark.wordsFixedLrc(text)
}

/**
 * Lê a letra de [fileLyricsId] (o arquivo ao lado da música) ou, sem ele, a embutida no arquivo
 * de música, sem alterar o estado da Activity (seguro para rodar em thread de fundo).
 */
internal fun LyricsPreviewActivity.readLyrics(audio: Uri, fileLyricsId: String, fileLyricsName: String, fileDirId: String?, audioName: String): Loaded {
    val hasFile = fileLyricsId.isNotEmpty()
    var unreadable = false
    var parseName = fileLyricsName
    val decoded: String?
    var encoding: LyricsText.Encoding? = null
    if (hasFile) {
        val bytes = try {
            contentResolver.readLyricsBytes(DocumentsContract.buildDocumentUriUsingTree(tree, fileLyricsId))
        } catch (_: Exception) { null }
        val editable = fileLyricsName.substringAfterLast('.').lowercase() in setOf("lrc", "elrc", "txt", "ttml", "xml")
        decoded = bytes?.let {
            val file = LyricsText.read(it, keepUtf8Bom = editable)
            if (editable) encoding = file.encodingForEdit(it)
            file.text
        }
        unreadable = bytes == null
    } else {
        decoded = try {
            contentResolver.openInputStream(audio)?.let { EmbeddedLyrics.read(audioName, it) }
        } catch (_: Exception) { null }
        val isEmbTtml = decoded?.let { it.contains("<tt") && it.contains("</") } == true
        parseName = when {
            decoded == null -> "embedded.txt"
            isEmbTtml -> "embedded.ttml"
            EmbeddedLyrics.looksSynced(decoded) -> "embedded.lrc"
            else -> "embedded.txt"
        }
    }
    val ext = parseName.substringAfterLast('.', "").lowercase()
    val parsed = try { if (decoded != null) LyricsTimeline.parseText(parseName, decoded) else emptyList() } catch (_: Exception) { unreadable = true; emptyList() }
    val isTtml = ext == "ttml" || ext == "xml" || (decoded != null && LyricsTimeline.looksTtml(decoded))
    val synced = parsed.any { it.startMs != null }
    // Tempos que o app não lê (TTML que não abre, LRC com tempos em outro formato): "Unknown format"
    if (!unreadable && decoded != null && hasFile) unreadable = if (isTtml) LyricsFormat.ttmlUnknown(decoded) else !synced && LyricsFormat.lrcUnknown(decoded)
    val computedShift = when {
        !hasFile || fileDirId == null || unreadable -> null
        isTtml -> "x.ttml"
        decoded == null || LyricsTimeline.looksLikeSubtitle(decoded) -> null
        ext == "lrc" || ext == "elrc" || (ext == "txt" && synced) -> "x.lrc"
        else -> null
    }
    val format = if (!hasFile) "Embedded" else when (ext) { "ttml", "xml" -> "TTML"; "lrc" -> "LRC"; else -> ext.uppercase() }
    return Loaded(hasFile, decoded, isTtml, unreadable, format, parsed, computedShift, encoding)
}

/** Publica uma única versão da letra. Nenhuma leitura ou análise ocorre na interface. */
internal fun LyricsPreviewActivity.showLines(info: Loaded) {
    swapping = false
    loaded = info
    rawText = info.text
    shiftName = info.shiftName
    hasFileNow = info.hasFile
    hasLyricsNow = info.text != null
    hasTiming = info.synced && !info.unreadable
    animate = hasTiming
    lines = info.lines
    origTags = info.tags
    voiceEdits = emptyMap()
    bgVoiceEdits = emptyMap()
    undoStack = emptyList()
    timingDragging = false
    selectionDrag = null
    selectedTargets = emptySet()
    models = info.models
    current = -2
    scrollLine = -2
    karaoke = info.karaoke
    activeLines = karaoke.activeLines
    karaokeFrame = karaoke
}
