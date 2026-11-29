package com.vidal.ttmldownloader

import android.content.Context
import android.os.SystemClock

/**
 * Procura de músicas nas pastas ([Scanner]), fora da tela, como o download ([Job]).
 *
 * Antes, a procura rodava presa à MainActivity: com a tela recriada (tema trocado, app fechado
 * pelo Voltar e aberto de novo durante a procura), a tela nova não sabia da procura em andamento,
 * não achava lista guardada e começava outra do zero. Agora o estado fica aqui: a procura roda numa
 * thread própria, guarda a contagem atual e entrega o resultado em [Job.tracks]. A tela só se
 * reconecta ([listener]) e mostra o andamento.
 *
 * Um pedido durante outra procura não recomeça a que está rodando: agenda mais uma para depois
 * (as pastas podem ter mudado).
 */
object ScanJob {

    /** O que a tela faz quando a procura avança ou termina. Fica null com a tela fechada. */
    interface Listener {
        fun onScanProgress()
        fun onScanDone(r: Scanner.Result, full: Boolean)
    }

    @Volatile var running = false
        private set
    /** Músicas achadas até agora; -1 quando não há contagem para mostrar (lendo a lista guardada). */
    @Volatile var found = -1
        private set
    var listener: Listener? = null
    /**
     * Depois de achar as músicas, a procura lê a sincronia das letras que faltam e carrega as capas
     * de todos os álbuns, antes de mostrar a lista nova: assim, abrir um álbum pela primeira vez
     * não mostra etiquetas nem capas carregando. True durante essa parte.
     */
    @Volatile var preparing = false
        private set
    @Volatile private var prep: TrackInfoReader? = null

    /** Quanto da leitura das letras já foi (0 a 99) enquanto [preparing]; null fora dela. */
    fun preparePercent(): Int? {
        val r = prep ?: return null
        if (!preparing || r.total == 0) return null
        return minOf(99, r.done.get() * 100 / r.total)
    }

    private var again = false
    private var againFull = false

    /**
     * Pede uma procura. [full]: ignora tudo o que foi guardado (botão Rescan). [cacheOnly]: monta a
     * lista só com o que está guardado (abertura do app); se o guardado não cobrir todas as pastas,
     * procura de verdade. Chame na thread principal.
     */
    fun request(ctx: Context, full: Boolean = false, cacheOnly: Boolean = false) {
        if (running) {
            // Já procurando: a abertura não precisa de nada; os outros pedidos rodam depois
            if (!cacheOnly) { again = true; againFull = againFull || full }
            return
        }
        val app = ctx.applicationContext
        val folders = MusicFolder.load(app.getSharedPreferences("app", Context.MODE_PRIVATE))
        running = true
        found = if (cacheOnly) -1 else 0
        Thread {
            var r: Scanner.Result? = null
            if (cacheOnly) r = try { Scanner(app).scan(folders, useCacheOnly = true) } catch (_: Exception) { null }
            val scanned = r == null
            if (r == null) {
                found = 0
                var last = 0L
                r = try {
                    Scanner(app, ignoreCache = full).scan(folders) { n ->
                        found = n
                        // Avisa a tela no máximo a cada 80 ms, para não sobrecarregar
                        val now = SystemClock.uptimeMillis()
                        if (now - last >= 80) { last = now; Job.main.post { listener?.onScanProgress() } }
                    }
                } catch (_: Exception) { null }
            }
            val result: Scanner.Result = r ?: Scanner.Result(emptyList(), emptyMap(), 0, 0, listOf("music folders"))
            // Sincronia já guardada: aplicada antes de mostrar, sem abrir arquivos
            if (!full) TrackInfoReader.applyCached(app, result.tracks)
            if (scanned) {
                // Procura de verdade (Rescan, pastas mudaram): lê as letras e as capas agora
                preparing = true
                Job.main.post { listener?.onScanProgress() }
                try {
                    val reader = TrackInfoReader(app, ignoreCache = full)
                    prep = reader
                    reader.run(result.tracks, cancelled = { false }) { Job.main.post { listener?.onScanProgress() } }
                    CoverLoader.prefetch(app, result.tracks)
                } catch (_: Exception) { }
            } else {
                // Abertura do app com a lista guardada: as capas carregam por trás, sem atrasar a lista
                Thread { try { CoverLoader.prefetch(app, result.tracks) } catch (_: Exception) { } }.start()
            }
            Job.main.post {
                Job.tracks.clear(); Job.tracks.addAll(result.tracks)
                Job.folderCounts.clear(); Job.folderCounts.putAll(result.counts)
                running = false
                preparing = false
                prep = null
                found = -1
                listener?.onScanDone(result, full)
                if (again) {
                    val f = againFull
                    again = false; againFull = false
                    request(app, full = f)
                } else {
                    // Lê a sincronia das letras logo depois, mesmo com a tela fechada
                    // (depois de uma procura de verdade, já está tudo lido)
                    InfoJob.request(app)
                }
            }
        }.start()
    }
}
