package com.vidal.ttmldownloader.ui.preview

import android.app.Activity
import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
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
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.ui.Palette
import com.vidal.ttmldownloader.ui.Ui
import com.vidal.ttmldownloader.update.Updater
import com.vidal.ttmldownloader.util.SafeWrite
import java.util.Locale

/**
 * Prévia da letra em estilo karaokê e tela de detalhes da música: toca a música e destaca a linha
 * (e, se a letra for por palavra, cada palavra) no tempo certo. Serve para conferir a sincronia sem
 * abrir outro player. Tocar numa linha pula para ela.
 *
 * Embaixo do bloco de play, um bloco ajusta o tempo da letra (até o "Timing range" de Settings). O ajuste vale na
 * prévia na hora; o arquivo só muda ao tocar em salvar ([LyricsShift]). No canto de cima, um botão
 * apaga a letra aberta.
 */
class LyricsPreviewActivity : Activity() {

    private lateinit var ui: Ui
    private val p get() = ui.p
    private var player: MediaPlayer? = null
    private var lines: List<LyricsTimeline.Line> = emptyList()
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
    private lateinit var time: TextView
    private var dragging = false

    // Arquivo de letra aberto
    private lateinit var tree: Uri
    private var audioId: String = ""
    private var lyricsId: String = ""
    private var dirId: String? = null
    private var lyricsName = ""
    /** Texto do arquivo como está gravado (nulo se não deu para ler). */
    private var rawText: String? = null

    // Ajuste de tempo: positivo = a letra fica mais tarde
    private var offsetMs = 0L
    private lateinit var offsetText: TextView
    private lateinit var offsetSeek: com.vidal.ttmldownloader.ui.ExpressiveSlider
    private lateinit var saveButton: ImageView
    private var saving = false
    /** Ajuste máximo para cada lado (ms): o "Timing range" de Settings → Tweaks (padrão 5 s). */
    /**
     * "Animate lyrics" (Settings › Tweaks, desligado por padrão), só com letra sincronizada: a linha
     * do momento cresce um pouco (e a anterior volta ao tamanho normal) e, por palavra, a cor corre
     * por dentro de cada palavra no tempo do canto.
     */
    private var animate = false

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
        tree = Uri.parse(intent.getStringExtra("tree"))
        audioId = intent.getStringExtra("audio") ?: ""
        lyricsId = intent.getStringExtra("lyrics") ?: ""
        dirId = intent.getStringExtra("dir")
        lyricsName = intent.getStringExtra("lyricsName") ?: ""
        val audio = DocumentsContract.buildDocumentUriUsingTree(tree, audioId)
        val isTtml = lyricsName.endsWith(".ttml", true)

