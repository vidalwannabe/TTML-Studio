package com.vidal.ttmldownloader.ui.preview

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.lyrics.LyricsFormat
import com.vidal.ttmldownloader.lyrics.LyricsShift
import com.vidal.ttmldownloader.lyrics.LyricsText
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.scan.EmbeddedLyrics
import com.vidal.ttmldownloader.ui.Palette
import com.vidal.ttmldownloader.ui.Ui
import com.vidal.ttmldownloader.update.Updater
import com.vidal.ttmldownloader.util.SafeWrite
import java.util.Locale
import kotlin.math.abs

/**
 * Tela de letra em estilo karaokê: toca a música e destaca a linha (e, se a letra for por palavra,
 * cada palavra) no tempo certo. Tocar numa linha pula para ela, com a letra rolando até lá.
 *
 * Cada linha fica do lado de quem canta (o primeiro cantor à esquerda, o segundo à direita, o grupo
 * no meio); o vocal de fundo fica embaixo, à esquerda e menor; traduções e romanizações, embaixo
 * da linha, menores.
 *
 * Com "follow" ([intent] com follow = true), a tela segue o player que está tocando (Now playing):
 * a posição vem dele, e o play, a pausa e os toques nas linhas mandam nele. Quando a música troca no
 * player, a tela troca junto.
 *
 * Sem arquivo de letra ao lado da música, mostra a letra embutida no arquivo de música ([EmbeddedLyrics]).
 *
 * Embaixo do bloco de play, um bloco ajusta o tempo da letra (até o "Timing range" de Settings). O
 * ajuste vale na tela na hora; o arquivo só muda ao tocar em salvar ([LyricsShift]). No canto de
 * cima, um botão apaga a letra aberta.
 */
class LyricsPreviewActivity : Activity() {

    private lateinit var ui: Ui
    /** Toques que começam na barra de navegação não chegam ao app ([com.vidal.ttmldownloader.ui.NavDeadZone]). */
    private val deadZone = com.vidal.ttmldownloader.ui.NavDeadZone(this)
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean = !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    private val p get() = ui.p
    private var playback: Playback? = null
    private var lines: List<LyricsTimeline.Line> = emptyList()
    private var rendered: List<Rendered> = emptyList()
    private val lineViews = mutableListOf<KaraokeLine>()
    private var current = -2
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var scroll: ScrollView
    private lateinit var body: LinearLayout
    private lateinit var playButton: ImageView
    private lateinit var seek: com.vidal.ttmldownloader.ui.ExpressiveSlider
    /** Fundo do play: círculo parado, quadrado arredondado tocando (a troca anima). */
    private lateinit var playShape: android.graphics.drawable.GradientDrawable
    private var playAnim: android.animation.ValueAnimator? = null
    private var scrollAnim: android.animation.ValueAnimator? = null
    private lateinit var time: TextView
    private var dragging = false
    /** Posição do slider enquanto ele é arrastado. */
    private var dragPos = 0L
    /** Ponto escolhido no slider até o player chegar nele (ou até [seekUntil]). */
    private var seekTarget: Long? = null
    private var seekUntil = 0L
    private var shownPlaying: Boolean? = null

    // Arquivo de letra aberto
    private lateinit var tree: Uri
    private var audioId: String = ""
    private var lyricsId: String = ""
    private var dirId: String? = null
    private var lyricsName = ""
    /** Texto da letra como está gravado (nulo se não deu para ler). */
    private var rawText: String? = null
    /** Nome usado para deslocar os tempos ao salvar (formato TTML ou LRC); nulo = este formato não salva. */
    private var shiftName: String? = null

    // Now playing: a tela segue o player de outro app
    private var follow = false
    private var followed: NowPlayingTrack? = null
    private var npStarted = false
    private val npListener: (NowPlayingTrack?) -> Unit = { onPlayerChanged(it) }

    // Ajuste de tempo: positivo = a letra fica mais tarde
    private var offsetMs = 0L
    private var offsetText: TextView? = null
    private var offsetSeek: com.vidal.ttmldownloader.ui.ExpressiveSlider? = null
    private var saveButton: ImageView? = null
    private var saving = false
    /**
     * "Animate lyrics" (Settings › Tweaks, desligado por padrão), só com letra sincronizada: a linha
     * do momento cresce um pouco (e a anterior volta ao tamanho normal) e, por palavra, a cor corre
     * por dentro de cada palavra no tempo do canto.
     */
    private var animate = false

    /** Ajuste máximo para cada lado (ms): o "Timing range" de Settings → Tweaks (padrão 5 s). */
    private val maxOffset by lazy { getSharedPreferences("app", MODE_PRIVATE).getInt("shiftRange", 5).coerceIn(5, 240) * 1000L }

    private val tick = object : Runnable {
        override fun run() {
            update()
            // Com a animação das letras, a cor que corre nas palavras precisa de passos menores
            handler.postDelayed(this, if (animate) 25 else 50)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))
        tree = Uri.parse(intent.getStringExtra("tree") ?: "")
        audioId = intent.getStringExtra("audio") ?: ""
        lyricsId = intent.getStringExtra("lyrics") ?: ""
        dirId = intent.getStringExtra("dir")
        lyricsName = intent.getStringExtra("lyricsName") ?: ""
        follow = intent.getBooleanExtra("follow", false)
        if (follow) {
            followed = NowPlaying.current
            if (followed?.controller == null) { finish(); return }
        }
        val audio = DocumentsContract.buildDocumentUriUsingTree(tree, audioId)
        val info = loadLyrics(audio)
        val hasFile = info.hasFile
        val synced = info.synced
        val unreadable = info.unreadable
        hasFileNow = hasFile
        hasTiming = synced && !unreadable

