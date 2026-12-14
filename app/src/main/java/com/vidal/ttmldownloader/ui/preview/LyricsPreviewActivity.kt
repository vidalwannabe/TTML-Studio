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
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.download.PreviewWrites
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.lyrics.AppMark
import com.vidal.ttmldownloader.lyrics.KaraokeTimeline
import com.vidal.ttmldownloader.lyrics.OffsetConfirmation
import com.vidal.ttmldownloader.lyrics.LyricsFormat
import com.vidal.ttmldownloader.lyrics.LyricsShift
import com.vidal.ttmldownloader.lyrics.LyricsText
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit
import com.vidal.ttmldownloader.lyrics.LyricsVoice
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import com.vidal.ttmldownloader.ui.theme.CleanDownloadButton
import com.vidal.ttmldownloader.ui.theme.groupItemShapes
import com.vidal.ttmldownloader.ui.theme.prepareWindow
import com.vidal.ttmldownloader.ui.theme.rememberLastWhile
import com.vidal.ttmldownloader.ui.theme.toast
import com.vidal.ttmldownloader.update.Updater
import com.vidal.ttmldownloader.util.SafeWrite
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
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
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        // O Compose pode traduzir CANCEL em um último evento com pressed=false.
        if (e.actionMasked == MotionEvent.ACTION_CANCEL) selectionDrag = null
        return !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    }
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var playback: Playback? = null

    // Arquivo de letra aberto
    private lateinit var tree: Uri
    private var audioId: String = ""
    private var audioName: String = ""
    private var lyricsId: String = ""
    private var dirId: String? = null
    private var lyricsName = ""
    /** Texto da letra como está gravado (nulo se não deu para ler). */
    private var rawText: String? = null
    /** Nome usado para deslocar os tempos ao salvar (formato TTML ou LRC); nulo = este formato não salva. */
    private var shiftName by mutableStateOf<String?>(null)

    // Now playing: a tela segue o player de outro app
    private var follow = false
    private var followed by mutableStateOf<NowPlayingTrack?>(null)
    private var npStarted = false
    private var toggleGraceUntil = 0L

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
     * Animação padrão em letras sincronizadas: a linha do momento cresce um pouco (e a anterior
     * volta ao tamanho normal) e, por palavra, a cor corre por dentro de cada palavra no tempo do canto.
     */
    private var animate by mutableStateOf(false)

    // Posição e destaque
    /** Linha do momento (−1 antes da primeira; −2 = ainda não calculada). */
    private var current by mutableIntStateOf(-2)
    /** Todas as linhas ativas no instante atual (inclui sobrepostas de duetos, grupos e backing vocals). */
    private var activeLines by mutableStateOf(IntArray(0))
    private var karaoke = KaraokeTimeline(emptyList(), false)
    // A leitura fica no desenho. Os buffers são reutilizados, então a referência não indica mudança.
    private var karaokeFrame by mutableStateOf(karaoke, neverEqualPolicy())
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

    // Ajuste de tempo e editor de vozes
    private var selectionDrag by mutableStateOf<EditorSelection.Drag?>(null)
    private val draggingSelect by derivedStateOf { selectionDrag != null }
    private val editorLocked get() = editBusy || draggingSelect
    private fun selected(target: LineTarget) = selectionDrag?.contains(target) ?: (target in selectedTargets)
    private var restoringDraft = false
    private var askDiscard by mutableStateOf(false)
    private fun snapshot() = EditSnapshot(offsetMs, voiceEdits, bgVoiceEdits)
    private var offsetMs by mutableLongStateOf(0L)
    private data class OffsetRequest(val value: Long, val file: String, val edits: EditSnapshot)
    private var offsetRequest by mutableStateOf<OffsetRequest?>(null)
    private var saving by mutableStateOf(false)
    private var deleting by mutableStateOf(false)
    private var saveProgress by mutableFloatStateOf(0f)
    private var saveWaving by mutableStateOf(false)
    private var voiceEditorOpen by mutableStateOf(false)
    /** Acompanhamento automático da rolagem: true por padrão; desliga ao rolar com o dedo e volta ao tocar em Follow. */
    private var following by mutableStateOf(true)
    private var origTags by mutableStateOf<List<LyricsVoiceEdit.VoiceTag>>(emptyList())
    private var voiceEdits by mutableStateOf<Map<Int, LyricsVoiceEdit.VoiceTag>>(emptyMap())
    private var bgVoiceEdits by mutableStateOf<Map<Int, LyricsVoiceEdit.VoiceTag>>(emptyMap())
    private var undoStack by mutableStateOf<List<EditSnapshot>>(emptyList())
    private var timingDragging = false
    private var selectedTargets by mutableStateOf<Set<LineTarget>>(emptySet())
    private val hasPendingEdits get() = offsetMs != 0L || voiceEdits.isNotEmpty() || bgVoiceEdits.isNotEmpty()
    private var pendingPlayerChange: NowPlayingTrack? = null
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
    private var dlWrites: PreviewWrites? = null
    private var reloading by mutableStateOf(false)
    private val editBusy get() = saving || deleting || downloading || dockDownloading || reloading
    private var dockDownloading by mutableStateOf(false)
    private var dockReport by mutableStateOf(false)
    private var dockReportCat by mutableStateOf<String?>(null)
    private val reportCovers by lazy { CoverLoader(this, (44 * resources.displayMetrics.density).toInt()) }

    // Letra nova entrando ([applyNew]): a lista sai com fade, troca e volta
    private class PendingSwap(
        val nextIntent: Intent? = null,
        val lyricsId: String,
        val lyricsName: String,
        val dirId: String? = null,
        val loaded: Loaded,
    )
    private var swapping = false
    private var pendingSwap: PendingSwap? = null
    private var swapRequest by mutableIntStateOf(0)

    // Avisos
    private var askDelete by mutableStateOf(false)
    private var askReplace by mutableStateOf(false)
    private var askReplaceClean by mutableStateOf(false)
    /** Aviso de que a música já tem letra, com "Download and replace" desligado. */
    private var askHasLyrics by mutableStateOf(false)
    private var showTitle by mutableStateOf(false)
    private var cleanDownloadEnabled by mutableStateOf(false)

    // A tela só aparece pronta ([waitUntilReady]): título da tag lido, letra carregada e capa carregada (ou sem capa).
    // [shown]: já apareceu (só depois disso as trocas têm fade)
    private var titleReady = false
    private var coverReady = false
    private var lyricsReady by mutableStateOf(false)
    private var shown by mutableStateOf(false)

    /** Linha em que a tela fica: a do momento ou, com linhas que se cruzam, a de cima ainda cantada. */
    private var scrollLine by mutableIntStateOf(-2)

    private val tick = object : Runnable {
        override fun run() {
            if ((animate && playing && !dragging) || (!follow && !playing && !dragging)) return
            update()
            handler.postDelayed(this, 50)
        }
    }

    private fun syncTick() {
        handler.removeCallbacks(tick)
        if (resumedNow && playback != null && !(animate && playing && !dragging) && !(!follow && !playing && !dragging)) {
            handler.post(tick)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val look = Appearance.load(this)
        prepareWindow(this, look)
        tree = Uri.parse(intent.getStringExtra("tree") ?: "")
        audioId = intent.getStringExtra("audio") ?: ""
        if (!DocumentsContract.isTreeUri(tree) || audioId.isEmpty()) {
            toast("Couldn't locate this song. Reopen it from the library.")
            finish()
            return
        }
        lyricsId = intent.getStringExtra("lyrics") ?: ""
        dirId = intent.getStringExtra("dir")
        lyricsName = intent.getStringExtra("lyricsName") ?: ""
        restoringDraft = savedInstanceState?.containsKey("draftV1") == true
        follow = intent.getBooleanExtra("follow", false)
        if (follow) {
            followed = NowPlaying.current
            if (followed?.controller == null) { finish(); return }
        }
        val audio = DocumentsContract.buildDocumentUriUsingTree(tree, audioId)
        audioName = intent.getStringExtra("audioName") ?: ""
        val curAudioName = audioName
        val initLyricsId = lyricsId
        val initLyricsName = lyricsName
        val initDirId = dirId
        cleanDownloadEnabled = prefs.getBoolean("smartReplace", false)
        // Título do nome do arquivo até a tag chegar ([loadTagTitle])
        title = intent.getStringExtra("title") ?: ""
        loadCover()
        // Título da tag: com a música no índice do Android (MediaStore), ele já vem pronto; sem ele,
        // o arquivo de música é aberto para ler a tag ([loadTagTitle])
        val indexed = intent.getStringExtra("tagTitle")?.takeIf { it.isNotBlank() }
        if (indexed != null) { title = indexed; titleReady = true } else loadTagTitle(audio)

        if (follow) {
            val rp = RemotePlayback(followed!!.controller!!)
            playback = rp
            duration = rp.duration()
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    NowPlaying.state.collect { onPlayerChanged(it) }
                }
            }
        }

        // Lê a letra e prepara o MediaPlayer em segundo plano para nunca travar a thread principal
        Thread {
            val info = readLyrics(audio, initLyricsId, initLyricsName, initDirId, curAudioName)
            var mp: MediaPlayer? = null
            val localPb = if (follow) null else try {
                mp = MediaPlayer().apply {
                    setAudioAttributes(LocalPlayback.MEDIA_AUDIO_ATTRIBUTES)
                    setDataSource(this@LyricsPreviewActivity, audio)
                    prepare()
                }
                LocalPlayback(mp, this) { isPlayingNow ->
                    runOnUiThread { if (!isDestroyed) playing = isPlayingNow }
                }.also { lp ->
                    mp.setOnCompletionListener {
                        lp.onCompleted()
                        playing = false
                    }
                }
            } catch (_: Exception) {
                try { mp?.release() } catch (_: Exception) { }
                null
            }
            handler.post {
                if (isDestroyed || isFinishing) {
                    if (localPb != null) Thread { try { localPb.release() } catch (_: Exception) { } }.start()
                    return@post
                }
                showLines(info)
                restoreDraft(savedInstanceState, info)
                restoringDraft = false
                lyricsReady = true
                flushPendingPlayerChange()
                if (!info.hasFile && info.text != null) {
                    Job.tracksSnapshot().firstOrNull { it.tree == tree && it.docId == audioId }?.let { tr ->
                        if (!tr.embeddedChecked || tr.embeddedFacts == null) {
                            tr.embeddedFacts = info.embeddedFacts
                            tr.embeddedChecked = true
                            Job.notifyTrackChanged()
                        }
                    }
                }
                if (!follow) {
                    playback = localPb
                    duration = localPb?.duration() ?: 0L
                    if (localPb == null) timeText = "Can't play this file"
                }
                update()
                syncTick()
            }
        }.start()

        setContent { AppTheme(look) { Screen(); UpdateDialog() } }
        waitUntilReady()
    }

    /**
     * Segura o primeiro desenho da tela até ela estar pronta ([titleReady], [coverReady],
     * [lyricsReady]), no máximo 800 ms: a tela aparece já com o título, a capa e a letra certos.
     */
    private fun waitUntilReady() {
        val content = findViewById<android.view.View>(android.R.id.content)
        val start = SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val ready = (titleReady && coverReady && lyricsReady) || SystemClock.uptimeMillis() - start > 800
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
        if (np == null || np.key == old.key) {
            pendingPlayerChange = null
            return
        }
        // Com o app em segundo plano, nada abre: abrir a tela da música nova trazia o app para a
        // frente, por cima do player. A troca fica para quando a tela voltar ([onResume])
        if (!resumedNow) { playerChangedWhileAway = true; return }
        // Com alterações pendentes para salvar (vozes ou timing), segura a troca até salvar ou descartar
        if (hasPendingEdits || saving || restoringDraft) { pendingPlayerChange = np; return }
        pendingPlayerChange = null
        val t = NowPlaying.match(np, Job.tracksSnapshot())
        // Mesmo arquivo (ex.: o player só completou duração/álbum): atualiza a referência sem reabrir
        if (t != null && t.tree == tree && t.docId == audioId) {
            followed = np
            val nextCtrl = np.controller
            if (nextCtrl != null && nextCtrl.sessionToken != old.controller?.sessionToken) {
                val rp = RemotePlayback(nextCtrl)
                playback = rp
                duration = rp.duration()
            }
            return
        }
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

    /** Preparado integralmente em segundo plano. Só a tela usa os buffers após a entrega. */
    private class Loaded(
        val hasFile: Boolean, val text: String?, val isTtml: Boolean, val unreadable: Boolean,
        val format: String, val lines: List<LyricsTimeline.Line>, val shiftName: String?,
        val encoding: LyricsText.Encoding?,
    ) {
        val synced = lines.any { it.startMs != null }
        val words = lines.any { it.words.isNotEmpty() }
        val kind = when {
            unreadable -> "Unknown format"
            words -> "Word"
            synced -> "Line"
            else -> "Plain"
        }
        val tags = if (text != null && shiftName != null) {
            try { LyricsVoiceEdit.readTags(shiftName, text, lines) } catch (_: Exception) { emptyList() }
        } else emptyList()
        val models = lines.map { LineModel.of(it) }
        val fingerprint = if (text != null && shiftName != null)
            java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()) else null
        val selection = EditorSelection(models)
        val karaoke = KaraokeTimeline(lines, shiftName == "x.lrc")
        val embeddedFacts = if (!hasFile && text != null) TrackInfoReader.embeddedFacts(text) else null
        val converted = hasFile && text != null && if (isTtml) AppMark.convertedTtml(text) else AppMark.convertedLrc(text)
        val byApp = hasFile && text != null && if (isTtml) AppMark.inTtml(text) else AppMark.inLrc(text)
        val edited = text != null && if (isTtml) AppMark.editedTtml(text) else AppMark.editedLrc(text)
        val wordsFixed = hasFile && text != null && if (isTtml) AppMark.wordsFixedTtml(text) else AppMark.wordsFixedLrc(text)
    }

    /**
     * Lê a letra de [fileLyricsId] (o arquivo ao lado da música) ou, sem ele, a embutida no arquivo
     * de música, sem alterar o estado da Activity (seguro para rodar em thread de fundo).
     */
    private fun readLyrics(audio: Uri, fileLyricsId: String, fileLyricsName: String, fileDirId: String?, audioName: String): Loaded {
        val hasFile = fileLyricsId.isNotEmpty()
        var unreadable = false
        var parseName = fileLyricsName
        val decoded: String?
        var encoding: LyricsText.Encoding? = null
        if (hasFile) {
            val bytes = try {
                contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, fileLyricsId))?.use { it.readBytes() }
            } catch (_: Exception) { null }
            val editable = fileLyricsName.substringAfterLast('.').lowercase() in setOf("lrc", "elrc", "txt", "ttml", "xml")
            decoded = bytes?.let {
                val file = LyricsText.read(it, keepUtf8Bom = editable)
                if (editable) encoding = file.encodingForEdit(it)
                file.text
            }
            unreadable = bytes == null
        } else {
            decoded = try {
                contentResolver.openInputStream(audio)?.let { EmbeddedLyrics.read(audioName, it) }
            } catch (_: Exception) { null }
            val isEmbTtml = decoded?.let { it.contains("<tt") && it.contains("</") } == true
            parseName = when {
                decoded == null -> "embedded.txt"
                isEmbTtml -> "embedded.ttml"
                EmbeddedLyrics.looksSynced(decoded) -> "embedded.lrc"
                else -> "embedded.txt"
            }
        }
        val ext = parseName.substringAfterLast('.', "").lowercase()
        val parsed = try { if (decoded != null) LyricsTimeline.parseText(parseName, decoded) else emptyList() } catch (_: Exception) { unreadable = true; emptyList() }
        val isTtml = ext == "ttml" || ext == "xml" || (decoded != null && LyricsTimeline.looksTtml(decoded))
        val synced = parsed.any { it.startMs != null }
        // Tempos que o app não lê (TTML que não abre, LRC com tempos em outro formato): "Unknown format"
        if (!unreadable && decoded != null && hasFile) unreadable = if (isTtml) LyricsFormat.ttmlUnknown(decoded) else !synced && LyricsFormat.lrcUnknown(decoded)
        val computedShift = when {
            !hasFile || fileDirId == null || unreadable -> null
            isTtml -> "x.ttml"
            decoded == null || LyricsTimeline.looksLikeSubtitle(decoded) -> null
            ext == "lrc" || ext == "elrc" || (ext == "txt" && synced) -> "x.lrc"
            else -> null
        }
        val format = if (!hasFile) "Embedded" else when (ext) { "ttml", "xml" -> "TTML"; "lrc" -> "LRC"; else -> ext.uppercase() }
        return Loaded(hasFile, decoded, isTtml, unreadable, format, parsed, computedShift, encoding)
    }

    /** Publica uma única versão da letra. Nenhuma leitura ou análise ocorre na interface. */
    private fun showLines(info: Loaded) {
        swapping = false
        loaded = info
        rawText = info.text
        shiftName = info.shiftName
        hasFileNow = info.hasFile
        hasLyricsNow = info.text != null
        hasTiming = info.synced && !info.unreadable
        animate = hasTiming
        lines = info.lines
        origTags = info.tags
        voiceEdits = emptyMap()
        bgVoiceEdits = emptyMap()
        undoStack = emptyList()
        timingDragging = false
        selectionDrag = null
        selectedTargets = emptySet()
        models = info.models
        current = -2
        scrollLine = -2
        karaoke = info.karaoke
        activeLines = karaoke.activeLines
        karaokeFrame = karaoke
    }

    private fun effectiveTag(i: Int): LyricsVoiceEdit.VoiceTag =
        voiceEdits[i] ?: origTags.getOrNull(i) ?: LyricsVoiceEdit.VoiceTag.NONE

    private fun effectiveBgTag(i: Int): LyricsVoiceEdit.VoiceTag =
        bgVoiceEdits[i] ?: LyricsVoiceEdit.VoiceTag.BG

    /**
     * Monta todos os [LineModel] aplicando edições pendentes em memória; vocais de fundo (`bg`)
     * ficam sempre alinhados à esquerda (como antes).
     */
    private fun buildModels(): List<LineModel> {
        val original = loaded?.models.orEmpty()
        if (voiceEdits.isEmpty() && bgVoiceEdits.isEmpty()) return original
        return original.mapIndexed { i, base ->
            val tag = voiceEdits[i]
            val bgTag = bgVoiceEdits[i]
            val mainSide = when {
                tag == LyricsVoiceEdit.VoiceTag.BG -> LyricsTimeline.Side.LEFT
                tag != null -> LyricsVoice.side(tag)
                else -> base.main?.side ?: LyricsTimeline.Side.LEFT
            }
            val bgSide = when {
                bgTag != null && bgTag != LyricsVoiceEdit.VoiceTag.BG -> LyricsVoice.side(bgTag)
                else -> LyricsTimeline.Side.LEFT
            }
            if (tag == null && bgTag == null) {
                base
            } else if (tag == LyricsVoiceEdit.VoiceTag.BG) {
                if (base.main != null) {
                    // Mantém o bg embutido visível abaixo, sem sumir nem prender seleção
                    LineModel(
                        main = Part(base.main.text, LyricsTimeline.Side.LEFT, base.main.ranges),
                        bg = base.bg?.let { Part(it.text, bgSide, it.ranges) },
                        extras = base.extras.map { Part(it.text, LyricsTimeline.Side.LEFT, it.ranges) },
                        mainIsBg = true,
                    )
                } else {
                    LineModel(
                        main = null,
                        bg = base.bg?.let { Part(it.text, LyricsTimeline.Side.LEFT, it.ranges) },
                        extras = base.extras.map { Part(it.text, LyricsTimeline.Side.LEFT, it.ranges) },
                    )
                }
            } else if (tag == null) {
                val adjustedBg = base.bg?.let { Part(it.text, bgSide, it.ranges) }
                LineModel(base.main, adjustedBg, base.extras)
            } else {
                val mainPart = base.main?.let { Part(it.text, mainSide, it.ranges) }
                    ?: base.bg?.let { Part(it.text, mainSide, it.ranges) }
                val finalBg = if (base.main != null) base.bg?.let { Part(it.text, bgSide, it.ranges) } else null
                LineModel(
                    main = mainPart,
                    bg = finalBg,
                    extras = base.extras.map { Part(it.text, mainSide, it.ranges) },
                )
            }
        }
    }

    private fun toggleSelectTarget(target: LineTarget) {
        if (editorLocked || !voiceEditorOpen) return
        selectedTargets = if (target in selectedTargets) selectedTargets - target else selectedTargets + target
    }

    private fun pushUndoSnapshot() {
        undoStack = undoStack.pushEdit(snapshot())
    }

    private fun applyVoiceTag(tag: LyricsVoiceEdit.VoiceTag) {
        if (editorLocked || selectedTargets.isEmpty()) return
        val nextMain = LinkedHashMap(voiceEdits)
        val nextBg = LinkedHashMap(bgVoiceEdits)
        val isLrc = shiftName == "x.lrc"
        val firstNonGap = if (isLrc && tag == LyricsVoiceEdit.VoiceTag.BG) lines.indexOfFirst { !it.isGap } else -1
        if (isLrc && tag == LyricsVoiceEdit.VoiceTag.BG && selectedTargets.any {
                !it.bg && it.index != firstNonGap && lines[it.index].translation != null
            }) {
            toast("An LRC background vocal can't keep its own translation. Deselect translated lines first.")
            return
        }
        var blockedFirstLrcBg = false
        for (target in selectedTargets) {
            if (target.bg) {
                if (tag == LyricsVoiceEdit.VoiceTag.BG) nextBg.remove(target.index)
                else nextBg[target.index] = tag
            } else {
                if (isLrc && tag == LyricsVoiceEdit.VoiceTag.BG && target.index == firstNonGap) {
                    blockedFirstLrcBg = true
                    continue
                }
                val orig = origTags.getOrNull(target.index) ?: LyricsVoiceEdit.VoiceTag.NONE
                if (tag == orig) nextMain.remove(target.index) else nextMain[target.index] = tag
            }
        }
        if (blockedFirstLrcBg) {
            toast("The first line of an LRC can't be a background vocal")
        }
        if (nextMain == voiceEdits && nextBg == bgVoiceEdits) return
        pushUndoSnapshot()
        voiceEdits = nextMain
        bgVoiceEdits = nextBg
        models = buildModels()
        if (!hasPendingEdits) undoStack = emptyList()
        flushPendingPlayerChange()
        // Mantém a seleção ativa para o usuário poder testar outras tags sem selecionar de novo
    }

    /** Desfaz a última alteração feita no editor (uma etapa por vez), sem limpar a seleção. */
    private fun undoLastEdit() {
        if (editorLocked) return
        val prev = undoStack.lastOrNull() ?: return
        undoStack = undoStack.dropLast(1)
        timingDragging = false
        voiceEdits = prev.voiceEdits
        bgVoiceEdits = prev.bgVoiceEdits
        models = buildModels()
        if (offsetMs != prev.offsetMs) setOffset(prev.offsetMs)
        if (!hasPendingEdits) undoStack = emptyList()
        flushPendingPlayerChange()
    }

    private fun flushPendingPlayerChange() {
        if (pendingPlayerChange == null || hasPendingEdits) return
        pendingPlayerChange = null
        val np = NowPlaying.current ?: return
        onPlayerChanged(np)
    }

    private fun closeVoiceEditor() {
        voiceEditorOpen = false
        timingDragging = false
        selectionDrag = null
        selectedTargets = emptySet()
    }

    private fun handleBack(landscape: Boolean = false) {
        if (dockReportCat != null) dockReportCat = null
        else if (landscape && dockReport) closeReport()
        else if (voiceEditorOpen) closeVoiceEditor()
        else if (saving) toast("Wait for the lyrics to finish saving.")
        else if (hasPendingEdits) askDiscard = true
        else finish()
    }

    // ---------------------------------------------------------------- posição e destaque

    /** Destaca a linha e as palavras do momento (com o ajuste de tempo); a tela rola até ela. */
    private fun update() {
        if (swapping) return
        val pb = playback ?: return
        // Arrastando o slider, a letra segue a posição dele, e não a da música
        val real = if (dragging) dragPos else pb.position()
        // Ao iniciar ou saltar, o player local pode segurar a mesma posição por vários
        // frames. Mantém a cadência de desenho sem avançar a letra nem refazer os tempos.
        val waitingForAudio = playing && !follow && !dragging && real == sliderPos
        // O player de outro app pode tocar e pausar sozinho: o botão acompanha
        if (follow && SystemClock.uptimeMillis() >= toggleGraceUntil) {
            val now = pb.isPlaying()
            if (now != playing) playing = now
        }
        if (!dragging) {
            val d = pb.duration()
            var durChanged = false
            if (d > 0 && d != duration) {
                duration = d
                durChanged = true
            }
            sliderPos = real
            // O texto do tempo só muda uma vez por segundo (o tick roda a cada 25 ou 50 ms)
            val sec = real / 1000
            if (sec != lastSec || durChanged) { lastSec = sec; timeText = fmt(real) + " / " + fmt(duration) }
        }
        if (karaoke.update(real, offsetMs) || waitingForAudio) karaokeFrame = karaoke
        activeLines = karaoke.activeLines
        current = karaoke.current
        scrollLine = karaoke.scrollLine
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    private fun togglePlay(haptic: Boolean = true) {
        val pb = playback ?: return
        val was = pb.isPlaying()
        if (follow) toggleGraceUntil = SystemClock.uptimeMillis() + 600L
        pb.toggle()
        playing = if (follow) !was else pb.isPlaying()
        syncTick()
        if (haptic) window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun seekToLine(l: LyricsTimeline.Line) {
        if (draggingSelect) return
        val start = l.startMs ?: return
        playback?.seekTo(maxOf(0L, start + offsetMs))
        update()
        syncTick()
        if (!voiceEditorOpen) following = true
        if (following) settleRequest++
    }

    // ---------------------------------------------------------------- ajuste de tempo

    private fun nudge(by: Long) {
        if (editorLocked) return
        val target = (offsetMs + by).coerceIn(-maxOffset, maxOffset)
        if (target == offsetMs) return
        pushUndoSnapshot()
        setOffset(target)
        if (!hasPendingEdits) undoStack = emptyList()
        flushPendingPlayerChange()
    }

    /** Muda o ajuste (só na tela): a linha do momento pode mudar com ele. */
    private fun setOffset(ms: Long) {
        offsetMs = ms.coerceIn(-maxOffset, maxOffset)
        update()
    }

    /**
     * Grava as alterações pendentes (edição de vozes e/ou ajuste de tempo) no arquivo aberto,
     * gravando em ".part" e renomeando por cima ([SafeWrite]).
     */
    private fun saveChanges(approvedOffset: Long? = null) {
        val ms = offsetMs
        val edits = voiceEdits
        val bgEdits = bgVoiceEdits
        val text = rawText
        val dir = dirId
        val format = shiftName
        val fileName = lyricsName
        val curLyricsId = lyricsId
        val previous = loaded ?: return
        val encoding = previous.encoding
        if ((ms == 0L && edits.isEmpty() && bgEdits.isEmpty()) || editorLocked) return
        if (!hasFileNow) { toast("Can't save embedded lyrics."); return }
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        if (text == null || dir == null || format == null) { toast("Can't save these lyrics."); return }
        val appCtx = applicationContext
        val appResolver = appCtx.contentResolver
        saving = true
        saveProgress = 0.15f
        saveWaving = true
        Thread {
            var saved: Loaded? = null
            var facts: Track.Facts? = null
            var newId: String? = null
            var error: String? = null
            var request: OffsetRequest? = null
            try {
                val voicesChanged = edits.isNotEmpty() || bgEdits.isNotEmpty()
                val lrc = format == "x.lrc" && !LyricsTimeline.looksTtml(text)
                var out = if (lrc) LyricsVoiceEdit.editLrc(text, edits, bgEdits, ms, approvedOffset)
                    else LyricsVoiceEdit.apply(format, text, edits, bgEdits)
                if (voicesChanged) {
                    out = if (format == "x.ttml") AppMark.markVoicesEditedTtml(out) else AppMark.markVoicesEditedLrc(out)
                }
                if (ms != 0L) {
                    if (!lrc) out = LyricsShift.shiftTtml(out, ms)
                    out = if (format == "x.ttml") AppMark.markTimingEditedTtml(out) else AppMark.markTimingEditedLrc(out)
                }
                // Reabre em memória antes de substituir o original, fora da thread da interface.
                if (!lrc) LyricsVoiceEdit.validateTtml(out)
                val parsed = LyricsTimeline.parseText(fileName, out)
                check(previous.lines.isEmpty() || parsed.isNotEmpty()) { "The edited lyrics could not be read." }
                val prepared = Loaded(true, out, previous.isTtml, false, previous.format, parsed, format, encoding)
                facts = if (previous.isTtml) TrackInfoReader.ttmlFacts(out)
                    else TrackInfoReader.lrcFacts(out, fileName, LyricsTimeline.syncOf(parsed))
                handler.post { if (!isDestroyed) saveProgress = 0.55f }
                val bytes = checkNotNull(encoding) {
                    "Could not preserve the original character encoding."
                }.encode(out)
                // A edição pode ter ficado aberta enquanto outro aplicativo alterava o arquivo.
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, curLyricsId)
                val original = appResolver.openInputStream(uri)?.use { it.readBytes() }
                check(original != null && encoding.matches(text, original)) {
                    "The original file changed or can't be verified. Reopen the lyrics before saving."
                }
                newId = SafeWrite.write(appResolver, tree, dir, fileName, bytes, curLyricsId)
                saved = prepared
            } catch (e: OffsetConfirmation) {
                request = OffsetRequest(e.value, curLyricsId, EditSnapshot(ms, edits, bgEdits))
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            handler.post {
                val info = saved
                val id = newId
                val savedFacts = facts
                if (info == null || id == null || savedFacts == null) {
                    saving = false
                    saveWaving = false
                    if (request != null) {
                        if (!isDestroyed && lyricsId == curLyricsId) offsetRequest = request
                    } else appCtx.toast("Not saved: $error")
                    return@post
                }
                // Atualiza a lista mesmo se o usuário já tiver voltado para a home
                updateTrackId(id, fileName, savedFacts)
                appCtx.toast(if (edits.isNotEmpty() || bgEdits.isNotEmpty()) "Lyrics saved" else "Timing saved")
                if (isDestroyed || isFinishing || loaded !== previous || lyricsId != curLyricsId) {
                    saving = false
                    saveWaving = false
                    return@post
                }
                saveProgress = 1f
                saveWaving = false
                lyricsId = id
                intent.putExtra("lyrics", id)
                showLines(info)
                // Atualiza destaque imediatamente no mesmo frame para evitar flick (linhas piscando cinza)
                offsetMs = 0L
                update()
                handler.postDelayed({
                    if (isDestroyed) return@postDelayed
                    saving = false
                    flushPendingPlayerChange()
                }, 300)
            }
        }.start()
    }

    /** O arquivo pode ganhar outro id ao ser renomeado: atualiza a música e os fatos da letra na lista. */
    private fun updateTrackId(id: String, fileName: String, facts: Track.Facts) {
        val t = Job.tracksSnapshot().firstOrNull { it.tree == tree && it.docId == audioId } ?: return
        if (fileName == t.ttmlFile) {
            if (t.ttmlId != id) { val n = t.ttmlName; t.ttmlId = id; t.ttmlName = n }
            t.ttmlFacts = facts
        } else if (fileName == t.lrcFile) {
            if (t.lrcId != id) { val n = t.lrcName; t.lrcId = id; t.lrcName = n }
            t.lrcFacts = facts
        }
        Job.notifyTrackChanged()
    }

    // ---------------------------------------------------------------- apagar e baixar

    private fun deleteLyrics() {
        if (editorLocked || !hasFileNow) return
        deleting = true
        val appCtx = applicationContext
        val deletedId = lyricsId
        val key = "$tree|$audioId"
        val curAudioName = audioName
        val audioUri = DocumentsContract.buildDocumentUriUsingTree(tree, audioId)
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, deletedId)
        Thread {
            val ok = try { DocumentsContract.deleteDocument(appCtx.contentResolver, uri) } catch (_: Exception) { false }
            if (!ok) {
                runOnUiThread {
                    deleting = false
                    if (!isDestroyed) toast("Couldn't delete these lyrics.")
                }
                return@Thread
            }
            // A música na lista esquece o arquivo apagado na hora (mesmo se a tela fechar antes de concluir)
            val tr = Job.tracksSnapshot().firstOrNull { it.key == key }
            tr?.let { t ->
                if (t.ttmlId == deletedId) { t.ttmlId = null; t.ttmlFacts = null }
                else if (t.lrcId == deletedId) { t.lrcId = null; t.lrcFacts = null }
            }
            Job.needsRescan = true
            Job.notifyTrackChanged()
            val remId = tr?.ttmlId ?: tr?.lrcId ?: ""
            val remName = when {
                remId.isEmpty() -> ""
                remId == tr?.ttmlId -> tr.ttmlFile
                remId == tr?.lrcId -> tr.lrcFile
                else -> ""
            }
            val remDir = if (remId.isNotEmpty()) tr?.dirId else null
            val fallback = if (remId.isNotEmpty()) {
                readLyrics(audioUri, remId, remName, remDir, curAudioName)
            } else {
                readLyrics(audioUri, "", "", null, curAudioName)
            }
            val nextIntent = if (tr != null && remId.isNotEmpty()) intent(appCtx, tr, follow, remId, remName) else null
            runOnUiThread {
                if (isDestroyed) {
                    deleting = false
                    return@runOnUiThread
                }
                appCtx.toast("Lyrics deleted")
                dockReport = false
                dockReportCat = null
                swapping = true
                pendingSwap = PendingSwap(
                    nextIntent = nextIntent,
                    lyricsId = remId,
                    lyricsName = remName,
                    dirId = remDir,
                    loaded = fallback,
                )
                swapRequest++
            }
        }.start()
    }

    private fun findTrackForDownload(): Track? {
        if (editBusy || hasPendingEdits || !lyricsReady || voiceEditorOpen) return null
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return null }
        // Uma busca de músicas terminando no meio troca a lista que o download está lendo
        if (ScanJob.running) { toast("Wait for the song search to finish."); return null }
        if (!prefs.getBoolean("lrcred", true) && !prefs.getBoolean("zarz", true) && !prefs.getBoolean("lrclib", true)) {
            toast("All lyrics sources are off. Turn on at least one of them in Settings."); return null
        }
        val key = "$tree|$audioId"
        return Job.tracksSnapshot().firstOrNull { it.key == key } ?: run {
            toast("Couldn't find this song. Go back, tap Rescan and try again.")
            null
        }
    }

    /**
     * Baixa a letra desta música pelo botão do topo ([Job.startReplace]): o botão vira barra de
     * progresso ondulada; ao concluir, aplica a letra nova (se houver) e abre o relatório no cartão
     * de baixo (no lugar do Lyrics timing).
     */
    private fun downloadHere(clean: Boolean = false) {
        val t = findTrackForDownload() ?: return
        dlTrack = t
        dockDownloading = false
        dockReport = false
        dockReportCat = null
        dlWrites = Job.startReplace(this, t, clean = clean)
        dlProgress = 0.06f
        dlWaving = true
        downloading = true
        handler.post(dlPoll)
    }

    /**
     * Baixa a letra desta música pelo cartão de baixo (quando não há letra): usa o mesmo painel de
     * progresso do dock da home; ao concluir, aplica a letra nova e troca o cartão para o relatório.
     */
    private fun downloadFromDock(clean: Boolean = false) {
        val t = findTrackForDownload() ?: return
        dlTrack = t
        downloading = false
        dockReport = false
        dockReportCat = null
        dlWrites = Job.startReplace(this, t, clean = clean)
        dockDownloading = true
        handler.post(dlPoll)
    }

    /** Etapa do download pelo texto de estado da música: a barra anda até ela. */
    private fun stepOf(status: String): Float = when {
        status.contains("LRCLIB") -> 0.75f
        status.contains("Apple Music") -> 0.55f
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
            val file = dlWrites?.forPreview(lyricsId)
            dlWrites = null
            dlTrack = null
            if (downloading) {
                dlProgress = 1f
                dlWaving = false
            }
            // A barra chega ao fim, aplica a letra nova (se baixou) e abre o relatório embaixo
            handler.postDelayed({
                if (isDestroyed) return@postDelayed
                val wasTopDownload = downloading
                if (file != null && !isFinishing) applyNew(t, file)
                dockDownloading = false
                dockReportCat = null
                dockReport = true
                if (wasTopDownload) {
                    // Espera o fadeOut do TopBar (120 ms) antes de soltar downloading, evitando encolher a barra enquanto some
                    handler.postDelayed({ if (!isDestroyed) downloading = false }, 150)
                } else {
                    downloading = false
                }
            }, 350)
        }
    }

    /**
     * Letra nova recém-baixada aqui: lê o arquivo em segundo plano (com retentativa curta caso o
     * SAF ainda esteja concluindo a renomeação) e troca tudo atomicamente na própria tela sem
     * fechar a Activity nem apagar a letra atual se a releitura falhar.
     */
    private fun applyNew(t: Track, file: PreviewWrites.File) {
        val previous = loaded
        val newLyricsId = file.id
        val newLyricsName = file.name
        reloading = true
        val newDirId = t.dirId
        val audioName = t.name
        val audio = DocumentsContract.buildDocumentUriUsingTree(tree, audioId)
        Thread {
            var info = readLyrics(audio, newLyricsId, newLyricsName, newDirId, audioName)
            var attempt = 0
            while (info.hasFile && info.text == null && attempt < 2) {
                attempt++
                try { Thread.sleep(150L * attempt) } catch (_: InterruptedException) { break }
                info = readLyrics(audio, newLyricsId, newLyricsName, newDirId, audioName)
            }
            val finalInfo = info
            handler.post {
                if (isDestroyed || isFinishing) return@post
                if (loaded !== previous || hasPendingEdits || t.docId != audioId || t.tree != tree) {
                    reloading = false
                    return@post
                }
                if (finalInfo.text == null || (finalInfo.unreadable && hasLyricsNow)) {
                    reloading = false
                    // A prévia antiga continua visível, mas não pode sobrescrever o download.
                    shiftName = null
                    hasFileNow = false
                    toast("Couldn't reload the new lyrics.")
                    return@post
                }
                swapping = true
                pendingSwap = PendingSwap(
                    intent(this@LyricsPreviewActivity, t, follow, newLyricsId, newLyricsName),
                    newLyricsId, newLyricsName, newDirId, finalInfo,
                )
                swapRequest++
            }
        }.start()
    }

    // ---------------------------------------------------------------- ciclo de vida

    /** O player pode trocar de música enquanto o editor estiver em segundo plano. */
    private var resumedNow = false
    private var playerChangedWhileAway = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!hasPendingEdits && !voiceEditorOpen) return
        val fingerprint = loaded?.fingerprint ?: return
        val draft = EditorDraft(snapshot(), undoStack, selectedTargets).encode() ?: return
        outState.putString("draftId", lyricsId)
        outState.putByteArray("draftSource", fingerprint)
        outState.putBoolean("editorOpen", voiceEditorOpen)
        outState.putIntArray("draftV1", draft)
    }

    private fun restoreDraft(state: Bundle?, info: Loaded) {
        val data = state?.getIntArray("draftV1") ?: return
        if (lyricsId != state.getString("draftId") || info.fingerprint == null ||
            !info.fingerprint.contentEquals(state.getByteArray("draftSource"))) {
            toast("The lyrics changed. Previous edits weren't applied.")
            return
        }
        val draft = EditorDraft.decode(data, info.selection) ?: return
        voiceEditorOpen = state.getBoolean("editorOpen")
        selectedTargets = draft.selected
        undoStack = draft.history
        offsetMs = draft.current.offsetMs
        voiceEdits = draft.current.voiceEdits
        bgVoiceEdits = draft.current.bgVoiceEdits
        models = buildModels()
    }

    override fun onResume() {
        super.onResume()
        resumedNow = true
        cleanDownloadEnabled = prefs.getBoolean("smartReplace", false)
        // Sem player (arquivo que não toca), nada muda na tela: o relógio não roda
        syncTick()
        if (follow) {
            val cur = NowPlaying.current
            if (playerChangedWhileAway || (cur != null && cur.key != followed?.key)) {
                playerChangedWhileAway = false
                onPlayerChanged(cur)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Updater.onScreenStart(this)
        if (follow) {
            npStarted = NowPlaying.start(this)
        }
    }

    override fun onStop() {
        super.onStop()
        Updater.onScreenStop(this)
        if (follow && npStarted) {
            npStarted = false
            NowPlaying.stop()
        }
    }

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
        val pb = playback
        playback = null
        if (pb != null) Thread { try { pb.release() } catch (_: Exception) { } }.start()
        if (follow && npStarted) {
            npStarted = false
            NowPlaying.stop()
        }
    }

    // ---------------------------------------------------------------- tela

    @Composable
    private fun Screen() {
        val surfaces = LocalAppSurfaces.current
        // Preenchimento por palavra sincronizado no VSync da tela (60/120 Hz) enquanto toca
        LaunchedEffect(animate, playing, dragging, follow) {
            syncTick()
            if (animate && playing && !dragging) {
                while (isActive) {
                    withFrameNanos { update() }
                }
            }
        }
        val editProgress = animateFloatAsState(
            targetValue = if (voiceEditorOpen) 1f else 0f,
            animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
            label = "voice editor progress",
        )
        val p = editProgress.value.coerceIn(0f, 1f)
        val config = LocalConfiguration.current
        val landscape = config.screenWidthDp > config.screenHeightDp
        BackHandler(enabled = dockReportCat != null || (landscape && dockReport) || voiceEditorOpen || hasPendingEdits || saving) {
            handleBack(landscape)
        }
        if (askDiscard) ConfirmDialog(
            title = "Discard changes?",
            text = "Your voice and timing changes haven't been saved.",
            confirm = "Discard",
            onConfirm = { finish() },
            onDismiss = { askDiscard = false },
        )
        // Preserve a mesma lista, inclusive durante a troca de letra e a rotação.
        val controlsRootTop = remember(landscape) { mutableFloatStateOf(0f) }
        val insets = if (landscape) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier
        BoxWithConstraints(Modifier.fillMaxSize().background(surfaces.screen).then(insets)) {
            val panel = if (landscape) maxWidth / 2 else 0.dp
            val left = if (landscape) Modifier.padding(end = panel) else Modifier.statusBarsPadding()
            Column(Modifier.fillMaxSize().then(left)) {
                if (landscape) {
                    if (bottomSlot.showsSong) {
                        LandscapeTitle(p, editing = true, panel, this@BoxWithConstraints.maxHeight * 0.58f)
                    }
                } else {
                    TopBar()
                    TitleBlock(p)
                }
                Lyrics(
                    Modifier.weight(1f), editProgress, controlsRootTop,
                    width = this@BoxWithConstraints.maxWidth - panel,
                    landscapeHeight = if (landscape) this@BoxWithConstraints.maxHeight else null,
                )
            }
            if (landscape) {
                LandscapePanel(Modifier.align(Alignment.CenterEnd).width(panel).fillMaxHeight(), p)
            } else {
                Controls(Modifier.align(Alignment.BottomCenter), p) { controlsRootTop.floatValue = it }
            }
        }
        offsetRequest?.let { request ->
            ConfirmDialog(
                title = "Add a timing offset?",
                text = "This adjustment would give separate lines the same timestamp. " +
                    "Adding [offset:+${request.value}] keeps them separate. " +
                    "Players that ignore this tag will play the original timing.",
                confirm = "Add and save",
                onConfirm = {
                    if (lyricsId == request.file && request.edits == EditSnapshot(offsetMs, voiceEdits, bgVoiceEdits))
                        saveChanges(request.value)
                },
                onDismiss = { offsetRequest = null },
            )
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
            val clean = askReplaceClean
            val fmt = if (prefs.getBoolean("apple", false)) "Apple Music format" else "standard TTML"
            ConfirmDialog(
                title = when {
                    clean -> "Clean download lyrics?"
                    hasFileNow -> "Download and replace lyrics?"
                    else -> "Download lyrics?"
                },
                text = when {
                    clean && hasFileNow -> "This downloads fresh lyrics straight from the source, replaces the current file, and converts them to $fmt if needed." +
                        (if (backup) " Replaced lyrics go to the old_lyrics folder." else " If nothing is found, the current lyrics stay.")
                    clean -> "This downloads fresh lyrics straight from the source and converts them to $fmt if needed."
                    hasFileNow -> "This downloads new lyrics and replaces the current file if sync and voices aren't worse, keeping or adding voices, translations, and uncensored words, and converts them to $fmt if needed." +
                        (if (backup) " Replaced lyrics go to the old_lyrics folder." else " If nothing is found, the current lyrics stay.")
                    else -> "This downloads lyrics for this song and fixes censored words using LRCLIB when available."
                },
                confirm = if (clean) "Clean download" else "Download",
                onConfirm = { downloadHere(clean = clean) },
                onDismiss = { askReplace = false; askReplaceClean = false },
            )
        }
        if (askHasLyrics) AlertDialog(
            onDismissRequest = { askHasLyrics = false },
            title = { Text("This song already has lyrics") },
            text = { Text("To replace it with new lyrics, turn on “Download and replace” in Settings.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        askHasLyrics = false
                        startActivity(
                            Intent(this@LyricsPreviewActivity, com.vidal.ttmldownloader.ui.settings.SettingsActivity::class.java)
                                .putExtra(com.vidal.ttmldownloader.ui.settings.SettingsActivity.EXTRA_DOWNLOADS_END, true),
                        )
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { askHasLyrics = false }, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
        )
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
    private fun TopBar(landscape: Boolean = false) {
        val motion = MaterialTheme.motionScheme
        val colors = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val working = downloading || saving
        val workProgress = if (downloading) dlProgress else saveProgress
        val workWaving = if (downloading) dlWaving else saveWaving
        val grow = animateFloatAsState(if (working) 1f else 0f, motion.slowSpatialSpec(), label = "top progress grow").value.coerceIn(0f, 1f)
        // Botão e barra trocam com fade: começando, o botão sai e a barra entra logo depois; no fim,
        // a barra sai e o botão só volta perto do fim, quando a caixa já está quase do tamanho dele
        val buttonAlpha = remember { Animatable(if (working) 0f else 1f) }
        val barAlpha = remember { Animatable(if (working) 1f else 0f) }
        val fastFx = motion.fastEffectsSpec<Float>()
        val fx = motion.defaultEffectsSpec<Float>()
        LaunchedEffect(working) {
            if (working) {
                launch { buttonAlpha.animateTo(0f, fastFx) }
                delay(80)
                barAlpha.animateTo(1f, fx)
            } else {
                launch { barAlpha.animateTo(0f, fastFx) }
                delay(260)
                buttonAlpha.animateTo(1f, fx)
            }
        }
        /** Larguras medidas separadamente para Download e Save (evita salto horizontal ao encolher a barra ondulada). */
        var dlBtnPx by remember { mutableIntStateOf(0) }
        var saveBtnPx by remember { mutableIntStateOf(0) }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, top = if (landscape) 6.dp else 14.dp, end = 16.dp, bottom = if (landscape) 0.dp else 6.dp)) {
            // Até o voltar: a linha toda menos o voltar e a folga de 8 dp
            val full = maxWidth - 48.dp - 8.dp
            val showSave = hasPendingEdits && shiftName != null
            val cleanWidth = if (cleanDownloadEnabled && !showSave) 50.dp else 0.dp
            val deleteWidth = if (hasFileNow) 56.dp else 0.dp
            val label = with(density) { (if (showSave) 44.sp else 78.sp).toDp() }
            val iconOnly = landscape && full < deleteWidth + cleanWidth + 60.dp + label
            val targetPx = if (showSave) saveBtnPx else dlBtnPx
            val fallback = if (showSave) 96.dp else if (cleanDownloadEnabled) 174.dp else 124.dp
            val button = if (targetPx > 0) with(density) { targetPx.toDp() } else fallback
            val scroll = if (landscape && maxWidth < 104.dp + cleanWidth + deleteWidth)
                Modifier.horizontalScroll(rememberScrollState()) else Modifier
            Row(Modifier.fillMaxWidth().then(scroll), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { handleBack(landscape) }, shapes = IconButtonDefaults.shapes(shape = CircleShape), modifier = Modifier.size(48.dp)) {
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
                        // caixa cresce para a esquerda. No editor sem edições, Download (+ Smart) some com escala+fade.
                        val showPrimary = working || showSave || !voiceEditorOpen
                        val primaryVis by animateFloatAsState(
                            if (showPrimary) 1f else 0f,
                            spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                            label = "top primary vis",
                        )
                        val pVis = primaryVis.coerceIn(0f, 1f)
                        val delGap = 8.dp * pVis
                        if (pVis > 0.01f) {
                            Box(
                                Modifier
                                    .height(48.dp)
                                    .then(if (grow > 0f) Modifier.width(button + (maxOf(full, button) - button) * grow) else Modifier)
                                    .graphicsLayer {
                                        alpha = pVis
                                        scaleX = 0.85f + 0.15f * pVis
                                        scaleY = 0.85f + 0.15f * pVis
                                        transformOrigin = TransformOrigin(1f, 0.5f)
                                    },
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                if (barAlpha.value > 0f) {
                                    Surface(
                                        shape = CircleShape, color = colors.primaryContainer,
                                        modifier = Modifier.fillMaxSize().alpha(barAlpha.value).semantics {
                                            contentDescription = if (saving) "Saving lyrics" else "Downloading lyrics"
                                        },
                                    ) {
                                        Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                            val progress by animateFloatAsState(workProgress, motion.slowSpatialSpec(), label = "top progress")
                                            LinearWavyProgressIndicator(
                                                progress = { progress.coerceIn(0f, 1f) },
                                                color = colors.primary,
                                                trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                                                amplitude = { if (workWaving) 1f else 0f },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                                if (buttonAlpha.value > 0f) {
                                    val showCleanTop = cleanDownloadEnabled && !showSave && !working
                                    val topTrailingRadius by animateDpAsState(if (showCleanTop) 8.dp else 24.dp, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "top dl trailing radius")
                                    val leadingConnected = ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .onSizeChanged {
                                                if (it.width > 0 && grow == 0f && buttonAlpha.value > 0.9f) {
                                                    if (showSave) saveBtnPx = it.width else dlBtnPx = it.width
                                                }
                                            }
                                            .alpha(buttonAlpha.value),
                                    ) {
                                        Button(
                                            // Baixando ou salvando, o botão some com fade sem ficar cinza (não desativa): só ignora o toque
                                            onClick = {
                                                if (editorLocked || !showPrimary) Unit
                                                else if (showSave) saveChanges()
                                                else if (Job.running) toast("Wait until the download finishes, or tap Stop.")
                                                else if (hasFileNow && !prefs.getBoolean("force", false)) askHasLyrics = true
                                                else { askReplaceClean = false; askReplace = true }
                                            },
                                            shapes = ButtonDefaults.shapes(
                                                shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = topTrailingRadius, bottomEnd = topTrailingRadius),
                                                pressedShape = leadingConnected.pressedShape,
                                            ),
                                            contentPadding = if (iconOnly) PaddingValues(0.dp) else PaddingValues(start = 14.dp, end = 16.dp),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .then(if (iconOnly) Modifier.width(48.dp) else Modifier)
                                                .semantics {
                                                    contentDescription = if (showSave) "Save lyrics changes"
                                                    else if (hasFileNow) "Download and replace lyrics"
                                                    else "Download lyrics"
                                                },
                                        ) {
                                            AnimatedContent(
                                                targetState = showSave,
                                                transitionSpec = {
                                                    (fadeIn(tween(140, delayMillis = 60)) togetherWith fadeOut(tween(70)))
                                                        .using(SizeTransform(clip = false) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                                                },
                                                contentAlignment = Alignment.Center,
                                                label = "top action",
                                            ) { save ->
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        painterResource(if (save) R.drawable.ic_check else R.drawable.ic_download),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                    if (!iconOnly) {
                                                        Spacer(Modifier.width(10.dp))
                                                        Text(if (save) "Save" else "Download", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), maxLines = 1)
                                                    }
                                                }
                                            }
                                        }
                                        AnimatedVisibility(
                                            visible = showCleanTop,
                                            enter = expandHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Start, clip = true) + fadeIn(tween(140)),
                                            exit = shrinkHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Start, clip = true) + fadeOut(tween(90)),
                                        ) {
                                            Row {
                                                Spacer(Modifier.width(2.dp))
                                                CleanDownloadButton(
                                                    onClick = {
                                                        if (editorLocked || !showPrimary) Unit
                                                        else if (Job.running) toast("Wait until the download finishes, or tap Stop.")
                                                        else { askReplaceClean = true; askReplace = true }
                                                    },
                                                    height = 48.dp,
                                                    width = 48.dp,
                                                    iconSize = 20.dp,
                                                    contentDescription = "Clean download lyrics",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // Folga + apagar, num espaço que encolhe enquanto a caixa cresce (o apagar fica encostado
                        // à direita e some com fade antes de o espaço acabar)
                        AnimatedVisibility(
                            visible = hasFileNow,
                            enter = expandHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.End, clip = true) + fadeIn(tween(160)),
                            exit = shrinkHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.End, clip = true) + fadeOut(tween(100)),
                        ) {
                            Box(Modifier.width((48.dp + delGap) * (1f - grow)).height(48.dp).clipToBounds(), contentAlignment = Alignment.CenterEnd) {
                                FilledTonalIconButton(
                                    onClick = { if (editorLocked) Unit else if (Job.running) toast("Wait until the download finishes, or tap Stop.") else askDelete = true },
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

    // Cada coluna revela seu cabeçalho na mesma mola que move as etiquetas e o cartão de edição.
    @Composable
    private fun LandscapeTitle(progress: Float, editing: Boolean, width: Dp, available: Dp = Dp.Infinity, compact: Boolean = true) {
        val fraction = if (editing) progress else 1f - progress
        if (fraction <= 0f) return
        val scroll = if (editing) Modifier.heightIn(max = available).verticalScroll(rememberScrollState()) else Modifier
        Box(Modifier.fillMaxWidth().revealHeight(fraction, if (editing) 1f else -1f).then(scroll)) {
            TitleBlock(if (compact) 1f else 0f, width)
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
    private fun TitleBlock(editProgress: Float, panelWidth: Dp? = null) {
        val colors = MaterialTheme.colorScheme
        val surfaces = LocalAppSurfaces.current
        val view = LocalView.current
        val width = (panelWidth ?: LocalConfiguration.current.screenWidthDp.dp) - 32.dp
        val fullSide = COVER_DP.dp.coerceAtMost(maxOf(72.dp, width * 0.45f))
        val compactSide = (if (panelWidth == null) 78.dp else minOf(78.dp, width * 0.28f)).coerceAtMost(fullSide)
        val side = lerp(fullSide, compactSide, editProgress)
        val corner = lerp(16.dp, 12.dp, editProgress)
        val info = loaded
        val compactText = editProgress > 0.15f || (panelWidth == null && voiceEditorOpen)
        val titleMaxSp = (26f - 4f * editProgress).sp
        val album = intent.getStringExtra("album") ?: ""
        PreviewHeader(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = lerp(6.dp, 2.dp, editProgress), end = 16.dp, bottom = 10.dp),
            cover = {
                Box(Modifier.size(side).clip(RoundedCornerShape(corner)), contentAlignment = Alignment.Center) {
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
            },
            title = {
                Crossfade(title, animationSpec = if (shown) tween(180) else snap(), label = "title") { t ->
                    BasicText(
                        t,
                        style = MaterialTheme.typography.headlineMediumEmphasized.copy(
                            color = colors.onSurface,
                            fontFamily = LocalAppFonts.current.display,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.01).em,
                            lineHeight = 1.05.em,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        maxLines = if (compactText) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = titleMaxSp, stepSize = 0.5.sp),
                        modifier = Modifier.combinedClickable(
                            interactionSource = null, indication = null,
                            onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); showTitle = true },
                            onClick = {},
                        ),
                    )
                }
            },
            album = {
                if (album.isNotEmpty()) Text(
                    album,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    color = colors.onSurfaceVariant,
                    maxLines = if (compactText) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            pills = { if (info?.text != null) Pills(info) },
        )
    }

    /**
     * Formato e sincronia e, ao lado, "by app" quando a letra foi baixada por este app (desce para a
     * linha de baixo quando as duas não cabem).
     */
    @Composable
    private fun Pills(info: Loaded) {
        if (info.text == null) return
        val tones = LocalAppTones.current
        val colors = MaterialTheme.colorScheme
        val (container, content) = when {
            info.unreadable -> LocalAppSurfaces.current.inset to colors.onSurfaceVariant
            info.words -> tones.successContainer to tones.success
            info.synced -> tones.infoContainer to tones.info
            else -> tones.warningContainer to tones.warning
        }
        // Convertida do outro formato (Settings › Lyrics type): a própria etiqueta diz
        val converted = info.converted
        val byApp = info.byApp
        val edited = info.edited
        val wordsFixed = info.wordsFixed
        val sync = info.kind + if (converted) "  ·  Converted to ${info.format}" else ""
        val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp)
        val pillHeight = with(LocalDensity.current) { pillText.lineHeight.toDp() } + 8.dp
        val playerIcon = if (follow) followed?.appIcon else null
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
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(info.format, style = pillText.copy(fontWeight = FontWeight.Bold), color = content, maxLines = 1)
                Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 3.dp))
                Text(sync, style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (byApp) Surface(shape = CircleShape, color = colors.primary.copy(alpha = 0.12f), modifier = Modifier.height(pillHeight).semantics { contentDescription = "Downloaded by TTML Studio" }) {
            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text("by app", style = pillText.copy(fontWeight = FontWeight.Medium), color = colors.primary, maxLines = 1)
            }
        }
        if (edited) Surface(
            shape = CircleShape,
            color = colors.primary.copy(alpha = 0.12f),
            modifier = Modifier.size(pillHeight).semantics { contentDescription = "Lyrics edited" },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_edit), contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
            }
        }
        if (wordsFixed) Surface(shape = CircleShape, color = tones.purpleContainer, modifier = Modifier.height(pillHeight).semantics { contentDescription = "Censored words fixed" }) {
            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text("Uncensored", style = pillText.copy(fontWeight = FontWeight.Medium), color = tones.purple, maxLines = 1)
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
    private fun Lyrics(
        modifier: Modifier,
        editProgress: State<Float>,
        controlsRootTop: State<Float>,
        width: Dp,
        landscapeHeight: Dp?,
    ) {
        val list = rememberLazyListState()
        val density = LocalDensity.current
        val view = LocalView.current
        val gap = with(density) { 8.dp.toPx() }
        val fadePx = with(density) { 28.dp.toPx() }
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val listAlpha = remember { Animatable(1f) }
        // Reutiliza as coordenadas enquanto o item está na lista.
        val order = loaded?.selection
        val targetBounds = remember(order) { HashMap<LineTarget, VerticalBounds>() }
        val scope = rememberCoroutineScope()
        var listRootTop by remember { mutableFloatStateOf(0f) }
        var listHeight by remember { mutableFloatStateOf(0f) }
        val curControlsTop by controlsRootTop
        val editLocked by rememberUpdatedState(editBusy)

        // Detecta rolagem manual do usuário (ignora rolagem automática da letra) para desligar Follow
        val userScrollDetector = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && abs(available.y) > 0.5f && following) {
                        following = false
                    }
                    return Offset.Zero
                }
            }
        }

        // A linha da tela mudou (ou Follow/slider): acompanha direto no drag do slider e com mola no resto
        LaunchedEffect(scrollLine, settleRequest, following, dragging, draggingSelect, width) {
            if (draggingSelect) return@LaunchedEffect
            val idx = scrollLine
            if (idx < -1 || swapping) return@LaunchedEffect
            if (idx == -1) {
                if (dragging) list.scrollToItem(0) else if (following) list.animateScrollToItem(0)
                return@LaunchedEffect
            }
            if (dragging) {
                list.scrollToItem(idx, -gap.roundToInt())
                return@LaunchedEffect
            }
            if (!following) return@LaunchedEffect
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
            if (item != null) list.animateScrollBy(item.offset - gap, spatial)
            else list.animateScrollToItem(idx, -gap.roundToInt())
        }
        // Letra nova ([applyNew]): sai com fade, troca estado + linhas atomicamente e volta já na linha do momento
        LaunchedEffect(swapRequest) {
            if (swapRequest == 0) return@LaunchedEffect
            try {
                listAlpha.animateTo(0f, tween(150))
                val swap = pendingSwap
                pendingSwap = null
                if (swap != null) {
                    if (isFinishing || isDestroyed || (reloading && hasPendingEdits)) return@LaunchedEffect
                    swap.nextIntent?.let { intent = it }
                    lyricsId = swap.lyricsId
                    lyricsName = swap.lyricsName
                    dirId = swap.dirId
                    cleanDownloadEnabled = prefs.getBoolean("smartReplace", false)
                    voiceEditorOpen = false
                    following = true
                    showLines(swap.loaded)
                }
                setOffset(0)
                flushPendingPlayerChange()
                val idx = scrollLine
                if (idx >= 0) list.scrollToItem(idx, -gap.roundToInt()) else list.scrollToItem(0)
                listAlpha.animateTo(1f, tween(220))
            } finally {
                swapping = false
                reloading = false
                deleting = false
                withContext(NonCancellable) {
                    if (listAlpha.value < 1f) listAlpha.snapTo(1f)
                }
            }
        }

        fun visibleBottom(): Float = if (curControlsTop > 0f) minOf(curControlsTop, listRootTop + listHeight)
            else listRootTop + listHeight

        fun targetAtRootY(rootY: Float): LineTarget? {
            val bottom = visibleBottom()
            if (bottom <= listRootTop) return null
            val y = rootY.coerceIn(listRootTop, bottom)
            var best: LineTarget? = null
            var distance = fadePx
            val visible = list.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) return null
            for ((target, bounds) in targetBounds) {
                if (target.index < visible.first().index || target.index > visible.last().index) continue
                if (bounds.top >= bottom || bounds.bottom <= listRootTop) continue
                val d = abs(y - y.coerceIn(bounds.top, bounds.bottom))
                if (d < distance || (d == distance && best != null && target.key < best.key)) {
                    best = target
                    distance = d
                }
            }
            return best
        }

        // Multitoque no editor: segurar com o dedo 1 seleciona/arrasta faixa; dedo 2 rola a lista ao mesmo tempo
        val dragSelectMod = if (voiceEditorOpen && !editBusy && order != null) {
            Modifier.pointerInput(order, controlsRootTop) {
                val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                val touchSlop = viewConfiguration.touchSlop
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (editLocked) continue
                        val primaryId = down.id
                        val downPos = down.position
                        var longPressed = false
                        var cancelled = false
                        val deadline = SystemClock.uptimeMillis() + longPressTimeout
                        while (!cancelled && !longPressed) {
                            val remaining = deadline - SystemClock.uptimeMillis()
                            if (remaining <= 0L) {
                                longPressed = true
                                break
                            }
                            val event = withTimeoutOrNull(remaining) {
                                awaitPointerEvent(PointerEventPass.Main)
                            }
                            if (event == null) {
                                longPressed = true
                                break
                            }
                            val p = event.changes.firstOrNull { it.id == primaryId }
                            if (p == null || !p.pressed || (p.position - downPos).getDistance() > touchSlop) {
                                cancelled = true
                            }
                        }
                        if (!longPressed || editLocked || dragging || timingDragging) continue
                        val startRootY = listRootTop + downPos.y
                        if (startRootY >= visibleBottom()) continue
                        val initial = targetAtRootY(startRootY) ?: continue
                        val start = order.position(initial)
                        if (start < 0) continue
                        var range = order.Drag(selectedTargets, start)
                        selectionDrag = range
                        var primaryY = downPos.y
                        var secondaryDelta = 0f
                        var secondaryActive = false
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

                        fun updateSelection() {
                            val hit = targetAtRootY(listRootTop + primaryY) ?: return
                            val next = range.move(order.position(hit))
                            if (next === range) return
                            range = next
                            selectionDrag = next
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }

                        val scrollJob = scope.launch {
                            list.stopScroll()
                            var previous = withFrameNanos { it }
                            while (isActive && selectionDrag === range) {
                                val now = withFrameNanos { it }
                                if (selectionDrag !== range) break
                                val dt = ((now - previous) / 1e9f).coerceIn(0f, 0.05f)
                                previous = now
                                val scale = density.density
                                // Com painel lateral a lista termina na barra do sistema.
                                // Reserve uma faixa interna para não exigir um gesto de navegação.
                                val inset = if (curControlsTop > 0f) 0f else 32f
                                val bottom = (visibleBottom() - listRootTop) / scale - inset
                                val delta = if (secondaryActive || secondaryDelta != 0f) secondaryDelta
                                    else edgeSpeed(primaryY / scale, bottom) * scale * dt
                                secondaryDelta = 0f
                                if (delta != 0f) {
                                    following = false
                                    list.dispatchRawDelta(delta)
                                }
                                updateSelection()
                            }
                        }
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val primary = event.changes.firstOrNull { it.id == primaryId } ?: break
                                if (primary.isConsumed || selectionDrag !== range) break
                                primary.consume()
                                primaryY = primary.position.y
                                if (!primary.pressed) {
                                    if (selectionDrag === range && voiceEditorOpen && !editLocked) {
                                        updateSelection()
                                        selectedTargets = range.finish()
                                    }
                                    break
                                }
                                secondaryActive = false
                                for (other in event.changes) {
                                    if (other.id == primaryId) continue
                                    if (other.pressed && !secondaryActive) {
                                        secondaryDelta -= other.positionChange().y
                                        secondaryActive = true
                                    }
                                    other.consume()
                                }
                            }
                        } finally {
                            scrollJob.cancel()
                            if (selectionDrag === range) selectionDrag = null
                        }
                    }
                }
            }
        } else Modifier

        Box(modifier.fillMaxWidth()) {
            val rowInnerW = (width - 32.dp).coerceAtLeast(160.dp)
            val zoomRoom = if (animate) (rowInnerW * (1f - 1f / ZOOM)) else 0.dp
            LazyColumn(
                state = list,
                userScrollEnabled = !draggingSelect,
                contentPadding = PaddingValues(start = 8.dp, top = 16.dp, end = 8.dp, bottom = landscapeHeight ?: 360.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(userScrollDetector)
                    .onGloballyPositioned { coords ->
                        listRootTop = coords.positionInRoot().y
                        listHeight = coords.size.height.toFloat()
                    }
                    .then(dragSelectMod)
                    .graphicsLayer { alpha = listAlpha.value; compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fadePx), blendMode = BlendMode.DstIn)
                    },
            ) {
                if (lines.isEmpty() && lyricsReady) item(key = "empty") {
                    Text(
                        if (rawText == null && lyricsId.isEmpty()) "No lyrics for this song." else "Couldn't read these lyrics.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                itemsIndexed(lines, key = { idx, _ -> idx }) { i, l ->
                    models.getOrNull(i)?.let { m ->
                        DisposableEffect(targetBounds, i, voiceEditorOpen) {
                            onDispose {
                                targetBounds.remove(LineTarget(i))
                                targetBounds.remove(LineTarget(i, true))
                            }
                        }
                        val mainSelected by remember(i) { derivedStateOf { selected(LineTarget(i)) } }
                        val bgSelected by remember(i) { derivedStateOf { selected(LineTarget(i, true)) } }
                        LyricLine(
                            i = i,
                            l = l,
                            m = m,
                            rowInnerW = rowInnerW,
                            zoomRoom = zoomRoom,
                            editProgress = editProgress,
                            isMainSelected = voiceEditorOpen && mainSelected,
                            isBgSelected = voiceEditorOpen && bgSelected,
                            mainTag = effectiveTag(i),
                            bgTag = effectiveBgTag(i),
                            onReportBounds = { target, top, bottom ->
                                val bounds = targetBounds.getOrPut(target) { VerticalBounds() }
                                bounds.top = top
                                bounds.bottom = bottom
                            },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun voiceTagColors(tag: LyricsVoiceEdit.VoiceTag): Pair<Color, Color> {
        val colors = MaterialTheme.colorScheme
        val isDark = colors.background.luminance() < 0.5f
        return when (tag) {
            LyricsVoiceEdit.VoiceTag.V1 -> Color(0xFF121212) to Color(0xFFFFFFFF)
            LyricsVoiceEdit.VoiceTag.V2 -> Color(0xFFFFFFFF) to Color(0xFF121212)
            LyricsVoiceEdit.VoiceTag.V3 -> Color(0xFF1E6BE3) to Color(0xFFFFFFFF)
            LyricsVoiceEdit.VoiceTag.V4 -> Color(0xFFF4C419) to Color(0xFF1A1600)
            LyricsVoiceEdit.VoiceTag.V5 -> Color(0xFF8B3DFF) to Color(0xFFFFFFFF)
            LyricsVoiceEdit.VoiceTag.GP -> Color(0xFF1FA64C) to Color(0xFFFFFFFF)
            LyricsVoiceEdit.VoiceTag.BG -> Color(0xFFE03131) to Color(0xFFFFFFFF)
            LyricsVoiceEdit.VoiceTag.EXTRA, LyricsVoiceEdit.VoiceTag.NONE -> if (isDark) Color(0xFF45484C) to Color(0xFFD6D9DE) else Color(0xFFDFE2E6) to Color(0xFF52565B)
        }
    }

    @Composable
    private fun voiceTagBorder(tag: LyricsVoiceEdit.VoiceTag): BorderStroke? {
        val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        return when {
            tag == LyricsVoiceEdit.VoiceTag.V1 && isDark -> BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
            tag == LyricsVoiceEdit.VoiceTag.V2 && !isDark -> BorderStroke(1.dp, Color.Black.copy(alpha = 0.18f))
            else -> null
        }
    }

    private fun voiceTagLabel(tag: LyricsVoiceEdit.VoiceTag): String = when (tag) {
        LyricsVoiceEdit.VoiceTag.V1 -> "v1"
        LyricsVoiceEdit.VoiceTag.V2 -> "v2"
        LyricsVoiceEdit.VoiceTag.V3 -> "v3"
        LyricsVoiceEdit.VoiceTag.V4 -> "v4"
        LyricsVoiceEdit.VoiceTag.V5 -> "v5"
        LyricsVoiceEdit.VoiceTag.GP -> "gp"
        LyricsVoiceEdit.VoiceTag.BG -> "bg"
        LyricsVoiceEdit.VoiceTag.EXTRA -> "…"
        LyricsVoiceEdit.VoiceTag.NONE -> "—"
    }

    @Composable
    private fun VoiceTagCircle(
        tag: LyricsVoiceEdit.VoiceTag, onClick: () -> Unit, enabled: Boolean = true,
        modifier: Modifier = Modifier, originalId: String? = null,
    ) {
        val (bg, fg) = voiceTagColors(tag)
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = bg,
            border = voiceTagBorder(tag),
            modifier = modifier.size(26.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    if (tag == LyricsVoiceEdit.VoiceTag.EXTRA && originalId != null && originalId.length <= 3)
                        originalId else voiceTagLabel(tag),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }

    /**
     * Uma linha da letra. As que já passaram ficam na cor de destaque (mais apagada), a do momento
     * em cor normal (por palavra: as cantadas na cor de destaque) e as próximas em cinza; perto da
     * linha do momento, a cor muda com uma animação curta. Com "Animate lyrics", a linha do momento
     * cresce 5% (do lado de quem canta) e a cor corre por dentro das palavras.
     */
    @Composable
    private fun LyricLine(
        i: Int,
        l: LyricsTimeline.Line,
        m: LineModel,
        rowInnerW: androidx.compose.ui.unit.Dp,
        zoomRoom: androidx.compose.ui.unit.Dp,
        editProgress: State<Float>,
        isMainSelected: Boolean,
        isBgSelected: Boolean,
        mainTag: LyricsVoiceEdit.VoiceTag,
        bgTag: LyricsVoiceEdit.VoiceTag,
        onReportBounds: (LineTarget, Float, Float) -> Unit,
    ) {
        val colors = MaterialTheme.colorScheme
        val surfaces = LocalAppSurfaces.current
        val density = LocalDensity.current
        val view = LocalView.current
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
        val baseAnim = remember { androidx.compose.animation.Animatable(target) }
        var prevFillNow by remember { mutableStateOf(fillNow) }
        LaunchedEffect(target, fillNow, near, dragging) {
            val leavingFillToPast = prevFillNow && !fillNow && i < now
            val enteringFill = !prevFillNow && fillNow
            prevFillNow = fillNow
            when {
                !near || dragging -> baseAnim.snapTo(target)
                // Saiu do preenchimento word-sync para linha já cantada: parte de primary 100% sem piscar cinza
                leavingFillToPast -> {
                    baseAnim.snapTo(colors.primary)
                    baseAnim.animateTo(target, tween(180))
                }
                // Entrando no preenchimento word-sync: base vai direto para cinza para o preenchimento correr limpo
                enteringFill -> baseAnim.snapTo(target)
                else -> baseAnim.animateTo(target, tween(180))
            }
        }
        val base = when {
            prevFillNow && !fillNow && i < now -> colors.primary
            !prevFillNow && fillNow -> upcoming
            else -> baseAnim.value
        }
        if (l.isGap) {
            Text(" ", style = TextStyle(fontSize = 4.sp), modifier = Modifier.fillMaxWidth())
            return
        }
        val zoom by animateFloatAsState(
            if (animate && isNow) ZOOM else 1f,
            if (near && !dragging) MaterialTheme.motionScheme.defaultSpatialSpec() else snap(),
            label = "zoom",
        )
        // Tamanho fixo de texto: a redução no editor usa escala na GPU sem refazer quebras de linha (zero flick)
        val baseSp = 22f
        val style = MaterialTheme.typography.headlineSmall.copy(fontSize = baseSp.sp, fontWeight = FontWeight.Bold, lineHeight = 1.3.em)
        // A animação altera medidas e camadas, sem recompor cada palavra a cada quadro.
        val showTag by remember(editProgress) { derivedStateOf { editProgress.value > 0f } }
        val tagGap = Modifier.layout { measurable, constraints ->
            val child = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout((8.dp.toPx() * editProgress.value).roundToInt(), 0) { child.place(0, 0) }
        }
        val fullBodyMaxPx = with(density) { rowInnerW.roundToPx() }

        // Mesma árvore estável dentro e fora do Voice editor (sem trocar ramos = sem flick!)
        @Composable
        fun PartRow(
            lineTarget: LineTarget,
            selected: Boolean,
            side: LyricsTimeline.Side,
            tag: LyricsVoiceEdit.VoiceTag,
            vPad: androidx.compose.ui.unit.Dp,
            body: @Composable (Modifier, Boolean) -> Unit,
        ) {
            val selAlpha by animateFloatAsState(
                if (selected) 1f else 0f,
                tween(110),
                label = "line sel alpha",
            )
            // Constante dentro e fora do Voice editor: evita salto em linhas gp (CENTER)
            val fillWidth = side != LyricsTimeline.Side.CENTER
            // Toque simples na linha sempre faz seek (inclusive dentro do editor); seleção é por toque longo ou na bolinha da tag
            val clickMod = if (l.startMs != null) {
                Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    seekToLine(l)
                }
            } else Modifier

            // Fundo de seleção se estende 8dp além das pills (LazyColumn=8dp + padding interno=8dp => pills a 16dp da tela)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        if (voiceEditorOpen) {
                            val top = coords.positionInRoot().y
                            onReportBounds(lineTarget, top, top + coords.size.height)
                        }
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .drawWithContent {
                        if (selAlpha > 0.001f) drawRect(surfaces.selection.copy(alpha = selAlpha))
                        drawContent()
                    }
                    .then(clickMod)
                    .padding(horizontal = 8.dp)
                    .layout { measurable, constraints ->
                        val pad = if (vPad == 8.dp) vPad.roundToPx()
                            else lerp(vPad, 8.dp, editProgress.value).roundToPx()
                        val child = measurable.measure(constraints)
                        layout(child.width, child.height + 2 * pad) { child.place(0, pad) }
                    },
                horizontalArrangement = if (side == LyricsTimeline.Side.CENTER) Arrangement.Center else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                @Composable
                fun TagSlot() {
                    if (showTag) {
                        Box(
                            Modifier
                                .layout { measurable, constraints ->
                                    val child = measurable.measure(constraints)
                                    val size = (26.dp.toPx() * editProgress.value).roundToInt()
                                    layout(size, size) { child.place((size - child.width) / 2, (size - child.height) / 2) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            VoiceTagCircle(
                                tag,
                                originalId = l.identity?.id,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    toggleSelectTarget(lineTarget)
                                },
                                enabled = voiceEditorOpen && !editBusy,
                                modifier = Modifier
                                    .requiredSize(26.dp)
                                    .graphicsLayer {
                                        scaleX = editProgress.value
                                        scaleY = editProgress.value
                                        alpha = editProgress.value
                                    },
                            )
                        }
                    }
                }
                val partPivot = when (side) { LyricsTimeline.Side.RIGHT -> 1f; LyricsTimeline.Side.CENTER -> 0.5f; else -> 0f }
                val partRoom = when (side) {
                    LyricsTimeline.Side.LEFT -> PaddingValues(end = zoomRoom)
                    LyricsTimeline.Side.RIGHT -> PaddingValues(start = zoomRoom)
                    LyricsTimeline.Side.CENTER -> PaddingValues(start = zoomRoom / 2, end = zoomRoom / 2)
                }
                val scaledMod = Modifier
                    .layout { measurable, constraints ->
                        val minW = if (fillWidth) fullBodyMaxPx else 0
                        val p = measurable.measure(
                            constraints.copy(minWidth = minW, maxWidth = fullBodyMaxPx),
                        )
                        val editorScale = (1f - 34f * editProgress.value / rowInnerW.value).coerceIn(0.75f, 1f)
                        val scaledW = (p.width * editorScale).roundToInt().coerceAtMost(constraints.maxWidth)
                        val scaledH = (p.height * editorScale).roundToInt()
                        layout(scaledW, scaledH) {
                            val dx = ((scaledW - p.width) * partPivot).roundToInt()
                            val dy = ((scaledH - p.height) / 2f).roundToInt()
                            p.placeWithLayer(dx, dy) {
                                scaleX = editorScale * zoom
                                scaleY = editorScale * zoom
                                transformOrigin = TransformOrigin(partPivot, 0.5f)
                            }
                        }
                    }
                    .padding(partRoom)
                when (side) {
                    LyricsTimeline.Side.RIGHT -> {
                        body(scaledMod, fillWidth)
                        if (showTag) Spacer(tagGap)
                        TagSlot()
                    }
                    LyricsTimeline.Side.CENTER, LyricsTimeline.Side.LEFT -> {
                        TagSlot()
                        if (showTag) Spacer(tagGap)
                        body(scaledMod, fillWidth)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
        ) {
            val mainPart = m.main
            val bgPart = m.bg
            if (mainPart != null) {
                val mainStyle = if (m.mainIsBg) style.copy(fontSize = (baseSp * 0.78f).sp) else style
                PartRow(
                    lineTarget = LineTarget(i, bg = false),
                    selected = isMainSelected,
                    side = mainPart.side,
                    tag = mainTag,
                    vPad = 8.dp,
                ) { mod, fillW ->
                    Column(mod) {
                        KaraokeText(i, mainPart, mainStyle, base, if (fillNow) colors.primary else null, dim = m.mainIsBg, fillWidth = fillW)
                        for (extra in m.extras) {
                            Text(
                                extra.text, style = style.copy(fontSize = (baseSp * 0.7f).sp), color = colors.onSurfaceVariant.copy(alpha = 0.85f),
                                textAlign = extra.side.align(), modifier = if (fillW) Modifier.fillMaxWidth() else Modifier,
                            )
                        }
                    }
                }
            }
            if (mainPart != null && bgPart != null) {
                // No Voice editor, mantém entre vocal principal e bg o mesmo respiro (4dp) que há entre linhas separadas (v1/v2)
                Spacer(Modifier.layout { measurable, constraints ->
                    val child = measurable.measure(constraints)
                    layout(0, (4.dp.toPx() * editProgress.value).roundToInt()) { child.place(0, 0) }
                })
            }
            if (bgPart != null) {
                val standaloneBg = mainPart == null
                val targetBg = LineTarget(i, bg = !standaloneBg)
                val bgIsPromoted = !standaloneBg && bgTag != LyricsVoiceEdit.VoiceTag.BG
                val rowTag = if (standaloneBg) mainTag else bgTag
                val rowSelected = if (standaloneBg) isMainSelected else isBgSelected
                val bgStyle = if (bgIsPromoted) style else style.copy(fontSize = (baseSp * 0.78f).sp)
                PartRow(
                    lineTarget = targetBg,
                    selected = rowSelected,
                    side = bgPart.side,
                    tag = rowTag,
                    vPad = 6.dp,
                ) { mod, fillW ->
                    Column(mod) {
                        KaraokeText(i, bgPart, bgStyle, base, if (fillNow) colors.primary else null, dim = !bgIsPromoted, fillWidth = fillW)
                        if (standaloneBg) {
                            for (extra in m.extras) {
                                Text(
                                    extra.text, style = style.copy(fontSize = (baseSp * 0.7f).sp), color = colors.onSurfaceVariant.copy(alpha = 0.85f),
                                    textAlign = extra.side.align(), modifier = if (fillW) Modifier.fillMaxWidth() else Modifier,
                                )
                            }
                        }
                    }
                }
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
    private fun KaraokeText(lineIndex: Int, part: Part, style: TextStyle, base: Color, fill: Color?, dim: Boolean, fillWidth: Boolean = true) {
        val fade = if (dim) 0.6f else 1f
        var layout by remember(part.text) { mutableStateOf<TextLayoutResult?>(null) }
        val highlight = if (fill == null) Modifier else remember(lineIndex, part, fill, fade) {
            Modifier.drawWithCache {
                val geometry = layout?.takeIf { part.text.isNotEmpty() && it.layoutInput.text.text == part.text }
                    ?.let { KaraokeGeometry(it, part.ranges) }
                val color = fill.copy(alpha = fill.alpha * fade)
                onDrawWithContent {
                    drawContent()
                    val fractions = karaokeFrame.fills(lineIndex) ?: return@onDrawWithContent
                    geometry?.draw(this, fractions, color)
                }
            }
        }
        Text(
            part.text,
            style = style,
            color = base.copy(alpha = base.alpha * fade),
            textAlign = part.side.align(),
            onTextLayout = { layout = it },
            modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier).then(highlight),
        )
    }

    private enum class BottomSlot(val showsSong: Boolean) {
        NONE(true), TIMING(true), DOWNLOAD(false), REPORT(false),
    }

    private val bottomSlot: BottomSlot
        get() = when {
            dockReport -> BottomSlot.REPORT
            (lyricsReady && !hasLyricsNow) || dockDownloading -> BottomSlot.DOWNLOAD
            voiceEditorOpen && hasFileNow && shiftName != null -> BottomSlot.TIMING
            else -> BottomSlot.NONE
        }

    @Composable
    private fun LandscapePanel(modifier: Modifier, p: Float) {
        val slot = bottomSlot
        val surfaces = LocalAppSurfaces.current
        BoxWithConstraints(modifier) {
            val width = maxWidth
            val compact = maxHeight < 312.dp
            val shortLabels = width < 370.dp || LocalDensity.current.fontScale > 1.15f
            Column(Modifier.fillMaxSize().padding(bottom = 12.dp)) {
                TopBar(landscape = true)
                // O player e a barra superior são medidos antes da área central.
                Column(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
                    if (slot == BottomSlot.REPORT) {
                        Surface(
                            shape = groupItemShapes(0, 2).shape,
                            color = surfaces.dock,
                            shadowElevation = 6.dp,
                            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 3.dp),
                        ) {
                            BoxWithConstraints {
                                val reportHeight = maxHeight
                                Box(Modifier.verticalScroll(rememberScrollState())) {
                                    BottomReportContent(panelHeight = reportHeight)
                                }
                            }
                        }
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (slot == BottomSlot.DOWNLOAD) {
                                if (!dockDownloading) Box(Modifier.onlyIfFits()) { TitleBlock(1f, width) }
                            } else {
                                val extra = loaded?.run { byApp || edited || wordsFixed || converted } == true
                                val small = compact || extra || LocalDensity.current.fontScale > 1.15f
                                Box(Modifier.verticalScroll(rememberScrollState())) {
                                    LandscapeTitle(p, editing = false, width, compact = small)
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            ControlPills(landscape = true, compact = shortLabels)
                            // A sombra fica fora do recorte de rolagem e da animação.
                            if (slot == BottomSlot.DOWNLOAD) {
                                Surface(
                                    shape = groupItemShapes(0, 2).shape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shadowElevation = 6.dp,
                                    modifier = Modifier.padding(bottom = 3.dp),
                                ) {
                                    Box(Modifier.verticalScroll(rememberScrollState(), reverseScrolling = true)) {
                                        BottomDownloadContent()
                                    }
                                }
                            } else if (p > 0f) {
                                Surface(
                                    shape = groupItemShapes(0, 2).shape,
                                    color = surfaces.card,
                                    shadowElevation = 6.dp * p,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 3.dp * p),
                                ) {
                                    Box(Modifier.revealHeight(p).verticalScroll(rememberScrollState())) {
                                        Timing(landscape = true, compact = compact)
                                    }
                                }
                            }
                        }
                    }
                }
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PlayerCard(if (compact) 1f else p, slot != BottomSlot.NONE)
                }
            }
        }
    }

    @Composable
    private fun PlayerCard(editProgress: Float, showTopCard: Boolean) {
        val surfaces = LocalAppSurfaces.current
        val playerTopRadius by animateDpAsState(
            if (showTopCard) 6.dp else 24.dp,
            spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
            label = "player top radius",
        )
        Surface(
            shape = RoundedCornerShape(topStart = playerTopRadius, topEnd = playerTopRadius, bottomStart = 24.dp, bottomEnd = 24.dp),
            color = surfaces.card,
            shadowElevation = 6.dp,
        ) { Player(editProgress) }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun ColumnScope.ControlPills(landscape: Boolean, compact: Boolean = false) {
        val surfaces = LocalAppSurfaces.current
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        val editLocked = editorLocked
        val pillAnim = spring<androidx.compose.ui.unit.IntSize>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
        val showClear = voiceEditorOpen && selectedTargets.isNotEmpty() && !dockReport && !dockDownloading
        val showFollow = hasTiming && !following && !dockReport && !dockDownloading
        val showEdit = hasFileNow && shiftName != null && hasLyricsNow && !dockReport && !dockDownloading
        val showDiscard = hasPendingEdits && !dockReport && !dockDownloading
        val anyPill = showClear || showFollow || showEdit || showDiscard
        val inset = if (compact) 8.dp else 12.dp

        // Pílulas flutuantes alinhadas à direita: [Clear selection] [Follow] [Edit lyrics / Close editor] [↺ Discard]
        AnimatedVisibility(
            visible = anyPill,
            enter = expandVertically(pillAnim, expandFrom = Alignment.Bottom) + fadeIn(tween(150)),
            exit = shrinkVertically(pillAnim, shrinkTowards = Alignment.Bottom) + fadeOut(tween(100)),
            modifier = Modifier.align(Alignment.End),
        ) {
            val actions: @Composable () -> Unit = {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showClear,
                    enter = expandHorizontally(pillAnim, expandFrom = Alignment.End, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                    exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.End, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                ) {
                    Box(Modifier.padding(end = if (showFollow || showEdit || showDiscard) 6.dp else 0.dp)) {
                        Surface(
                            onClick = {
                                if (editLocked) return@Surface
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                selectedTargets = emptySet()
                            },
                            enabled = !editLocked,
                            shape = CircleShape,
                            color = surfaces.card,
                            shadowElevation = 4.dp,
                            modifier = Modifier.height(32.dp),
                        ) {
                            Box(Modifier.padding(horizontal = inset), contentAlignment = Alignment.Center) {
                                Text(
                                    if (compact) "Clear" else "Clear selection",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = showFollow,
                    enter = expandHorizontally(pillAnim, expandFrom = Alignment.End, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                    exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.End, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                ) {
                    Box(Modifier.padding(end = if (showEdit || showDiscard) 6.dp else 0.dp)) {
                        Surface(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                following = true
                                settleRequest++
                            },
                            enabled = !draggingSelect,
                            shape = CircleShape,
                            color = colors.primaryContainer,
                            shadowElevation = 4.dp,
                            modifier = Modifier.height(32.dp),
                        ) {
                            Box(Modifier.padding(horizontal = inset), contentAlignment = Alignment.Center) {
                                Text(
                                    "Follow",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.onPrimaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = showEdit,
                    enter = expandHorizontally(pillAnim, expandFrom = Alignment.End, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                    exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.End, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                ) {
                    val editBg by animateColorAsState(
                        if (voiceEditorOpen) colors.primaryContainer else surfaces.card,
                        tween(160),
                        label = "edit pill bg",
                    )
                    val editFg by animateColorAsState(
                        if (voiceEditorOpen) colors.onPrimaryContainer else colors.onSurface,
                        tween(160),
                        label = "edit pill fg",
                    )
                    Box(Modifier.padding(end = if (showDiscard) 6.dp else 0.dp)) {
                        Surface(
                            onClick = {
                                if (editLocked) return@Surface
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                if (voiceEditorOpen) closeVoiceEditor() else voiceEditorOpen = true
                            },
                            enabled = !editLocked,
                            shape = CircleShape,
                            color = editBg,
                            shadowElevation = 4.dp,
                            modifier = Modifier.height(32.dp),
                        ) {
                            Box(Modifier.padding(horizontal = inset), contentAlignment = Alignment.Center) {
                                AnimatedContent(
                                    targetState = voiceEditorOpen,
                                    transitionSpec = {
                                        (fadeIn(tween(130, delayMillis = 40)) togetherWith fadeOut(tween(70)))
                                            .using(SizeTransform(clip = false) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                                    },
                                    contentAlignment = Alignment.Center,
                                    label = "edit pill label",
                                ) { open ->
                                    Text(
                                        if (open && compact) "Close" else if (open) "Close editor" else "Edit lyrics",
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                        color = editFg,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = showDiscard,
                    enter = expandHorizontally(pillAnim, expandFrom = Alignment.Start, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.85f, transformOrigin = TransformOrigin(0f, 0.5f)),
                    exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.Start, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.85f, transformOrigin = TransformOrigin(0f, 0.5f)),
                ) {
                    Surface(
                        onClick = {
                            if (editLocked) return@Surface
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            undoLastEdit()
                        },
                        enabled = !editLocked,
                        shape = CircleShape,
                        color = colors.errorContainer,
                        shadowElevation = 4.dp,
                        modifier = Modifier.size(32.dp).semantics { contentDescription = "Undo last change" },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painterResource(R.drawable.ic_undo),
                                contentDescription = null,
                                tint = colors.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            if (landscape && LocalConfiguration.current.screenWidthDp >= 550) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) { actions() }
            } else {
                Row(
                    Modifier.padding(bottom = 8.dp).horizontalScroll(rememberScrollState(), reverseScrolling = landscape),
                    verticalAlignment = Alignment.CenterVertically,
                ) { actions() }
            }
        }
    }

    /** Cartões sobre a letra no modo retrato. */
    @Composable
    private fun Controls(modifier: Modifier, editProgress: Float, onControlsTop: (Float) -> Unit) {
        val surfaces = LocalAppSurfaces.current
        val colors = MaterialTheme.colorScheme
        val slot = bottomSlot
        val showTopCard = slot != BottomSlot.NONE
        val shownSlot = rememberLastWhile(showTopCard, if (showTopCard) slot else BottomSlot.TIMING)

        Column(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 20.dp)
            .onGloballyPositioned { onControlsTop(it.positionInRoot().y) }) {
            ControlPills(landscape = false)
            val topCardProgress by animateFloatAsState(
                targetValue = if (showTopCard) 1f else 0f,
                animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                label = "top card progress",
            )
            val t = topCardProgress.coerceIn(0f, 1f)
            Column(Modifier.fillMaxWidth()) {
                if (t > 0.002f || showTopCard) {
                    val cardBg by animateColorAsState(
                        targetValue = when (shownSlot) {
                            BottomSlot.DOWNLOAD -> colors.primaryContainer
                            BottomSlot.REPORT -> surfaces.dock
                            BottomSlot.TIMING, BottomSlot.NONE -> surfaces.card
                        },
                        animationSpec = tween(180),
                        label = "bottom card bg",
                    )
                    Box(Modifier.fillMaxWidth().padding(bottom = 3.dp * t)) {
                        Surface(
                            shape = groupItemShapes(0, 2).shape,
                            color = cardBg,
                            shadowElevation = 6.dp * t,
                            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = (t * 2.5f).coerceIn(0f, 1f) },
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clipToBounds()
                                    .layout { measurable, constraints ->
                                        val p = measurable.measure(constraints)
                                        val h = (p.height * t).roundToInt().coerceAtLeast(0)
                                        layout(p.width, h) { p.placeRelative(0, h - p.height) }
                                    },
                            ) {
                                AnimatedContent(
                                    targetState = shownSlot,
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
                PlayerCard(editProgress, showTopCard)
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
            val showCleanDock = !running && cleanDownloadEnabled
            val dockTrailingRadius by animateDpAsState(if (showCleanDock) 8.dp else 28.dp, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "preview dl trailing radius")
            val leadingConnected = ButtonGroupDefaults.connectedLeadingButtonShapes()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        if (deleting) return@Button
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        if (running) Job.stopNow() else downloadFromDock(clean = false)
                    },
                    enabled = !deleting,
                    shapes = ButtonDefaults.shapes(
                        shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = dockTrailingRadius, bottomEnd = dockTrailingRadius),
                        pressedShape = leadingConnected.pressedShape,
                    ),
                    colors = ButtonDefaults.buttonColors(containerColor = mainBg, contentColor = mainFg),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    modifier = Modifier.weight(1f).height(56.dp),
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
                AnimatedVisibility(
                    visible = showCleanDock,
                    enter = expandHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Start, clip = true) + fadeIn(tween(140)),
                    exit = shrinkHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Start, clip = true) + fadeOut(tween(90)),
                ) {
                    Row {
                        Spacer(Modifier.width(2.dp))
                        CleanDownloadButton(
                            onClick = { if (!deleting) downloadFromDock(clean = true) },
                            height = 56.dp,
                            width = 56.dp,
                            iconSize = 22.dp,
                            contentDescription = "Clean download lyrics",
                        )
                    }
                }
            }
        }
    }

    private fun closeReport() {
        dockReportCat = null
        dockReport = false
    }

    /** Relatório da rodada no mesmo formato da home; fechar devolve o botão de download no topo. */
    @Composable
    private fun BottomReportContent(panelHeight: Dp? = null) {
        val jobState by Job.state.collectAsState()
        val nf = remember { NumberFormat.getIntegerInstance() }
        val bottomPad by animateDpAsState(
            if (dockReportCat != null) 0.dp else 12.dp,
            spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
            label = "preview report bottom pad",
        )
        Box(Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = bottomPad)) {
            RoundReportContent(
                jobState = jobState,
                reportCat = dockReportCat,
                byTags = prefs.getBoolean("byTags", false),
                covers = reportCovers,
                nf = nf,
                onSelectCat = { dockReportCat = it },
                onCloseReport = ::closeReport,
                onOpenPreview = { closeReport() },
                panelHeight = panelHeight,
                clickablePills = true,
            )
        }
    }

    /** Área do slider e relógio isolada para [Player] não recompor a cada frame de áudio. */
    @Composable
    private fun PlayerPosition(modifier: Modifier = Modifier) {
        val colors = MaterialTheme.colorScheme
        Column(modifier) {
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
                    syncTick()
                    // A letra assenta na nova posição e volta a seguir
                    following = true
                    settleRequest++
                },
                enabled = playback != null && !draggingSelect,
                valueRange = 0f..maxOf(1L, duration).toFloat(),
                modifier = Modifier.semantics { contentDescription = "Song position" },
            )
            Text(
                timeText,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Start).padding(start = 6.dp),
            )
        }
    }

    /** Slider arrastável + tempo à esquerda e controles de player (anterior, tocar/pausar, próximo) à direita. */
    @Composable
    private fun Player(editProgress: Float) {
        val colors = MaterialTheme.colorScheme
        val view = LocalView.current
        val controller = if (follow) followed?.controller else null
        val tonalColors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
        )
        val sideBtnSize = lerp(44.dp, 36.dp, editProgress)
        val playBtnSize = lerp(48.dp, 40.dp, editProgress)
        val sideShapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(lerp(14.dp, 11.dp, editProgress)), pressedShape = RoundedCornerShape(10.dp))
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = lerp(10.dp, 5.dp, editProgress)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerPosition(Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            FilledTonalIconButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (controller != null) controller.transportControls.skipToPrevious()
                    else {
                        playback?.seekTo(0L)
                        update()
                        following = true
                        settleRequest++
                    }
                },
                shapes = sideShapes,
                colors = tonalColors,
                modifier = Modifier.size(sideBtnSize),
            ) {
                Icon(painterResource(R.drawable.ic_prev), contentDescription = if (controller != null) "Previous song" else "Restart song")
            }
            Spacer(Modifier.width(6.dp))
            FilledIconToggleButton(
                checked = playing,
                onCheckedChange = { togglePlay() },
                shapes = IconButtonDefaults.toggleableShapes(shape = CircleShape, checkedShape = RoundedCornerShape(lerp(14.dp, 11.dp, editProgress))),
                colors = IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = colors.primary, contentColor = colors.onPrimary,
                    checkedContainerColor = colors.primary, checkedContentColor = colors.onPrimary,
                ),
                modifier = Modifier.size(playBtnSize),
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
                    modifier = Modifier.size(sideBtnSize),
                ) {
                    Icon(painterResource(R.drawable.ic_skip), contentDescription = "Next song")
                }
            }
        }
    }

    /** Card unificado de edição: barra de vozes (v1–v5, gp, bg, none) + ajuste fino de Lyrics timing. */
    @Composable
    private fun Timing(landscape: Boolean = false, compact: Boolean = false) {
        val colors = MaterialTheme.colorScheme
        val surfaces = LocalAppSurfaces.current
        val view = LocalView.current
        val value = when {
            offsetMs > 0 -> "+$offsetMs ms"
            offsetMs < 0 -> "−${-offsetMs} ms"
            else -> "0 ms"
        }
        val tagOrder = remember {
            listOf(
                LyricsVoiceEdit.VoiceTag.V1,
                LyricsVoiceEdit.VoiceTag.V2,
                LyricsVoiceEdit.VoiceTag.V3,
                LyricsVoiceEdit.VoiceTag.V4,
                LyricsVoiceEdit.VoiceTag.V5,
                LyricsVoiceEdit.VoiceTag.GP,
                LyricsVoiceEdit.VoiceTag.BG,
                LyricsVoiceEdit.VoiceTag.NONE,
            )
        }
        val editLocked = editorLocked
        val tagScroll = rememberScrollState()
        Column(Modifier.padding(start = 16.dp, top = if (compact) 8.dp else 14.dp, end = 8.dp, bottom = if (compact) 6.dp else 10.dp)) {
            if (shiftName != null) {
                val hasSel = selectedTargets.isNotEmpty()
                val rowAlpha by animateFloatAsState(if (hasSel && !editLocked) 1f else 0.62f, tween(140), label = "voice row alpha")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp, bottom = if (hasTiming && !compact) 10.dp else 4.dp)
                        .horizontalScroll(tagScroll),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (tag in tagOrder) {
                        val (bg, fg) = voiceTagColors(tag)
                        Surface(
                            onClick = {
                                if (hasSel && !editLocked) {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    applyVoiceTag(tag)
                                }
                            },
                            enabled = hasSel && !editLocked,
                            shape = CircleShape,
                            color = bg,
                            border = voiceTagBorder(tag),
                            modifier = Modifier.size(26.dp).alpha(rowAlpha),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    voiceTagLabel(tag),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = fg,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
            if (hasTiming) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = if (landscape) Modifier.horizontalScroll(rememberScrollState()) else Modifier) {
                    Text("Lyrics timing", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), color = colors.onSurfaceVariant)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        value,
                        style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFamily = LocalAppFonts.current.numbers, fontSize = 20.sp, fontFeatureSettings = "tnum"),
                        color = colors.onSurface,
                        modifier = (if (landscape) Modifier else Modifier.weight(1f)).semantics { contentDescription = "Lyrics timing, $offsetMs milliseconds" },
                    )
                }
                if (!compact) Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val tonal = IconButtonDefaults.filledTonalIconButtonColors(containerColor = surfaces.inset, contentColor = colors.onSurfaceVariant)
                    FilledTonalIconButton(onClick = { nudge(-STEP) }, enabled = !editLocked, shapes = IconButtonDefaults.shapes(shape = CircleShape), colors = tonal, modifier = Modifier.size(34.dp)) {
                        Icon(painterResource(R.drawable.ic_remove), contentDescription = "50 ms earlier")
                    }
                    // Slider do M3 Expressive em passos de 50 ms: o meio é "sem ajuste"
                    Slider(
                        value = offsetMs.toFloat(),
                        onValueChange = { v ->
                            if (!editLocked) {
                                if (!timingDragging) {
                                    timingDragging = true
                                    pushUndoSnapshot()
                                }
                                setOffset(Math.round(v / STEP) * STEP)
                            }
                        },
                        onValueChangeFinished = {
                            timingDragging = false
                            val top = undoStack.lastOrNull()
                            if (top != null && top.offsetMs == offsetMs && top.voiceEdits == voiceEdits && top.bgVoiceEdits == bgVoiceEdits) {
                                undoStack = undoStack.dropLast(1)
                            }
                            if (!hasPendingEdits) undoStack = emptyList()
                            flushPendingPlayerChange()
                        },
                        enabled = !editLocked,
                        valueRange = (-maxOffset).toFloat()..maxOffset.toFloat(),
                        modifier = Modifier.weight(1f).height(34.dp).padding(horizontal = 4.dp).semantics { contentDescription = "Lyrics timing" },
                    )
                    FilledTonalIconButton(onClick = { nudge(STEP) }, enabled = !editLocked, shapes = IconButtonDefaults.shapes(shape = CircleShape), colors = tonal, modifier = Modifier.size(34.dp)) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = "50 ms later")
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
    }

    private fun LyricsTimeline.Side.align() = when (this) {
        LyricsTimeline.Side.LEFT -> TextAlign.Start
        LyricsTimeline.Side.RIGHT -> TextAlign.End
        LyricsTimeline.Side.CENTER -> TextAlign.Center
    }

    companion object {
        /** Capa do topo: tamanho fixo (110 dp, limitado a 45% da largura em telas muito estreitas). */
        const val COVER_DP = 110
        /** Passo do slider e dos botões (ms). */
        private const val STEP = 50L
        /** Tamanho da linha do momento com "Animate lyrics" (zoom sutil). */
        private const val ZOOM = 1.05f

        /**
         * Abre a tela de letra de uma música: a letra dela (o .ttml, ou o .lrc, ou o arquivo no lugar
         * deles) ou, sem arquivo de letra, a embutida. Com [follow], a tela segue o player do Now playing.
         */
        fun intent(
            ctx: Context,
            t: Track,
            follow: Boolean = false,
            lyricsId: String? = null,
            lyricsName: String? = null,
        ): Intent {
            val chosenId = lyricsId ?: t.ttmlId ?: t.lrcId ?: ""
            val chosenName = lyricsName ?: when {
                chosenId.isEmpty() -> ""
                chosenId == t.ttmlId -> t.ttmlFile
                chosenId == t.lrcId -> t.lrcFile
                t.ttmlId != null -> t.ttmlFile
                t.lrcId != null -> t.lrcFile
                else -> ""
            }
            return Intent(ctx, LyricsPreviewActivity::class.java)
                .putExtra("tree", t.tree.toString())
                .putExtra("audio", t.docId)
                .putExtra("audioName", t.name)
                .putExtra("lyrics", chosenId)
                .putExtra("lyricsName", chosenName)
                .putExtra("dir", t.dirId)
                .putExtra("title", t.shownTitle)
                // Título da tag já lido pelo índice do Android (com "Use MediaStore"): a tela não abre o arquivo para ler
                .putExtra("tagTitle", t.media?.title)
                .putExtra("mediaId", t.media?.id ?: -1L)
                .putExtra("album", t.folder)
                // Capa do álbum, para o topo da tela de letra
                .putExtra("albumKey", t.albumKey)
                .putExtra("coverId", t.coverId)
                .putExtra("follow", follow)
        }
    }
}
