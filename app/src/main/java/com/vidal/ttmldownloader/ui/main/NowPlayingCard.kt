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
 * seguindo o player; sem letra, um botão baixa só aquela música; fora da biblioteca, não aparece.
 */
internal class NowPlayingCard(private val a: MainActivity) {

    private companion object { const val COVER_DP = 96 }

    lateinit var view: LinearLayout
    /** Moldura do cartão com o espaço de baixo por dentro: é ela que cresce e encolhe. */
    lateinit var frame: android.widget.FrameLayout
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
        titleView = ui.text("", 16f, p.onSecondaryContainer, ui.bold).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        artist = ui.text("", 13f, ui.alpha(p.onSecondaryContainer, 0.8f)).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        player = ui.text("", 11.5f, p.primary, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        status = ui.horizontal().apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        // Fechar: some com o cartão até tocar outra faixa
        val close = ui.iconButton(R.drawable.ic_close, p.onSecondaryContainer, "Close Now playing", ui.alpha(p.onSecondaryContainer, 0.1f), 40).apply {
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                dismissedKey = shownSong
                view.removeCallbacks(hideLater)
                a.ui.expand(frame, false)
            }
        }
        view = ui.vertical().apply {
            isClickable = true
            background = ui.touchable(p.secondaryContainer, 24, p.onSecondaryContainer)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            // Capa à esquerda, do tamanho do bloco de textos; à direita, de cima para baixo: o nome
            // da música, artista e álbum, o player e as etiquetas da letra (ou o botão de baixar) com o X
            addView(ui.horizontal().apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(cover, LinearLayout.LayoutParams(ui.dp(COVER_DP), ui.dp(COVER_DP)))
                addView(ui.hgap(14))
                texts = ui.vertical().apply {
                    addView(titleView)
                    addView(artist)
                    addView(player, ui.lp().apply { topMargin = ui.dp(2) })
                }
                addView(ui.vertical().apply {
                    addView(texts, ui.lp())
                    addView(ui.horizontal().apply {
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        addView(status, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(close)
                    }, ui.lp().apply { topMargin = ui.dp(6) })
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            setOnClickListener { open() }
        }
        frame = android.widget.FrameLayout(this).apply {
            setPadding(0, 0, 0, ui.dp(14))
            visibility = View.GONE
            addView(view, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        frame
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
        val np = demo ?: if (started) NowPlaying.current else null
        if (np == null) { showCard(false); shownKey = null; statusKey = null; return }
        // Fechado no X: fica escondido até tocar outra faixa
        if (np.key == dismissedKey) { view.removeCallbacks(hideLater); ui.expand(frame, false); return }
        dismissedKey = null
        // A música da biblioteca: procurada de novo quando a música ou a lista muda
        val key = np.key + "|" + tracks.size
        if (key != matchKey) { matchKey = key; matched = if (demo != null) demoMatch else NowPlaying.match(np, tracks.toList()) }
        val t = matched
        // Fora da biblioteca: o cartão não aparece (o exemplo do laboratório de movimento continua)
        if (t == null && demo == null) { view.removeCallbacks(hideLater); ui.expand(frame, false); shownSong = null; return }
        // Outra música no mesmo cartão: a antiga sai (capa, textos e etiqueta somem deslizando 12 dp
        // para a esquerda em 100 ms) e a nova entra da direita (240 ms, mola), sem trocar de uma vez
        val songChanged = shownSong != null && shownSong != np.key && frame.visibility == View.VISIBLE
        shownSong = np.key
        showCard(true)
        val parts = listOf(cover, texts, status)
        if (songChanged) {
            val token = Any(); swapToken = token
            parts.forEach { it.animate().cancel(); it.animate().alpha(0f).translationX(-ui.dp(12).toFloat()).setDuration(100).start() }
            view.postDelayed({
                if (swapToken !== token) return@postDelayed
                fill(np, t, animateStatus = false)
                parts.forEach { v -> v.translationX = ui.dp(12).toFloat()
                    v.animate().alpha(1f).translationX(0f).setDuration(240).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(240)).start() }
            }, 100)
        } else if (swapToken == null || parts.all { it.alpha == 1f }) fill(np, t, animateStatus = true)
    }

    private var swapToken: Any? = null
    /** Faixa fechada no X (o cartão volta quando tocar outra). */
    private var dismissedKey: String? = null

    /** Põe no cartão o que está tocando; [animateStatus]: a etiqueta nova troca com fade. */
    private fun fill(np: NowPlayingTrack, t: Track?, animateStatus: Boolean): Unit = with(a) {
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
                cover.background = ui.rounded(p.surfaceVariant, 18)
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
        val sKey = when {
            t == null -> "out"
            t.hasLyrics -> listOf(t.ttmlId != null, t.ttmlName, t.ttmlFacts?.sync, t.ttmlFacts?.unknown, t.ttmlFacts?.converted, t.lrcId != null, t.lrcName, t.lrcFacts?.sync, t.lrcFacts?.unknown, t.lrcFacts?.converted).joinToString("|")
            t.instrumental || t.state == com.vidal.ttmldownloader.model.State.INSTRUMENTAL -> "instr"
            else -> "dl"
        }
        if (sKey == statusKey) return
        val first = statusKey == null
        statusKey = sKey
        val build = {
            status.removeAllViews()
            when {
                t == null -> status.addView(ui.pill("Not in your library", Tone(p.surfaceVariant, p.onSurfaceVariant)))
                t.hasLyrics -> {
                    // As mesmas etiquetas das linhas da lista: o formato do arquivo e a sincronia,
                    // na cor da sincronia; uma para cada arquivo (TTML e LRC)
                    val pills = com.vidal.ttmldownloader.ui.FlowRow(this, ui.dp(6), ui.dp(6))
                    if (t.ttmlId != null) pills.addView(lyricPill(formatOf(t.ttmlName, "TTML"), t.ttmlFacts, "TTML"))
                    if (t.lrcId != null) pills.addView(lyricPill(formatOf(t.lrcName, "LRC"), t.lrcFacts, "LRC"))
                    status.addView(pills, ui.lp())
                }
                // Instrumental no LRCLIB: a pill rosa da lista, no lugar do botão de baixar
                t.instrumental || t.state == com.vidal.ttmldownloader.model.State.INSTRUMENTAL ->
                    status.addView(ui.pill("Instrumental", Tone(p.pinkContainer, p.pink)))
                else -> status.addView(ui.button("Download", R.drawable.ic_download, Tone(p.primary, p.onPrimary), 40, 14f).apply {
                    setPadding(ui.dp(14), 0, ui.dp(16), 0)
                    contentDescription = "Download lyrics for this song"
                    // A música do momento do toque (o botão continua o mesmo se a música trocar)
                    setOnClickListener { matched?.let { m -> if (!m.hasLyrics) downloadOne(m) } }
                })
            }
        }
        if (first || !animateStatus || !status.isLaidOut) { build(); return }
        // Etiqueta nova na mesma música: a antiga encolhe e some (100 ms), a nova entra com um "pulo"
        status.animate().cancel()
        status.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(100).withEndAction {
            build()
            status.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(com.vidal.ttmldownloader.ui.Motion.bouncy(220)).withEndAction(null).start()
        }.start()
    }

    /**
     * Mostra ou esconde o cartão empurrando a lista ([com.vidal.ttmldownloader.ui.Ui.expand]). Ao
     * sumir, espera 1,5 s: na troca de faixa, alguns players passam um instante sem música, e o
     * cartão não deve sumir e voltar.
     */
    private val hideLater = Runnable { if (demo == null && (!started || NowPlaying.current == null)) a.ui.expand(frame, false) }

    /** Cena de teste do laboratório de movimento ([MotionLab]): música de exemplo, sem player. */
    var demo: NowPlayingTrack? = null
    var demoMatch: Track? = null

    private fun showCard(show: Boolean) {
        view.removeCallbacks(hideLater)
        if (show) a.ui.expand(frame, true) else view.postDelayed(hideLater, 1500)
    }

    /** Nome do formato: o padrão (TTML, LRC) ou o do arquivo no lugar dele (SRT, VTT, YRC…), como na lista. */
    private fun formatOf(fileName: String?, default: String): String {
        val ext = fileName?.substringAfterLast('.', "")?.uppercase()
        return when (ext) { null, "", "XML", "TTML" -> default; else -> ext }
    }

    /** Etiqueta de uma letra igual à das linhas da lista: "TTML · Word synced", na cor da sincronia. */
    private fun lyricPill(format: String, facts: Track.Facts?, kind: String): View = with(a) {
        val tone = when {
            facts == null || facts.unknown -> Tone(p.surfaceVariant, p.onSurfaceVariant)
            facts.sync == Sync.WORD -> Tone(p.successContainer, p.success)
            facts.sync == Sync.LINE -> Tone(p.infoContainer, p.info)
            else -> Tone(p.warningContainer, p.warning)
        }
        val sync = when {
            facts == null -> null
            facts.unknown -> "Unknown format"
            facts.sync == Sync.WORD -> "Word synced"
            facts.sync == Sync.LINE -> "Line synced"
            else -> "Plain lyrics"
        }?.let { if (facts?.converted == true && !facts.unknown) "$it  ·  Converted to $kind" else it }
        ui.lyricPill(format, sync, tone)
    }

    private fun open() = with(a) {
        val t = matched ?: return
        if (!t.hasLyrics) return
        startActivity(LyricsPreviewActivity.intent(this, t, follow = true))
    }
}