        val bytes = try {
            contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, lyricsId))!!.use { it.readBytes() }
        } catch (_: Exception) { null }
        rawText = bytes?.let { String(it, Charsets.UTF_8) }
        var unreadable = bytes == null
        lines = try { if (bytes != null) LyricsTimeline.parse(lyricsName, bytes) else emptyList() } catch (_: Exception) { unreadable = true; emptyList() }
        // Tempos que o app não lê (TTML que não abre, LRC com tempos em outro formato): "Unknown format"
        val text = rawText
        if (!unreadable && text != null) unreadable = if (isTtml) LyricsFormat.ttmlUnknown(text) else LyricsFormat.lrcUnknown(text)

        val words = lines.any { it.words.isNotEmpty() }
        val synced = lines.any { it.startMs != null }
        animate = synced && !unreadable && getSharedPreferences("app", MODE_PRIVATE).getBoolean("animateLyrics", false)
        val kind = when {
            unreadable -> "Unknown format"
            words -> "Word synced"
            synced -> "Line synced"
            else -> "Plain lyrics"
        }
        val format = if (isTtml) "TTML" else "LRC"

        // Letra: uma linha por TextView, dentro de uma área que rola
        body = ui.vertical().apply { setPadding(ui.dp(24), ui.dp(16), ui.dp(24), ui.dp(340)) }
        buildLines()
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }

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
            onChange = { v, fromUser -> if (fromUser) time.text = fmt(v.toLong()) + " / " + fmt((player?.duration ?: 0).toLong()) }
            onStart = { dragging = true }
            onStop = { dragging = false; player?.seekTo(progress); update() }
        }
        time = ui.text("0:00", 13f, p.onSurfaceVariant).apply { fontFeatureSettings = "tnum" }
        val controls = ui.horizontal().apply {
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
        // deles cabe no bloco e não é cortada nas bordas, como acontecia antes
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
            addView(ui.iconButton(R.drawable.ic_delete, p.error, "Delete lyrics", p.errorContainer).apply {
                setOnClickListener { confirmDelete() }
                ui.squish(this)
            })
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
        val syncTone = when {
            unreadable -> com.vidal.ttmldownloader.ui.Tone(p.surfaceVariant, p.onSurfaceVariant)
            words -> com.vidal.ttmldownloader.ui.Tone(p.successContainer, p.success)
            synced -> com.vidal.ttmldownloader.ui.Tone(p.infoContainer, p.info)
            else -> com.vidal.ttmldownloader.ui.Tone(p.warningContainer, p.warning)
        }
        val texts = ui.vertical().apply {
            addView(titleView)
            val album = intent.getStringExtra("album") ?: ""
            // Textos proporcionais à capa (até 120 dp)
            if (album.isNotEmpty()) addView(ui.text(album, 11.5f, p.onSurfaceVariant).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            }, ui.lp().apply { topMargin = ui.dp(3) })
            addView(ui.pill("$format  ·  $kind", syncTone), ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
        }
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
            addView(TitleBlock(context, cover, texts, titleView, ui.dp(13), ui.dp(72), ui.dp(120)), ui.lp().apply {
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

        player = try {
            MediaPlayer().apply {
                setDataSource(this@LyricsPreviewActivity, audio)
                setOnCompletionListener { setPlayIcon(false) }
                prepare()
            }
        } catch (_: Exception) { null }
        seek.max = player?.duration ?: 0
        if (player == null) time.text = "Can't play this file"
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
            if (tag != null) runOnUiThread { if (!isDestroyed && view.text.toString() != tag) view.text = tag }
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
        com.vidal.ttmldownloader.ui.CoverLoader(this, ui.dp(120)).load(key, tree, intent.getStringExtra("coverId"), audioId, view,
            mediaId = intent.getLongExtra("mediaId", -1L).takeIf { it >= 0 && com.vidal.ttmldownloader.model.Track.useTags }, placeholder = placeholder) { bmp ->
            view.background = null
            view.scaleType = ImageView.ScaleType.CENTER_CROP
            view.setImageBitmap(bmp)
        }
    }

    /** Uma TextView por linha da letra (de novo depois de salvar o ajuste). */
    private fun buildLines() {
        body.removeAllViews()
        lineViews.clear()
        current = -2
        if (lines.isEmpty()) body.addView(ui.text("Couldn't read these lyrics.", 16f, p.onSurfaceVariant))
        // Com a animação, a linha é quebrada já no tamanho com zoom: sobra à direita o que o zoom
        // aumenta, e o fim da linha não sai da tela
        val zoomRoom = if (animate) ((resources.displayMetrics.widthPixels - ui.dp(48)) * (1f - 1f / ZOOM)).toInt() + 1 else 0
        for (l in lines) {
            val tv = KaraokeLine(this).apply {
                text = l.text
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
                setTextColor(upcoming)
                typeface = ui.bold
                setLineSpacing(0f, 1.12f)
                fillColor = p.primary
                setPadding(0, ui.dp(10), zoomRoom, ui.dp(10))
                val start = l.startMs
                if (start != null) setOnClickListener { player?.seekTo(maxOf(0L, start + offsetMs).toInt()); update() }
            }
            lineViews += tv
            body.addView(tv)
        }
    }

    // ---------------------------------------------------------------- ajuste de tempo

    /** Bloco do ajuste: valor, salvar, e o slider (até o Timing range para cada lado) com botões de 50 ms. */
    private fun timingBlock(): LinearLayout {
        // Valor do ajuste em destaque (números "emphasized")
        offsetText = ui.text("", 20f, p.onSurface, ui.numbers).apply { fontFeatureSettings = "tnum" }
        saveButton = ui.iconButton(R.drawable.ic_save, p.primary, "Save timing", 0x00000000, 44).apply {
            setOnClickListener { saveTiming() }
        }
        // Slider do M3 Expressive, centrado (o meio é "sem ajuste"), em passos de 50 ms:
        // 0 = −alcance, meio = sem ajuste, fim = +alcance
        offsetSeek = com.vidal.ttmldownloader.ui.ExpressiveSlider(this).apply {
            centered = true
            max = (2 * maxOffset / STEP).toInt()
            progress = (maxOffset / STEP).toInt()
            step = 2
            contentDescription = "Lyrics timing"
            setColors(p.primary, p.secondaryContainer)
            onChange = { v, fromUser -> if (fromUser) setOffset(v * STEP - maxOffset) }
        }
        val block = ui.vertical().apply {
            background = ui.rounded(p.surface, 28)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(8), ui.dp(10))
            elevation = ui.dp(6).toFloat()
            addView(ui.horizontal().apply {
                addView(ui.text("Lyrics timing", 13.5f, p.onSurfaceVariant, ui.medium))
                addView(ui.hgap(10))
                addView(offsetText, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(saveButton)
            })
            addView(ui.horizontal().apply {
                addView(ui.iconButton(R.drawable.ic_remove, p.onSurfaceVariant, "50 ms earlier", p.surfaceVariant, 40).apply {
                    setOnClickListener { nudge(-STEP) }
                })
                addView(offsetSeek, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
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
        offsetSeek.progress = ((offsetMs + maxOffset) / STEP).toInt()
    }

    /** Muda o ajuste (só na prévia) e atualiza o valor e o botão de salvar. */
    private fun setOffset(ms: Long) {
        offsetMs = ms.coerceIn(-maxOffset, maxOffset)
        offsetText.text = when {
            offsetMs > 0 -> "+$offsetMs ms"
            offsetMs < 0 -> "−${-offsetMs} ms"
            else -> "0 ms"
        }
        offsetText.contentDescription = "Lyrics timing, $offsetMs milliseconds"
        val can = offsetMs != 0L && !saving
        saveButton.isEnabled = can
        saveButton.alpha = if (can) 1f else 0.38f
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
        if (ms == 0L || saving) return
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        if (text == null || dir == null) { toast("Can't save these lyrics."); return }
        saving = true; setOffset(offsetMs)
        Thread {
            var shifted: String? = null
            var newId: String? = null
            var error: String? = null
            try {
                val out = LyricsShift.shift(lyricsName, text, ms)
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
                lines = try { LyricsTimeline.parse(lyricsName, out.toByteArray(Charsets.UTF_8)) } catch (_: Exception) { lines }
                buildLines()
                offsetSeek.progress = (maxOffset / STEP).toInt()
                setOffset(0)
                Toast.makeText(this, "Timing saved", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /** O arquivo pode ganhar outro id ao ser renomeado: atualiza a música na lista, sem perder a sincronia já lida. */
    private fun updateTrackId(id: String) {
        val t = Job.tracks.firstOrNull { it.tree == tree && it.docId == audioId } ?: return
        if (lyricsName.endsWith(".ttml", true)) {
            if (t.ttmlId != id) { val f = t.ttmlFacts; t.ttmlId = id; t.ttmlFacts = f }
        } else {
            if (t.lrcId != id) { val f = t.lrcFacts; t.lrcId = id; t.lrcFacts = f }
        }
    }

    // ---------------------------------------------------------------- apagar

    /** Apaga só a letra aberta na prévia, depois de confirmar. A tela inicial relê as pastas. */
    private fun confirmDelete() {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        ui.dialog()
            .setTitle("Delete lyrics?")
            .setMessage("This deletes $lyricsName. Your music file stays. This can't be undone.")
            .setPositiveButton("Delete") { _, _ -> deleteLyrics() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteLyrics() {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, lyricsId)
        Thread {
            val ok = try { DocumentsContract.deleteDocument(contentResolver, uri) } catch (_: Exception) { false }
            runOnUiThread {
                if (!ok) { toast("Couldn't delete these lyrics."); return@runOnUiThread }
                Job.needsRescan = true
                Toast.makeText(this, "Lyrics deleted", Toast.LENGTH_SHORT).show()
                finish()
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------------------------------------------------------------- player

    private fun togglePlay() {
        val mp = player ?: return
        if (mp.isPlaying) { mp.pause(); setPlayIcon(false) } else { mp.start(); setPlayIcon(true) }
        playButton.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun setPlayIcon(playing: Boolean) {
        playButton.setImageDrawable(getDrawable(if (playing) R.drawable.ic_pause else R.drawable.ic_play)!!.mutate().apply { setTint(p.onPrimary) })
        playButton.contentDescription = if (playing) "Pause" else "Play"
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

    /** Destaca a linha e as palavras do momento (com o ajuste de tempo) e rola a letra para deixá-la no meio da tela. */
    private fun update() {
        val mp = player ?: return
        val real = mp.currentPosition.toLong()
        if (!dragging) {
            seek.progress = real.toInt()
            // O texto do tempo só muda uma vez por segundo (o tick roda a cada 50 ms)
            val sec = real / 1000
            if (sec != lastSec) { lastSec = sec; time.text = fmt(real) + " / " + fmt(mp.duration.toLong()) }
        }
        // Com o ajuste, a letra anda junto: compara os tempos dela com a posição menos o ajuste
        val pos = real - offsetMs
        val idx = LyricsTimeline.currentLine(lines, pos)
        if (idx != current) {
            current = idx
            // Pulos para trás ou para frente: repinta todas (as que passaram, a do momento e as próximas)
            restyle()
            if (animate) zoom()
            lineViews.getOrNull(idx)?.let { tv -> scroll.smoothScrollTo(0, maxOf(0, tv.top - scroll.height / 3)) }
        }
        // Por palavra: as palavras já cantadas ficam na cor de destaque; as outras, no cinza das próximas linhas
        val line = lines.getOrNull(idx) ?: return
        if (line.words.isEmpty()) return
        if (animate) { fill(idx, line, pos); return }
        // Só refaz o texto quando mais uma palavra começa (antes, a cada 50 ms)
        val sung = line.words.count { it.startMs <= pos }
        if (idx == lastWordsLine && sung == lastSung) return
        lastWordsLine = idx; lastSung = sung
        lineViews[idx].text = wordSpans(line) { w -> if (w.startMs <= pos) p.primary else upcoming }
    }

    // ---------------------------------------------------------------- animação das letras

    /**
     * Zoom sutil na troca de linha: a linha do momento cresce até [ZOOM] e as outras voltam ao
     * tamanho normal, com uma mola. As linhas longe da tela mudam sem animação.
     */
    private fun zoom() {
        for ((i, tv) in lineViews.withIndex()) {
            val target = if (i == current) ZOOM else 1f
            tv.pivotX = 0f
            tv.pivotY = tv.height / 2f
            if (tv.scaleX == target) continue
            val near = current >= 0 && kotlin.math.abs(i - current) <= 2
            tv.animate().cancel()
            if (near && tv.isLaidOut) tv.animate().scaleX(target).scaleY(target).setDuration(450)
                .setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(450)).start()
            else { tv.scaleX = target; tv.scaleY = target }
        }
    }

    /** Texto da linha por palavra, sem cores (a animação pinta por cima); vocais de fundo mais fracos. */
    private fun karaokeText(line: LyricsTimeline.Line): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        for ((i, w) in line.words.withIndex()) {
            val start = sb.length
            sb.append(w.text.trimEnd())
            if (w.background) sb.setSpan(KaraokeLine.Dim(), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (i < line.words.size - 1) sb.append(' ')
        }
        return sb
    }

    /**
     * Por palavra, com a animação: a cor de destaque corre de forma contínua por dentro de cada
     * palavra, do começo ao fim dela ([KaraokeLine] desenha por cima, sem refazer o texto).
     */
    private fun fill(idx: Int, line: LyricsTimeline.Line, pos: Long) {
        var at = 0f
        var offset = 0
        for ((i, w) in line.words.withIndex()) {
            val len = w.text.trimEnd().length
            // Fim da palavra: o dela; sem ele, o começo da próxima, o fim da linha ou 300 ms
            val end = w.endMs ?: line.words.getOrNull(i + 1)?.startMs ?: line.endMs ?: (w.startMs + 300)
            if (pos <= w.startMs) break
            if (pos >= end) { at = (offset + len).toFloat(); offset += len + 1; continue }
            at = offset + len * (pos - w.startMs).toFloat() / maxOf(1L, end - w.startMs)
            break
        }
        lineViews.getOrNull(idx)?.fillTo = at
    }

    /** Segundo mostrado no tempo, e a linha e o número de palavras já pintados (para não refazer à toa). */
    private var lastSec = -1L
    private var lastWordsLine = -1
    private var lastSung = -1

    /** Cinza das linhas que ainda vão ser cantadas (e das palavras ainda não cantadas da linha do momento). */
    private val upcoming get() = ui.alpha(p.onSurfaceVariant, 0.55f)

    /** Linhas que já passaram: a cor de destaque da linha do momento, com opacidade menor. */
    private val past get() = ui.alpha(p.primary, 0.6f)

    /**
     * Pinta cada linha conforme a posição dela em relação à do momento ([current]): as que já
     * passaram na cor de destaque, a do momento em cor normal (as palavras, em [update]) e as
     * próximas em cinza.
     */
    private fun restyle() {
        lastWordsLine = -1 // a linha do momento precisa ser pintada de novo
        for ((i, tv) in lineViews.withIndex()) {
            val l = lines.getOrNull(i) ?: continue
            tv.alpha = 1f
            // Linha do momento: por palavra, cor normal (as palavras cantadas ganham o destaque em
            // [update]); por linha, já na cor de destaque, como as que passaram
            // As que passaram: o tom da linha do momento, um pouco mais apagado
            val fillNow = animate && i == current && l.words.isNotEmpty()
            val color = when {
                i < current -> past
                i == current -> if (l.words.isEmpty()) p.primary else if (fillNow) upcoming else p.onSurface
                else -> upcoming
            }
            tv.text = when {
                fillNow -> karaokeText(l)
                i < current && l.words.isNotEmpty() -> wordSpans(l) { past }
                else -> l.text
            }
            tv.fillTo = if (fillNow) 0f else -1f
            // Perto da linha atual (as que estão na tela), a cor muda com uma animação curta
            val near = current >= 0 && kotlin.math.abs(i - current) <= 2
            colorTo(tv, color, animate = near)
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

    /** Texto da linha palavra por palavra, cada uma na cor dada (as de vocal de fundo mais fracas). */
    private fun wordSpans(line: LyricsTimeline.Line, color: (LyricsTimeline.Word) -> Int): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        for ((i, w) in line.words.withIndex()) {
            val start = sb.length
            sb.append(w.text.trimEnd())
            val c = color(w)
            sb.setSpan(ForegroundColorSpan(if (w.background) ui.alpha(c, Color.alpha(c) / 255f * 0.6f) else c), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (i < line.words.size - 1) sb.append(' ')
        }
        return sb
    }

    override fun onResume() { super.onResume(); handler.post(tick) }

    override fun onStart() { super.onStart(); Updater.onScreenStart(this, ui) }

    override fun onStop() { super.onStop(); Updater.onScreenStop(this) }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        player?.takeIf { it.isPlaying }?.pause(); setPlayIcon(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        playAnim?.cancel()
        player?.release(); player = null
    }

    companion object {
        /** Passo do slider e dos botões (ms). */
        private const val STEP = 50L
        /** Tamanho da linha do momento com "Animate lyrics" (zoom sutil). */
        private const val ZOOM = 1.05f
    }
}
