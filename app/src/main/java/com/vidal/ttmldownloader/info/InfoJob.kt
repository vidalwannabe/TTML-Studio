package com.vidal.ttmldownloader.info

import android.content.Context
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.scan.ScanJob
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado publicado da leitura de sincronia para a interface observar em Compose. */
data class InfoState(val reading: Boolean = false, val percent: Int? = null, val tick: Long = 0L)

/**
 * Leitura da sincronia das letras ([TrackInfoReader]) fora da tela, como o scan ([ScanJob]).
 *
 * Antes, a leitura rodava presa à tela inicial: parava quando a tela fechava ou era recriada, e o
 * que tinha sido lido só ia para o disco no fim. Agora ela roda aqui, começa sozinha depois do
 * scan e do download, guarda o progresso a cada segundo e, quando há muitas letras para ler, roda
 * num serviço com notificação ([InfoService]), para o Android não encerrar o app no meio.
 */
object InfoJob {

    /** O que a tela faz quando a leitura avança ou termina. Fica null com a tela fechada. */
    interface Listener {
        fun onInfoProgress()
    }

    var listener: Listener? = null

    /** Leitura em andamento (para o avanço nos chips e para passar um álbum aberto para a frente); null sem leitura. */
    @Volatile var reader: TrackInfoReader? = null
        private set

    /** Mudar o número cancela a leitura em andamento (scan, download ou Rescan vão mudar os arquivos). */
    private val gen = java.util.concurrent.atomic.AtomicInteger(0)
    /** Há um aviso de progresso esperando a thread principal. */
    private val posted = java.util.concurrent.atomic.AtomicBoolean(false)
    private val seq = AtomicLong(0L)
    private val _state = MutableStateFlow(InfoState())
    val state: StateFlow<InfoState> = _state.asStateFlow()

    private fun publish() {
        _state.value = InfoState(reading = reader != null, percent = percent(), tick = seq.incrementAndGet())
        listener?.onInfoProgress()
    }

    /** Com mais letras que isto para ler, a leitura roda no serviço com notificação. */
    private const val BIG = 300

    /** Quanto da leitura já foi (0 a 99), ou null sem leitura. */
    fun percent(): Int? {
        val r = reader ?: return null
        if (r.total == 0) return null
        return minOf(99, r.done.get() * 100 / r.total)
    }

    /** Para a leitura em andamento (o que já foi lido fica guardado). */
    fun cancel() { gen.incrementAndGet() }

    /**
     * Lê o que falta das músicas de [Job.tracks]. Não roda durante o download nem durante o scan
     * (eles chamam de novo quando terminam). [ignoreCache]: lê tudo de novo (depois do Rescan).
     * Chame na thread principal.
     */
    fun request(ctx: Context, ignoreCache: Boolean = false) {
        if (Job.running || ScanJob.running) return
        val list = Job.tracks.toList()
        val pending = list.count { !it.lyricsRead }
        if (pending == 0 && !ignoreCache) { publish(); return }
        val my = gen.incrementAndGet()
        val app = ctx.applicationContext
        val r = TrackInfoReader(app, ignoreCache)
        reader = r
        val big = pending >= BIG || ignoreCache
        if (big) InfoService.start(app)
        publish()
        Thread {
            try {
                r.run(list, cancelled = { my != gen.get() }) {
                    // Um aviso por vez: se a tela ainda não tratou o anterior, este é pulado (antes,
                    // os avisos se acumulavam e a tela ficava travada tratando todos)
                    if (posted.compareAndSet(false, true)) Job.main.post {
                        posted.set(false)
                        if (my == gen.get()) { publish(); InfoService.update(app) }
                    }
                }
            } catch (e: Throwable) {
                android.util.Log.w("InfoJob", "reading stopped", e)
            } finally {
                Job.main.post {
                    if (reader === r) reader = null
                    if (my == gen.get()) publish()
                    if (reader == null) InfoService.stop(app)
                }
            }
        }.start()
    }
}
