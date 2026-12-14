package com.vidal.ttmldownloader.ui.preview

import android.provider.DocumentsContract
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.em
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.download.output.PreviewWrites
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.preferences.downloadPreferences
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.toast

private fun LyricsPreviewActivity.findTrackForDownload(): Track? {
    if (editBusy || hasPendingEdits || !lyricsReady || voiceEditorOpen) return null
    if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return null }
    // Uma busca de músicas terminando no meio troca a lista que o download está lendo
    if (ScanJob.running) { toast("Wait for the song search to finish."); return null }
    if (prefs.downloadPreferences().sourcesOff) {
        toast("All lyrics sources are off. Turn on at least one of them in Settings."); return null
    }
    val key = "$tree|$audioId"
    return Job.tracksSnapshot().firstOrNull { it.key == key } ?: run {
        toast("Couldn't find this song. Go back, tap Rescan and try again.")
        null
    }
}

internal fun LyricsPreviewActivity.requestDownload(dock: Boolean = false, copy: Boolean = false) {
    val t = findTrackForDownload() ?: return
    destinationPicker.choose(DownloadRequest(listOf(t), prefs.downloadPreferences(),
        if (copy) Destination.Clipboard else Destination.Album), dock)
}

internal fun LyricsPreviewActivity.runDownload(plan: DownloadPlan, dock: Boolean) {
    val t = findTrackForDownload() ?: return
    if (t.key != plan.todo.single().key) { toast("The current song changed. Try again."); return }
    dlTrack = t
    dockDownloading = dock
    dockReport = false
    dockReportCat = null
    dlWrites = Job.start(this, plan, preview = true)
    dlProgress = 0.06f
    dlWaving = !dock
    downloading = !dock
    handler.post(dlPoll)
}

/** Etapa do download pelo texto de estado da música: a barra anda até ela. */
private fun stepOf(status: String): Float = when {
    status.contains("LRCLIB") -> 0.75f
    status.contains("Apple Music") -> 0.55f
    status.startsWith("Downloading from lrc.red") -> 0.5f
    status.contains("lrc.red") -> 0.25f
    else -> 0.06f
}

internal fun LyricsPreviewActivity.createPoll(): Runnable = object : Runnable {
    override fun run() {
        val t = dlTrack ?: return
        if (isDestroyed) return
        if (Job.running) {
            if (downloading) dlProgress = maxOf(stepOf(t.status), 0.06f)
            handler.postDelayed(this, 100)
            return
        }
        val file = dlWrites?.forPreview(lyricsId)
        dlWrites = null
        dlTrack = null
        if (downloading) {
            dlProgress = 1f
            dlWaving = false
        }
        // A barra chega ao fim, aplica a letra nova (se baixou) e abre o relatório embaixo
        handler.postDelayed({
            if (isDestroyed) return@postDelayed
            val wasTopDownload = downloading
            if (file != null && !isFinishing) applyNew(t, file)
            dockDownloading = false
            dockReportCat = null
            dockReport = true
            if (wasTopDownload) {
                // Espera o fadeOut do TopBar (120 ms) antes de soltar downloading, evitando encolher a barra enquanto some
                handler.postDelayed({ if (!isDestroyed) downloading = false }, 150)
            } else {
                downloading = false
            }
        }, 350)
    }
}

/**
 * Letra nova recém-baixada aqui: lê o arquivo em segundo plano (com retentativa curta caso o
 * SAF ainda esteja concluindo a renomeação) e troca tudo atomicamente na própria tela sem
 * fechar a Activity nem apagar a letra atual se a releitura falhar.
 */
internal fun LyricsPreviewActivity.applyNew(t: Track, file: PreviewWrites.File) {
    val previous = loaded
    val newLyricsId = file.id
    val newLyricsName = file.name
    reloading = true
    val newDirId = t.dirId
    val audioName = t.name
    val audio = DocumentsContract.buildDocumentUriUsingTree(tree, audioId)
    Thread {
        var info = readLyrics(audio, newLyricsId, newLyricsName, newDirId, audioName)
        var attempt = 0
        while (info.hasFile && info.text == null && attempt < 2) {
            attempt++
            try { Thread.sleep(150L * attempt) } catch (_: InterruptedException) { break }
            info = readLyrics(audio, newLyricsId, newLyricsName, newDirId, audioName)
        }
        val finalInfo = info
        handler.post {
            if (isDestroyed || isFinishing) return@post
            if (loaded !== previous || hasPendingEdits || t.docId != audioId || t.tree != tree) {
                reloading = false
                return@post
            }
            if (finalInfo.text == null || (finalInfo.unreadable && hasLyricsNow)) {
                reloading = false
                // A prévia antiga continua visível, mas não pode sobrescrever o download.
                shiftName = null
                hasFileNow = false
                toast("Couldn't reload the new lyrics.")
                return@post
            }
            swapping = true
            pendingSwap = LyricsPreviewActivity.PendingSwap(
                LyricsPreviewActivity.intent(this@applyNew, t, follow, newLyricsId, newLyricsName),
                newLyricsId, newLyricsName, newDirId, finalInfo,
            )
            swapRequest++
        }
    }.start()
}
