package com.vidal.ttmldownloader.download

import android.os.Handler
import android.os.Looper
import com.vidal.ttmldownloader.model.Counts
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.net.Net

/**
 * Estado do download, guardado fora da tela. O download roda no [DownloadService] e continua
 * mesmo com o app em segundo plano; a tela só mostra este estado quando está aberta.
 */
object Job {
    /** As músicas encontradas nas pastas (a tela e o download usam a mesma lista). */
    val tracks = mutableListOf<Track>()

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

    fun pause() {
        if (!running || paused) return
        paused = true
        Net.blocked = true
        Net.abortAll()
        if (!writing) worker?.interrupt()
    }

    fun resume() { paused = false; Net.blocked = false }

    /**
     * Stop: além de marcar o fim, fecha as conexões e acorda a thread de qualquer espera (limite do
     * lrc.red, Retry-After do LRCLIB, timeouts), como a pausa. Antes, o Stop só valia quando a
     * espera acabava (minutos, ou até uma hora). Gravando um arquivo, a thread não é interrompida.
     */
    fun stopNow() {
        stop = true
        if (!running) return
        Net.blocked = true
        Net.abortAll()
        if (!writing) worker?.interrupt()
    }
    /** Só estas músicas (chave = pasta mãe + id); null = todas. */
    @Volatile var only: Set<String>? = null
    /**
     * Esta rodada baixa de novo e troca a letra que a música já tem, mesmo com "Download and
     * replace" desligado em Settings (o botão de download da tela de letra).
     */
    @Volatile var forceReplace = false
    /**
     * Rodada pedida pela tela de letra (uma música só): ela mesma mostra o andamento e a letra nova.
     * Sem relatório na tela inicial e sem o aviso de "terminou".
     */
    @Volatile var quiet = false

    /**
     * Baixa de novo a letra de [t] e troca a que ela tem (o botão de download da tela de letra),
     * mesmo com "Download and replace" desligado; o backup segue a opção de Settings.
     */
    fun startReplace(ctx: android.content.Context, t: Track) {
        only = setOf(t.key)
        fixing = false; forceReplace = true; quiet = true
        skippedHasLyrics = 0; skippedTracks = emptyList()
        roundTracks = listOf(t)
        uncensoredTracks.clear()
        com.vidal.ttmldownloader.info.InfoJob.cancel() // recomeça quando o download terminar
        ctx.startForegroundService(android.content.Intent(ctx, DownloadService::class.java))
        running = true
        paused = false; Net.blocked = false
        finished = false; done = 0; total = 1; counts = Counts()
    }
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
    var counts = Counts()

    /** O que a tela faz quando algo muda. Fica null quando a tela está fechada. */
    interface Listener {
        fun onTrackChanged()
        fun onProgress()
    }
    var listener: Listener? = null
    var onNotify: (() -> Unit)? = null

    val main = Handler(Looper.getMainLooper())
}
