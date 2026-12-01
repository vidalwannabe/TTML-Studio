package com.vidal.ttmldownloader.scan

import android.content.Context
import android.os.SystemClock
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.info.Instrumentals
import com.vidal.ttmldownloader.info.TrackInfoReader
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.util.CrashLog
import com.vidal.ttmldownloader.util.scan
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Resultado de uma procura concluída ([ScanJob]). */
class ScanDone(val id: Long, val result: Scanner.Result, val full: Boolean)

/** Estado publicado da procura de músicas para a interface observar em Compose. */
data class ScanState(val running: Boolean = false, val found: Int = -1, val done: ScanDone? = null)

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
    private var again = false
    private var againFull = false
    private val doneSeq = AtomicLong(0L)
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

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
        _state.value = ScanState(running = true, found = found, done = _state.value.done)
        Thread {
            var r: Scanner.Result? = null
            if (cacheOnly) r = try { Scanner(app).scan(folders, useCacheOnly = true) } catch (e: Throwable) { CrashLog.note(app, e); null }
            if (r == null) {
                found = 0
                var last = 0L
                r = try {
                    Scanner(app, ignoreCache = full).scan(folders) { n ->
                        found = n
                        // Avisa a tela no máximo a cada 80 ms, para não sobrecarregar
                        val now = SystemClock.uptimeMillis()
                        if (now - last >= 80) {
                            last = now
                            Job.main.post {
                                if (running) _state.value = ScanState(running = true, found = found, done = _state.value.done)
                                listener?.onScanProgress()
                            }
                        }
                    }
                } catch (e: Throwable) { CrashLog.note(app, e); null }
                // A última contagem (o aviso a cada 80 ms podia pular as últimas músicas)
                Job.main.post {
                    if (running) _state.value = ScanState(running = true, found = found, done = _state.value.done)
                    listener?.onScanProgress()
                }
            }
            val result: Scanner.Result = r ?: Scanner.Result(emptyList(), emptyMap(), 0, 0, listOf("music folders"))
            // Sincronia já guardada: aplicada antes de mostrar, sem abrir arquivos. Vale também no
            // Rescan: cada letra é conferida pela data de modificação, então só as novas ou mudadas
            // ficam para ler (antes, o Rescan jogava o cache fora e as etiquetas voltavam a carregar)
            try {
                TrackInfoReader.applyCached(app, result.tracks)
                Instrumentals.apply(app, result.tracks)
            } catch (e: Throwable) { CrashLog.note(app, e) } // sem o cache, a leitura refaz tudo; a procura não pode travar
            // Capas de todos os álbuns na memória, por trás, sem atrasar a lista
            Thread { try { CoverLoader.prefetch(app, result.tracks) } catch (_: Throwable) { } }.apply { priority = Thread.MIN_PRIORITY }.start()
            Job.main.post {
                Job.tracks.clear(); Job.tracks.addAll(result.tracks)
                Job.folderCounts.clear(); Job.folderCounts.putAll(result.counts)
                running = false
                found = -1
                _state.value = ScanState(running = false, found = -1, done = ScanDone(doneSeq.incrementAndGet(), result, full))
                listener?.onScanDone(result, full)
                if (again) {
                    val f = againFull
                    again = false; againFull = false
                    request(app, full = f)
                } else {
                    // Lê a sincronia das letras que faltam logo depois, por trás, mesmo com a tela fechada
                    InfoJob.request(app)
                }
            }
        }.start()
    }
}
