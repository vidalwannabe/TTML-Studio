package com.vidal.ttmldownloader.ui.preview

import android.provider.DocumentsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.em
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.lyrics.AppMark
import com.vidal.ttmldownloader.lyrics.LyricsShift
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.LyricsVoice
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit
import com.vidal.ttmldownloader.lyrics.OffsetConfirmation
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.storage.SafeWrite
import com.vidal.ttmldownloader.storage.readLyricsBytes
import com.vidal.ttmldownloader.storage.removeLyricsFile
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.toast

internal fun LyricsPreviewActivity.effectiveTag(i: Int): LyricsVoiceEdit.VoiceTag =
    voiceEdits[i] ?: origTags.getOrNull(i) ?: LyricsVoiceEdit.VoiceTag.NONE

internal fun LyricsPreviewActivity.effectiveBgTag(i: Int): LyricsVoiceEdit.VoiceTag =
    bgVoiceEdits[i] ?: LyricsVoiceEdit.VoiceTag.BG

/**
 * Monta todos os [LineModel] aplicando edições pendentes em memória; vocais de fundo (`bg`)
 * ficam sempre alinhados à esquerda (como antes).
 */
internal fun LyricsPreviewActivity.buildModels(): List<LineModel> {
    val original = loaded?.models.orEmpty()
    if (voiceEdits.isEmpty() && bgVoiceEdits.isEmpty()) return original
    return original.mapIndexed { i, base ->
        val tag = voiceEdits[i]
        val bgTag = bgVoiceEdits[i]
        val mainSide = when {
            tag == LyricsVoiceEdit.VoiceTag.BG -> LyricsTimeline.Side.LEFT
            tag != null -> LyricsVoice.side(tag)
            else -> base.main?.side ?: LyricsTimeline.Side.LEFT
        }
        val bgSide = when {
            bgTag != null && bgTag != LyricsVoiceEdit.VoiceTag.BG -> LyricsVoice.side(bgTag)
            else -> LyricsTimeline.Side.LEFT
        }
        if (tag == null && bgTag == null) {
            base
        } else if (tag == LyricsVoiceEdit.VoiceTag.BG) {
            if (base.main != null) {
                // Mantém o bg embutido visível abaixo, sem sumir nem prender seleção
                LineModel(
                    main = Part(base.main.text, LyricsTimeline.Side.LEFT, base.main.ranges),
                    bg = base.bg?.let { Part(it.text, bgSide, it.ranges) },
                    extras = base.extras.map { Part(it.text, LyricsTimeline.Side.LEFT, it.ranges) },
                    mainIsBg = true,
                )
            } else {
                LineModel(
                    main = null,
                    bg = base.bg?.let { Part(it.text, LyricsTimeline.Side.LEFT, it.ranges) },
                    extras = base.extras.map { Part(it.text, LyricsTimeline.Side.LEFT, it.ranges) },
                )
            }
        } else if (tag == null) {
            val adjustedBg = base.bg?.let { Part(it.text, bgSide, it.ranges) }
            LineModel(base.main, adjustedBg, base.extras)
        } else {
            val mainPart = base.main?.let { Part(it.text, mainSide, it.ranges) }
                ?: base.bg?.let { Part(it.text, mainSide, it.ranges) }
            val finalBg = if (base.main != null) base.bg?.let { Part(it.text, bgSide, it.ranges) } else null
            LineModel(
                main = mainPart,
                bg = finalBg,
                extras = base.extras.map { Part(it.text, mainSide, it.ranges) },
            )
        }
    }
}

internal fun LyricsPreviewActivity.toggleSelectTarget(target: LineTarget) {
    if (editorLocked || !voiceEditorOpen) return
    selectedTargets = if (target in selectedTargets) selectedTargets - target else selectedTargets + target
}

internal fun LyricsPreviewActivity.pushUndoSnapshot() {
    undoStack = undoStack.pushEdit(snapshot())
}

