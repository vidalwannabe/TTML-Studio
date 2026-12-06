package com.vidal.ttmldownloader.nowplaying

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import com.vidal.ttmldownloader.model.Track
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Existe só para o app aparecer em "Acesso a notificações": o Android só entrega as sessões de
 * mídia de outros apps ([MediaSessionManager.getActiveSessions]) a quem tem esse acesso. O serviço
 * não lê, não guarda e não responde a nenhuma notificação.
 */
class NowPlayingListener : NotificationListenerService()

/** O que outro app está tocando agora (para o cartão da home e a tela de letra seguindo o player). */
class NowPlayingTrack(
    val title: String,
    val artist: String?,
    val album: String?,
    /** Duração informada pelo player; nula quando ele não diz. */
    val durationMs: Long?,
    val packageName: String,
    /** Nome do app que está tocando ("Symfonium"); nulo se o Android não deixa ver. */
    val appLabel: String?,
    val artwork: Bitmap?,
    /** Endereço da música no MediaStore, quando o player informa (liga direto com a biblioteca). */
    val mediaUri: String?,
    val mediaId: String?,
    /** O player (pode ser nulo). */
    val controller: MediaController?,
    /**
     * O outro título que o player informa, quando é diferente de [title] (ex.: o Symfonium põe em
     * METADATA_KEY_TITLE a linha da letra que está tocando e deixa o nome da música no título de
     * exibição). Usado só como segunda tentativa em [NowPlaying.match].
     */
    val altTitle: String? = null,
    /** Ícone do app que está tocando (em cache, tamanho pequeno). */
    val appIcon: Bitmap? = null,
) {
    /** Mesma música (para não refazer a tela a cada mudança de posição ou de capa). */
    val key get() = listOf(packageName, title, artist, album, durationMs).joinToString("|")
}

/**
 * "Now playing" (Settings › Tweaks): acompanha o player que está tocando, pelo acesso a
 * notificações. Só roda com uma tela do app aberta ([start] e [stop], com contagem); nenhum
 * serviço fica em segundo plano. Tudo na thread principal.
 */
object NowPlaying {

    const val PREF = "nowPlaying"

    fun component(ctx: Context) = ComponentName(ctx.applicationContext, NowPlayingListener::class.java)

