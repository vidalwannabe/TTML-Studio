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
            addView(ui.vertical().apply {
                addView(player)
                addView(titleView)
                addView(artist)
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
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
        if (np == null) { if (view.visibility != View.GONE) { view.visibility = View.GONE }; shownKey = null; return }
        // A música da biblioteca: procurada de novo quando a música ou a lista muda
        val key = np.key + "|" + tracks.size
        if (key != matchKey) { matchKey = key; matched = NowPlaying.match(np, tracks.toList()) }
        val t = matched
        view.visibility = View.VISIBLE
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
        status.removeAllViews()
        when {
            t == null -> status.addView(ui.pill("Not in your library", Tone(p.surfaceVariant, p.onSurfaceVariant)))
            t.hasLyrics -> {
                val label = when { t.unknownFormat -> "Unknown format"; t.lyricSync == Sync.WORD -> "Word synced"; t.lyricSync == Sync.LINE -> "Line synced"; t.lyricSync == Sync.NONE -> "Plain lyrics"; else -> "Lyrics" }
                status.addView(ui.pill(label, Tone(p.surface, p.onSurface)))
            }
            else -> status.addView(ui.button("Download", R.drawable.ic_download, Tone(p.primary, p.onPrimary), 40, 14f).apply {
                setPadding(ui.dp(14), 0, ui.dp(16), 0)
                contentDescription = "Download lyrics for this song"
                setOnClickListener { downloadOne(t) }
            })
        }
        view.contentDescription = "Now playing: ${np.title}" + (np.artist?.let { ", $it" } ?: "") + when {
            t == null -> ". Not in your library"
            t.hasLyrics -> ". Tap to see the lyrics"
            else -> ". No lyrics yet"
        }
    }

    private fun open() = with(a) {
        val t = matched ?: return
        if (!t.hasLyrics) return
        startActivity(LyricsPreviewActivity.intent(this, t, follow = true))
    }
}
