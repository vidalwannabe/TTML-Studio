package com.vidal.ttmldownloader.nowplaying

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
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
 * O player do app. Pede AudioFocus ao sistema antes de tocar (pausando players externos) e pausa se
 * outro player assumir o áudio. Depois de um pulo, a posição é a de destino até o pulo terminar.
 */
class LocalPlayback(
    private val mp: MediaPlayer,
    context: Context,
    private val onPlayingChanged: (Boolean) -> Unit = {},
) : Playback {
    companion object {
        val MEDIA_AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try {
                    if (mp.isPlaying) {
                        mp.pause()
                        onPlayingChanged(false)
                    }
                } catch (_: IllegalStateException) { }
                if (change == AudioManager.AUDIOFOCUS_LOSS) abandonFocus()
            }
        }
    }
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(MEDIA_AUDIO_ATTRIBUTES)
        .setOnAudioFocusChangeListener(focusListener)
        .build()
    @Volatile private var hasFocus = false
    @Volatile private var pending: Long? = null
    @Volatile private var pendingAt = 0L
    @Volatile private var seekDone = false
    @Volatile private var seekGen = 0L
    init {
        mp.setOnSeekCompleteListener {
            seekDone = true
            pendingAt = SystemClock.elapsedRealtime()
        }
    }

    private fun requestFocus(): Boolean {
        val am = audioManager ?: return true
        val ok = am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        hasFocus = ok
        return ok
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        hasFocus = false
        try { audioManager?.abandonAudioFocusRequest(focusRequest) } catch (_: Exception) { }
    }

    fun onCompleted() = abandonFocus()

    override fun position(): Long {
        val live = try { mp.currentPosition.toLong() } catch (_: IllegalStateException) { return pending ?: 0L }
        val target = pending ?: return live
        val since = SystemClock.elapsedRealtime() - pendingAt
        if (!seekDone) {
            // Segura no início da linha até o seek terminar (não inventa avanço antes do áudio tocar)
            if (since < 2000) return target
            pending = null
            return live
        }
        if (live >= target) {
            pending = null
            return live
        }
        // Granularidade de frame de áudio pode parar alguns ms antes do alvo: segura em target até cruzar (ou enquanto pausado)
        if (target - live <= 500) {
            if (!isPlaying()) return target
            if (since < 1000) return target
        }
        pending = null
        return live
    }
    override fun duration() = try { mp.duration.toLong().coerceAtLeast(0) } catch (_: IllegalStateException) { 0L }
    override fun isPlaying() = try { mp.isPlaying } catch (_: IllegalStateException) { false }
    override fun toggle() {
        try {
            if (isPlaying()) {
                mp.pause()
                abandonFocus()
                onPlayingChanged(false)
            } else {
                if (!requestFocus()) {
                    onPlayingChanged(false)
                    return
                }
                if (pending != null) pendingAt = SystemClock.elapsedRealtime()
                try {
                    mp.start()
                    onPlayingChanged(true)
                } catch (_: IllegalStateException) {
                    abandonFocus()
                    onPlayingChanged(false)
                }
            }
        } catch (_: IllegalStateException) { }
    }
    override fun pause() {
        try { if (mp.isPlaying) mp.pause() } catch (_: IllegalStateException) { }
        abandonFocus()
    }
    override fun seekTo(ms: Long) {
        val gen = ++seekGen
        pending = ms
        pendingAt = SystemClock.elapsedRealtime()
        seekDone = false
        mp.setOnSeekCompleteListener {
            if (gen == seekGen) {
                seekDone = true
                pendingAt = SystemClock.elapsedRealtime()
            }
        }
        try { mp.seekTo(ms, MediaPlayer.SEEK_CLOSEST) } catch (_: IllegalStateException) { pending = null; seekDone = true }
    }
    override fun release() {
        abandonFocus()
        try { mp.release() } catch (_: IllegalStateException) { }
    }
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
    private var pendingInitialPos = -1L
    private var pendingConfirmedPaused = false
    override fun position(): Long {
        val state = c.playbackState
        val live = NowPlaying.positionMs(state) ?: 0L
        val target = pending ?: return live
        val now = SystemClock.elapsedRealtime()
        val since = now - pendingAt
        val stateTime = state?.lastPositionUpdateTime ?: Long.MIN_VALUE
        val stateUpdated = (stateTime > 0L && stateTime != pendingStateTime) ||
            (stateTime <= 0L && live != pendingInitialPos)
        val isActivelyPlaying = state?.state == PlaybackState.STATE_PLAYING

        if (pendingConfirmedPaused) {
            if (!isActivelyPlaying && !stateUpdated) return target
            pendingConfirmedPaused = false
            pendingAt = now
            if (!isActivelyPlaying) {
                pending = null
                return live
            }
        }

        if (!stateUpdated) {
            if (since > 2500) {
                pending = null
                return live
            }
            // Segura no início da linha até o player externo confirmar o seek (sem inventar avanço)
            return target
        }

        // Ainda carregando o ponto novo: segura no início da linha sem avançar o karaokê
        if (state?.state == PlaybackState.STATE_BUFFERING) {
            if (since <= 4000) return target
            pending = null
            return live
        }

        // O player enviou um novo PlaybackState depois do seekTo confirmando o ponto (descarta heartbeats da posição antiga)
        val speed = (state?.playbackSpeed ?: 1f).coerceAtLeast(1f)
        if (live >= target && live - target <= (since * speed).toLong() + 1500L) {
            pending = null
            return live
        }
        // O player confirmou, mas caiu um pouco antes do alvo (keyframe/buffer)
        if (live < target && target - live < 1500) {
            if (!isActivelyPlaying) {
                pendingConfirmedPaused = true
                pendingStateTime = stateTime
                return target
            }
            if (since < 2500) return target
        }
        if (since > 2500) {
            pending = null
            return live
        }
        return target
    }
    override fun duration() = c.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0L
    override fun isPlaying() = c.playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
    override fun toggle() { if (isPlaying()) c.transportControls.pause() else c.transportControls.play() }
    override fun pause() {}
    override fun seekTo(ms: Long) {
        pending = ms
        pendingAt = SystemClock.elapsedRealtime()
        pendingStateTime = c.playbackState?.lastPositionUpdateTime ?: Long.MIN_VALUE
        pendingInitialPos = NowPlaying.positionMs(c.playbackState) ?: -1L
        pendingConfirmedPaused = false
        c.transportControls.seekTo(ms)
    }
    override fun release() {}
}
