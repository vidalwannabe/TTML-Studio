package com.vidal.ttmldownloader.nowplaying

import android.media.MediaPlayer
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock

/**
 * O que toca a música na tela de letra: o player do próprio app ([LocalPlayback]) ou, no Now
 * playing, o player de outro app ([RemotePlayback]). Saiu da tela de letra no port para o Compose,
 * sem mudar o funcionamento.
 */
interface Playback {
    fun position(): Long
    fun duration(): Long
    fun isPlaying(): Boolean
    fun toggle()
    fun pause()
    fun seekTo(ms: Long)
    fun release()
}

/**
 * O player do app. Depois de um pulo, a posição é a de destino até o pulo terminar (antes, o
 * player ainda devolvia a posição antiga por alguns instantes e a letra ia, voltava e ia de novo).
 */
class LocalPlayback(private val mp: MediaPlayer) : Playback {
    private var pending: Long? = null
    private var pendingAt = 0L
    private var seekDone = false
    init {
        mp.setOnSeekCompleteListener {
            seekDone = true
            pendingAt = SystemClock.elapsedRealtime()
        }
    }
    override fun position(): Long {
        val live = mp.currentPosition.toLong()
        val target = pending ?: return live
        val since = SystemClock.elapsedRealtime() - pendingAt
        if (!seekDone) {
            if (since < 2000) return target + if (mp.isPlaying) since else 0L
            pending = null
            return live
        }
        if (live >= target) {
            pending = null
            return live
        }
        // Granularidade de frame de áudio pode parar alguns ms antes do alvo: segura até cruzar (ou enquanto pausado)
        if (target - live <= 150) {
            if (!mp.isPlaying) return target
            if (since < 600) return target
        }
        pending = null
        return live
    }
    override fun duration() = mp.duration.toLong().coerceAtLeast(0)
    override fun isPlaying() = mp.isPlaying
    override fun toggle() {
        if (mp.isPlaying) mp.pause() else {
            if (pending != null) pendingAt = SystemClock.elapsedRealtime()
            mp.start()
        }
    }
    override fun pause() { if (mp.isPlaying) mp.pause() }
    override fun seekTo(ms: Long) {
        pending = ms
        pendingAt = SystemClock.elapsedRealtime()
        seekDone = false
        mp.seekTo(ms, MediaPlayer.SEEK_CLOSEST)
    }
    override fun release() = mp.release()
}

/**
 * O player de outro app (Now playing): a posição vem dele ([NowPlaying.positionMs]); play, pausa e
 * pulos mandam nele. Depois de um pulo, vale a posição de destino até o player enviar um estado
 * novo confirmando o ponto (sem soltar cedo em linhas próximas nem voltar para a linha anterior).
 */
class RemotePlayback(private val c: MediaController) : Playback {
    private var pending: Long? = null
    private var pendingAt = 0L
    private var pendingStateTime = Long.MIN_VALUE
    private var pendingConfirmedPaused = false
    override fun position(): Long {
        val state = c.playbackState
        val live = NowPlaying.positionMs(state) ?: 0L
        val target = pending ?: return live
        val now = SystemClock.elapsedRealtime()
        val since = now - pendingAt
        val stateTime = state?.lastPositionUpdateTime ?: Long.MIN_VALUE
        val stateUpdated = stateTime != pendingStateTime
        val playing = isPlaying()

        if (pendingConfirmedPaused) {
            if (!playing && !stateUpdated) return target
            pendingConfirmedPaused = false
            pendingAt = now
            if (!playing) {
                pending = null
                return live
            }
        }

        val expected = target + if (playing) since else 0L
        if (!stateUpdated) {
            if (since > 2500) {
                pending = null
                return live
            }
            return expected
        }

        // O player enviou um novo PlaybackState depois do seekTo
        if (live >= target && live - expected < 400) {
            pending = null
            return live
        }
        // O player confirmou, mas caiu um pouco antes do alvo (keyframe/buffer)
        if (live < target && target - live < 1500) {
            if (!playing) {
                pendingConfirmedPaused = true
                pendingStateTime = stateTime
                return target
            }
            if (since < 2500) return expected
        }
        if (since > 2500) {
            pending = null
            return live
        }
        return expected
    }
    override fun duration() = c.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0L
    override fun isPlaying() = c.playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
    override fun toggle() { if (isPlaying()) c.transportControls.pause() else c.transportControls.play() }
    override fun pause() {}
    override fun seekTo(ms: Long) {
        pending = ms
        pendingAt = SystemClock.elapsedRealtime()
        pendingStateTime = c.playbackState?.lastPositionUpdateTime ?: Long.MIN_VALUE
        pendingConfirmedPaused = false
        c.transportControls.seekTo(ms)
    }
    override fun release() {}
}
