package com.vidal.ttmldownloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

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
        if (pending == 0 && !ignoreCache) { listener?.onInfoProgress(); return }
        val my = gen.incrementAndGet()
        val app = ctx.applicationContext
        val r = TrackInfoReader(app, ignoreCache)
        reader = r
        val big = pending >= BIG || ignoreCache
        if (big) InfoService.start(app)
        listener?.onInfoProgress()
        Thread {
            try {
                r.run(list, cancelled = { my != gen.get() }) {
                    // Um aviso por vez: se a tela ainda não tratou o anterior, este é pulado (antes,
                    // os avisos se acumulavam e a tela ficava travada tratando todos)
                    if (posted.compareAndSet(false, true)) Job.main.post {
                        posted.set(false)
                        if (my == gen.get()) { listener?.onInfoProgress(); InfoService.update(app) }
                    }
                }
            } catch (e: Throwable) {
                android.util.Log.w("InfoJob", "reading stopped", e)
            } finally {
                Job.main.post {
                    if (reader === r) reader = null
                    if (my == gen.get()) listener?.onInfoProgress()
                    if (reader == null) InfoService.stop(app)
                }
            }
        }.start()
    }
}

/**
 * Serviço em primeiro plano só para segurar o app vivo durante uma leitura grande da sincronia,
 * com uma notificação de progresso. A leitura em si roda no [InfoJob].
 */
class InfoService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Sempre entra em primeiro plano antes de qualquer outra coisa: um serviço começado com
        // startForegroundService e parado antes disso faz o Android encerrar o app
        val ok = try {
            val n = notification(this)
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
            true
        } catch (e: Throwable) { android.util.Log.w("InfoService", "can't start in the foreground", e); false }
        // Sem primeiro plano, para na hora (a leitura continua sem a notificação)
        if (!ok) { foreground = false; started = false; stopSelf(); return START_NOT_STICKY }
        foreground = true
        // A leitura já terminou (ou nunca precisou dele): para agora, já em primeiro plano
        if (InfoJob.reader == null || !started) { foreground = false; stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "reading"
        private const val ID = 3

        private fun channel(ctx: Context) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Reading lyrics", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Progress while the app reads your lyrics files"
                    setShowBadge(false)
                },
            )
        }

        private fun notification(ctx: Context): Notification {
            channel(ctx)
            val pct = InfoJob.percent() ?: 0
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_lyrics)
                .setContentTitle("Reading lyrics")
                .setContentText("$pct%")
                .setProgress(100, pct, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build()
        }

        @Volatile private var started = false
        /** O serviço já chamou startForeground (só então pode ser parado de fora). */
        @Volatile private var foreground = false
        private var lastUpdate = 0L

        /** Começa o serviço (sem efeito se o Android não deixar, por exemplo com o app em segundo plano). */
        fun start(ctx: Context) {
            if (started) return
            try { ctx.startForegroundService(Intent(ctx, InfoService::class.java)); started = true } catch (_: Exception) { }
        }

        /** Atualiza a porcentagem da notificação (no máximo a cada segundo). */
        fun update(ctx: Context) {
            if (!started) return
            val now = System.currentTimeMillis()
            if (now - lastUpdate < 1000) return
            lastUpdate = now
            try { ctx.getSystemService(NotificationManager::class.java).notify(ID, notification(ctx)) } catch (_: Exception) { }
        }

        /**
         * Para o serviço. Antes, isto chamava stopService na hora; quando a leitura acabava antes
         * de o serviço começar (poucas letras, leitura rápida), ele era parado antes de entrar em
         * primeiro plano e o Android encerrava o app segundos depois. Agora, se ele ainda não
         * começou, ele mesmo se para assim que começar ([onStartCommand]).
         */
        fun stop(ctx: Context) {
            if (!started) return
            started = false
            if (foreground) { foreground = false; ctx.stopService(Intent(ctx, InfoService::class.java)) }
        }
    }
}
