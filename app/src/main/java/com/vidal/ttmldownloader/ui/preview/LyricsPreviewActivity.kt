package com.vidal.ttmldownloader.ui.preview

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.lyrics.AppMark
import com.vidal.ttmldownloader.lyrics.LyricsFormat
import com.vidal.ttmldownloader.lyrics.LyricsShift
import com.vidal.ttmldownloader.lyrics.LyricsText
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.LocalPlayback
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.nowplaying.Playback
import com.vidal.ttmldownloader.nowplaying.RemotePlayback
import com.vidal.ttmldownloader.scan.EmbeddedLyrics
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.UpdateDialog
import com.vidal.ttmldownloader.ui.main.ProgressPanel
import com.vidal.ttmldownloader.ui.main.RoundReportContent
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import com.vidal.ttmldownloader.ui.theme.groupItemShapes
import com.vidal.ttmldownloader.ui.theme.prepareWindow
import com.vidal.ttmldownloader.update.Updater
import com.vidal.ttmldownloader.util.SafeWrite
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Tela de letra em estilo karaokê, em Compose com os componentes do Material 3 Expressive
 * (terceira tela do port): toca a música e destaca a linha (e, se a letra for por palavra, cada
 * palavra) no tempo certo. Tocar numa linha pula para ela, com a letra rolando até lá.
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
 * cima, Download baixa a letra de novo e a lixeira apaga a letra aberta.
 *
 * O visual repete o da versão em Views (4.0). A única parte desenhada pelo app é o destaque que corre
 * dentro das palavras ("Animate lyrics"): a linha é desenhada de novo por cima, recortada no trecho
 * já cantado (o M3 não tem um componente de karaokê).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class LyricsPreviewActivity : ComponentActivity() {

    /** Toques que começam na barra de navegação não chegam ao app ([NavDeadZone]). */
    private val deadZone = NavDeadZone(this)
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var playback: Playback? = null

    // Arquivo de letra aberto
    private lateinit var tree: Uri
    private var audioId: String = ""
    private var lyricsId: String = ""
    private var dirId: String? = null
    private var lyricsName = ""
    /** Texto da letra como está gravado (nulo se não deu para ler). */
    private var rawText: String? = null
    /** Nome usado para deslocar os tempos ao salvar (formato TTML ou LRC); nulo = este formato não salva. */
    private var shiftName by mutableStateOf<String?>(null)

    // Now playing: a tela segue o player de outro app
    private var follow = false
    private var followed: NowPlayingTrack? = null
    private var npStarted = false
    private val npListener: (NowPlayingTrack?) -> Unit = { onPlayerChanged(it) }

    /** Linhas da letra e cada uma já separada em partes (vocal principal, de fundo, extras). */
    private var lines by mutableStateOf<List<LyricsTimeline.Line>>(emptyList())
    private var models by mutableStateOf<List<LineModel>>(emptyList())
    /** O que a letra aberta é (pills, mensagem de letra vazia). */
    private var loaded by mutableStateOf<Loaded?>(null)
    /** A música tem um arquivo de letra (a lixeira aparece), tem alguma letra visível e tem o bloco de ajuste de tempo. */
    private var hasFileNow by mutableStateOf(false)
    private var hasLyricsNow by mutableStateOf(false)
    private var hasTiming by mutableStateOf(false)
    /**
     * "Animate lyrics" (Settings › Tweaks, desligado por padrão), só com letra sincronizada: a linha
     * do momento cresce um pouco (e a anterior volta ao tamanho normal) e, por palavra, a cor corre
     * por dentro de cada palavra no tempo do canto.
     */
    private var animate by mutableStateOf(false)

    // Posição e destaque
    /** Linha do momento (−1 antes da primeira; −2 = ainda não calculada). */
    private var current by mutableIntStateOf(-2)
    /** Todas as linhas ativas no instante atual (inclui sobrepostas de duetos, grupos e backing vocals). */
    private var activeLines by mutableStateOf<Set<Int>>(emptySet())
    /** Palavras já cantadas por linha (sem a animação); [wordPositions] guarda a posição de cada linha. */
    private val sungCounts = HashMap<Int, Int>()
    private var wordPositions by mutableStateOf<Map<Int, Long>>(emptyMap())
    /** Com a animação: quanto de cada palavra de cada linha ativa já foi cantado (0 a 1). Lido só no desenho. */
    private var fills by mutableStateOf<Map<Int, FloatArray>>(emptyMap())
    private var playing by mutableStateOf(false)
    private var dragging by mutableStateOf(false)
    /** Posição do slider enquanto ele é arrastado. */
    private var dragPos = 0L
    private var sliderPos by mutableLongStateOf(0L)
    private var duration by mutableLongStateOf(0L)
    private var timeText by mutableStateOf("0:00")
    private var lastSec = -1L
    /** Pedido de rolagem: a letra assenta na linha do momento (ao soltar o slider ou tocar numa linha). */
    private var settleRequest by mutableIntStateOf(0)

    // Ajuste de tempo: positivo = a letra fica mais tarde
    private var offsetMs by mutableLongStateOf(0L)
    private var saving by mutableStateOf(false)
    /** Ajuste máximo para cada lado (ms): o "Timing range" de Settings → Tweaks (padrão 5 s). */
    private val maxOffset by lazy { prefs.getInt("shiftRange", 5).coerceIn(5, 240) * 1000L }

    // Topo
    private var title by mutableStateOf("")
    private var cover by mutableStateOf<Bitmap?>(null)
    private var coverMissing by mutableStateOf(false)

    // Download aqui ([downloadHere] pelo topo ou [downloadFromDock] pelo card de baixo)
    private var downloading by mutableStateOf(false)
    private var dlProgress by mutableFloatStateOf(0.06f)
    private var dlWaving by mutableStateOf(true)
    private var dlTrack: Track? = null
    private var dockDownloading by mutableStateOf(false)
    private var dockReport by mutableStateOf(false)
    private var dockReportCat by mutableStateOf<String?>(null)
    private val reportCovers by lazy { CoverLoader(this, (44 * resources.displayMetrics.density).toInt()) }

    // Letra nova entrando ([applyNew]): a lista sai com fade, troca e volta
    private var swapping = false
    private var pendingLines: List<LyricsTimeline.Line>? = null
    private var swapRequest by mutableIntStateOf(0)

    // Avisos
    private var askDelete by mutableStateOf(false)
    private var askReplace by mutableStateOf(false)
    private var showTitle by mutableStateOf(false)

    // A tela só aparece pronta ([waitUntilReady]): título da tag lido e capa carregada (ou sem capa).
    // [shown]: já apareceu (só depois disso as trocas têm fade)
    private var titleReady = false
    private var coverReady = false
    private var shown by mutableStateOf(false)

    /** Linha em que a tela fica: a do momento ou, com linhas que se cruzam, a de cima ainda cantada. */
    private var scrollLine by mutableIntStateOf(-2)

    private val tick = object : Runnable {
        override fun run() {
            update()
            // Com a animação das letras, a cor que corre nas palavras precisa de passos menores
            handler.postDelayed(this, if (animate) 25 else 50)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val look = Appearance.load(this)
        prepareWindow(this, look)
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
        showLines(info.lines)
        loaded = info
        hasFileNow = info.hasFile
        hasLyricsNow = info.text != null
        hasTiming = info.synced && !info.unreadable
        // Título do nome do arquivo até a tag chegar ([loadTagTitle])
        title = intent.getStringExtra("title") ?: ""
        loadCover()
        // Título da tag: com a música no índice do Android (MediaStore), ele já vem pronto; sem ele,
        // o arquivo de música é aberto para ler a tag ([loadTagTitle])
        val indexed = intent.getStringExtra("tagTitle")?.takeIf { it.isNotBlank() }
        if (indexed != null) { title = indexed; titleReady = true } else loadTagTitle(audio)

        playback = if (follow) RemotePlayback(followed!!.controller!!) else try {
            LocalPlayback(MediaPlayer().apply {
                setDataSource(this@LyricsPreviewActivity, audio)
                setOnCompletionListener { playing = false }
                prepare()
            })
        } catch (_: Exception) { null }
        duration = playback?.duration() ?: 0L
        // Reaberta com a letra nova ([reopenWith]): a música continua do mesmo ponto
        if (!follow) intent.getLongExtra("startAt", -1L).takeIf { it > 0 }?.let { playback?.seekTo(it) }
        if (!follow && intent.getBooleanExtra("autoPlay", false) && playback?.isPlaying() == false) togglePlay(haptic = false)
        if (playback == null) timeText = "Can't play this file"
        if (follow) {
            npStarted = NowPlaying.start(this)
            NowPlaying.addListener(npListener)
        }
        setContent { AppTheme(look) { Screen(); UpdateDialog() } }
        waitUntilReady()
    }

    /**
     * Segura o primeiro desenho da tela até ela estar pronta ([titleReady], [coverReady],
     * [sideReady]), no máximo 800 ms: a tela aparece já com o título, a capa e o tamanho certos.
     */
    private fun waitUntilReady() {
        val content = findViewById<android.view.View>(android.R.id.content)
        val start = SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val ready = (titleReady && coverReady) || SystemClock.uptimeMillis() - start > 800
                if (!ready) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                shown = true
                return true
            }
        })
    }

    /**
     * O player trocou de música: abre a tela da música nova (quando ela está na biblioteca e tem
     * letra); senão volta para a home, onde o cartão do Now playing mostra o que fazer.
     */
    private fun onPlayerChanged(np: NowPlayingTrack?) {
        if (isFinishing || isDestroyed) return
        val old = followed ?: return
        if (np == null || np.key == old.key) return
        // Com o app em segundo plano, nada abre: abrir a tela da música nova trazia o app para a
        // frente, por cima do player. A troca fica para quando a tela voltar ([onResume])
        if (!resumedNow) { playerChangedWhileAway = true; return }
        val t = NowPlaying.match(np, Job.tracks.toList())
        // Mesmo arquivo (ex.: o player só completou duração/álbum): atualiza a referência sem reabrir
        if (t != null && t.docId == audioId) { followed = np; return }
        NowPlaying.removeListener(npListener)
        if (t != null) {
            startActivity(intent(this, t, follow = true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    /** Título da tag da música (TITLE), quando o arquivo tem um; sem tag, fica o do nome do arquivo. */
    private fun loadTagTitle(audio: Uri) {
        Thread {
            val tag = try {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(this, audio)
                    r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
                } finally { r.release() }
            } catch (_: Exception) { null }
            runOnUiThread { if (!isDestroyed) { if (tag != null) title = tag; titleReady = true } }
        }.start()
    }

    /** Capa do álbum (a mesma da lista, num tamanho maior); sem capa, o ícone de música. */
    private fun loadCover() {
        val key = intent.getStringExtra("albumKey") ?: run { coverMissing = true; coverReady = true; return }
        val px = (COVER_DP * resources.displayMetrics.density).toInt()
        CoverLoader(this, px).loadBitmap(key, tree, intent.getStringExtra("coverId"), audioId,
            mediaId = intent.getLongExtra("mediaId", -1L).takeIf { it >= 0 && Track.useTags }) { bmp ->
            if (isDestroyed) return@loadBitmap
            if (bmp != null) cover = bmp else coverMissing = true
            coverReady = true
        }
    }

    // ---------------------------------------------------------------- letra

    /** O que a tela precisa saber da letra aberta ([loadLyrics]). */
    private class Loaded(
        val hasFile: Boolean, val text: String?, val isTtml: Boolean, val synced: Boolean,
        val words: Boolean, val unreadable: Boolean, val kind: String, val format: String,
        val lines: List<LyricsTimeline.Line>,
    )

    /**
     * Lê a letra de [lyricsId] (o arquivo ao lado da música) ou, sem ele, a embutida no arquivo de
     * música: preenche [rawText], [shiftName] e [animate] e devolve as linhas (a tela só as troca
     * com [setLines]).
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
            parseName = if (rawText?.let { EmbeddedLyrics.looksSynced(it) } == true) "embedded.lrc" else "embedded.txt"
        }
        val ext = parseName.substringAfterLast('.', "").lowercase()
        val text = rawText
        val parsed = try { if (text != null) LyricsTimeline.parseText(parseName, text) else emptyList() } catch (_: Exception) { unreadable = true; emptyList() }
        val isTtml = ext == "ttml" || ext == "xml"
        val synced = parsed.any { it.startMs != null }
        // Tempos que o app não lê (TTML que não abre, LRC com tempos em outro formato): "Unknown format"
        if (!unreadable && text != null && hasFile) unreadable = if (isTtml) LyricsFormat.ttmlUnknown(text) else !synced && LyricsFormat.lrcUnknown(text)
        shiftName = when {
            !hasFile || dirId == null -> null
            isTtml -> "x.ttml"
            ext == "lrc" || ext == "elrc" || (ext == "txt" && synced) -> "x.lrc"
            else -> null
        }
        val words = parsed.any { it.words.isNotEmpty() }
        animate = synced && !unreadable && prefs.getBoolean("animateLyrics", false)
        val kind = when {
            unreadable -> "Unknown format"
            words -> "Word sync"
            synced -> "Line sync"
            else -> "Plain lyrics"
        }
        val format = if (!hasFile) "Embedded" else when (ext) { "ttml", "xml" -> "TTML"; "lrc" -> "LRC"; else -> ext.uppercase() }
        return Loaded(hasFile, text, isTtml, synced, words, unreadable, kind, format, parsed)
    }

    /** Troca as linhas da tela e volta o destaque ao começo (depois de salvar o ajuste ou com a letra nova). */
    private fun showLines(l: List<LyricsTimeline.Line>) {
        swapping = false
        lines = l
        models = l.map { LineModel.of(it) }
        current = -2
        scrollLine = -2
        activeLines = emptySet()
        sungCounts.clear()
        wordPositions = emptyMap()
        fills = emptyMap()
    }

    private fun effectiveEndMs(l: LyricsTimeline.Line): Long? {
        val wEnd = l.words.maxOfOrNull { it.endMs ?: it.startMs }
        return when {
            l.endMs != null && wEnd != null -> maxOf(l.endMs, wEnd)
            else -> l.endMs ?: wEnd
        }
    }

    // ---------------------------------------------------------------- posição e destaque

    /** Destaca a linha e as palavras do momento (com o ajuste de tempo); a tela rola até ela. */
    private fun update() {
        if (swapping) return
        val pb = playback ?: return
        // Arrastando o slider, a letra segue a posição dele, e não a da música
        val real = if (dragging) dragPos else pb.position()
        // O player de outro app pode tocar e pausar sozinho: o botão acompanha
        if (follow) { val now = pb.isPlaying(); if (now != playing) playing = now }
        if (!dragging) {
            val d = pb.duration()
            if (d > 0 && d != duration) duration = d
            sliderPos = real
            // O texto do tempo só muda uma vez por segundo (o tick roda a cada 25 ou 50 ms)
            val sec = real / 1000
            if (sec != lastSec) { lastSec = sec; timeText = fmt(real) + " / " + fmt(duration) }
        }
        // Com o ajuste, a letra anda junto: compara os tempos dela com a posição menos o ajuste
        val pos = real - offsetMs
        val idx = LyricsTimeline.currentLine(lines, pos)
        // Linhas que se cruzam (a seguinte começa antes de a de cima acabar, comum em duetos,
        // group vocals e background vocals): todas continuam animando juntas e a tela só rola
        // quando a de cima termina
        var top = idx
        val overlapping = LinkedHashSet<Int>()
        var j = idx - 1
        while (j >= 0 && idx - j <= 6) {
            val l = lines[j]
            val s = l.startMs
            val e = effectiveEndMs(l)
            if (!l.isGap && s != null && e != null && s <= pos && pos < e) {
                overlapping.add(j)
                top = j
            }
            j--
        }
        if (top != scrollLine) scrollLine = top
        val nextActive: Set<Int> = if (idx < 0) emptySet() else buildSet {
            addAll(overlapping)
            if (lines.getOrNull(idx)?.isGap != true) add(idx)
        }
        if (idx != current) current = idx
        if (nextActive != activeLines) activeLines = nextActive
        if (nextActive.isEmpty()) {
            if (fills.isNotEmpty()) fills = emptyMap()
            if (wordPositions.isNotEmpty()) {
                sungCounts.clear()
                wordPositions = emptyMap()
            }
            return
        }
        if (animate) {
            fills = buildMap(nextActive.size) {
                for (k in nextActive) {
                    val line = lines.getOrNull(k) ?: continue
                    if (line.words.isNotEmpty()) put(k, fillsOf(line, pos))
                }
            }
            return
        }
        val nextPositions = HashMap<Int, Long>(nextActive.size)
        for (k in wordPositions.keys) if (k in nextActive) nextPositions[k] = wordPositions[k]!!
        var changed = nextPositions.size != wordPositions.size
        sungCounts.keys.retainAll(nextActive)
        for (k in nextActive) {
            val line = lines.getOrNull(k) ?: continue
            if (line.words.isEmpty()) continue
            val s = line.words.count { it.startMs <= pos }
            if (sungCounts[k] != s || k !in nextPositions) {
                sungCounts[k] = s
                nextPositions[k] = pos
                changed = true
            }
        }
        if (changed) wordPositions = nextPositions
    }

    /**
     * Com a animação: quanto de cada palavra já foi cantado (0 a 1), do começo ao fim dela. Fim da
     * palavra: o dela; sem ele, o começo da próxima, o fim da linha ou 300 ms.
     */
    private fun fillsOf(line: LyricsTimeline.Line, pos: Long): FloatArray = FloatArray(line.words.size) { i ->
        val w = line.words[i]
        if (pos <= w.startMs) 0f else {
            val end = w.endMs ?: line.words.getOrNull(i + 1)?.startMs ?: line.endMs ?: (w.startMs + 300)
            if (pos >= end) 1f else (pos - w.startMs).toFloat() / maxOf(1L, end - w.startMs)
        }
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    private fun togglePlay(haptic: Boolean = true) {
        val pb = playback ?: return
        val was = pb.isPlaying()
        pb.toggle()
        playing = !was
        if (haptic) window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun seekToLine(l: LyricsTimeline.Line) {
        val start = l.startMs ?: return
        playback?.seekTo(maxOf(0L, start + offsetMs))
        update()
        settleRequest++
    }

    // ---------------------------------------------------------------- ajuste de tempo

    private fun nudge(by: Long) = setOffset(offsetMs + by)

    /** Muda o ajuste (só na tela): a linha do momento pode mudar com ele. */
    private fun setOffset(ms: Long) {
        offsetMs = ms.coerceIn(-maxOffset, maxOffset)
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
        saving = true
        Thread {
            var shifted: String? = null
            var newId: String? = null
            var error: String? = null
            try {
                // TTML com tempos que o deslocamento não lê (quadros, ticks, SMPTE): desloca a versão
                // ajeitada pelo TtmlPrep (o arquivo passa a ter os tempos em hh:mm:ss.fff)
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
                if (out == null || id == null) { toast("Not saved: $error"); return@runOnUiThread }
                updateTrackId(id)
                lyricsId = id
                rawText = out
                showLines(try { LyricsTimeline.parseText(lyricsName, out) } catch (_: Exception) { lines })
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

    // ---------------------------------------------------------------- apagar e baixar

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

    private fun findTrackForDownload(): Track? {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return null }
        // Uma busca de músicas terminando no meio troca a lista que o download está lendo
        if (ScanJob.running) { toast("Wait for the song search to finish."); return null }
        if (!prefs.getBoolean("lrcred", true) && !prefs.getBoolean("lrclib", true)) {
            toast("lrc.red and LRCLIB are both off. Turn on at least one of them in Settings."); return null
        }
        val key = (intent.getStringExtra("tree") ?: "") + "|" + audioId
        return Job.tracks.firstOrNull { it.key == key } ?: run {
            toast("Couldn't find this song. Go back, tap Rescan and try again.")
            null
        }
    }

    /**
     * Baixa a letra desta música pelo botão do topo ([Job.startReplace]): o botão vira barra de
     * progresso ondulada; ao concluir, aplica a letra nova (se houver) e abre o relatório no cartão
     * de baixo (no lugar do Lyrics timing).
     */
    private fun downloadHere() {
        val t = findTrackForDownload() ?: return
        dlTrack = t
        dockDownloading = false
        dockReport = false
        dockReportCat = null
        Job.startReplace(this, t)
        dlProgress = 0.06f
        dlWaving = true
        downloading = true
        handler.post(dlPoll)
    }

    /**
     * Baixa a letra desta música pelo cartão de baixo (quando não há letra): usa o mesmo painel de
     * progresso do dock da home; ao concluir, aplica a letra nova e troca o cartão para o relatório.
     */
    private fun downloadFromDock() {
        val t = findTrackForDownload() ?: return
        dlTrack = t
        downloading = false
        dockReport = false
        dockReportCat = null
        Job.startReplace(this, t)
        dockDownloading = true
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
                if (downloading) dlProgress = maxOf(stepOf(t.status), 0.06f)
                handler.postDelayed(this, 100)
                return
            }
            dlTrack = null
            if (downloading) {
                dlProgress = 1f
                dlWaving = false
            }
            // A barra chega ao fim, aplica a letra nova (se baixou) e abre o relatório embaixo
            handler.postDelayed({
                if (isDestroyed) return@postDelayed
                if (t.state == State.TTML || t.state == State.LRC) applyNew(t)
                downloading = false
                dockDownloading = false
                dockReportCat = null
                dockReport = true
            }, 350)
        }
    }

    /**
     * Letra nova recém-baixada aqui: troca tudo na própria tela (sem fechar a Activity), mantendo
     * a música tocando e preservando o relatório aberto até o usuário fechar.
     */
    private fun applyNew(t: Track) {
        val next = intent(this, t, follow)
        val newLyricsId = next.getStringExtra("lyrics") ?: ""
        if (newLyricsId.isEmpty()) return
        lyricsId = newLyricsId
        lyricsName = next.getStringExtra("lyricsName") ?: ""
        dirId = next.getStringExtra("dir")
        val info = loadLyrics(DocumentsContract.buildDocumentUriUsingTree(tree, audioId))
        swapping = true
        intent = next
        loaded = info
        hasFileNow = info.hasFile
        hasLyricsNow = info.text != null
        hasTiming = info.synced && !info.unreadable
        offsetMs = 0
        pendingLines = info.lines
        swapRequest++
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------------------------------------------------------------- ciclo de vida

    /** A tela está na frente; o player trocou de música com ela em segundo plano. */
    private var resumedNow = false
    private var playerChangedWhileAway = false

    override fun onResume() {
        super.onResume()
        resumedNow = true
        // Sem player (arquivo que não toca), nada muda na tela: o relógio não roda
        if (playback != null) handler.post(tick)
        if (playerChangedWhileAway) { playerChangedWhileAway = false; onPlayerChanged(NowPlaying.current) }
    }

    override fun onStart() { super.onStart(); Updater.onScreenStart(this) }

    override fun onStop() { super.onStop(); Updater.onScreenStop(this) }

    override fun onPause() {
        super.onPause()
        resumedNow = false
        handler.removeCallbacks(tick)
        // O player do app para ao sair da tela; o de outro app continua tocando
        if (!follow) playback?.let { if (it.isPlaying()) { it.pause(); playing = false } }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(dlPoll)
        handler.removeCallbacks(tick)
        playback?.release(); playback = null
        if (follow) {
            NowPlaying.removeListener(npListener)
            if (npStarted) NowPlaying.stop()
        }
    }

    // ---------------------------------------------------------------- tela

    @Composable
    private fun Screen() {
        val surfaces = LocalAppSurfaces.current
        Box(Modifier.fillMaxSize().background(surfaces.screen)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                TopBar()
                TitleBlock()
                Lyrics(Modifier.weight(1f))
            }
            Controls(Modifier.align(Alignment.BottomCenter))
        }
        if (askDelete) ConfirmDialog(
            title = "Delete lyrics?",
            text = "This deletes $lyricsName. Your music file stays. This can't be undone.",
            confirm = "Delete",
            onConfirm = { deleteLyrics() },
            onDismiss = { askDelete = false },
        )
        if (askReplace) {
            val backup = prefs.getBoolean("backup", false)
            ConfirmDialog(
                title = if (hasFileNow) "Download and replace lyrics?" else "Download lyrics?",
                text = if (hasFileNow) "This downloads the lyrics for this song again and replaces $lyricsName" +
                    (if (backup) ". The current lyrics go to the old_lyrics folder." else ". If nothing is found, the current lyrics stay.")
                else "This downloads lyrics for this song.",
                confirm = "Download",
                onConfirm = { downloadHere() },
                onDismiss = { askReplace = false },
            )
        }
        if (showTitle) AlertDialog(
            onDismissRequest = { showTitle = false },
            text = { Text(title) },
            confirmButton = { TextButton(onClick = { showTitle = false }, shapes = ButtonDefaults.shapes()) { Text("OK") } },
        )
    }

    @Composable
    private fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }, shapes = ButtonDefaults.shapes()) { Text(confirm) } },
            dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
        )
    }

    /**
     * Barra de cima: voltar (círculo tonal), Download (baixar de novo) e apagar a letra (tonal
     * vermelho). Baixando, o botão some e a caixa dele cresce até o voltar, com a barra de progresso
     * ondulada; o espaço do apagar encolhe junto (o apagar some com fade na primeira metade do
     * caminho). No fim (sem letra nova), a caixa encolhe e o botão volta perto do fim.
     *
     * Tudo sai de um valor só ([grow], 0 = botão, 1 = até o voltar), com a mola do M3 Expressive
     * limitada entre 0 e 1: a mola passa um pouco do alvo, e sem o limite a caixa passava por cima do
     * voltar e cortava o apagar (como na 4.0, que também limitava).
     */
    @Composable
    private fun TopBar() {
        val motion = MaterialTheme.motionScheme
        val colors = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val grow = animateFloatAsState(if (downloading) 1f else 0f, motion.slowSpatialSpec(), label = "download grow").value.coerceIn(0f, 1f)
        // Botão e barra trocam com fade: começando, o botão sai e a barra entra logo depois; no fim,
        // a barra sai e o botão só volta perto do fim, quando a caixa já está quase do tamanho dele
        val buttonAlpha = remember { Animatable(if (downloading) 0f else 1f) }
        val barAlpha = remember { Animatable(if (downloading) 1f else 0f) }
        val fastFx = motion.fastEffectsSpec<Float>()
        val fx = motion.defaultEffectsSpec<Float>()
        LaunchedEffect(downloading) {
            if (downloading) {
                launch { buttonAlpha.animateTo(0f, fastFx) }
                delay(80)
                barAlpha.animateTo(1f, fx)
            } else {
                launch { barAlpha.animateTo(0f, fastFx) }
                delay(260)
                buttonAlpha.animateTo(1f, fx)
            }
        }
        /** Largura do botão Download no tamanho dele (px), medida uma vez. */
        var buttonPx by remember { mutableIntStateOf(0) }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp)) {
            // Até o voltar: a linha toda menos o voltar e a folga de 8 dp
            val full = maxWidth - 48.dp - 8.dp
            val button = with(density) { buttonPx.toDp() }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { finish() }, shapes = IconButtonDefaults.shapes(shape = CircleShape), modifier = Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                }
                Spacer(Modifier.weight(1f))
                AnimatedVisibility(
                    visible = hasLyricsNow && !dockReport,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(120)),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // A caixa vai do tamanho do botão até o voltar; o botão fica encostado à direita, e a
                        // caixa cresce para a esquerda
                        Box(
                            Modifier.height(48.dp).then(if (buttonPx > 0) Modifier.width(button + (maxOf(full, button) - button) * grow) else Modifier),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            if (barAlpha.value > 0f) {
                                Surface(
                                    shape = CircleShape, color = colors.primaryContainer,
                                    modifier = Modifier.fillMaxSize().alpha(barAlpha.value).semantics { contentDescription = "Downloading lyrics" },
                                ) {
                                    Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                        val progress by animateFloatAsState(dlProgress, motion.slowSpatialSpec(), label = "download progress")
                                        LinearWavyProgressIndicator(
                                            progress = { progress.coerceIn(0f, 1f) },
                                            color = colors.primary,
                                            trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                                            amplitude = { if (dlWaving) 1f else 0f },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                            if (buttonAlpha.value > 0f) {
                                Button(
                                    // Baixando, o botão some com fade sem ficar cinza (não desativa): só ignora o toque
                                    onClick = { if (downloading) Unit else if (Job.running) toast("Wait until the download finishes, or tap Stop.") else askReplace = true },
                                    shapes = ButtonDefaults.shapes(shape = CircleShape),
                                    contentPadding = PaddingValues(start = 14.dp, end = 16.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .onSizeChanged { if (it.width > 0) buttonPx = it.width }
                                        .alpha(buttonAlpha.value)
                                        .semantics { contentDescription = if (hasFileNow) "Download and replace lyrics" else "Download lyrics" },
                                ) {
                                    Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text("Download", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
                                }
                            }
                        }
                        // Folga + apagar, num espaço que encolhe enquanto a caixa cresce (o apagar fica encostado
                        // à direita e some com fade antes de o espaço acabar)
                        if (hasFileNow) {
                            Box(Modifier.width((48.dp + 8.dp) * (1f - grow)).height(48.dp).clipToBounds(), contentAlignment = Alignment.CenterEnd) {
                                FilledTonalIconButton(
                                    onClick = { if (downloading) Unit else if (Job.running) toast("Wait until the download finishes, or tap Stop.") else askDelete = true },
                                    shapes = IconButtonDefaults.shapes(shape = CircleShape),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = colors.errorContainer, contentColor = colors.error),
                                    modifier = Modifier.requiredSize(48.dp).alpha((1f - grow * 2f).coerceIn(0f, 1f)),
                                ) { Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete lyrics") }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Capa e textos lado a lado. A capa (quadrado de cantos arredondados) fica à esquerda, alinhada
     * em cima com o título; o lado dela é a altura dos textos até a base da pill de formato como se
     * o título tivesse 2 linhas (entre 72 dp e 45% da largura). O título vai de 26 a 20 sp em até 2
     * linhas e termina em "…" se ainda não couber (segurar mostra o título inteiro).
     */
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun TitleBlock() {
        val colors = MaterialTheme.colorScheme
        val surfaces = LocalAppSurfaces.current
        val view = LocalView.current
        val width = LocalConfiguration.current.screenWidthDp.dp - 32.dp
        val side = COVER_DP.dp.coerceAtMost(maxOf(72.dp, width * 0.45f))
        val info = loaded
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
            // Capa sempre num quadrado fixo de 120 dp com cantos arredondados
            Box(Modifier.size(side).clip(RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Crossfade(cover, animationSpec = if (shown) tween(180) else snap(), label = "cover") { bmp ->
                    if (bmp != null) {
                        Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else if (coverMissing) {
                        Box(Modifier.fillMaxSize().background(surfaces.inset), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_music), contentDescription = null, tint = colors.onSurfaceVariant)
                        }
                    } else Box(Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.width(13.dp))
            Column(
                Modifier.weight(1f).heightIn(min = side),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Crossfade(title, animationSpec = if (shown) tween(180) else snap(), label = "title") { t ->
                        BasicText(
                            t,
                            style = MaterialTheme.typography.headlineMediumEmphasized.copy(
                                color = colors.onSurface, fontFamily = LocalAppFonts.current.display, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.01).em, lineHeight = 1.05.em,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = 26.sp, stepSize = 1.sp),
                            modifier = Modifier.combinedClickable(
                                interactionSource = null, indication = null,
                                onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); showTitle = true },
                                onClick = {},
                            ),
                        )
                    }
                    val album = intent.getStringExtra("album") ?: ""
                    // Artista e álbum colados ao título
                    if (album.isNotEmpty()) Text(album, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 14.sp), color = colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
                if (info?.text != null) {
                    Pills(info, Modifier.padding(top = 6.dp))
                }
            }
        }
    }

    /**
     * Formato e sincronia e, ao lado, "by app" quando a letra foi baixada por este app (desce para a
     * linha de baixo quando as duas não cabem).
     */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Pills(info: Loaded, modifier: Modifier) {
        val text = info.text ?: return
        val tones = LocalAppTones.current
        val colors = MaterialTheme.colorScheme
        val (container, content) = when {
            info.unreadable -> LocalAppSurfaces.current.inset to colors.onSurfaceVariant
            info.words -> tones.successContainer to tones.success
            info.synced -> tones.infoContainer to tones.info
            else -> tones.warningContainer to tones.warning
        }
        // Convertida do outro formato (Settings › Lyrics type): a própria etiqueta diz
        val converted = info.hasFile && if (info.isTtml) AppMark.convertedTtml(text) else AppMark.convertedLrc(text)
        val byApp = info.hasFile && if (info.isTtml) AppMark.inTtml(text) else AppMark.inLrc(text)
        val sync = info.kind + if (converted) "  ·  Converted to ${info.format}" else ""
        val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp)
        val pillHeight = with(LocalDensity.current) { pillText.lineHeight.toDp() } + 8.dp
        val playerIcon = if (follow) followed?.appIcon else null
        FlowRow(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (playerIcon != null) {
                Surface(shape = CircleShape, color = LocalAppSurfaces.current.inset, modifier = Modifier.size(pillHeight)) {
                    Image(
                        playerIcon.asImageBitmap(),
                        contentDescription = followed?.appLabel?.let { "Playing on $it" },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Surface(shape = CircleShape, color = container, modifier = Modifier.height(pillHeight).semantics { contentDescription = "${info.format}, $sync" }) {
                Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(info.format, style = pillText.copy(fontWeight = FontWeight.Bold), color = content, maxLines = 1)
                    Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 5.dp))
                    Text(sync, style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (byApp) Surface(shape = CircleShape, color = colors.primary.copy(alpha = 0.12f), modifier = Modifier.height(pillHeight).semantics { contentDescription = "Downloaded by TTML Downloader" }) {
                Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    Text("by app", style = pillText.copy(fontWeight = FontWeight.Medium), color = colors.primary, maxLines = 1)
                }
            }
        }
    }

    /**
     * A letra: uma linha por item, numa lista que rola até a linha do momento (que fica no alto,
     * 8 dp abaixo do cabeçalho), com uma mola. As linhas que já passaram somem aos poucos sob o
     * cabeçalho (borda de 28 dp com fade). Sobra espaço embaixo para a última linha subir até o
     * topo por cima dos controles.
     */
    @Composable
    private fun Lyrics(modifier: Modifier) {
        val list = rememberLazyListState()
        val density = LocalDensity.current
        val gap = with(density) { 8.dp.toPx() }
        val fadePx = with(density) { 28.dp.toPx() }
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val listAlpha = remember { Animatable(1f) }
        // A linha da tela mudou (ou o slider foi solto): a letra desliza até ela
        LaunchedEffect(scrollLine, settleRequest) {
            val idx = scrollLine
            if (idx < 0 || swapping) return@LaunchedEffect
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
            if (item != null) list.animateScrollBy(item.offset - gap, spatial)
            else list.animateScrollToItem(idx, -gap.roundToInt())
        }
        // Letra nova ([applyNew]): sai com fade, é trocada e volta já na linha do momento (sem rolar)
        LaunchedEffect(swapRequest) {
            if (swapRequest == 0) return@LaunchedEffect
            listAlpha.animateTo(0f, tween(150))
            pendingLines?.let { showLines(it) }
            pendingLines = null
            setOffset(0)
            val idx = scrollLine
            if (idx >= 0) { list.scrollToItem(idx); list.scrollBy(-gap) } else list.scrollToItem(0)
            listAlpha.animateTo(1f, tween(220))
        }
        val zoomRoom = if (animate) ((LocalConfiguration.current.screenWidthDp.dp - 48.dp) * (1f - 1f / ZOOM)) else 0.dp
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 340.dp),
            modifier = modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = listAlpha.value; compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fadePx), blendMode = BlendMode.DstIn)
                },
        ) {
            if (lines.isEmpty()) item(key = "empty") {
                Text(
                    if (rawText == null && lyricsId.isEmpty()) "No lyrics for this song." else "Couldn't read these lyrics.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(lines) { i, l -> models.getOrNull(i)?.let { LyricLine(i, l, it, zoomRoom) } }
        }
    }

    /**
     * Uma linha da letra. As que já passaram ficam na cor de destaque (mais apagada), a do momento
     * em cor normal (por palavra: as cantadas na cor de destaque) e as próximas em cinza; perto da
     * linha do momento, a cor muda com uma animação curta. Com "Animate lyrics", a linha do momento
     * cresce 5% (do lado de quem canta) e a cor corre por dentro das palavras.
     */
    @Composable
    private fun LyricLine(i: Int, l: LyricsTimeline.Line, m: LineModel, zoomRoom: androidx.compose.ui.unit.Dp) {
        val colors = MaterialTheme.colorScheme
        val now = current
        val isNow = i in activeLines
        val near = isNow || (now >= 0 && abs(i - now) <= 3) || (scrollLine >= 0 && abs(i - scrollLine) <= 3)
        val fillNow = animate && isNow && l.words.isNotEmpty()
        val upcoming = colors.onSurfaceVariant.copy(alpha = 0.55f)
        val target = when {
            isNow -> if (l.words.isEmpty()) colors.primary else if (fillNow) upcoming else colors.onSurface
            i < now -> colors.primary.copy(alpha = 0.6f)
            else -> upcoming
        }
        val base by animateColorAsState(target, if (near && !dragging) tween(180) else snap(), label = "line color")
        // Por palavra, sem a animação: as cantadas na cor de destaque, as outras em cinza
        val lineWordPos = wordPositions[i]
        val wordColor: ((Int) -> Color)? = if (isNow && !animate && l.words.isNotEmpty() && lineWordPos != null) {
            { k -> if (l.words[k].startMs <= lineWordPos) colors.primary else upcoming }
        } else null
        if (l.isGap) {
            // Trecho sem letra: marca o tempo, quase sem ocupar espaço
            Text(" ", style = TextStyle(fontSize = 4.sp), modifier = Modifier.fillMaxWidth())
            return
        }
        val zoom by animateFloatAsState(
            if (animate && isNow) ZOOM else 1f,
            if (near && !dragging) MaterialTheme.motionScheme.defaultSpatialSpec() else snap(),
            label = "zoom",
        )
        val press = remember { MutableInteractionSource() }
        val pressed by press.collectIsPressedAsState()
        val pressAlpha by animateFloatAsState(if (pressed) 0.55f else 1f, tween(if (pressed) 100 else 200), label = "press")
        val pivot = when (m.main?.side ?: LyricsTimeline.Side.LEFT) { LyricsTimeline.Side.RIGHT -> 1f; LyricsTimeline.Side.CENTER -> 0.5f; else -> 0f }
        val room = when (m.main?.side ?: LyricsTimeline.Side.LEFT) {
            LyricsTimeline.Side.LEFT -> PaddingValues(end = zoomRoom)
            LyricsTimeline.Side.RIGHT -> PaddingValues(start = zoomRoom)
            LyricsTimeline.Side.CENTER -> PaddingValues(start = zoomRoom / 2, end = zoomRoom / 2)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (l.startMs != null) Modifier.clickable(interactionSource = press, indication = null) { seekToLine(l) } else Modifier)
                .graphicsLayer { scaleX = zoom; scaleY = zoom; alpha = pressAlpha; transformOrigin = TransformOrigin(pivot, 0.5f) }
                .padding(room)
                .padding(vertical = 10.dp),
        ) {
            val style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 1.3.em)
            // A parte só é montada de novo quando a cor ou a palavra cantada muda ([wordKey])
            val wordKey = if (wordColor != null) lineWordPos else null
            m.main?.let { KaraokeText(i, it, style, base, wordColor, wordKey, if (fillNow) colors.primary else null, dim = false) }
            m.bg?.let { KaraokeText(i, it, style.copy(fontSize = 22.sp * 0.78f), base, wordColor, wordKey, if (fillNow) colors.primary else null, dim = true) }
            for (extra in m.extras) {
                Text(
                    extra.text, style = style.copy(fontSize = 22.sp * 0.7f), color = colors.onSurfaceVariant.copy(alpha = 0.85f),
                    textAlign = extra.side.align(), modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    /**
     * Uma parte da linha (vocal principal ou de fundo). Com [fill] (a animação por palavra), a parte
     * é desenhada de novo por cima na cor [fill], recortada no trecho já cantado de cada palavra: o
     * texto não é refeito a cada passo, então as letras não mudam de posição nem parecem crescer. O
     * vocal de fundo ([dim]) fica mais fraco nas duas camadas.
     */
    @Composable
    private fun KaraokeText(lineIndex: Int, part: Part, style: TextStyle, base: Color, wordColor: ((Int) -> Color)?, wordKey: Long?, fill: Color?, dim: Boolean) {
        val fade = if (dim) 0.6f else 1f
        val text = remember(part, base, wordKey) {
            buildAnnotatedString {
                append(part.text)
                if (wordColor != null) for ((k, r) in part.ranges) addStyle(SpanStyle(color = wordColor(k).let { it.copy(alpha = it.alpha * fade) }), r[0], r[1])
            }
        }
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        Text(
            text,
            style = style,
            color = base.copy(alpha = base.alpha * fade),
            textAlign = part.side.align(),
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth().then(if (fill == null) Modifier else Modifier.drawWithContent {
                drawContent()
                val tl = layout ?: return@drawWithContent
                val f = fills[lineIndex] ?: return@drawWithContent
                val n = part.text.length
                for ((k, r) in part.ranges) {
                    val frac = f.getOrNull(k) ?: continue
                    if (frac <= 0f) continue
                    val s = r[0].toFloat()
                    val e = r[0] + (r[1] - r[0]) * frac
                    val si = s.toInt().coerceIn(0, n)
                    val ei = ceil(e.toDouble()).toInt().coerceIn(0, n)
                    if (ei <= si) continue
                    val l0 = tl.getLineForOffset(si)
                    val l1 = tl.getLineForOffset(maxOf(si, ei - 1))
                    for (line in l0..l1) {
                        val left = if (line == l0) xOf(tl, line, s) else tl.getLineLeft(line)
                        val right = if (line == l1) xOf(tl, line, e) else tl.getLineRight(line)
                        if (right <= left) continue
                        clipRect(left, tl.getLineTop(line), right, tl.getLineBottom(line)) {
                            drawText(tl, color = fill.copy(alpha = fill.alpha * fade))
                        }
                    }
                }
            }),
        )
    }

    /** Posição horizontal de [pos] (com fração) na linha [line]: entre esta letra e a próxima. */
    private fun xOf(l: TextLayoutResult, line: Int, pos: Float): Float {
        val i = pos.toInt()
        val frac = pos - i
        val end = l.getLineEnd(line)
        if (i >= end) return l.getLineRight(line)
        val x0 = l.getHorizontalPosition(i, usePrimaryDirection = true)
        val x1 = if (i + 1 < end) l.getHorizontalPosition(i + 1, usePrimaryDirection = true) else l.getLineRight(line)
        return x0 + (maxOf(x1, x0) - x0) * frac
    }

    private enum class BottomSlot { NONE, TIMING, DOWNLOAD, REPORT }

    /**
     * Controles por cima da letra (ela passa por trás deles e da barra de navegação): player em cima
     * e, embaixo, ajuste de tempo (com letra sincronizada), cartão de download (sem letra) ou
     * relatório da rodada (logo após baixar); grupo do M3 Expressive com sombra.
     */
    @Composable
    private fun Controls(modifier: Modifier) {
        val surfaces = LocalAppSurfaces.current
        val colors = MaterialTheme.colorScheme
        val bottomSlot = when {
            dockReport -> BottomSlot.REPORT
            !hasLyricsNow || dockDownloading -> BottomSlot.DOWNLOAD
            hasTiming -> BottomSlot.TIMING
            else -> BottomSlot.NONE
        }
        val count = if (bottomSlot != BottomSlot.NONE) 2 else 1
        Column(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Surface(shape = groupItemShapes(0, count).shape, color = surfaces.card, shadowElevation = 6.dp) { Player() }
            if (bottomSlot != BottomSlot.NONE) {
                val cardBg by animateColorAsState(
                    targetValue = when (bottomSlot) {
                        BottomSlot.DOWNLOAD -> colors.primaryContainer
                        BottomSlot.REPORT -> surfaces.dock
                        BottomSlot.TIMING, BottomSlot.NONE -> surfaces.card
                    },
                    animationSpec = tween(180),
                    label = "bottom card bg",
                )
                Surface(shape = groupItemShapes(1, count).shape, color = cardBg, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                    AnimatedContent(
                        targetState = bottomSlot,
                        transitionSpec = {
                            (fadeIn(tween(160, delayMillis = 40)) togetherWith fadeOut(tween(90)))
                                .using(SizeTransform(clip = true) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                        },
                        contentAlignment = Alignment.TopCenter,
                        label = "bottom card switch",
                    ) { slot ->
                        when (slot) {
                            BottomSlot.TIMING -> Timing()
                            BottomSlot.DOWNLOAD -> BottomDownloadContent()
                            BottomSlot.REPORT -> BottomReportContent()
                            BottomSlot.NONE -> Spacer(Modifier.fillMaxWidth().height(0.dp))
                        }
                    }
                }
            }
        }
    }

    /** Cartão de download igual ao da home (sem lixeira e sem controles de seleção). */
    @Composable
    private fun BottomDownloadContent() {
        val colors = MaterialTheme.colorScheme
        val surfaces = LocalAppSurfaces.current
        val motion = MaterialTheme.motionScheme
        val view = LocalView.current
        val jobState by Job.state.collectAsState()
        val nf = remember { NumberFormat.getIntegerInstance() }
        val running = dockDownloading
        val stop = jobState.stop

        val mainBg by animateColorAsState(
            when {
                running && stop -> surfaces.inset
                running -> colors.errorContainer
                else -> colors.primary
            },
            motion.defaultEffectsSpec(),
            label = "preview dl bg",
        )
        val mainFg by animateColorAsState(
            when {
                running && stop -> colors.onSurfaceVariant
                running -> colors.error
                else -> colors.onPrimary
            },
            motion.defaultEffectsSpec(),
            label = "preview dl fg",
        )
        val mainIcon = when {
            running && stop -> R.drawable.ic_hourglass
            running -> R.drawable.ic_stop
            else -> R.drawable.ic_download
        }
        val mainLabel = when {
            running && stop -> "Stopping after this song…"
            running -> "Stop"
            else -> "Download lyrics"
        }

        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            AnimatedVisibility(
                visible = running,
                enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) + fadeIn(tween(140)),
                exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) + fadeOut(tween(90)),
            ) {
                ProgressPanel(jobState, nf)
            }
            Button(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (running) Job.stopNow() else downloadFromDock()
                },
                shapes = ButtonDefaults.shapes(shape = CircleShape),
                colors = ButtonDefaults.buttonColors(containerColor = mainBg, contentColor = mainFg),
                contentPadding = PaddingValues(horizontal = 18.dp),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                AnimatedContent(
                    targetState = mainIcon to mainLabel,
                    transitionSpec = { (fadeIn(tween(110)) togetherWith fadeOut(tween(70))).using(null) },
                    contentAlignment = Alignment.Center,
                    label = "preview dl label",
                ) { (icon, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    /** Relatório da rodada no mesmo formato da home; fechar devolve o botão de download no topo. */
    @Composable
    private fun BottomReportContent() {
        val jobState by Job.state.collectAsState()
        val nf = remember { NumberFormat.getIntegerInstance() }
        Box(Modifier.fillMaxWidth().padding(12.dp)) {
            RoundReportContent(
                jobState = jobState,
                reportCat = dockReportCat,
                byTags = prefs.getBoolean("byTags", false),
                covers = reportCovers,
                nf = nf,
                onSelectCat = { dockReportCat = it },
                onCloseReport = {
                    dockReport = false
                    dockReportCat = null
                },
                onOpenPreview = {
                    dockReport = false
                    dockReportCat = null
                },
                clickablePills = false,
            )
        }
    }

    /** Controles de player (anterior, tocar/pausar, próximo) à esquerda e slider arrastável + tempo à direita. */
    @Composable
    private fun Player() {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        val controller = if (follow) followed?.controller else null
        val tonalColors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
        )
        val sideShapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(14.dp), pressedShape = RoundedCornerShape(10.dp))
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (controller != null) controller.transportControls.skipToPrevious()
                    else {
                        playback?.seekTo(0L)
                        update()
                        settleRequest++
                    }
                },
                shapes = sideShapes,
                colors = tonalColors,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(painterResource(R.drawable.ic_prev), contentDescription = if (controller != null) "Previous song" else "Restart song")
            }
            Spacer(Modifier.width(6.dp))
            FilledIconToggleButton(
                checked = playing,
                onCheckedChange = { togglePlay() },
                shapes = IconButtonDefaults.toggleableShapes(shape = CircleShape, checkedShape = RoundedCornerShape(14.dp)),
                colors = IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = colors.primary, contentColor = colors.onPrimary,
                    checkedContainerColor = colors.primary, checkedContentColor = colors.onPrimary,
                ),
                modifier = Modifier.size(48.dp),
            ) {
                Crossfade(playing, animationSpec = tween(140), label = "play icon") { on ->
                    Icon(painterResource(if (on) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = if (on) "Pause" else "Play")
                }
            }
            if (controller != null) {
                Spacer(Modifier.width(6.dp))
                FilledTonalIconButton(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        controller.transportControls.skipToNext()
                    },
                    shapes = sideShapes,
                    colors = tonalColors,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_skip), contentDescription = "Next song")
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Slider(
                    value = (if (dragging) dragPos else sliderPos).toFloat(),
                    onValueChange = { v ->
                        if (!dragging) dragging = true
                        dragPos = v.toLong()
                        timeText = fmt(dragPos) + " / " + fmt(duration)
                        update()
                    },
                    onValueChangeFinished = {
                        dragging = false
                        playback?.seekTo(dragPos); update()
                        // A letra já está perto: só assenta na linha do momento
                        settleRequest++
                    },
                    valueRange = 0f..maxOf(1L, duration).toFloat(),
                    modifier = Modifier.semantics { contentDescription = "Song position" },
                )
                Text(
                    timeText,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End).padding(end = 6.dp),
                )
            }
        }
    }

    /** Ajuste de tempo: valor, salvar, e o slider centrado (até o Timing range para cada lado) com botões de 50 ms. */
    @Composable
    private fun Timing() {
        val colors = MaterialTheme.colorScheme
        val surfaces = LocalAppSurfaces.current
        val can = offsetMs != 0L && !saving
        // Salvar acende (ou apaga) em 150 ms quando o ajuste sai do zero (ou volta para ele)
        val saveAlpha by animateFloatAsState(if (can) 1f else 0.38f, tween(150), label = "save")
        val value = when {
            offsetMs > 0 -> "+$offsetMs ms"
            offsetMs < 0 -> "−${-offsetMs} ms"
            else -> "0 ms"
        }
        Column(Modifier.padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Lyrics timing", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), color = colors.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text(
                    value,
                    style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFamily = LocalAppFonts.current.numbers, fontSize = 20.sp, fontFeatureSettings = "tnum"),
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Lyrics timing, $offsetMs milliseconds" },
                )
                // Formatos que o app não sabe regravar (SRT, WebVTT, YRC, letra embutida): o ajuste vale só na tela
                if (shiftName != null) FilledTonalButton(
                    onClick = { saveTiming() },
                    enabled = can,
                    shapes = ButtonDefaults.shapes(shape = CircleShape),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                        disabledContainerColor = colors.primaryContainer,
                        disabledContentColor = colors.onPrimaryContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier.padding(end = 8.dp).height(34.dp).alpha(saveAlpha).semantics { contentDescription = "Save timing" },
                ) { Text("Save", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)) }
                else Spacer(Modifier.height(34.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tonal = IconButtonDefaults.filledTonalIconButtonColors(containerColor = surfaces.inset, contentColor = colors.onSurfaceVariant)
                FilledTonalIconButton(onClick = { nudge(-STEP) }, shapes = IconButtonDefaults.shapes(shape = CircleShape), colors = tonal, modifier = Modifier.size(40.dp)) {
                    Icon(painterResource(R.drawable.ic_remove), contentDescription = "50 ms earlier")
                }
                // Slider do M3 Expressive em passos de 50 ms: o meio é "sem ajuste"
                Slider(
                    value = offsetMs.toFloat(),
                    onValueChange = { v -> setOffset(Math.round(v / STEP) * STEP) },
                    valueRange = (-maxOffset).toFloat()..maxOffset.toFloat(),
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { contentDescription = "Lyrics timing" },
                )
                FilledTonalIconButton(onClick = { nudge(STEP) }, shapes = IconButtonDefaults.shapes(shape = CircleShape), colors = tonal, modifier = Modifier.size(40.dp)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = "50 ms later")
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }

    // ---------------------------------------------------------------- partes de uma linha

    /** Uma parte da linha: o texto, de que lado fica e onde cada palavra (pelo índice na linha) ficou nele. */
    private class Part(val text: String, val side: LyricsTimeline.Side, val ranges: Map<Int, IntArray>)

    /**
     * A linha separada em partes, montada uma vez: o vocal principal (do lado de quem canta), o de
     * fundo (à esquerda, menor e mais fraco) e a romanização e a tradução (embaixo, menores). O texto
     * é sempre o mesmo em todos os estados da linha: só as cores mudam, então a linha nunca muda de
     * tamanho. Espaço só onde o arquivo tem espaço: sílabas da mesma palavra ficam coladas.
     */
    private class LineModel(val main: Part?, val bg: Part?, val extras: List<Part>) {
        companion object {
            fun of(l: LyricsTimeline.Line): LineModel {
                fun part(idx: List<Int>, fallback: String, side: LyricsTimeline.Side): Part? {
                    if (idx.isEmpty() && fallback.isEmpty()) return null
                    if (idx.isEmpty()) return Part(fallback, side, emptyMap())
                    val sb = StringBuilder()
                    val ranges = LinkedHashMap<Int, IntArray>()
                    for ((n, k) in idx.withIndex()) {
                        val w = l.words[k]
                        val start = sb.length
                        sb.append(w.text)
                        ranges[k] = intArrayOf(start, sb.length)
                        if (w.spaceAfter && n < idx.size - 1) sb.append(' ')
                    }
                    return Part(sb.toString(), side, ranges)
                }
                val main = l.words.indices.filter { !l.words[it].background }
                val bg = l.words.indices.filter { l.words[it].background }
                return LineModel(
                    part(main, l.text, l.side),
                    part(bg, l.bgText, LyricsTimeline.Side.LEFT),
                    listOfNotNull(l.roman, l.translation).map { Part(it, l.side, emptyMap()) },
                )
            }
        }
    }

    private fun LyricsTimeline.Side.align() = when (this) {
        LyricsTimeline.Side.LEFT -> TextAlign.Start
        LyricsTimeline.Side.RIGHT -> TextAlign.End
        LyricsTimeline.Side.CENTER -> TextAlign.Center
    }

    companion object {
        /** Capa do topo: tamanho fixo (120 dp, limitado a 45% da largura em telas muito estreitas). */
        const val COVER_DP = 120
        /** Passo do slider e dos botões (ms). */
        private const val STEP = 50L
        /** Tamanho da linha do momento com "Animate lyrics" (zoom sutil). */
        private const val ZOOM = 1.05f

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
            // Título da tag já lido pelo índice do Android (com "Group using tags"): a tela não abre o arquivo para ler
            .putExtra("tagTitle", t.media?.title)
            .putExtra("mediaId", t.media?.id ?: -1L)
            .putExtra("album", t.folder)
            // Capa do álbum, para o topo da tela de letra
            .putExtra("albumKey", t.albumKey)
            .putExtra("coverId", t.coverId)
            .putExtra("follow", follow)
    }
}
