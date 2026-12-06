package com.vidal.ttmldownloader.info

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
import com.vidal.ttmldownloader.R

/**
 * Serviço em primeiro plano só para segurar o app vivo durante uma leitura grande da sincronia,
 * com uma notificação de progresso. A leitura em si roda no [InfoJob].
 */
class InfoService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        pendingStarts.updateAndGet { if (it > 0) it - 1 else 0 }
        // Sempre entra em primeiro plano antes de qualquer outra coisa: um serviço começado com
        // startForegroundService e parado antes disso faz o Android encerrar o app
        val ok = try {
            val n = notification(this)
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
            true
        } catch (e: Throwable) { android.util.Log.w("InfoService", "can't start in the foreground", e); false }
        // Sem primeiro plano, para na hora (a leitura continua sem a notificação)
        if (!ok) {
            foreground = false
            if (pendingStarts.get() == 0) started = false
            try { getSystemService(NotificationManager::class.java).cancel(ID) } catch (_: Exception) { }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        foreground = true
        // A leitura já terminou (ou nunca precisou dele): para agora, já em primeiro plano (se não há outro start na fila)
        if (InfoJob.reader == null || !started) {
            if (pendingStarts.get() == 0) {
                started = false
                foreground = false
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        foreground = false
        if (pendingStarts.get() == 0) started = false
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
                // O mesmo intent do ícone: traz o app para a frente como ele estava, sem abrir outra tela inicial
                ctx, 0, ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!,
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
        private val pendingStarts = java.util.concurrent.atomic.AtomicInteger(0)
        private var lastUpdate = 0L

        /** Começa o serviço (sem efeito se o Android não deixar, por exemplo com o app em segundo plano). */
        fun start(ctx: Context) {
            if (started) return
            try {
                ctx.startForegroundService(Intent(ctx, InfoService::class.java))
                started = true
                pendingStarts.incrementAndGet()
            } catch (_: Exception) { }
        }

        /** Atualiza a porcentagem da notificação (no máximo a cada segundo). */
        fun update(ctx: Context) {
            if (!started || !foreground) return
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
            if (foreground && pendingStarts.get() == 0) {
                foreground = false
                ctx.stopService(Intent(ctx, InfoService::class.java))
            }
        }
    }
}
