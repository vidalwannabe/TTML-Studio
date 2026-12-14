package com.vidal.ttmldownloader.download

import android.os.Handler
import android.os.Looper
import com.vidal.ttmldownloader.model.Counts
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.net.Net
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado publicado do download para a interface observar em Compose. */
data class JobState(
    val running: Boolean = false,
    val stop: Boolean = false,
    val paused: Boolean = false,
    val finished: Boolean = false,
    val fixing: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val current: Track? = null,
    val counts: Counts = Counts(),
    val trackTick: Long = 0L,
    val progressTick: Long = 0L,
)

/** Uma palavra censurada trocada na rodada, com a fonte usada ("LRCLIB" ou "existing lyrics"). */
data class WordFixRecord(val from: String, val to: String, val source: String)

/** Modo de download/substituição da rodada atual. */
enum class DownloadMode {
    /** Download principal (só letras faltando; a etapa final de descensura corrige a letra nova ou as atuais). */
    SMART,
    /** Download principal substituindo existentes (descensura no fim, evita downgrade de sincronia/vozes e faz merge da letra atual). */
    SMART_REPLACE,
    /** Clean download: substitui com a letra crua da fonte, sem scripts de correção (nem descensura) além de Standard/Apple Music. */
    CLEAN,
}

/**
 * Estado do download, guardado fora da tela. O download roda no [DownloadService] e continua
 * mesmo com o app em segundo plano; a tela só mostra este estado quando está aberta.
 */
object Job {
    /** As músicas encontradas nas pastas (a tela e o download usam a mesma lista). */
    val tracks: MutableList<Track> = java.util.Collections.synchronizedList(mutableListOf())

    fun tracksSnapshot(): List<Track> = synchronized(tracks) { tracks.toList() }

    /** Músicas da rodada na ordem escolhida pelo usuário (ou todas de [only] em fallback). */
    fun roundList(): List<Track> {
        val round = roundTracks
        if (round.isNotEmpty()) return round
        val snap = tracksSnapshot()
        val o = only ?: return snap
        return snap.filter { it.key in o }
    }

    @Volatile var running = false
    @Volatile var stop = false
    @Volatile var finished = false
    /**
     * Download pausado. [pause] fecha as conexões abertas ([Net]) e acorda a thread do download,
     * que desiste da música atual na hora (sem esperar ela terminar), apaga os temporários dela
     * e espera [resume]; ao continuar, baixa de novo a música interrompida.
     */
    @Volatile var paused = false
    /** Gravando um arquivo agora ([SafeWrite]): a pausa não interrompe a thread no meio da gravação. */
    @Volatile var writing = false
    /** Thread do download (para a pausa acordá-la de uma espera). */
    @Volatile var worker: Thread? = null

    private fun abortWorker() {
        Net.blocked = true
        Net.abortAll()
        if (!writing) worker?.interrupt()
        notifyProgress()
    }

    fun pause() {
        if (!running || paused) return
        paused = true
        abortWorker()
    }

    fun resume() { paused = false; Net.blocked = false; notifyProgress() }

    /**
     * Stop: além de marcar o fim, fecha as conexões e acorda a thread de qualquer espera (limite do
     * lrc.red, Retry-After do LRCLIB, timeouts), como a pausa. Antes, o Stop só valia quando a
     * espera acabava (minutos, ou até uma hora). Gravando um arquivo, a thread não é interrompida.
     */
    fun stopNow() {
        if (!running) return
        stop = true
        abortWorker()
    }
    /** Só estas músicas (chave = pasta mãe + id); null = todas. */
    @Volatile var only: Set<String>? = null
    /** Modo da rodada atual ([DownloadMode.SMART], [DownloadMode.SMART_REPLACE] ou [DownloadMode.CLEAN]). */
    @Volatile var mode = DownloadMode.SMART
    /**
     * Esta rodada baixa de novo e troca a letra que a música já tem, mesmo com "Download and
     * replace" desligado em Settings (o botão de download da tela de letra ou o Clean download).
     */
    @Volatile var forceReplace = false
    /**
     * Rodada pedida pela tela de letra (uma música só): ela mesma mostra o andamento e a letra nova.
     * Sem relatório na tela inicial e sem o aviso de "terminou".
     */
    @Volatile var quiet = false