internal fun LyricsPreviewActivity.applyVoiceTag(tag: LyricsVoiceEdit.VoiceTag) {
    if (editorLocked || selectedTargets.isEmpty()) return
    val nextMain = LinkedHashMap(voiceEdits)
    val nextBg = LinkedHashMap(bgVoiceEdits)
    val isLrc = shiftName == "x.lrc"
    val firstNonGap = if (isLrc && tag == LyricsVoiceEdit.VoiceTag.BG) lines.indexOfFirst { !it.isGap } else -1
    if (isLrc && tag == LyricsVoiceEdit.VoiceTag.BG && selectedTargets.any {
            !it.bg && it.index != firstNonGap && lines[it.index].translation != null
        }) {
        toast("An LRC background vocal can't keep its own translation. Deselect translated lines first.")
        return
    }
    var blockedFirstLrcBg = false
    for (target in selectedTargets) {
        if (target.bg) {
            if (tag == LyricsVoiceEdit.VoiceTag.BG) nextBg.remove(target.index)
            else nextBg[target.index] = tag
        } else {
            if (isLrc && tag == LyricsVoiceEdit.VoiceTag.BG && target.index == firstNonGap) {
                blockedFirstLrcBg = true
                continue
            }
            val orig = origTags.getOrNull(target.index) ?: LyricsVoiceEdit.VoiceTag.NONE
            if (tag == orig) nextMain.remove(target.index) else nextMain[target.index] = tag
        }
    }
    if (blockedFirstLrcBg) {
        toast("The first line of an LRC can't be a background vocal")
    }
    if (nextMain == voiceEdits && nextBg == bgVoiceEdits) return
    pushUndoSnapshot()
    voiceEdits = nextMain
    bgVoiceEdits = nextBg
    models = buildModels()
    if (!hasPendingEdits) undoStack = emptyList()
    flushPendingPlayerChange()
    // Mantém a seleção ativa para o usuário poder testar outras tags sem selecionar de novo
}

/** Desfaz a última alteração feita no editor (uma etapa por vez), sem limpar a seleção. */
internal fun LyricsPreviewActivity.undoLastEdit() {
    if (editorLocked) return
    val prev = undoStack.lastOrNull() ?: return
    undoStack = undoStack.dropLast(1)
    timingDragging = false
    voiceEdits = prev.voiceEdits
    bgVoiceEdits = prev.bgVoiceEdits
    models = buildModels()
    if (offsetMs != prev.offsetMs) setOffset(prev.offsetMs)
    if (!hasPendingEdits) undoStack = emptyList()
    flushPendingPlayerChange()
}

internal fun LyricsPreviewActivity.flushPendingPlayerChange() {
    if (pendingPlayerChange == null || hasPendingEdits) return
    pendingPlayerChange = null
    val np = NowPlaying.current ?: return
    onPlayerChanged(np)
}

internal fun LyricsPreviewActivity.closeVoiceEditor() {
    voiceEditorOpen = false
    timingDragging = false
    selectionDrag = null
    selectedTargets = emptySet()
}

internal fun LyricsPreviewActivity.handleBack(landscape: Boolean = false) {
    if (dockReportCat != null) dockReportCat = null
    else if (landscape && dockReport) closeReport()
    else if (voiceEditorOpen) closeVoiceEditor()
    else if (saving) toast("Wait for the lyrics to finish saving.")
    else if (hasPendingEdits) askDiscard = true
    else finish()
}


// ---------------------------------------------------------------- ajuste de tempo

internal fun LyricsPreviewActivity.nudge(by: Long) {
    if (editorLocked) return
    val target = (offsetMs + by).coerceIn(-maxOffset, maxOffset)
    if (target == offsetMs) return
    pushUndoSnapshot()
    setOffset(target)
    if (!hasPendingEdits) undoStack = emptyList()
    flushPendingPlayerChange()
}

/** Muda o ajuste (só na tela): a linha do momento pode mudar com ele. */
internal fun LyricsPreviewActivity.setOffset(ms: Long) {
    offsetMs = ms.coerceIn(-maxOffset, maxOffset)
    update()
}

