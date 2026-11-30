package com.vidal.ttmldownloader.ui.main

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.ui.Tone
import com.vidal.ttmldownloader.ui.preview.LyricsPreviewActivity

/**
 * Cartão do Now playing no topo da home (Settings › Tweaks › Now playing): a capa (quadrado de
 * cantos arredondados), o título, o artista, o player e o estado da letra. Tocar abre a letra
 * seguindo o player; sem letra, um botão baixa só aquela música; fora da biblioteca, avisa.
 */
internal class NowPlayingCard(private val a: MainActivity) {

    lateinit var view: LinearLayout
    private lateinit var cover: ImageView
    private lateinit var titleView: TextView
    private lateinit var artist: TextView
    private lateinit var player: TextView
    private lateinit var status: LinearLayout
    private var started = false
    private var shownKey: String? = null
    private var matched: Track? = null
    private var matchKey: String? = null
    private var shownSong: String? = null
    private var statusKey: String? = null
    private lateinit var texts: LinearLayout
    private var heightAnim: android.animation.ValueAnimator? = null
    private val listener: (NowPlayingTrack?) -> Unit = { render() }

    fun build(): View = with(a) {
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            // Capa sempre num quadrado de cantos arredondados
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.dp(14).toFloat())
            }
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        titleView = ui.text("", 15.5f, p.onSecondaryContainer, ui.bold).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        artist = ui.text("", 13f, ui.alpha(p.onSecondaryContainer, 0.8f)).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        player = ui.text("", 11.5f, p.primary, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        status = ui.horizontal().apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        view = ui.horizontal().apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            background = ui.touchable(p.secondaryContainer, 24, p.onSecondaryContainer)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(14), ui.dp(12))
            visibility = View.GONE
            addView(cover, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)))
            addView(ui.hgap(12))
            texts = ui.vertical().apply {
                addView(player)
                addView(titleView)
                addView(artist)
            }
            addView(texts, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.hgap(8))
            addView(status)
            setOnClickListener { open() }
        }
        view
    }

    /** Começa a acompanhar o player (tela aberta). Sem a opção ou sem o acesso, o cartão some. */
    fun start() {
        if (!started) {
            started = NowPlaying.start(a)
            if (started) NowPlaying.addListener(listener)
        }
        render()
    }

    fun stop() {
        if (!started) return
        NowPlaying.removeListener(listener)
        NowPlaying.stop()
        started = false
    }

    /** Mostra o que está tocando (ou esconde o cartão). Chamado também quando a lista muda. */
    fun render(): Unit = with(a) {
        if (!::view.isInitialized) return
        val np = if (started) NowPlaying.current else null
        if (np == null) { showCard(false); shownKey = null; statusKey = null; return }
        // A música da biblioteca: procurada de novo quando a música ou a lista muda
        val key = np.key + "|" + tracks.size
        if (key != matchKey) { matchKey = key; matched = NowPlaying.match(np, tracks.toList()) }
        val t = matched
        // Outra música no mesmo cartão: capa e textos entram com um fade e um deslize curto da direita
        val songChanged = shownSong != null && shownSong != np.key && view.visibility == View.VISIBLE
        shownSong = np.key
        showCard(true)
        if (songChanged) for (v in listOf(cover, texts)) {
            v.animate().cancel(); v.alpha = 0f; v.translationX = ui.dp(12).toFloat()
            v.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(240)).start()
        }
        player.text = "Playing on " + (np.appLabel ?: "another app")
        titleView.text = np.title
        artist.text = listOfNotNull(np.artist, np.album).joinToString("  ·  ")
        artist.visibility = if (artist.text.isEmpty()) View.GONE else View.VISIBLE
        val artKey = np.key + (np.artwork != null) + (t?.key ?: "")
        if (artKey != shownKey) {
            shownKey = artKey
            val art = np.artwork
            val placeholder = {
                cover.setImageDrawable(getDrawable(R.drawable.ic_music)!!.mutate().apply { setTint(p.onSurfaceVariant) })
                cover.scaleType = ImageView.ScaleType.CENTER
                cover.background = ui.rounded(p.surfaceVariant, 14)
            }
            when {
                art != null -> { cover.background = null; cover.scaleType = ImageView.ScaleType.CENTER_CROP; cover.setImageBitmap(art) }
                t != null -> covers.load(t.albumKey, t.tree, t.coverId, t.docId, cover, mediaId = t.media?.id?.takeIf { Track.useTags }, placeholder = placeholder) { bmp ->
                    cover.background = null; cover.scaleType = ImageView.ScaleType.CENTER_CROP; cover.setImageBitmap(bmp)
                }
                else -> placeholder()
            }
        }
        view.contentDescription = "Now playing: ${np.title}" + (np.artist?.let { ", $it" } ?: "") + when {
            t == null -> ". Not in your library"
            t.hasLyrics -> ". Tap to see the lyrics"
            else -> ". No lyrics yet"
        }
        // O estado só é refeito quando muda (o cartão é atualizado a cada mudança da lista)
        val sKey = when { t == null -> "out"; t.hasLyrics -> "l" + t.unknownFormat + t.lyricSync; else -> "dl" }
        if (sKey == statusKey) return
        val firstStatus = statusKey == null
        statusKey = sKey
        status.removeAllViews()
        if (!firstStatus && status.isLaidOut) { status.alpha = 0f; status.scaleX = 0.85f; status.scaleY = 0.85f
            status.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(com.vidal.ttmldownloader.ui.Motion.bouncy(220)).start() }
        when {
            t == null -> status.addView(ui.pill("Not in your library", Tone(p.surfaceVariant, p.onSurfaceVariant)))
            t.hasLyrics -> {
                val label = when { t.unknownFormat -> "Unknown format"; t.lyricSync == Sync.WORD -> "Word synced"; t.lyricSync == Sync.LINE -> "Line synced"; t.lyricSync == Sync.NONE -> "Plain lyrics"; else -> "Lyrics" }
                status.addView(ui.pill(label, Tone(p.surface, p.onSurface)))
            }
            else -> status.addView(ui.button("Download", R.drawable.ic_download, Tone(p.primary, p.onPrimary), 40, 14f).apply {
                setPadding(ui.dp(14), 0, ui.dp(16), 0)
                contentDescription = "Download lyrics for this song"
                // A música do momento do toque (o botão continua o mesmo se a música trocar)
                setOnClickListener { matched?.let { m -> if (!m.hasLyrics) downloadOne(m) } }
            })
        }
    }

    /**
     * Mostra ou esconde o cartão animando a altura (a lista abaixo desce ou sobe junto, em 320 ms
     * com a mola espacial) e a opacidade (entra depois de 60 ms, em 200 ms; sai em 160 ms).
     */
    private fun showCard(show: Boolean) {
        val v = view
        val visible = v.visibility == View.VISIBLE && v.getTag(com.vidal.ttmldownloader.R.id.fade_target) != false
        if (visible == show) return
        v.setTag(com.vidal.ttmldownloader.R.id.fade_target, show)
        heightAnim?.cancel()
        v.animate().cancel()
        val lp = v.layoutParams
        if (!v.isAttachedToWindow || (v.parent as? View)?.isLaidOut != true) {
            v.visibility = if (show) View.VISIBLE else View.GONE; v.alpha = 1f
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; v.layoutParams = lp; return
        }
        val parentW = (v.parent as View).width
        v.measure(View.MeasureSpec.makeMeasureSpec(parentW, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val full = v.measuredHeight
        val from = if (v.visibility == View.VISIBLE) v.height else 0
        val to = if (show) full else 0
        if (show) { v.visibility = View.VISIBLE; if (from == 0) v.alpha = 0f }
        v.animate().alpha(if (show) 1f else 0f).setStartDelay(if (show) 60 else 0).setDuration(if (show) 200 else 160).start()
        heightAnim = android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = 320
            interpolator = com.vidal.ttmldownloader.ui.Motion.spatial(320)
            addUpdateListener { lp.height = it.animatedValue as Int; v.layoutParams = lp }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled) return
                    if (!show) v.visibility = View.GONE
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; v.layoutParams = lp
                }
            })
            start()
        }
    }

    private fun open() = with(a) {
        val t = matched ?: return
        if (!t.hasLyrics) return
        startActivity(LyricsPreviewActivity.intent(this, t, follow = true))
    }
}
