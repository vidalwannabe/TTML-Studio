package com.vidal.ttmldownloader.nowplaying

import android.media.MediaPlayer
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import kotlin.math.abs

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
    init { mp.setOnSeekCompleteListener { pending = null } }
    override fun position(): Long {
        pending?.let { if (SystemClock.elapsedRealtime() - pendingAt < 2000) return it else pending = null }
        return mp.currentPosition.toLong()
    }
    override fun duration() = mp.duration.toLong().coerceAtLeast(0)
    override fun isPlaying() = mp.isPlaying
    override fun toggle() { if (mp.isPlaying) mp.pause() else mp.start() }
    override fun pause() { if (mp.isPlaying) mp.pause() }
    override fun seekTo(ms: Long) {
        pending = ms; pendingAt = SystemClock.elapsedRealtime()
        mp.seekTo(ms, MediaPlayer.SEEK_CLOSEST)
    }
    override fun release() = mp.release()
}

/**
 * O player de outro app (Now playing): a posição vem dele ([NowPlaying.positionMs]); play, pausa e
 * pulos mandam nele. Depois de um pulo, vale a posição de destino até o player confirmar.
 */
class RemotePlayback(private val c: MediaController) : Playback {
    private var pending: Long? = null
    private var pendingAt = 0L
    override fun position(): Long {
        val live = NowPlaying.positionMs(c.playbackState) ?: 0L
        pending?.let { target ->
            val since = SystemClock.elapsedRealtime() - pendingAt
            if (abs(live - target) < 1500 || since > 2500) pending = null
            else return target + if (isPlaying()) since else 0L
        }
        return live
    }
    override fun duration() = c.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0L
    override fun isPlaying() = c.playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
    override fun toggle() { if (isPlaying()) c.transportControls.pause() else c.transportControls.play() }
    override fun pause() {}
    override fun seekTo(ms: Long) {
        pending = ms; pendingAt = SystemClock.elapsedRealtime()
        c.transportControls.seekTo(ms)
    }
    override fun release() {}
}