        // Letra: uma linha por TextView, dentro de uma área que rola
        body = ui.vertical().apply { setPadding(ui.dp(24), ui.dp(16), ui.dp(24), ui.dp(340)) }
        buildLines()
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; addView(body)
            // As linhas que já passaram somem aos poucos sob o cabeçalho, em vez de cortadas na borda
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(ui.dp(28))
            // Rolar com o dedo para a rolagem automática que estiver em andamento
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) scrollAnim?.cancel(); false }
        }

        // Controles: tocar/pausar, barra de posição (slider do M3 Expressive) e tempo
        playButton = ui.iconButton(R.drawable.ic_play, p.onPrimary, "Play", p.primary, 56).apply {
            playShape = android.graphics.drawable.GradientDrawable().apply { setColor(p.primary); cornerRadius = ui.dp(28).toFloat() }
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.alpha(p.onPrimary, 0.14f)), playShape, null)
            setOnClickListener { togglePlay() }
        }
        ui.squish(playButton)
        seek = com.vidal.ttmldownloader.ui.ExpressiveSlider(this).apply {
            setColors(p.primary, p.secondaryContainer)
            step = 5000
            contentDescription = "Song position"
            // Arrastando, a letra acompanha a posição do slider ([update] usa [dragPos])
            onChange = { v, fromUser ->
                if (fromUser) {
                    time.text = fmt(v.toLong()) + " / " + fmt(playback?.duration() ?: 0L)
                    if (dragging) { dragPos = v.toLong(); update() }
                }
            }
            onStart = { dragPos = progress.toLong(); dragging = true }
            onStop = {
                dragging = false
                // O player leva um instante para chegar ao ponto novo: até lá, a letra fica nele
                // (sem voltar para a linha antiga por um momento)
                seekTarget = progress.toLong(); seekUntil = SystemClock.uptimeMillis() + 1000
                playback?.seekTo(progress.toLong()); update()
                // A letra já está perto: só assenta na linha do momento
                lineViews.getOrNull(current)?.let { scrollTo(it) }
            }
        }
        time = ui.text("0:00", 13f, p.onSurfaceVariant).apply { fontFeatureSettings = "tnum" }
        val controls = ui.horizontal().apply {
            // Cartão de verdade: tocar no fundo dele não passa para a letra de trás. Sem ser
            // "clicável", o toque não deixa o cartão e os filhos (slider, tempo) pressionados
            blockTouches(this)
            background = ui.rounded(p.surface, 28)
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            elevation = ui.dp(6).toFloat()
            addView(playButton)
            addView(ui.hgap(8))
            addView(ui.vertical().apply {
                addView(seek)
                addView(time.apply { setPadding(ui.dp(8), 0, 0, 0) })
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }

        // Os cartões ficam dentro do espaço interno do bloco (e não da margem dele): assim a sombra
        // deles cabe no bloco e não é cortada nas bordas
        val bottom = ui.vertical().apply {
            clipToPadding = false
            clipChildren = false
            addView(controls)
            if (synced && !unreadable) addView(timingBlock(), ui.lp().apply { topMargin = ui.dp(Ui.GROUP_GAP) })
        }
        // Controles e ajuste de tempo formam um grupo (M3 Expressive): cantos grandes só nas pontas
        ui.segment((0 until bottom.childCount).map { bottom.getChildAt(it) }) { p.surface }

        // Barra de cima: voltar (círculo tonal) e, do outro lado, apagar a letra (tonal vermelho)
        val bar = ui.horizontal().apply {
            setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(6))
            addView(ui.iconButton(R.drawable.ic_back, p.onSecondaryContainer, "Back", p.secondaryContainer).apply {
                setOnClickListener { finish() }
                ui.squish(this)
            })
            addView(View(context), ui.lp(0, 1, 1f))
            // Baixar de novo e substituir a letra atual (à esquerda do apagar). Baixando, o botão vira
            // uma barra de progresso ([downloadHere])
            dlButton = ui.button("Download", R.drawable.ic_download, com.vidal.ttmldownloader.ui.Tone(p.primary, p.onPrimary), 48, 14f).apply {
                setPadding(ui.dp(14), 0, ui.dp(16), 0)
                contentDescription = if (hasFile) "Download and replace lyrics" else "Download lyrics"
                setOnClickListener { confirmReplace(hasFileNow) }
                ui.squish(this)
            }
            dlBar = com.vidal.ttmldownloader.ui.WavyProgress(context).apply { setColors(p.primary, ui.alpha(p.onPrimaryContainer, 0.2f)) }
            dlProgress = android.widget.FrameLayout(context).apply {
                background = ui.rounded(p.primaryContainer, 50)
                setPadding(ui.dp(16), 0, ui.dp(16), 0)
                contentDescription = "Downloading lyrics"
                alpha = 0f; visibility = View.GONE
                addView(dlBar, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
            }
            // A caixa vai do tamanho do botão ([dlGrow] = 0) até a margem direita ([dlGrow] = 1): baixando,
            // ela ocupa o espaço entre o voltar e a borda, e o apagar some (o lugar dele encolhe junto,
            // [delSlot]). A barra (que ocupa toda a largura que recebe) é medida na largura da caixa.
            // Numa linha com espaço flexível, o Android passa a largura inteira da linha (sem descontar
            // o voltar), então o voltar e a folga entram na conta aqui
            dlBox = object : android.widget.FrameLayout(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val h = ui.dp(48)
                    dlButton.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
                    val btn = dlButton.measuredWidth
                    val full = MeasureSpec.getSize(widthMeasureSpec) - ui.dp(48 + 8)
                    // A mola passa um pouco do alvo: limitada, a caixa não passa da margem nem fica menor que o botão
                    val w = (btn + (maxOf(full, btn) - btn) * dlGrow.coerceIn(0f, 1f)).toInt()
                    dlProgress.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
                    setMeasuredDimension(w, h)
                }
            }.apply {
                addView(dlProgress, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                // O botão fica encostado à direita: a caixa cresce para a esquerda, na direção do voltar
                addView(dlButton, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(48), Gravity.END))
            }
            addView(dlBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(48)))
            // Folga + apagar, num espaço que encolhe enquanto a caixa cresce (o apagar some com fade
            // antes de o espaço acabar, encostado à direita)
            if (hasFile) {
                deleteButton = ui.iconButton(R.drawable.ic_delete, p.error, "Delete lyrics", p.errorContainer).apply {
                    setOnClickListener { confirmDelete() }
                    ui.squish(this)
                }
                delSlot = object : android.widget.FrameLayout(context) {
                    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                        val h = ui.dp(48)
                        deleteButton!!.measure(MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
                        setMeasuredDimension((ui.dp(48 + 8) * (1f - dlGrow.coerceIn(0f, 1f))).toInt(), h)
                    }
                }.apply {
                    clipChildren = true
                    addView(deleteButton, android.widget.FrameLayout.LayoutParams(ui.dp(48), ui.dp(48), Gravity.END or Gravity.CENTER_VERTICAL))
                }
                addView(delSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(48)))
            }
        }
        // Capa e título lado a lado; embaixo do título, o álbum e a pill da sincronia
        // Título do nome do arquivo até a tag chegar ([loadTagTitle])
        val titleView = ui.text(intent.getStringExtra("title") ?: "", TitleBlock.MAX_SP.toFloat(), p.onSurface, ui.display).apply {
            setLineSpacing(0f, 1f)
            letterSpacing = -0.01f
            // Título inteiro ao segurar (quando ele não cabe e termina em "…")
            setOnLongClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                ui.dialog().setMessage((it as TextView).text).setPositiveButton("OK", null).show()
                true
            }
        }
        val texts = ui.vertical().apply {
            addView(titleView)
            val album = intent.getStringExtra("album") ?: ""
            // Artista e álbum colados ao título (sem o espaço da fonte em cima)
            if (album.isNotEmpty()) addView(ui.text(album, 11.5f, p.onSurfaceVariant).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
            }, ui.lp().apply { topMargin = ui.dp(2) })
            if (follow) addView(ui.text("Playing on " + (followed?.appLabel ?: "another app"), 11.5f, p.primary, ui.medium).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }, ui.lp().apply { topMargin = ui.dp(2) })
            // Formato e sincronia e, ao lado, "by app" ([pillsRow])
            pillsRow(info)?.let { pills = it; addView(it, ui.lp().apply { topMargin = ui.dp(6) }) }
        }
        textsBox = texts
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            // Capa sempre num quadrado de cantos arredondados
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.dp(16).toFloat())
            }
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        loadCover(cover)
        loadTagTitle(titleView, audio)
        val top = ui.vertical().apply {
            addView(bar)
            addView(TitleBlock(context, cover, texts, titleView, ui.dp(13), ui.dp(COVER_DP), syncPill).also { titleBlock = it }, ui.lp().apply {
                leftMargin = ui.dp(20); rightMargin = ui.dp(20); topMargin = ui.dp(6); bottomMargin = ui.dp(10)
            })
        }
        val root = android.widget.FrameLayout(this)
        setContentView(root.apply {
            setBackgroundColor(p.bg)
            addView(ui.vertical().apply {
                addView(top)
                addView(scroll, ui.lp(h = 0, weight = 1f))
            }, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bottom, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        })
        // Barras do sistema transparentes: o topo abaixo da barra de status; os controles acima da
        // barra de navegação (a letra passa por trás dela)
        ui.edgeToEdge(this)
        ui.onInsets(root) { b ->
            root.setPadding(b.left, b.top, b.right, 0)
            bottom.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(20) + b.bottom)
        }

        playback = if (follow) RemotePlayback(followed!!.controller!!) else try {
            LocalPlayback(MediaPlayer().apply {
                setDataSource(this@LyricsPreviewActivity, audio)
                setOnCompletionListener { setPlayIcon(false) }
                prepare()
            })
        } catch (_: Exception) { null }
        seek.max = (playback?.duration() ?: 0L).toInt()
        // Reaberta com a letra nova ([reopenWith]): a música continua do mesmo ponto
        if (!follow) intent.getLongExtra("startAt", -1L).takeIf { it > 0 }?.let { playback?.seekTo(it) }
        if (!follow && intent.getBooleanExtra("autoPlay", false) && playback?.isPlaying() == false) togglePlay()
        if (playback == null) time.text = "Can't play this file"
        if (follow) {
            npStarted = NowPlaying.start(this)
            NowPlaying.addListener(npListener)
        }
    }

    /**
     * O player trocou de música: abre a tela da música nova (quando ela está na biblioteca e tem
     * letra); senão volta para a home, onde o cartão do Now playing mostra o que fazer.
     */
    private fun onPlayerChanged(np: NowPlayingTrack?) {
        val old = followed ?: return
        if (np == null || np.key == old.key) return
        // Com o app em segundo plano, nada abre: abrir a tela da música nova trazia o app para a
        // frente, por cima do player. A troca fica para quando a tela voltar ([onResume])
        if (!resumedNow) { playerChangedWhileAway = true; return }
        val t = NowPlaying.match(np, Job.tracks.toList())
        if (t != null && t.hasLyrics) startActivity(intent(this, t, follow = true))
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /**
     * Título da tag da música (TITLE), quando o arquivo tem um; sem tag, fica o título do nome do
     * arquivo. Lido fora da thread principal.
     */
    private fun loadTagTitle(view: TextView, audio: Uri) {
        Thread {
            val tag = try {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(this, audio)
                    r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
                } finally { r.release() }
            } catch (_: Exception) { null }
            // O título da tag troca o do nome do arquivo com fade (antes, trocava de uma vez)
            if (tag != null) runOnUiThread { if (!isDestroyed && view.text.toString() != tag) ui.setTextFade(view, tag) }
        }.start()
    }

    /** Capa do álbum (a mesma da lista, num tamanho maior); sem capa, o ícone de música. */
    private fun loadCover(view: ImageView) {
        val key = intent.getStringExtra("albumKey")
        val placeholder = {
            view.setImageDrawable(getDrawable(R.drawable.ic_music)!!.mutate().apply { setTint(p.onSurfaceVariant) })
            view.scaleType = ImageView.ScaleType.CENTER
            view.background = ui.rounded(p.surfaceVariant, 16)
        }
        if (key == null) { placeholder(); return }
        com.vidal.ttmldownloader.ui.CoverLoader(this, ui.dp(COVER_DP)).load(key, tree, intent.getStringExtra("coverId"), audioId, view,
            mediaId = intent.getLongExtra("mediaId", -1L).takeIf { it >= 0 && Track.useTags }, placeholder = placeholder) { bmp ->
            view.background = null
            view.scaleType = ImageView.ScaleType.CENTER_CROP
            view.setImageBitmap(bmp)
        }
    }

    // ---------------------------------------------------------------- linhas da letra

    /**
     * Texto de uma linha, montado uma vez: o vocal principal (alinhado pelo lado de quem canta), o
     * vocal de fundo (embaixo, à esquerda, menor e mais fraco) e a romanização e a tradução (embaixo,
     * menores). [ranges] diz onde cada palavra ficou no texto (para pintar e preencher). O texto é
     * sempre o mesmo em todos os estados da linha: só as cores mudam, então a linha nunca muda de
     * tamanho (antes, a letra pulava quando as sílabas ganhavam espaços).
     */
    private class Rendered(val text: SpannableStringBuilder, val ranges: Array<IntArray?>, val side: LyricsTimeline.Side)

    private fun align(side: LyricsTimeline.Side) = when (side) {
        LyricsTimeline.Side.LEFT -> Layout.Alignment.ALIGN_NORMAL
        LyricsTimeline.Side.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        LyricsTimeline.Side.CENTER -> Layout.Alignment.ALIGN_CENTER
    }

    private fun render(l: LyricsTimeline.Line): Rendered {
        val sb = SpannableStringBuilder()
        val ranges = arrayOfNulls<IntArray>(l.words.size)
        fun paragraph(side: LyricsTimeline.Side, add: () -> Unit): Int {
            if (sb.isNotEmpty()) sb.append('\n')
            val start = sb.length
            add()
            sb.setSpan(AlignmentSpan.Standard(align(side)), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return start
        }
        fun words(idx: List<Int>) {
            for ((n, k) in idx.withIndex()) {
                val w = l.words[k]
                val start = sb.length
                sb.append(w.text)
                ranges[k] = intArrayOf(start, sb.length)
                // Espaço só onde o arquivo tem espaço: sílabas da mesma palavra ficam coladas
                if (w.spaceAfter && n < idx.size - 1) sb.append(' ')
            }
        }
        val main = l.words.indices.filter { !l.words[it].background }
        val bg = l.words.indices.filter { l.words[it].background }
        if (main.isNotEmpty() || l.text.isNotEmpty()) paragraph(l.side) { if (main.isNotEmpty()) words(main) else sb.append(l.text) }
        if (bg.isNotEmpty() || l.bgText.isNotEmpty()) {
            val start = paragraph(LyricsTimeline.Side.LEFT) { if (bg.isNotEmpty()) words(bg) else sb.append(l.bgText) }
            sb.setSpan(RelativeSizeSpan(0.78f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(KaraokeLine.Dim(), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for (extra in listOfNotNull(l.roman, l.translation)) {
            val start = paragraph(l.side) { sb.append(extra) }
            sb.setSpan(RelativeSizeSpan(0.7f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(ui.alpha(p.onSurfaceVariant, 0.85f)), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return Rendered(sb, ranges, l.side)
    }

    /** O que a tela precisa saber da letra aberta ([loadLyrics]). */
    private class Loaded(
        val hasFile: Boolean, val text: String?, val isTtml: Boolean, val synced: Boolean,
        val words: Boolean, val unreadable: Boolean, val kind: String, val format: String,
    )

    /** A música tem um arquivo de letra (a lixeira aparece) e a letra aberta tem o bloco de ajuste de tempo. */
    private var hasFileNow = false
    private var hasTiming = false
    private var textsBox: LinearLayout? = null
    private var pills: View? = null
    private var syncPill: View? = null
    private var titleBlock: TitleBlock? = null
    /**
     * Letra nova entrando ([applyNew]): até as linhas da tela serem refeitas, [update] não mexe
     * nelas (as linhas lidas já são as novas, as da tela ainda são as antigas).
     */
    private var swapping = false

    /**
     * Lê a letra de [lyricsId] (o arquivo ao lado da música) ou, sem ele, a embutida no arquivo de
     * música: preenche [rawText], [lines], [shiftName] e [animate].
     */
    private fun loadLyrics(audio: Uri): Loaded {
        val hasFile = lyricsId.isNotEmpty()
        var unreadable = false
        var parseName = lyricsName
        if (hasFile) {
            val bytes = try {
                contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, lyricsId))!!.use { it.readBytes() }
            } catch (_: Exception) { null }
            rawText = bytes?.let { LyricsText.decode(it) }
            unreadable = bytes == null
        } else {
            rawText = try {
                contentResolver.openInputStream(audio)?.let { EmbeddedLyrics.read(intent.getStringExtra("audioName") ?: "", it) }
            } catch (_: Exception) { null }
            parseName = if (rawText?.let { EMBEDDED_LRC.containsMatchIn(it) } == true) "embedded.lrc" else "embedded.txt"
        }
        val ext = parseName.substringAfterLast('.', "").lowercase()
        val text = rawText
        lines = try { if (text != null) LyricsTimeline.parseText(parseName, text) else emptyList() } catch (_: Exception) { unreadable = true; emptyList() }
        val isTtml = ext == "ttml" || ext == "xml"
        val synced = lines.any { it.startMs != null }
        // Tempos que o app não lê (TTML que não abre, LRC com tempos em outro formato): "Unknown format"
        if (!unreadable && text != null && hasFile) unreadable = if (isTtml) LyricsFormat.ttmlUnknown(text) else !synced && LyricsFormat.lrcUnknown(text)
        shiftName = when {
            !hasFile || dirId == null -> null
            isTtml -> "x.ttml"
            ext == "lrc" || ext == "elrc" || (ext == "txt" && synced) -> "x.lrc"
            else -> null
        }
        val words = lines.any { it.words.isNotEmpty() }
        animate = synced && !unreadable && getSharedPreferences("app", MODE_PRIVATE).getBoolean("animateLyrics", false)
        val kind = when {
            unreadable -> "Unknown format"
            words -> "Word synced"
            synced -> "Line synced"
            else -> "Plain lyrics"
        }
        val format = if (!hasFile) "Embedded" else when (ext) { "ttml", "xml" -> "TTML"; "lrc" -> "LRC"; else -> ext.uppercase() }
        return Loaded(hasFile, text, isTtml, synced, words, unreadable, kind, format)
    }

    /**
     * Formato e sincronia e, ao lado, "by app" quando a letra foi baixada por este app (desce para a
     * linha de baixo quando as duas não cabem). Guarda a pill de formato em [syncPill]: a base da
     * capa fica na altura da base dela ([TitleBlock]). Nulo sem letra.
     */
    private fun pillsRow(info: Loaded): View? {
        val text = info.text ?: run { syncPill = null; return null }
        val tone = when {
            info.unreadable -> com.vidal.ttmldownloader.ui.Tone(p.surfaceVariant, p.onSurfaceVariant)
            info.words -> com.vidal.ttmldownloader.ui.Tone(p.successContainer, p.success)
            info.synced -> com.vidal.ttmldownloader.ui.Tone(p.infoContainer, p.info)
            else -> com.vidal.ttmldownloader.ui.Tone(p.warningContainer, p.warning)
        }
        return com.vidal.ttmldownloader.ui.FlowRow(this, ui.dp(6), ui.dp(6)).apply {
            // Convertida do outro formato (Settings › Lyrics type): a própria etiqueta diz
            val converted = info.hasFile && if (info.isTtml) com.vidal.ttmldownloader.lyrics.AppMark.convertedTtml(text) else com.vidal.ttmldownloader.lyrics.AppMark.convertedLrc(text)
            val pill = ui.lyricPill(info.format, info.kind + if (converted) "  ·  Converted to ${info.format}" else "", tone)
            syncPill = pill
            addView(pill)
            val byApp = info.hasFile && if (info.isTtml) com.vidal.ttmldownloader.lyrics.AppMark.inTtml(text) else com.vidal.ttmldownloader.lyrics.AppMark.inLrc(text)
            if (byApp) addView(ui.pill("by app", com.vidal.ttmldownloader.ui.Tone(ui.alpha(p.primary, 0.12f), p.primary)).apply {
                contentDescription = "Downloaded by TTML Downloader"
            })
        }
    }

    /** Uma TextView por linha da letra (de novo depois de salvar o ajuste ou com a letra nova). */
    private fun buildLines() {
        swapping = false
        body.removeAllViews()
        lineViews.clear()
        current = -2
        coloredLine = -1
        if (lines.isEmpty()) body.addView(ui.text(if (rawText == null && lyricsId.isEmpty()) "No lyrics for this song." else "Couldn't read these lyrics.", 16f, p.onSurfaceVariant))
        rendered = lines.map { render(it) }
        // Com a animação, a linha é quebrada já no tamanho com zoom: sobra do lado de fora o que o
        // zoom aumenta (à direita, à esquerda ou dos dois lados, conforme o lado da linha)
        val zoomRoom = if (animate) ((resources.displayMetrics.widthPixels - ui.dp(48)) * (1f - 1f / ZOOM)).toInt() + 1 else 0
        for ((i, l) in lines.withIndex()) {
            val r = rendered[i]
            val tv = KaraokeLine(this).apply {
                text = r.text
                setTextColor(upcoming)
                typeface = ui.bold
                setLineSpacing(0f, 1.12f)
                fillColor = p.primary
                if (l.isGap) {
                    // Trecho sem letra: marca o tempo, quase sem ocupar espaço
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 4f)
                    setPadding(0, 0, 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                } else {
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
                    when (r.side) {
                        LyricsTimeline.Side.LEFT -> setPadding(0, ui.dp(10), zoomRoom, ui.dp(10))
                        LyricsTimeline.Side.RIGHT -> setPadding(zoomRoom, ui.dp(10), 0, ui.dp(10))
                        LyricsTimeline.Side.CENTER -> setPadding(zoomRoom / 2, ui.dp(10), zoomRoom / 2, ui.dp(10))
                    }
                }
                val start = l.startMs
                if (start != null && !l.isGap) {
                    setOnClickListener { playback?.seekTo(maxOf(0L, start + offsetMs)); update() }
                    // Dedo na linha: ela fica mais clara (100 ms) e volta ao soltar (200 ms). Não usa
                    // a escala, que é do zoom da linha do momento
                    setOnTouchListener { v, e ->
                        when (e.actionMasked) {
                            MotionEvent.ACTION_DOWN -> v.animate().alpha(0.55f).setDuration(100).start()
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().alpha(1f).setDuration(200).start()
                        }
                        false
                    }
                }
            }
            lineViews += tv
            body.addView(tv, ui.lp())
        }
    }

    // ---------------------------------------------------------------- ajuste de tempo

    /** Bloco do ajuste: valor, salvar, e o slider (até o Timing range para cada lado) com botões de 50 ms. */
    private fun timingBlock(): LinearLayout {
        // Valor do ajuste em destaque (números "emphasized")
        val valueView = ui.text("", 20f, p.onSurface, ui.numbers).apply { fontFeatureSettings = "tnum" }
        offsetText = valueView
        val save = ui.iconButton(R.drawable.ic_save, p.primary, "Save timing", 0x00000000, 44).apply {
            setOnClickListener { saveTiming() }
            // Formatos que o app não sabe regravar (SRT, WebVTT, YRC, letra embutida): o ajuste vale só na tela
            if (shiftName == null) visibility = View.GONE
        }
        saveButton = save
        // Slider do M3 Expressive, centrado (o meio é "sem ajuste"), em passos de 50 ms:
        // 0 = −alcance, meio = sem ajuste, fim = +alcance
        val slider = com.vidal.ttmldownloader.ui.ExpressiveSlider(this).apply {
            centered = true
            max = (2 * maxOffset / STEP).toInt()
            progress = (maxOffset / STEP).toInt()
            step = 2
            contentDescription = "Lyrics timing"
            setColors(p.primary, p.secondaryContainer)
            onChange = { v, fromUser -> if (fromUser) setOffset(v * STEP - maxOffset) }
        }
        offsetSeek = slider
        val block = ui.vertical().apply {
            blockTouches(this)
            background = ui.rounded(p.surface, 28)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(8), ui.dp(10))
            elevation = ui.dp(6).toFloat()
            addView(ui.horizontal().apply {
                addView(ui.text("Lyrics timing", 13.5f, p.onSurfaceVariant, ui.medium))
                addView(ui.hgap(10))
                addView(valueView, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(save)
            })
            addView(ui.horizontal().apply {
                addView(ui.iconButton(R.drawable.ic_remove, p.onSurfaceVariant, "50 ms earlier", p.surfaceVariant, 40).apply {
                    setOnClickListener { nudge(-STEP) }
                })
                addView(slider, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.iconButton(R.drawable.ic_add, p.onSurfaceVariant, "50 ms later", p.surfaceVariant, 40).apply {
                    setOnClickListener { nudge(STEP) }
                })
                addView(ui.hgap(8))
            })
        }
        setOffset(0)
        return block
    }

    private fun nudge(by: Long) {
        setOffset(offsetMs + by)
        offsetSeek?.progress = ((offsetMs + maxOffset) / STEP).toInt()
    }

    /** Muda o ajuste (só na tela) e atualiza o valor e o botão de salvar. */
    private fun setOffset(ms: Long) {
        offsetMs = ms.coerceIn(-maxOffset, maxOffset)
        offsetText?.text = when {
            offsetMs > 0 -> "+$offsetMs ms"
            offsetMs < 0 -> "−${-offsetMs} ms"
            else -> "0 ms"
        }
        offsetText?.contentDescription = "Lyrics timing, $offsetMs milliseconds"
        val can = offsetMs != 0L && !saving
        // Salvar acende (ou apaga) em 150 ms quando o ajuste sai do zero (ou volta para ele)
        saveButton?.let { b ->
            if (b.isEnabled != can || b.alpha != (if (can) 1f else 0.38f)) {
                b.isEnabled = can
                if (b.isLaidOut) b.animate().alpha(if (can) 1f else 0.38f).setDuration(150).start() else b.alpha = if (can) 1f else 0.38f
            }
        }
        // A linha do momento pode mudar com o ajuste: repinta todas e deixa update() achar a nova
        restyle()
        update()
    }

    /**
     * Grava o ajuste no arquivo aberto (só nele, mesmo que a música tenha .ttml e .lrc): desloca os
     * tempos sem converter o arquivo ([LyricsShift]), grava em ".part" e renomeia por cima
     * ([SafeWrite]).
     */
    private fun saveTiming() {
        val ms = offsetMs
        val text = rawText
        val dir = dirId
        val format = shiftName
        if (ms == 0L || saving) return
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        if (text == null || dir == null || format == null) { toast("Can't save these lyrics."); return }
        saving = true; setOffset(offsetMs)
        Thread {
            var shifted: String? = null
            var newId: String? = null
            var error: String? = null
            try {
                // TTML com tempos que o deslocamento não lê (quadros, ticks, SMPTE): desloca a versão
                // ajeitada pelo [TtmlPrep] (o arquivo passa a ter os tempos em hh:mm:ss.fff)
                val out = try { LyricsShift.shift(format, text, ms) } catch (e: Exception) {
                    if (format == "x.ttml") LyricsShift.shift(format, com.vidal.ttmldownloader.lyrics.TtmlPrep.prepare(text), ms) else throw e
                }
                newId = SafeWrite.write(contentResolver, tree, dir, lyricsName, out.toByteArray(Charsets.UTF_8), lyricsId)
                shifted = out
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                saving = false
                if (isDestroyed) return@runOnUiThread
                val out = shifted
                val id = newId
                if (out == null || id == null) {
                    setOffset(offsetMs)
                    toast("Not saved: $error")
                    return@runOnUiThread
                }
                updateTrackId(id)
                lyricsId = id
                rawText = out
                lines = try { LyricsTimeline.parseText(lyricsName, out) } catch (_: Exception) { lines }
                buildLines()
                offsetSeek?.progress = (maxOffset / STEP).toInt()
                setOffset(0)
                Toast.makeText(this, "Timing saved", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /** O arquivo pode ganhar outro id ao ser renomeado: atualiza a música na lista, sem perder a sincronia já lida nem o nome. */
    private fun updateTrackId(id: String) {
        val t = Job.tracks.firstOrNull { it.tree == tree && it.docId == audioId } ?: return
        if (lyricsName == t.ttmlFile) {
            if (t.ttmlId != id) { val f = t.ttmlFacts; val n = t.ttmlName; t.ttmlId = id; t.ttmlFacts = f; t.ttmlName = n }
        } else if (lyricsName == t.lrcFile) {
            if (t.lrcId != id) { val f = t.lrcFacts; val n = t.lrcName; t.lrcId = id; t.lrcFacts = f; t.lrcName = n }
        }
    }

    // ---------------------------------------------------------------- apagar

    /** Apaga só a letra aberta, depois de confirmar. A tela inicial relê as pastas. */
    private fun confirmDelete() {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        ui.dialog()
            .setTitle("Delete lyrics?")
            .setMessage("This deletes $lyricsName. Your music file stays. This can't be undone.")
            .setPositiveButton("Delete") { _, _ -> deleteLyrics() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Baixar a letra de novo e substituir a atual, nesta tela ([downloadHere]). */
    private fun confirmReplace(hasFile: Boolean) {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        val backup = getSharedPreferences("app", MODE_PRIVATE).getBoolean("backup", false)
        ui.dialog()
            .setTitle(if (hasFile) "Download and replace lyrics?" else "Download lyrics?")
            .setMessage(
                if (hasFile) "This downloads the lyrics for this song again and replaces $lyricsName" +
                    (if (backup) ". The current lyrics go to the old_lyrics folder." else ". If nothing is found, the current lyrics stay.")
                else "This downloads lyrics for this song.",
            )
            .setPositiveButton("Download") { _, _ -> downloadHere() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private lateinit var dlBox: android.widget.FrameLayout
    private lateinit var dlButton: View
    private lateinit var dlProgress: android.widget.FrameLayout
    private lateinit var dlBar: com.vidal.ttmldownloader.ui.WavyProgress
    private var dlTrack: Track? = null

    /**
     * Baixa a letra desta música aqui mesmo ([Job.startReplace]): o botão de download vira uma barra
     * de progresso que anda com cada etapa (procura no lrc.red, download, LRCLIB). Com a letra nova
     * gravada, a tela troca para ela na hora (a música continua de onde estava); sem letra nova, a
     * atual fica, um aviso diz o motivo e a barra volta a ser o botão.
     */
    private fun downloadHere() {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        // Uma busca de músicas terminando no meio troca a lista que o download está lendo
        if (com.vidal.ttmldownloader.scan.ScanJob.running) { toast("Wait for the song search to finish."); return }
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        if (!prefs.getBoolean("lrcred", true) && !prefs.getBoolean("lrclib", true)) {
            toast("lrc.red and LRCLIB are both off. Turn on at least one of them in Settings."); return
        }
        val key = (intent.getStringExtra("tree") ?: "") + "|" + audioId
        val t = Job.tracks.firstOrNull { it.key == key } ?: run { toast("Couldn't find this song. Go back, tap Rescan and try again."); return }
        dlTrack = t
        Job.startReplace(this, t)
        showDownloadBar(true)
        dlBar.setProgress(0.06f, animate = false)
        dlBar.waving = true
        handler.post(dlPoll)
    }

    /** Etapa do download pelo texto de estado da música: a barra anda até ela. */
    private fun stepOf(status: String): Float = when {
        status.contains("LRCLIB") -> 0.75f
        status.startsWith("Downloading from lrc.red") -> 0.5f
        status.contains("lrc.red") -> 0.25f
        else -> 0.06f
    }

    private val dlPoll: Runnable = object : Runnable {
        override fun run() {
            val t = dlTrack ?: return
            if (isDestroyed) return
            if (Job.running) {
                dlBar.setProgress(maxOf(stepOf(t.status), 0.06f), animate = true)
                handler.postDelayed(this, 100)
                return
            }
            dlTrack = null
            if (t.state == com.vidal.ttmldownloader.model.State.TTML || t.state == com.vidal.ttmldownloader.model.State.LRC) {
                dlBar.setProgress(1f, animate = true)
                dlBar.waving = false
                // A barra chega ao fim e a letra nova entra na mesma tela
                handler.postDelayed({ if (!isDestroyed) applyNew(t) }, 350)
            } else {
                toast(t.status.ifEmpty { "Couldn't download lyrics for this song." })
                showDownloadBar(false)
            }
        }
    }

    /**
     * Letra nova recém-baixada aqui: troca só o que mudou, sem refazer a tela. A letra antiga sai com
     * fade e a nova entra já na posição da música; as pills trocam com fade; a caixa do download
     * volta a ser o botão e a lixeira volta. Capa, título, player e ajuste de tempo ficam (o ajuste
     * volta a zero). Quando a tela muda de forma (a lixeira ou o bloco de ajuste de tempo passam a
     * existir ou deixam de existir), ela é aberta de novo ([reopenWith]).
     */
    private fun applyNew(t: Track) {
        val next = intent(this, t, follow)
        val newLyricsId = next.getStringExtra("lyrics") ?: ""
        if (newLyricsId.isEmpty() || deleteButton == null) { reopenWith(t); return }
        // Lê a letra nova antes de mexer na tela (os campos só mudam se ela couber nesta tela)
        val old = arrayOf(lyricsId, lyricsName, dirId, rawText, shiftName)
        val oldLines = lines; val oldAnimate = animate
        lyricsId = newLyricsId
        lyricsName = next.getStringExtra("lyricsName") ?: ""
        dirId = next.getStringExtra("dir")
        val info = loadLyrics(DocumentsContract.buildDocumentUriUsingTree(tree, audioId))
        if ((info.synced && !info.unreadable) != hasTiming) {
            lyricsId = old[0] as String; lyricsName = old[1] as String; dirId = old[2] as String?
            rawText = old[3] as String?; shiftName = old[4] as String?; lines = oldLines; animate = oldAnimate
            reopenWith(t); return
        }
        swapping = true
        intent = next
        hasFileNow = true
        dlButton.contentDescription = "Download and replace lyrics"
        // Ajuste de tempo de volta ao zero (ele era da letra antiga)
        offsetSeek?.progress = (maxOffset / STEP).toInt()
        offsetMs = 0
        // Pills: a nova entra com fade no lugar da antiga
        val box = textsBox
        val newPills = pillsRow(info)
        if (box != null) {
            val oldPills = pills
            val at = oldPills?.let { box.indexOfChild(it) } ?: -1
            oldPills?.let { box.removeView(it) }
            if (newPills != null) {
                newPills.alpha = 0f
                box.addView(newPills, if (at >= 0) at else box.childCount, ui.lp().apply { topMargin = ui.dp(6) })
                newPills.animate().alpha(1f).setDuration(220).start()
            }
        }
        pills = newPills
        titleBlock?.anchor = syncPill
        // Letra: some, é refeita e volta já na linha do momento (sem rolar até lá)
        scrollAnim?.cancel()
        body.animate().cancel()
        body.animate().alpha(0f).setDuration(150).withEndAction {
            if (isDestroyed) return@withEndAction
            buildLines()
            setOffset(0)
            body.post {
                if (isDestroyed) return@post
                scrollAnim?.cancel()
                lineViews.getOrNull(current)?.let { scroll.scrollTo(0, maxOf(0, it.top - ui.dp(8))) }
                body.animate().alpha(1f).setDuration(220).withEndAction(null).start()
            }
        }.start()
        showDownloadBar(false)
    }

    /**
     * Abre a tela de novo com a letra nova (fade, sem passar pela tela inicial). No player do app,
     * a música continua do mesmo ponto; no Now playing, o player é o do outro app.
     */
    private fun reopenWith(t: Track) {
        val next = intent(this, t, follow)
        if (!follow) playback?.let { pb ->
            next.putExtra("startAt", pb.position()).putExtra("autoPlay", pb.isPlaying())
            pb.pause()
        }
        startActivity(next)
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /** Quanto a caixa do download cresceu: 0 = tamanho do botão; 1 = até a margem direita (sem o apagar). */
    private var dlGrow = 0f
    private var deleteButton: View? = null
    private var delSlot: View? = null
    private var dlGrowAnim: android.animation.ValueAnimator? = null

    /**
     * Botão ↔ barra. Começando, o botão some e a caixa cresce com uma mola até ocupar o espaço entre
     * o voltar e o apagar, com a barra aparecendo; no fim (sem letra nova), a caixa encolhe de volta
     * e o botão reaparece.
     */
    private fun showDownloadBar(show: Boolean) {
        val (out, inn) = if (show) dlButton to dlProgress else dlProgress to dlButton
        out.animate().cancel(); inn.animate().cancel()
        out.animate().alpha(0f).setStartDelay(0).setDuration(120).withEndAction { out.visibility = if (out === dlButton) View.INVISIBLE else View.GONE }.start()
        inn.visibility = View.VISIBLE
        // Encolhendo, o botão só volta perto do fim, quando a caixa já está quase no tamanho dele
        inn.animate().alpha(1f).setStartDelay(if (show) 80 else 260).setDuration(200).withEndAction(null).start()
        dlButton.isEnabled = !show
        deleteButton?.isEnabled = !show
        dlGrowAnim?.cancel()
        dlGrowAnim = android.animation.ValueAnimator.ofFloat(dlGrow, if (show) 1f else 0f).apply {
            duration = 500
            interpolator = com.vidal.ttmldownloader.ui.Motion.spatial(500)
            addUpdateListener {
                dlGrow = it.animatedValue as Float
                // O apagar some na primeira metade do caminho (e volta na última, encolhendo)
                deleteButton?.alpha = (1f - dlGrow * 2f).coerceIn(0f, 1f)
                dlBox.requestLayout(); delSlot?.requestLayout()
            }
            start()
        }
    }

    private fun deleteLyrics() {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, lyricsId)
        Thread {
            val ok = try { DocumentsContract.deleteDocument(contentResolver, uri) } catch (_: Exception) { false }
            runOnUiThread {
                if (!ok) { toast("Couldn't delete these lyrics."); return@runOnUiThread }
                // A música na lista esquece o arquivo apagado na hora (antes, o id ficava até o
                // Rescan, e baixar de novo dava "Failed to determine if … is child of …")
                val key = (intent.getStringExtra("tree") ?: "") + "|" + audioId
                Job.tracks.firstOrNull { it.key == key }?.let { t ->
                    if (t.ttmlId == lyricsId) t.ttmlId = null else if (t.lrcId == lyricsId) t.lrcId = null
                }
                Job.needsRescan = true
                Toast.makeText(this, "Lyrics deleted", Toast.LENGTH_SHORT).show()
                finish()
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------------------------------------------------------------- player

    /** O que toca a música: o player do próprio app ou, no Now playing, o player de outro app. */
    private interface Playback {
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
    private class LocalPlayback(private val mp: MediaPlayer) : Playback {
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
    private class RemotePlayback(private val c: MediaController) : Playback {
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

    private fun togglePlay() {
        val pb = playback ?: return
        val wasPlaying = pb.isPlaying()
        pb.toggle()
        setPlayIcon(!wasPlaying)
        playButton.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun setPlayIcon(playing: Boolean) {
        val changed = shownPlaying != null && shownPlaying != playing
        shownPlaying = playing
        playButton.setImageDrawable(getDrawable(if (playing) R.drawable.ic_pause else R.drawable.ic_play)!!.mutate().apply { setTint(p.onPrimary) })
        // O ícone novo aparece com um fade de 140 ms, junto com a troca de formato do botão
        if (changed && playButton.isLaidOut) {
            val icon = playButton.drawable
            android.animation.ValueAnimator.ofInt(0, 255).apply {
                duration = 140
                addUpdateListener { icon.alpha = it.animatedValue as Int }
                start()
            }
        }
        // Tocando: o círculo vira um quadrado arredondado (M3 Expressive), com uma mola
        if (!::playShape.isInitialized) return
        val target = ui.dp(if (playing) 16 else 28).toFloat()
        val from = playShape.cornerRadius
        if (from == target) return
        playAnim?.cancel()
        if (!playButton.isLaidOut) { playShape.cornerRadius = target; return }
        playAnim = android.animation.ValueAnimator.ofFloat(from, target).apply {
            duration = 400; interpolator = com.vidal.ttmldownloader.ui.Motion.bouncy(400)
            addUpdateListener { playShape.cornerRadius = it.animatedValue as Float }
            start()
        }
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    /** Destaca a linha e as palavras do momento (com o ajuste de tempo) e rola a letra até ela. */
    private fun update() {
        if (swapping) return
        val pb = playback ?: return
        // Arrastando o slider, a letra segue a posição dele, e não a da música
        val real = if (dragging) dragPos else {
            val now = pb.position()
            val target = seekTarget
            if (target != null && abs(now - target) > 1500 && SystemClock.uptimeMillis() < seekUntil) target
            else { seekTarget = null; now }
        }
        // O player de outro app pode tocar e pausar sozinho: o botão acompanha
        if (follow) { val now = pb.isPlaying(); if (now != shownPlaying) setPlayIcon(now) }
        if (!dragging) {
            val d = pb.duration()
            if (seek.max.toLong() != d && d > 0) seek.max = d.toInt()
            seek.progress = real.toInt()
            // O texto do tempo só muda uma vez por segundo (o tick roda a cada 25 ou 50 ms)
            val sec = real / 1000
            if (sec != lastSec) { lastSec = sec; time.text = fmt(real) + " / " + fmt(d) }
        }
        // Com o ajuste, a letra anda junto: compara os tempos dela com a posição menos o ajuste
        val pos = real - offsetMs
        val idx = LyricsTimeline.currentLine(lines, pos)
        if (idx != current) {
            current = idx
            // Pulos para trás ou para frente: repinta todas (as que passaram, a do momento e as próximas)
            restyle()
            if (animate) zoom()
            // Também arrastando o slider: a letra vai de linha em linha (a do momento fica no topo
            // até acabar). Com a rolagem contínua, a linha já estava atrás do cabeçalho no fim dela
            lineViews.getOrNull(idx)?.let { scrollTo(it) }
        }
        // Por palavra: as palavras já cantadas ficam na cor de destaque; as outras, no cinza das próximas linhas
        val line = lines.getOrNull(idx) ?: return
        if (line.words.isEmpty()) return
        if (animate) { fill(idx, line, pos); return }
        // Só refaz o texto quando mais uma palavra começa
        val sung = line.words.count { it.startMs <= pos }
        if (idx == lastWordsLine && sung == lastSung) return
        lastWordsLine = idx; lastSung = sung
        lineViews[idx].text = colored(idx) { w -> if (w.startMs <= pos) p.primary else upcoming }
        coloredLine = idx
    }

    /**
     * Rola a letra até a linha, que fica no alto da área da letra, logo abaixo do cabeçalho (com
     * 8 dp de folga), com uma mola: tanto na troca de linha quanto depois de tocar numa linha
     * distante, a letra desliza até lá em vez de pular.
     */
    private fun scrollTo(tv: View) {
        val target = maxOf(0, tv.top - ui.dp(8))
        val from = scroll.scrollY
        if (from == target) return
        scrollAnim?.cancel()
        val dist = abs(target - from)
        val ms = (380 + dist / 6).coerceAtMost(700).toLong()
        scrollAnim = android.animation.ValueAnimator.ofInt(from, target).apply {
            duration = ms
            interpolator = com.vidal.ttmldownloader.ui.Motion.spatial(ms)
            addUpdateListener { scroll.scrollTo(0, it.animatedValue as Int) }
            start()
        }
    }

    // ---------------------------------------------------------------- animação das letras

    /**
     * Zoom sutil na troca de linha: a linha do momento cresce até [ZOOM] e as outras voltam ao
     * tamanho normal, com uma mola. O zoom sai do lado da linha (esquerda, direita ou meio). As linhas
     * longe da tela mudam sem animação.
     */
    private fun zoom() {
        for ((i, tv) in lineViews.withIndex()) {
            val target = if (i == current && lines.getOrNull(i)?.isGap != true) ZOOM else 1f
            tv.pivotX = when (rendered.getOrNull(i)?.side) {
                LyricsTimeline.Side.RIGHT -> tv.width.toFloat()
                LyricsTimeline.Side.CENTER -> tv.width / 2f
                else -> 0f
            }
            tv.pivotY = tv.height / 2f
            if (tv.scaleX == target) continue
            val near = current >= 0 && abs(i - current) <= 2
            tv.animate().cancel()
            // Arrastando o slider da música, o zoom muda na hora, junto com o dedo
            if (near && tv.isLaidOut && !dragging) tv.animate().scaleX(target).scaleY(target).setDuration(450)
                .setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(450)).start()
            else { tv.scaleX = target; tv.scaleY = target }
        }
    }

    /**
     * Por palavra, com a animação: a cor de destaque corre de forma contínua por dentro de cada
     * palavra, do começo ao fim dela ([KaraokeLine] desenha por cima, sem refazer o texto). Vocal
     * principal e de fundo andam cada um no seu tempo.
     */
    private fun fill(idx: Int, line: LyricsTimeline.Line, pos: Long) {
        val r = rendered.getOrNull(idx) ?: return
        val out = ArrayList<Float>(line.words.size * 2)
        for ((i, w) in line.words.withIndex()) {
            val range = r.ranges.getOrNull(i) ?: continue
            if (pos <= w.startMs) continue
            // Fim da palavra: o dela; sem ele, o começo da próxima, o fim da linha ou 300 ms
            val end = w.endMs ?: line.words.getOrNull(i + 1)?.startMs ?: line.endMs ?: (w.startMs + 300)
            val len = range[1] - range[0]
            val done = if (pos >= end) len.toFloat() else len * (pos - w.startMs).toFloat() / maxOf(1L, end - w.startMs)
            out += range[0].toFloat(); out += range[0] + done
        }
        lineViews.getOrNull(idx)?.fills = out.toFloatArray()
    }

    /** Segundo mostrado no tempo, e a linha e o número de palavras já pintados (para não refazer à toa). */
    private var lastSec = -1L
    private var lastWordsLine = -1
    private var lastSung = -1
    /** Linha com o texto pintado palavra por palavra agora (−1 = nenhuma). */
    private var coloredLine = -1

    /** Cinza das linhas que ainda vão ser cantadas (e das palavras ainda não cantadas da linha do momento). */
    private val upcoming get() = ui.alpha(p.onSurfaceVariant, 0.55f)

    /** Linhas que já passaram: a cor de destaque da linha do momento, com opacidade menor. */
    private val past get() = ui.alpha(p.primary, 0.6f)

    /** O texto da linha com cada palavra na cor dada (o texto em si não muda). */
    private fun colored(i: Int, color: (LyricsTimeline.Word) -> Int): CharSequence {
        val r = rendered[i]
        val l = lines[i]
        val sb = SpannableStringBuilder(r.text)
        for ((k, w) in l.words.withIndex()) {
            val range = r.ranges.getOrNull(k) ?: continue
            sb.setSpan(ForegroundColorSpan(color(w)), range[0], range[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    /**
     * Pinta cada linha conforme a posição dela em relação à do momento ([current]): as que já
     * passaram na cor de destaque (mais apagada), a do momento em cor normal (as palavras, em
     * [update]) e as próximas em cinza. O texto continua o mesmo: a linha não muda de tamanho.
     */
    private fun restyle() {
        lastWordsLine = -1 // a linha do momento precisa ser pintada de novo
        for ((i, tv) in lineViews.withIndex()) {
            val l = lines.getOrNull(i) ?: continue
            val r = rendered.getOrNull(i) ?: continue
            tv.alpha = 1f
            val fillNow = animate && i == current && l.words.isNotEmpty()
            val color = when {
                i < current -> past
                i == current -> if (l.words.isEmpty()) p.primary else if (fillNow) upcoming else p.onSurface
                else -> upcoming
            }
            // Só a linha pintada palavra por palavra volta ao texto sem cores (as outras já estão
            // nele): trocar o texto de todas a cada linha pesava em letras longas
            if (i == coloredLine) { tv.text = r.text; coloredLine = -1 }
            tv.fills = if (fillNow) FloatArray(0) else null
            // Perto da linha atual (as que estão na tela), a cor muda com uma animação curta. Arrastando
            // o slider da música, muda na hora (com a animação, o destaque ficava atrás do dedo)
            val near = current >= 0 && abs(i - current) <= 2
            colorTo(tv, color, animate = near && !dragging)
        }
    }

    /** Muda a cor do texto de [tv], com uma animação de 180 ms se [animate]. */
    private fun colorTo(tv: TextView, color: Int, animate: Boolean) {
        (tv.tag as? android.animation.Animator)?.cancel()
        val from = tv.currentTextColor
        if (!animate || from == color || !tv.isLaidOut) { tv.setTextColor(color); return }
        tv.tag = android.animation.ValueAnimator.ofArgb(from, color).apply {
            duration = 180
            addUpdateListener { tv.setTextColor(it.animatedValue as Int) }
            start()
        }
    }

    /** A tela está na frente; o player trocou de música com ela em segundo plano. */
    private var resumedNow = false
    private var playerChangedWhileAway = false

    override fun onResume() {
        super.onResume()
        resumedNow = true
        handler.post(tick)
        if (playerChangedWhileAway) { playerChangedWhileAway = false; onPlayerChanged(NowPlaying.current) }
    }

    override fun onStart() { super.onStart(); Updater.onScreenStart(this, ui) }

    override fun onStop() { super.onStop(); Updater.onScreenStop(this) }

    override fun onPause() {
        super.onPause()
        resumedNow = false
        handler.removeCallbacks(tick)
        // O player do app para ao sair da tela; o de outro app continua tocando
        if (!follow) playback?.let { if (it.isPlaying()) { it.pause(); setPlayIcon(false) } }
    }

    /**
     * O toque no fundo de [v] para nele (não chega à letra de trás), sem efeito: um fundo
     * "clicável" passava o estado pressionado aos filhos que não são botões (o slider reagia).
     */
    private fun blockTouches(v: View) {
        v.isClickable = false
        v.isSoundEffectsEnabled = false
        v.setOnTouchListener { _, _ -> true }
    }

    override fun onDestroy() {
        super.onDestroy()
        playAnim?.cancel()
        scrollAnim?.cancel()
        handler.removeCallbacks(dlPoll)
        playback?.release(); playback = null
        if (follow) {
            NowPlaying.removeListener(npListener)
            if (npStarted) NowPlaying.stop()
        }
    }

    companion object {
        /** Capa do topo: tamanho fixo (os textos podem passar da altura dela). */
        const val COVER_DP = 132
        /** Passo do slider e dos botões (ms). */
        private const val STEP = 50L
        /** Tamanho da linha do momento com "Animate lyrics" (zoom sutil). */
        private const val ZOOM = 1.05f
        private val EMBEDDED_LRC = Regex("""^\[\d{1,3}:\d{2}""", RegexOption.MULTILINE)

        /**
         * Abre a tela de letra de uma música: a letra dela (o .ttml, ou o .lrc, ou o arquivo no lugar
         * deles) ou, sem arquivo de letra, a embutida. Com [follow], a tela segue o player do Now playing.
         */
        fun intent(ctx: Context, t: Track, follow: Boolean = false): Intent = Intent(ctx, LyricsPreviewActivity::class.java)
            .putExtra("tree", t.tree.toString())
            .putExtra("audio", t.docId)
            .putExtra("audioName", t.name)
            .putExtra("lyrics", t.ttmlId ?: t.lrcId ?: "")
            .putExtra("lyricsName", if (t.ttmlId != null) t.ttmlFile else if (t.lrcId != null) t.lrcFile else "")
            .putExtra("dir", t.dirId)
            .putExtra("title", t.shownTitle)
            .putExtra("mediaId", t.media?.id ?: -1L)
            .putExtra("album", t.folder)
            // Capa do álbum, para o topo da tela de letra
            .putExtra("albumKey", t.albumKey)
            .putExtra("coverId", t.coverId)
            .putExtra("follow", follow)
    }
}