    /**
     * Baixa de novo a letra de [t] e troca a que ela tem (botão de download ou Clean download da tela
     * de letra), mesmo com "Download and replace" desligado; o backup segue a opção de Settings.
     */
    internal fun startReplace(ctx: android.content.Context, t: Track, clean: Boolean = false): PreviewWrites {
        val writes = PreviewWrites()
        previewWrites = writes
        only = setOf(t.key)
        fixing = false
        forceReplace = true
        mode = if (clean) DownloadMode.CLEAN else DownloadMode.SMART_REPLACE
        quiet = true
        skippedHasLyrics = 0; skippedTracks = emptyList()
        roundTracks = listOf(t)
        uncensoredTracks.clear()
        uncensoredPairs.clear()
        com.vidal.ttmldownloader.info.InfoJob.cancel() // recomeça quando o download terminar
        ctx.startForegroundService(android.content.Intent(ctx, DownloadService::class.java))
        running = true
        stop = false
        paused = false; Net.blocked = false
        finished = false; done = 0; total = 1; counts = Counts()
        notifyProgress()
        return writes
    }

    @Volatile internal var previewWrites: PreviewWrites? = null
        private set

    /** A rodada é o "Fix censored words" (troca os asteriscos), não um download. */
    @Volatile var fixing = false
    /** Músicas puladas no download por já terem letra (para o relatório). */
    @Volatile var skippedHasLyrics = 0
    /**
     * Músicas da rodada, as puladas por já terem letra e as que tiveram asteriscos trocados: o
     * relatório mostra a lista de cada categoria (as outras saem do estado de cada música).
     */
    @Volatile var roundTracks: List<Track> = emptyList()
    @Volatile var skippedTracks: List<Track> = emptyList()
    val uncensoredTracks: MutableSet<Track> = java.util.Collections.synchronizedSet(LinkedHashSet())
    /** Registros (palavra censurada → palavra trocada + fonte) acumulados na rodada para a aba "words fixed". */
    val uncensoredPairs: MutableList<WordFixRecord> = java.util.Collections.synchronizedList(ArrayList())
    /**
     * Pastas escolhidas ou letras mudaram em outra tela (Settings ou a prévia): a tela principal
     * precisa reler as pastas quando voltar.
     */
    @Volatile var needsRescan = false
    /** Número de músicas em cada pasta escolhida (docId), contado na última procura. Settings mostra. */
    val folderCounts: MutableMap<String, Int> = java.util.concurrent.ConcurrentHashMap()
    @Volatile var done = 0
    @Volatile var total = 0
    @Volatile var current: Track? = null
    @Volatile var counts = Counts()

    @PublishedApi internal val countsLock = Any()

    inline fun <T> updateCounts(block: (Counts) -> T): T = synchronized(countsLock) { block(counts) }

    private val trackSeq = AtomicLong(0L)
    private val progressSeq = AtomicLong(0L)
    private val _state = MutableStateFlow(JobState())
    val state: StateFlow<JobState> = _state.asStateFlow()

    fun notifyTrackChanged() {
        _state.value = snapshot(trackTick = trackSeq.incrementAndGet(), progressTick = progressSeq.get())
    }

    fun notifyProgress() {
        _state.value = snapshot(trackTick = trackSeq.get(), progressTick = progressSeq.incrementAndGet())
    }

    private fun snapshot(trackTick: Long, progressTick: Long) = JobState(
        running = running,
        stop = stop,
        paused = paused,
        finished = finished,
        fixing = fixing,
        done = done,
        total = total,
        current = current,
        counts = synchronized(countsLock) { counts.copy() },
        trackTick = trackTick,
        progressTick = progressTick,
    )

    var onNotify: (() -> Unit)? = null

    val main = Handler(Looper.getMainLooper())
}