/**
 * Grava as alterações pendentes (edição de vozes e/ou ajuste de tempo) no arquivo aberto,
 * gravando em ".part" e renomeando por cima ([SafeWrite]).
 */
internal fun LyricsPreviewActivity.saveChanges(approvedOffset: Long? = null) {
    val ms = offsetMs
    val edits = voiceEdits
    val bgEdits = bgVoiceEdits
    val text = rawText
    val dir = dirId
    val format = shiftName
    val fileName = lyricsName
    val curLyricsId = lyricsId
    val previous = loaded ?: return
    val encoding = previous.encoding
    if ((ms == 0L && edits.isEmpty() && bgEdits.isEmpty()) || editorLocked) return
    if (!hasFileNow) { toast("Can't save embedded lyrics."); return }
    if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
    if (text == null || dir == null || format == null) { toast("Can't save these lyrics."); return }
    val appCtx = applicationContext
    val appResolver = appCtx.contentResolver
    saving = true
    saveProgress = 0.15f
    saveWaving = true
    Thread {
        var saved: Loaded? = null
        var facts: Track.Facts? = null
        var newId: String? = null
        var error: String? = null
        var request: LyricsPreviewActivity.OffsetRequest? = null
        try {
            val voicesChanged = edits.isNotEmpty() || bgEdits.isNotEmpty()
            val lrc = format == "x.lrc" && !LyricsTimeline.looksTtml(text)
            var out = if (lrc) LyricsVoiceEdit.editLrc(text, edits, bgEdits, ms, approvedOffset)
                else LyricsVoiceEdit.apply(format, text, edits, bgEdits)
            if (voicesChanged) {
                out = if (format == "x.ttml") AppMark.markVoicesEditedTtml(out) else AppMark.markVoicesEditedLrc(out)
            }
            if (ms != 0L) {
                if (!lrc) out = LyricsShift.shiftTtml(out, ms)
                out = if (format == "x.ttml") AppMark.markTimingEditedTtml(out) else AppMark.markTimingEditedLrc(out)
            }
            // Reabre em memória antes de substituir o original, fora da thread da interface.
            if (!lrc) LyricsVoiceEdit.validateTtml(out)
            val parsed = LyricsTimeline.parseText(fileName, out)
            check(previous.lines.isEmpty() || parsed.isNotEmpty()) { "The edited lyrics could not be read." }
            val prepared = Loaded(true, out, previous.isTtml, false, previous.format, parsed, format, encoding)
            facts = if (previous.isTtml) TrackInfoReader.ttmlFacts(out)
                else TrackInfoReader.lrcFacts(out, fileName, LyricsTimeline.syncOf(parsed))
            handler.post { if (!isDestroyed) saveProgress = 0.55f }
            val bytes = checkNotNull(encoding) {
                "Could not preserve the original character encoding."
            }.encode(out)
            // A edição pode ter ficado aberta enquanto outro aplicativo alterava o arquivo.
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, curLyricsId)
            val original = appResolver.readLyricsBytes(uri)
            check(original != null && encoding.matches(text, original)) {
                "The original file changed or can't be verified. Reopen the lyrics before saving."
            }
            newId = SafeWrite.write(appResolver, tree, dir, fileName, bytes, curLyricsId)
            saved = prepared
        } catch (e: OffsetConfirmation) {
            request = LyricsPreviewActivity.OffsetRequest(e.value, curLyricsId, EditSnapshot(ms, edits, bgEdits))
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }
        handler.post {
            val info = saved
            val id = newId
            val savedFacts = facts
            if (info == null || id == null || savedFacts == null) {
                saving = false
                saveWaving = false
                if (request != null) {
                    if (!isDestroyed && lyricsId == curLyricsId) offsetRequest = request
                } else appCtx.toast("Not saved: $error")
                return@post
            }
            // Atualiza a lista mesmo se o usuário já tiver voltado para a home
            updateTrackId(id, fileName, savedFacts)
            appCtx.toast(if (edits.isNotEmpty() || bgEdits.isNotEmpty()) "Lyrics saved" else "Timing saved")
            if (isDestroyed || isFinishing || loaded !== previous || lyricsId != curLyricsId) {
                saving = false
                saveWaving = false
                return@post
            }
            saveProgress = 1f
            saveWaving = false
            lyricsId = id
            intent.putExtra("lyrics", id)
            showLines(info)
            // Atualiza destaque imediatamente no mesmo frame para evitar flick (linhas piscando cinza)
            offsetMs = 0L
            update()
            handler.postDelayed({
                if (isDestroyed) return@postDelayed
                saving = false
                flushPendingPlayerChange()
            }, 300)
        }
    }.start()
}

