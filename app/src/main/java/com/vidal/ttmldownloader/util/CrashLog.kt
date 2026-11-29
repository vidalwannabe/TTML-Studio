package com.vidal.ttmldownloader.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de travamentos, para achar a causa sem o logcat: cada erro que derrubaria o app (e os
 * que o download segura) vai para `files/crash.txt`; na abertura seguinte, os motivos do Android
 * para as últimas saídas do app (travamento, app sem resposta, falta de memória, serviço que não
 * entrou em primeiro plano) vão para `files/exits.txt`. Os dois ficam com no máximo 64 KB.
 */
object CrashLog {
    private var installed = false

    /** Liga o registro (uma vez por processo) e grava os motivos das últimas saídas. */
    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try { append(app, "crash.txt", "uncaught in ${thread.name}\n" + trace(e)) } catch (_: Throwable) { }
            previous?.uncaughtException(thread, e)
        }
        Thread { try { exits(app) } catch (_: Throwable) { } }.start()
    }

    /** Registra um erro que foi segurado (o app continua). */
    fun note(ctx: Context, e: Throwable) {
        try { append(ctx.applicationContext, "crash.txt", "caught\n" + trace(e)) } catch (_: Throwable) { }
    }

    private fun exits(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        val seen = prefs.getLong("lastExit", 0L)
        val list = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5).filter { it.timestamp > seen }
        if (list.isEmpty()) return
        val sb = StringBuilder()
        for (x in list.sortedBy { it.timestamp }) {
            sb.append(stamp(x.timestamp)).append("  reason=").append(x.reason)
                .append(" status=").append(x.status).append(" importance=").append(x.importance)
                .append(" pss=").append(x.pss).append("KB\n  ").append(x.description ?: "").append('\n')
        }
        append(ctx, "exits.txt", sb.toString())
        prefs.edit().putLong("lastExit", list.maxOf { it.timestamp }).apply()
    }

    private fun version(ctx: Context) = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Throwable) { "?" }

    private fun trace(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()

    private fun stamp(ms: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(ms))

    @Synchronized private fun append(ctx: Context, name: String, text: String) {
        val f = File(ctx.filesDir, name)
        val old = if (f.isFile) f.readText().takeLast(48 * 1024) else ""
        f.writeText(old + "=== " + stamp(System.currentTimeMillis()) + " v" + version(ctx) + "\n" + text + "\n")
    }
}