    /** O app está liberado em "Acesso a notificações". */
    fun isGranted(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == ctx.packageName }
    }

    /** Página do sistema para liberar o acesso (Android 11+: direto no app; antes, a lista). */
    fun openSettings(ctx: Context) {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= 30) add(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(ctx).flattenToString()),
            )
            add(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            add(Intent(Settings.ACTION_SETTINGS))
        }
        startFirst(ctx, intents)
    }

    /**
     * Informações do app: num APK instalado fora da Play Store, o Android 13+ bloqueia o acesso
     * ("configuração restrita") até liberar em ⋮ › "Permitir configurações restritas".
     */
    fun openAppInfo(ctx: Context) = startFirst(ctx, listOf(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)),
        Intent(Settings.ACTION_SETTINGS),
    ))

    private fun startFirst(ctx: Context, intents: List<Intent>) {
        for (i in intents) try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
    }

    /** Abre o app que está tocando agora (pela tela da sessão de mídia ou pelo ícone do app). */
    fun openPlayer(ctx: Context, np: NowPlayingTrack): Boolean {
        np.controller?.sessionActivity?.let { pi ->
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    @Suppress("DEPRECATION")
                    val opts = android.app.ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                        )
                        .toBundle()
                    pi.send(ctx, 0, null, null, null, null, opts)
                } else {
                    pi.send()
                }
                return true
            } catch (_: Exception) { }
        }
        val launch = ctx.packageManager.getLaunchIntentForPackage(np.packageName) ?: return false
        return try {
            ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------- acompanhar o player

    /** O que está tocando agora (nulo: nada tocando, sem acesso ou desligado). */
    var current: NowPlayingTrack? = null
        private set

    private val _state = MutableStateFlow<NowPlayingTrack?>(null)
    val state: StateFlow<NowPlayingTrack?> = _state.asStateFlow()

    private val listeners = mutableListOf<(NowPlayingTrack?) -> Unit>()
    private var users = 0
    private var manager: MediaSessionManager? = null
    private var appCtx: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private var watched: List<Pair<MediaController, MediaController.Callback>> = emptyList()
    private var lastKey: List<Any?>? = null
    private val labelCache = ConcurrentHashMap<String, String>()
    private val iconCache = ConcurrentHashMap<String, Bitmap>()
    private val metaFetched = ConcurrentHashMap.newKeySet<String>()
    private val bg = Executors.newSingleThreadExecutor { Thread(it, "now-playing-meta").apply { isDaemon = true } }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { if (manager != null) watch(it.orEmpty()) }

    fun addListener(l: (NowPlayingTrack?) -> Unit) { listeners += l }
    fun removeListener(l: (NowPlayingTrack?) -> Unit) { listeners -= l }

    /** Começa a acompanhar (uma tela a mais usando). Devolve false sem o acesso ou com a opção desligada. */
    fun start(ctx: Context): Boolean {
        if (!ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean(PREF, false)) {
            if (users == 0) publish(null)
            return false
        }
        users++
        if (manager != null) return true
        val c = ctx.applicationContext
        val m = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        return try {
            m.addOnActiveSessionsChangedListener(sessionsListener, component(c), main)
            manager = m; appCtx = c
            main.removeCallbacks(poll); main.postDelayed(poll, POLL_MS)
            bg.execute {
                val list = try {
                    m.getActiveSessions(component(c))
                } catch (_: SecurityException) {
                    main.post {
                        if (manager !== m) return@post
                        try { m.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) { }
                        manager = null
                        main.removeCallbacks(poll)
                        unwatch()
                        users = (users - 1).coerceAtLeast(0)
                        publish(null)
                    }
                    return@execute
                } catch (_: Throwable) {
                    return@execute
                }
                for (ctrl in list) loadMetaBlocking(c, ctrl.packageName)
                main.post { if (manager === m) watch(list) }
            }
            true
        } catch (_: SecurityException) {
            try { m.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) { }
            manager = null
            main.removeCallbacks(poll)
            unwatch()
            users = (users - 1).coerceAtLeast(0)
            publish(null)
            false
        }
    }

    /** Uma tela a menos usando; sem ninguém, para de acompanhar. */
    fun stop() {
        if (users > 0) users--
        if (users > 0) return
        manager?.removeOnActiveSessionsChangedListener(sessionsListener)
        manager = null
        main.removeCallbacks(poll)
        unwatch()
    }

    /**
     * Conferência periódica, com uma tela aberta: o cartão não depende só dos avisos do Android
     * (que às vezes não chegam, por exemplo depois de a tela apagar e acender). Pede de novo a
     * lista de players; mudou, passa a acompanhar a nova; senão, relê o estado de cada um.
     */
    private const val POLL_MS = 3000L
    private val poll: Runnable = object : Runnable {
        override fun run() {
            val m = manager ?: return
            val c = appCtx ?: return
            try {
                val list = m.getActiveSessions(component(c))
                if (list.map { it.sessionToken } != watched.map { it.first.sessionToken }) watch(list) else refresh()
            } catch (_: SecurityException) {
                try { m.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) { }
                manager = null
                main.removeCallbacks(this)
                unwatch()
                publish(null)
                return
            }
            if (manager != null) main.postDelayed(this, POLL_MS)
        }
    }

    private fun watch(controllers: List<MediaController>) {
        unwatch()
        watched = controllers.map { c ->
            var wasPlaying = playing(c.playbackState?.state)
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    val now = playing(state?.state)
                    if (now != wasPlaying) {
                        wasPlaying = now
                        refresh()
                    }
                }
                override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
                override fun onSessionDestroyed() {
                    watched = watched.filter { it.first.sessionToken != c.sessionToken }
                    refresh()
                }
            }
            c.registerCallback(cb, main)
            c to cb
        }
        refresh()
    }

    private fun unwatch() {
        for ((c, cb) in watched) try { c.unregisterCallback(cb) } catch (_: Exception) { }
        watched = emptyList()
    }

    /**
     * O primeiro player tocando (a lista vem do Android na ordem de prioridade) com um título.
     * Pausado, continua o mesmo player (o cartão não some ao pausar).
     */
    private fun refresh() {
        // Streaming não conta: o Now playing é só para arquivos do aparelho
        val token = current?.controller?.sessionToken
        var chosen: Pair<MediaController, MediaMetadata>? = null
        var fallback: Pair<MediaController, MediaMetadata>? = null
        for ((c, _) in watched) {
            if (c.packageName in STREAM_ONLY) continue
            val m = c.metadata ?: continue
            if (streaming(m)) continue
            if (titleOf(m) == null) continue
            if (playing(c.playbackState?.state)) {
                chosen = c to m
                break
            }
            if (fallback == null && c.sessionToken == token) fallback = c to m
        }
        val hit = chosen ?: fallback
        if (hit == null) {
            publish(null)
            return
        }
        val (c, m) = hit
        val key = lightKeyOf(c, m) ?: run { publish(null); return }
        // Evita copiar Bitmap de capa e chamar PackageManager quando a faixa e o estado da capa não mudaram
        if (key == lastKey) return
        publish(toTrack(c, m), key)
    }

    /**
     * Apps que só tocam streaming (nunca um arquivo do aparelho). Apps que também tocam arquivos
     * locais (YouTube Music, Spotify, Amazon Music) não entram aqui: neles, decide o endereço da
     * música ([streamAddress]).
     */
    private val STREAM_ONLY = setOf(
        "com.google.android.youtube",          // YouTube
        "com.apple.android.music",             // Apple Music
        "deezer.android.app",                  // Deezer
        "com.aspiro.tidal",                    // Tidal
        "com.soundcloud.android",              // SoundCloud
        "com.pandora.android",                 // Pandora
        "com.android.chrome",                  // navegadores
        "com.chrome.beta",
        "com.sec.android.app.sbrowser",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.opera.browser",
    )

    /**
     * Endereço que mostra que a música vem da internet: http(s) ou o endereço de faixa do Spotify
     * (os arquivos locais do Spotify são "spotify:local:…"). Endereços locais (content://, file://,
     * caminhos) e players que não informam nada passam.
     */
    private fun streamAddress(s: String?): Boolean {
        val v = s?.trim()?.lowercase() ?: return false
        if (v.startsWith("http://") || v.startsWith("https://")) return true
        if (v.startsWith("spotify:")) return !v.startsWith("spotify:local:")
        return false
    }

    /** O player está tocando streaming (endereço da internet nos metadados). */
    private fun streaming(m: MediaMetadata): Boolean =
        streamAddress(m.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)) ||
            streamAddress(m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))

    private fun playing(state: Int?) = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING

    private fun first(vararg v: String?) = v.firstOrNull { !it.isNullOrBlank() }?.trim()

    /** Selos no começo do título ("🅴 " de explícito no Symfonium): não fazem parte do nome. */
    private val BADGES = Regex("^[\\p{So}\\p{Sk}\\s]+")

    private fun clean(s: String?) = s?.replace(BADGES, "")?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * O nome da música: o título de exibição primeiro. Alguns players (Symfonium com a letra nos
     * metadados) trocam METADATA_KEY_TITLE pela linha da letra enquanto tocam; o título de exibição
     * continua com o nome, e a música não "muda" a cada linha.
     */
    private fun titleOf(m: MediaMetadata?) = m?.let { first(clean(it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)), clean(it.getString(MediaMetadata.METADATA_KEY_TITLE))) }

    private fun artworkId(m: MediaMetadata): Int {
        val bmp = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        return bmp?.generationId ?: 0
    }

    private fun lightKeyOf(c: MediaController, m: MediaMetadata): List<Any?>? {
        val title = titleOf(m) ?: return null
        val artist = first(m.getString(MediaMetadata.METADATA_KEY_ARTIST), m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST), m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))
        val album = first(m.getString(MediaMetadata.METADATA_KEY_ALBUM))
        val dur = m.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 }
        val uri = first(m.getString(MediaMetadata.METADATA_KEY_MEDIA_URI))
        val mediaId = first(m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
        val trackKey = listOf(c.packageName, title, artist, album, dur, uri, mediaId).joinToString("|")
        return listOf(trackKey, artworkId(m), c.sessionToken)
    }

    private fun toTrack(c: MediaController, m: MediaMetadata): NowPlayingTrack? {
        val title = titleOf(m) ?: return null
        return NowPlayingTrack(
            title,
            first(m.getString(MediaMetadata.METADATA_KEY_ARTIST), m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST), m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)),
            first(m.getString(MediaMetadata.METADATA_KEY_ALBUM)),
            m.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 },
            c.packageName,
            label(c.packageName),
            m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            first(m.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)),
            first(m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)),
            c,
            altTitle = clean(m.getString(MediaMetadata.METADATA_KEY_TITLE))?.takeIf { it != title },
            appIcon = appIcon(c.packageName),
        )
    }

    private fun loadMetaBlocking(c: Context, pkg: String) {
        if (!metaFetched.add(pkg)) return
        try {
            val pm = c.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().let { labelCache[pkg] = it }
        } catch (_: Exception) { }
        try {
            val d = c.packageManager.getApplicationIcon(pkg)
            val size = 96
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
                // Desenha fundo e frente sem a máscara do launcher (squircle/quadrado) para o corte circular sair limpo
                val inset = size / 4
                d.background?.apply { setBounds(-inset, -inset, size + inset, size + inset); draw(canvas) }
                d.foreground?.apply { setBounds(-inset, -inset, size + inset, size + inset); draw(canvas) }
            } else {
                d.setBounds(0, 0, size, size)
                d.draw(canvas)
            }
            iconCache[pkg] = bmp
        } catch (_: Exception) { }
    }

    private fun ensureMetaAsync(pkg: String) {
        if (pkg in metaFetched) return
        val c = appCtx ?: return
        bg.execute {
            if (pkg in metaFetched) return@execute
            loadMetaBlocking(c, pkg)
            main.post {
                if (manager != null) {
                    lastKey = null
                    refresh()
                }
            }
        }
    }

    private fun label(pkg: String): String? {
        labelCache[pkg]?.let { return it }
        ensureMetaAsync(pkg)
        return null
    }

    private fun appIcon(pkg: String): Bitmap? {
        iconCache[pkg]?.let { return it }
        ensureMetaAsync(pkg)
        return null
    }

    private fun publish(t: NowPlayingTrack?, precomputedKey: List<Any?>? = null) {
        // A capa costuma chegar numa segunda atualização; uma sessão nova do mesmo player também conta
        val key = precomputedKey ?: t?.let { listOf(it.key, it.artwork != null, it.controller?.sessionToken) }
        if (key == lastKey) return
        lastKey = key
        current = t
        _state.value = t
        for (l in listeners.toList()) l(t)
    }

    // ---------------------------------------------------------------- posição e biblioteca

    /**
     * Onde a música está agora: o player só informa a posição quando ela pula (play, pausa, seek,
     * troca de música), com a hora em que isso aconteceu; tocando, ela anda na velocidade dele.
     * Nulo quando o player não informa a posição.
     */
    fun positionMs(state: PlaybackState?): Long? {
        val s = state ?: return null
        if (s.position < 0) return null
        if (s.state != PlaybackState.STATE_PLAYING || s.lastPositionUpdateTime <= 0) return s.position
        val speed = if (s.playbackSpeed > 0f) s.playbackSpeed else 1f
        return (s.position + ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * speed).toLong()).coerceAtLeast(0)
    }

    private val MARKS = Regex("\\p{M}")
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")
    private val EXTRA = Regex("""\s*[(\[][^)\]]*(?:feat|ft\.|with|remaster|version|edit|live|mix)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

    private fun isAscii(s: String): Boolean {
        for (i in 0 until s.length) if (s[i].code >= 128) return false
        return true
    }

    private fun norm(s: String?): String {
        val raw = s ?: return ""
        val stripped = if ('(' in raw || '[' in raw) raw.replace(EXTRA, "") else raw
        if (isAscii(stripped)) {
            val out = StringBuilder(stripped.length)
            for (i in 0 until stripped.length) {
                val c = stripped[i]
                if (c in 'a'..'z' || c in '0'..'9') out.append(c)
                else if (c in 'A'..'Z') out.append((c.code + 32).toChar())
            }
            return out.toString()
        }
        return java.text.Normalizer.normalize(stripped.lowercase(), java.text.Normalizer.Form.NFD).replace(MARKS, "").replace(NON_ALNUM, "")
    }

    private fun words(s: String?): Set<String> {
        val raw = s ?: return emptySet()
        if (isAscii(raw)) {
            val out = LinkedHashSet<String>()
            val cur = StringBuilder()
            for (i in 0 until raw.length) {
                val c = raw[i]
                if (c in 'a'..'z' || c in '0'..'9') cur.append(c)
                else if (c in 'A'..'Z') cur.append((c.code + 32).toChar())
                else if (cur.isNotEmpty()) {
                    out += cur.toString()
                    cur.setLength(0)
                }
            }
            if (cur.isNotEmpty()) out += cur.toString()
            return out
        }
        return java.text.Normalizer.normalize(raw.lowercase(), java.text.Normalizer.Form.NFD).replace(MARKS, "").split(NON_ALNUM).filter { it.isNotBlank() }.toSet()
    }

    private val ID_AT_END = Regex("""(\d+)$""")
    private val STOPWORDS = setOf("the", "and", "a", "an", "of", "for", "in", "on", "to", "by", "de", "la", "el", "en", "y", "e", "feat", "ft", "with", "vs")

    private class TrackMatchKeys(
        val mediaRef: Track.Media?,
        val useTags: Boolean,
        val titles: List<String>,
        val artistAll: Set<String>,
        val artistSignificant: Set<String>,
        val album: String,
    )

    private val matchCache = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Track, TrackMatchKeys>())

    private fun keysOf(t: Track): TrackMatchKeys {
        val m = t.media
        val u = Track.useTags
        matchCache[t]?.takeIf { it.mediaRef === m && it.useTags == u }?.let { return it }
        val titles = listOfNotNull(m?.title, t.title, t.title.substringBefore(" - ")).map { norm(it) }.distinct()
        val artistAll = words(listOfNotNull(m?.artist, m?.albumArtist, t.artistName, t.title.substringAfter(" - ", "")).joinToString(" "))
        val artistSig = artistAll.filterTo(LinkedHashSet()) { it !in STOPWORDS }
        val album = norm(m?.album ?: t.albumName)
        return TrackMatchKeys(m, u, titles, artistAll, artistSig, album).also { matchCache[t] = it }
    }

    /**
     * A música da biblioteca que o player está tocando: pelo id do MediaStore quando o player
     * informa; senão pelo título (da tag ou do nome do arquivo), o artista e a duração (até 5 s de
     * diferença). Com mais de uma possível e sem a duração para separar, nenhuma (para não abrir a
     * letra errada).
     */
    fun match(np: NowPlayingTrack, tracks: List<Track>): Track? =
        matchTitle(np, np.title, tracks) ?: np.altTitle?.let { matchTitle(np, it, tracks) }

    private fun matchTitle(np: NowPlayingTrack, title: String, tracks: List<Track>): Track? {
        val wanted = norm(title)
        val uriId = np.mediaUri?.takeIf { it.startsWith("content://media/") }
            ?.let { ID_AT_END.find(it)?.groupValues?.get(1)?.toLongOrNull() }
        if (uriId != null) tracks.firstOrNull { it.media?.id == uriId }?.let { return it }
        val rawId = np.mediaId?.takeIf { it.all(Char::isDigit) }
            ?.let { ID_AT_END.find(it)?.groupValues?.get(1)?.toLongOrNull() }
        if (rawId != null && wanted.isNotEmpty()) {
            tracks.firstOrNull { it.media?.id == rawId && wanted in keysOf(it).titles }?.let { return it }
        }
        if (wanted.isEmpty()) return null
        val npArtistAll = words(np.artist)
        val npArtist = npArtistAll.filterTo(LinkedHashSet()) { it !in STOPWORDS }.ifEmpty { npArtistAll }
        val found = tracks.filter { t ->
            val keys = keysOf(t)
            wanted in keys.titles && run {
                val a = keys.artistSignificant.ifEmpty { keys.artistAll }
                npArtist.isEmpty() || a.isEmpty() || a.containsAll(npArtist) || npArtist.any { it in a }
            } && run {
                val d = t.media?.durationMs
                np.durationMs == null || d == null || abs(np.durationMs - d) <= 5000
            }
        }
        if (found.size <= 1) return found.firstOrNull()
        val wantedAlbum = norm(np.album)
        val candidates = if (wantedAlbum.isNotEmpty()) {
            val byAlbum = found.filter { keysOf(it).album == wantedAlbum }
            if (byAlbum.size == 1) return byAlbum.first()
            if (byAlbum.isNotEmpty()) byAlbum else found
        } else found
        val known = np.durationMs ?: return null
        val ranked = candidates.filter { it.media?.durationMs != null }.sortedBy { abs(it.media!!.durationMs!! - known) }
        val best = ranked.firstOrNull() ?: return null
        val second = ranked.getOrNull(1)
        return if (second != null && abs(second.media!!.durationMs!! - known) == abs(best.media!!.durationMs!! - known)) null else best
    }
}
