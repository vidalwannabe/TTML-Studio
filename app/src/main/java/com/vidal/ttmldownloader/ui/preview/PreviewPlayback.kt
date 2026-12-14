package com.vidal.ttmldownloader.ui.preview

import android.content.Intent
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.em
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.nowplaying.RemotePlayback
import com.vidal.ttmldownloader.ui.download.*
import java.util.Locale

/**
 * O player trocou de música: abre a tela da música nova (quando ela está na biblioteca e tem
 * letra); senão volta para a home, onde o cartão do Now playing mostra o que fazer.
 */
internal fun LyricsPreviewActivity.onPlayerChanged(np: NowPlayingTrack?) {
    if (isFinishing || isDestroyed) return
    val old = followed ?: return
    if (np == null || np.key == old.key) {
        pendingPlayerChange = null
        return
    }
    // Com o app em segundo plano, nada abre: abrir a tela da música nova trazia o app para a
    // frente, por cima do player. A troca fica para quando a tela voltar ([onResume])
    if (!resumedNow) { playerChangedWhileAway = true; return }
    // Com alterações pendentes para salvar (vozes ou timing), segura a troca até salvar ou descartar
    if (hasPendingEdits || saving || restoringDraft) { pendingPlayerChange = np; return }
    pendingPlayerChange = null
    val t = NowPlaying.match(np, Job.tracksSnapshot())
    // Mesmo arquivo (ex.: o player só completou duração/álbum): atualiza a referência sem reabrir
    if (t != null && t.tree == tree && t.docId == audioId) {
        followed = np
        val nextCtrl = np.controller
        if (nextCtrl != null && nextCtrl.sessionToken != old.controller?.sessionToken) {
            val rp = RemotePlayback(nextCtrl)
            playback = rp
            duration = rp.duration()
        }
        return
    }
    if (t != null) {
        startActivity(LyricsPreviewActivity.intent(this, t, follow = true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }
    finish()
    @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
}

// ---------------------------------------------------------------- posição e destaque

/** Destaca a linha e as palavras do momento (com o ajuste de tempo); a tela rola até ela. */
internal fun LyricsPreviewActivity.update() {
    if (swapping) return
    val pb = playback ?: return
    // Arrastando o slider, a letra segue a posição dele, e não a da música
    val real = if (dragging) dragPos else pb.position()
    // Ao iniciar ou saltar, o player local pode segurar a mesma posição por vários
    // frames. Mantém a cadência de desenho sem avançar a letra nem refazer os tempos.
    val waitingForAudio = playing && !follow && !dragging && real == sliderPos
    // O player de outro app pode tocar e pausar sozinho: o botão acompanha
    if (follow && SystemClock.uptimeMillis() >= toggleGraceUntil) {
        val now = pb.isPlaying()
        if (now != playing) playing = now
    }
    if (!dragging) {
        val d = pb.duration()
        var durChanged = false
        if (d > 0 && d != duration) {
            duration = d
            durChanged = true
        }
        sliderPos = real
        // O texto do tempo só muda uma vez por segundo (o tick roda a cada 25 ou 50 ms)
        val sec = real / 1000
        if (sec != lastSec || durChanged) { lastSec = sec; timeText = fmt(real) + " / " + fmt(duration) }
    }
    if (karaoke.update(real, offsetMs) || waitingForAudio) karaokeFrame = karaoke
    activeLines = karaoke.activeLines
    current = karaoke.current
    scrollLine = karaoke.scrollLine
}

internal fun LyricsPreviewActivity.fmt(ms: Long): String {
    val s = ms / 1000
    return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

internal fun LyricsPreviewActivity.togglePlay(haptic: Boolean = true) {
    val pb = playback ?: return
    val was = pb.isPlaying()
    if (follow) toggleGraceUntil = SystemClock.uptimeMillis() + 600L
    pb.toggle()
    playing = if (follow) !was else pb.isPlaying()
    syncTick()
    if (haptic) window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
}

internal fun LyricsPreviewActivity.seekToLine(l: LyricsTimeline.Line) {
    if (draggingSelect) return
    val start = l.startMs ?: return
    playback?.seekTo(maxOf(0L, start + offsetMs))
    update()
    syncTick()
    if (!voiceEditorOpen) following = true
    if (following) settleRequest++
}
