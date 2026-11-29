package com.vidal.ttmldownloader

import android.os.Handler
import android.os.Looper

/** Contagem do que aconteceu na rodada, para o resumo no fim. */
class Counts {
    var ttml = 0; var lrcSynced = 0; var lrcPlain = 0; var none = 0; var hasLrc = 0
    var errors = 0; var keptLrc = 0; var uncensored = 0
    /** Instrumentais no LRCLIB (inclusive as que só tinham uma letra falsa). */
    var instrumental = 0
    /** Fix censored words: letras corrigidas e as que ficaram como estavam ("couldn't fix"). */
    var fixed = 0; var notFixed = 0
}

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
    /** Só estas músicas (chave = pasta mãe + id); null = todas. */
    @Volatile var only: Set<String>? = null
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
