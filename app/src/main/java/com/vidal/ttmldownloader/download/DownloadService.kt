package com.vidal.ttmldownloader.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Counts
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.net.Net
import com.vidal.ttmldownloader.util.CrashLog
import java.text.NumberFormat
import java.util.Locale

/**
 * Serviço que roda o download. Por ser um serviço em primeiro plano (com notificação), o Android
 * não corta a internet do app quando você sai dele ou apaga a tela.
 */
class DownloadService : Service() {

    private val nf = NumberFormat.getIntegerInstance(Locale.US)
    private lateinit var nm: NotificationManager
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Progress while lyrics are downloading"
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Summary when a download finishes"
        })
    }

    private fun promoteForeground() {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, progressNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, progressNotification())
        } catch (e: Throwable) { android.util.Log.w("DownloadService", "can't start in the foreground", e) }
    }

    private var myRunId = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            if (active) {
                Job.stopNow()
                Job.main.post { Job.notifyProgress() }
                notifyProgress()
            } else {
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        if (active && Job.running) {
            // Se outro startForegroundService chegou enquanto o serviço já rodava, confirma o primeiro plano para evitar timeout do Android
            promoteForeground()
            return START_NOT_STICKY
        }
        val runId = ++runSeq
        myRunId = runId
        activeRunId = runId
        active = true

        Job.running = true; Job.stop = false; Job.finished = false; Job.paused = false; Net.blocked = false
        // Só as músicas selecionadas, na ordem atual da lista
        val list = Job.roundList()
        Job.done = 0; Job.total = list.size; Job.counts = Counts(); Job.current = null
        for (t in list) { t.status = ""; t.state = State.PENDING }
        Job.onNotify = { notifyProgress() }
        Job.notifyProgress()

        promoteForeground()
        // Mantém o processador acordado com a tela apagada (no máximo 6 horas).
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TtmlDownloader:download").apply {
            setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L)
        }

        Thread {
            Job.worker = Thread.currentThread()
            try {
                if (Job.fixing) Downloader(this).runFix() else Downloader(this).run()
            } catch (e: Throwable) {
                // Um erro no download não pode derrubar o app: a rodada termina com o que já foi feito
                android.util.Log.w("DownloadService", "download stopped", e)
                CrashLog.note(this, e)
            } finally {
                if (activeRunId == runId) active = false
                Job.main.post { finish(runId) }
            }
        }.start()
        return START_NOT_STICKY
    }

    private fun finish(runId: Long) {
        if (runId != activeRunId) return
        active = false
        Job.running = false
        Job.paused = false
        Net.blocked = false
        Job.worker = null
        // Rodada da tela de letra: ela mesma mostra o resultado (sem relatório nem aviso)
        val quiet = Job.quiet
        Job.finished = !quiet
        Job.onNotify = null
        Job.notifyProgress()
        Job.notifyTrackChanged()
        // Lê a sincronia das letras novas (para os filtros), mesmo com a tela fechada
        InfoJob.request(this)
        try { wake?.release() } catch (_: Exception) { }
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (!quiet) nm.notify(ID_DONE, doneNotification())
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        if (myRunId == activeRunId) {
            active = false
            Job.stopNow()
            Job.running = false
            Job.paused = false
            Net.blocked = false
            Job.onNotify = null
            Job.notifyProgress()
        }
        try { wake?.release() } catch (_: Exception) { }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        if (myRunId == activeRunId) {
            if (active) Job.stopNow()
            active = false
            Job.running = false
            Job.paused = false
            Net.blocked = false
            Job.onNotify = null
            Job.notifyProgress()
        }
        try { wake?.release() } catch (_: Exception) { }
        wake = null
        super.onDestroy()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        // O mesmo intent do ícone: traz o app para a frente como ele estava, sem abrir outra tela inicial
        this, 0, packageManager.getLaunchIntentForPackage(packageName)!!,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (Job.stop) "Stopping after this song…" else if (Job.paused) "Paused" else if (Job.fixing) "Fixing censored words" else "Downloading lyrics"
        val text = "${nf.format(Job.done)} of ${nf.format(Job.total)}" + (Job.current?.let { "  ·  ${it.shownTitle}" } ?: "")
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(maxOf(Job.total, 1), Job.done, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .apply { if (!Job.stop) addAction(Notification.Action.Builder(null, "Stop", stopIntent).build()) }
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    private fun notifyProgress() {
        if (Job.running) nm.notify(ID, progressNotification())
    }

    private fun doneNotification(): Notification {
        val c = Job.counts
        val parts = if (Job.fixing) mutableListOf("${nf.format(c.fixed)} fixed").apply { if (c.notFixed > 0) add("${nf.format(c.notFixed)} couldn't fix") }
            else mutableListOf("${nf.format(c.ttml)} TTML", "${nf.format(c.lrcSynced + c.lrcPlain)} LRC")
        if (c.none > 0 && !Job.fixing) parts += "${nf.format(c.none)} missing"
        if (c.errors > 0) parts += "${nf.format(c.errors)} errors"
        return Notification.Builder(this, CHANNEL_DONE)
            .setSmallIcon(if (c.errors > 0) R.drawable.ic_error else R.drawable.ic_check)
            .setContentTitle(if (Job.fixing) (if (Job.stop) "Fix stopped" else "Censored words fixed") else if (Job.stop) "Download stopped" else "Lyrics downloaded")
            .setContentText(parts.joinToString("  ·  "))
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
    }

    companion object {
        /** O serviço já está baixando (a tela marca Job.running antes de o serviço começar). */
        @Volatile private var active = false
        @Volatile private var activeRunId = 0L
        private var runSeq = 0L
        const val ACTION_STOP = "com.vidal.ttmldownloader.STOP"
        private const val CHANNEL = "downloads"
        private const val CHANNEL_DONE = "done"
        private const val ID = 1
        private const val ID_DONE = 2
    }
}