/** O arquivo pode ganhar outro id ao ser renomeado: atualiza a música e os fatos da letra na lista. */
private fun LyricsPreviewActivity.updateTrackId(id: String, fileName: String, facts: Track.Facts) {
    val t = Job.tracksSnapshot().firstOrNull { it.tree == tree && it.docId == audioId } ?: return
    if (fileName == t.ttmlFile) {
        if (t.ttmlId != id) { val n = t.ttmlName; t.ttmlId = id; t.ttmlName = n }
        t.ttmlFacts = facts
    } else if (fileName == t.lrcFile) {
        if (t.lrcId != id) { val n = t.lrcName; t.lrcId = id; t.lrcName = n }
        t.lrcFacts = facts
    }
    Job.notifyTrackChanged()
}

// ---------------------------------------------------------------- apagar e baixar

internal fun LyricsPreviewActivity.deleteLyrics() {
    if (editorLocked || !hasFileNow) return
    deleting = true
    val appCtx = applicationContext
    val deletedId = lyricsId
    val key = "$tree|$audioId"
    val curAudioName = audioName
    val audioUri = DocumentsContract.buildDocumentUriUsingTree(tree, audioId)
    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, deletedId)
    Thread {
        val ok = appCtx.contentResolver.removeLyricsFile(uri)
        if (!ok) {
            runOnUiThread {
                deleting = false
                if (!isDestroyed) toast("Couldn't delete these lyrics.")
            }
            return@Thread
        }
        // A música na lista esquece o arquivo apagado na hora (mesmo se a tela fechar antes de concluir)
        val tr = Job.tracksSnapshot().firstOrNull { it.key == key }
        tr?.let { t ->
            if (t.ttmlId == deletedId) { t.ttmlId = null; t.ttmlFacts = null }
            else if (t.lrcId == deletedId) { t.lrcId = null; t.lrcFacts = null }
        }
        Job.needsRescan = true
        Job.notifyTrackChanged()
        val remId = tr?.ttmlId ?: tr?.lrcId ?: ""
        val remName = when {
            remId.isEmpty() -> ""
            remId == tr?.ttmlId -> tr.ttmlFile
            remId == tr?.lrcId -> tr.lrcFile
            else -> ""
        }
        val remDir = if (remId.isNotEmpty()) tr?.dirId else null
        val fallback = if (remId.isNotEmpty()) {
            readLyrics(audioUri, remId, remName, remDir, curAudioName)
        } else {
            readLyrics(audioUri, "", "", null, curAudioName)
        }
        val nextIntent = if (tr != null && remId.isNotEmpty()) LyricsPreviewActivity.intent(appCtx, tr, follow, remId, remName) else null
        runOnUiThread {
            if (isDestroyed) {
                deleting = false
                return@runOnUiThread
            }
            appCtx.toast("Lyrics deleted")
            dockReport = false
            dockReportCat = null
            swapping = true
            pendingSwap = LyricsPreviewActivity.PendingSwap(
                nextIntent = nextIntent,
                lyricsId = remId,
                lyricsName = remName,
                dirId = remDir,
                loaded = fallback,
            )
            swapRequest++
        }
    }.start()
}
