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
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.download.output.PreviewWrites
import com.vidal.ttmldownloader.lyrics.KaraokeTimeline
import com.vidal.ttmldownloader.lyrics.LyricsShift
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.LocalPlayback
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.nowplaying.Playback
import com.vidal.ttmldownloader.nowplaying.RemotePlayback
import com.vidal.ttmldownloader.preferences.downloadPreferences
import com.vidal.ttmldownloader.scan.EmbeddedLyrics
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.UpdateDialog
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.prepareWindow
import com.vidal.ttmldownloader.ui.theme.toast
import com.vidal.ttmldownloader.update.Updater
import kotlinx.coroutines.launch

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
    internal val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    internal val handler = Handler(Looper.getMainLooper())
    internal var playback: Playback? = null

    // Arquivo de letra aberto
    internal lateinit var tree: Uri
    internal var audioId: String = ""
    internal var audioName: String = ""
    internal var lyricsId: String = ""
    internal var dirId: String? = null
    internal var lyricsName = ""
    /** Texto da letra como está gravado (nulo se não deu para ler). */
    internal var rawText: String? = null
    /** Nome usado para deslocar os tempos ao salvar (formato TTML ou LRC); nulo = este formato não salva. */
    internal var shiftName by mutableStateOf<String?>(null)

    // Now playing: a tela segue o player de outro app
    internal var follow = false
    internal var followed by mutableStateOf<NowPlayingTrack?>(null)
    private var npStarted = false
    internal var toggleGraceUntil = 0L

    /** Linhas da letra e cada uma já separada em partes (vocal principal, de fundo, extras). */
    internal var lines by mutableStateOf<List<LyricsTimeline.Line>>(emptyList())
    internal var models by mutableStateOf<List<LineModel>>(emptyList())
    /** O que a letra aberta é (pills, mensagem de letra vazia). */
    internal var loaded by mutableStateOf<Loaded?>(null)
    /** A música tem um arquivo de letra (a lixeira aparece), tem alguma letra visível e tem o bloco de ajuste de tempo. */
    internal var hasFileNow by mutableStateOf(false)
    internal var hasLyricsNow by mutableStateOf(false)
    internal var hasTiming by mutableStateOf(false)
    /**
     * Animação padrão em letras sincronizadas: a linha do momento cresce um pouco (e a anterior
     * volta ao tamanho normal) e, por palavra, a cor corre por dentro de cada palavra no tempo do canto.
     */
    internal var animate by mutableStateOf(false)

    // Posição e destaque
    /** Linha do momento (−1 antes da primeira; −2 = ainda não calculada). */
    internal var current by mutableIntStateOf(-2)
    /** Todas as linhas ativas no instante atual (inclui sobrepostas de duetos, grupos e backing vocals). */
    internal var activeLines by mutableStateOf(IntArray(0))
    internal var karaoke = KaraokeTimeline(emptyList(), false)
    // A leitura fica no desenho. Os buffers são reutilizados, então a referência não indica mudança.
    internal var karaokeFrame by mutableStateOf(karaoke, neverEqualPolicy())
    internal var playing by mutableStateOf(false)
    internal var dragging by mutableStateOf(false)
    /** Posição do slider enquanto ele é arrastado. */
    internal var dragPos = 0L
    internal var sliderPos by mutableLongStateOf(0L)
    internal var duration by mutableLongStateOf(0L)
    internal var timeText by mutableStateOf("0:00")
    internal var lastSec = -1L
    /** Pedido de rolagem: a letra assenta na linha do momento (ao soltar o slider ou tocar numa linha). */
    internal var settleRequest by mutableIntStateOf(0)

    // Ajuste de tempo e editor de vozes
    internal var selectionDrag by mutableStateOf<EditorSelection.Drag?>(null)
    internal val draggingSelect by derivedStateOf { selectionDrag != null }
    internal val editorLocked get() = editBusy || draggingSelect
    internal fun selected(target: LineTarget) = selectionDrag?.contains(target) ?: (target in selectedTargets)
    internal var restoringDraft = false
    internal var askDiscard by mutableStateOf(false)
    internal fun snapshot() = EditSnapshot(offsetMs, voiceEdits, bgVoiceEdits)
    internal var offsetMs by mutableLongStateOf(0L)
    internal data class OffsetRequest(val value: Long, val file: String, val edits: EditSnapshot)
    internal var offsetRequest by mutableStateOf<OffsetRequest?>(null)
    internal var saving by mutableStateOf(false)
    internal var deleting by mutableStateOf(false)
    internal var saveProgress by mutableFloatStateOf(0f)
    internal var saveWaving by mutableStateOf(false)
    internal var voiceEditorOpen by mutableStateOf(false)
    /** Acompanhamento automático da rolagem: true por padrão; desliga ao rolar com o dedo e volta ao tocar em Follow. */
    internal var following by mutableStateOf(true)
    internal var origTags by mutableStateOf<List<LyricsVoiceEdit.VoiceTag>>(emptyList())
    internal var voiceEdits by mutableStateOf<Map<Int, LyricsVoiceEdit.VoiceTag>>(emptyMap())
    internal var bgVoiceEdits by mutableStateOf<Map<Int, LyricsVoiceEdit.VoiceTag>>(emptyMap())
    internal var undoStack by mutableStateOf<List<EditSnapshot>>(emptyList())
    internal var timingDragging = false
    internal var selectedTargets by mutableStateOf<Set<LineTarget>>(emptySet())
    internal val hasPendingEdits get() = offsetMs != 0L || voiceEdits.isNotEmpty() || bgVoiceEdits.isNotEmpty()
    internal var pendingPlayerChange: NowPlayingTrack? = null
    /** Ajuste máximo para cada lado (ms): o "Timing range" de Settings → Tweaks (padrão 5 s). */
    internal val maxOffset by lazy { prefs.getInt("shiftRange", 5).coerceIn(5, 240) * 1000L }

    // Topo
    internal var title by mutableStateOf("")
    internal var cover by mutableStateOf<Bitmap?>(null)
    internal var coverMissing by mutableStateOf(false)

    // Download aqui ([downloadHere] pelo topo ou [downloadFromDock] pelo card de baixo)
    internal var downloading by mutableStateOf(false)
    internal var dlProgress by mutableFloatStateOf(0.06f)
    internal var dlWaving by mutableStateOf(true)
    internal var dlTrack: Track? = null
    internal var dlWrites: PreviewWrites? = null
    internal var reloading by mutableStateOf(false)
    internal val editBusy get() = saving || deleting || downloading || dockDownloading || reloading
    internal var dockDownloading by mutableStateOf(false)
    internal var dockReport by mutableStateOf(false)
    internal var dockReportCat by mutableStateOf<String?>(null)
    internal val reportCovers by lazy { CoverLoader(this, (44 * resources.displayMetrics.density).toInt()) }

    // Letra nova entrando ([applyNew]): a lista sai com fade, troca e volta
    internal class PendingSwap(
        val nextIntent: Intent? = null,
        val lyricsId: String,
        val lyricsName: String,
        val dirId: String? = null,
        val loaded: Loaded,
    )
    internal var swapping = false
    internal var pendingSwap: PendingSwap? = null
    internal var swapRequest by mutableIntStateOf(0)

    // Avisos
    internal var askDelete by mutableStateOf(false)
    internal var askReplace by mutableStateOf(false)
    internal var confirmedPlan: DownloadPlan? = null
    /** Aviso de que a música já tem letra, com "Download and replace" desligado. */
    internal var askHasLyrics by mutableStateOf(false)
    internal var showTitle by mutableStateOf(false)
    internal var copyContentEnabled by mutableStateOf(false)

    // A tela só aparece pronta ([waitUntilReady]): título da tag lido, letra carregada e capa carregada (ou sem capa).
    // [shown]: já apareceu (só depois disso as trocas têm fade)
    internal var titleReady = false
    internal var coverReady = false
    internal var lyricsReady by mutableStateOf(false)
    internal var shown by mutableStateOf(false)

    /** Linha em que a tela fica: a do momento ou, com linhas que se cruzam, a de cima ainda cantada. */
    internal var scrollLine by mutableIntStateOf(-2)

    private val tick = object : Runnable {
        override fun run() {
            if ((animate && playing && !dragging) || (!follow && !playing && !dragging)) return
            update()
            handler.postDelayed(this, 50)
        }
    }

    internal fun syncTick() {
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
        copyContentEnabled = prefs.downloadPreferences().copyContent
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

    internal val destinationPicker = DownloadDestinationPicker(this) { plan, dock ->
        when {
            plan.todo.isEmpty() -> askHasLyrics = true
            dock || plan.request.destination != Destination.Album -> runDownload(plan, dock)
            else -> { confirmedPlan = plan; askReplace = true }
        }
    }

    internal val dlPoll = createPoll()

    // ---------------------------------------------------------------- ciclo de vida

    /** O player pode trocar de música enquanto o editor estiver em segundo plano. */
    internal var resumedNow = false
    internal var playerChangedWhileAway = false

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
        copyContentEnabled = prefs.downloadPreferences().copyContent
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

    internal enum class BottomSlot(val showsSong: Boolean) {
        NONE(true), TIMING(true), DOWNLOAD(false), REPORT(false),
    }

    internal val bottomSlot: BottomSlot
        get() = when {
            dockReport -> BottomSlot.REPORT
            (lyricsReady && !hasLyricsNow) || dockDownloading -> BottomSlot.DOWNLOAD
            voiceEditorOpen && hasFileNow && shiftName != null -> BottomSlot.TIMING
            else -> BottomSlot.NONE
        }

    companion object {
        /** Capa do topo: tamanho fixo (110 dp, limitado a 45% da largura em telas muito estreitas). */
        const val COVER_DP = 110
        /** Passo do slider e dos botões (ms). */
        internal const val STEP = 50L
        /** Tamanho da linha do momento com "Animate lyrics" (zoom sutil). */
        internal const val ZOOM = 1.05f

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
