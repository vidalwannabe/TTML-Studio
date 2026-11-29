package com.vidal.ttmldownloader

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização automática (toggle em Settings): ao abrir o app, procura uma versão nova nos releases
 * do GitHub, baixa o APK anexado para o cache do app e abre a instalação do Android (que sempre
 * pede a confirmação da pessoa). Sem internet, sem release ou sem APK anexado, não faz nada.
 */
object Updater {

    private const val API = "https://api.github.com/repos/vidalwannabe/ttml-downloader/releases/latest"
    const val AUTHORITY = "com.vidal.ttmldownloader.apk"

    class Release(val version: String, val apkUrl: String, val notes: String)

    /** Telas do app abertas agora (entre onStart e onStop): de 0 para 1, o app voltou para a frente. */
    private var started = 0
    /** A tela que saiu está sendo recriada (preto puro): a próxima volta não conta como abrir o app. */
    private var recreating = false
    /** Procurando agora, ou com o aviso "Update available" na tela: não procura de novo por cima. */
    private var busy = false

    /**
     * Chamado no onStart de cada tela. Quando o app volta para a frente (aberto do zero, ou trazido
     * de volta dos apps recentes) com "Auto update" ligado, procura uma versão nova em silêncio.
     */
    fun onScreenStart(a: Activity, ui: Ui) {
        started++
        val came = started == 1 && !recreating
        recreating = false
        if (!came || pending != null) return
        if (!a.getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean("autoUpdate", false)) return
        checkAndOffer(a, ui, quiet = true)
    }

    /** Chamado no onStop de cada tela. */
    fun onScreenStop(a: Activity) {
        if (started > 0) started--
        if (a.isChangingConfigurations) recreating = true
    }
    /** APK baixado esperando a permissão de instalar apps desta fonte. */
    @Volatile var pending: File? = null

    /**
     * Compara versões por partes numéricas separadas por ponto ("2.28" > "2.2", porque 28 > 2;
     * "2.10" > "2.9"). Ignora um "v" no começo e o que não for número em cada parte.
     */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.')
            .map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** A última procura ([check]) falhou (sem internet, GitHub fora do ar): não dá para dizer que não há versão nova. */
    @Volatile var failed = false

    /** O último release, se for mais novo que [current] e tiver um APK anexado. Null em qualquer falha ([failed]). */
    fun check(current: String): Release? = try {
        failed = false
        val con = URL(API).openConnection() as HttpURLConnection
        con.setRequestProperty("User-Agent", "TtmlDownloader/$current")
        con.setRequestProperty("Accept", "application/vnd.github+json")
        con.connectTimeout = 10000; con.readTimeout = 15000
        try {
            if (con.responseCode != 200) null
            else {
                val o = JSONObject(con.inputStream.use { String(it.readBytes(), Charsets.UTF_8) })
                val tag = o.optString("tag_name", "")
                val assets = o.optJSONArray("assets")
                var apk: String? = null
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name").endsWith(".apk", ignoreCase = true)) { apk = a.optString("browser_download_url"); break }
                }
                if (tag.isNotEmpty() && apk != null && apk.isNotEmpty() && isNewer(tag, current))
                    Release(tag.removePrefix("v").removePrefix("V"), apk, o.optString("body", "")) else null
            }
        } finally { con.disconnect() }
    } catch (_: Exception) { failed = true; null }

    private fun versionName(a: Activity) = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    /**
     * Procura uma versão nova e, se houver, pergunta se pode baixar e instalar. Usado ao abrir o app
     * ([quiet]: sem versão nova ou sem internet, não avisa nada) e ao ligar "Auto update" em Settings
     * (aí avisa o resultado: versão mais recente ou falha ao procurar).
     */
    fun checkAndOffer(a: Activity, ui: Ui, quiet: Boolean) {
        if (busy) return
        busy = true
        val current = versionName(a)
        Thread {
            val r = check(current)
            val couldNotCheck = failed
            a.runOnUiThread {
                busy = false
                if (a.isDestroyed) return@runOnUiThread
                when {
                    r != null -> {
                        busy = true // até o aviso fechar
                        ui.dialog()
                            .setTitle("Update available")
                            .setMessage("Version ${r.version} is available (you have $current). Download and install it now?")
                            .setPositiveButton("Update") { _, _ -> downloadAndInstall(a, r) }
                            .setNegativeButton("Later", null)
                            .setOnDismissListener { busy = false }
                            .show()
                    }
                    quiet -> {}
                    couldNotCheck -> android.widget.Toast.makeText(a, "Couldn't check for updates.", android.widget.Toast.LENGTH_SHORT).show()
                    else -> android.widget.Toast.makeText(a, "You have the latest version.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun downloadAndInstall(a: Activity, r: Release) {
        android.widget.Toast.makeText(a, "Downloading version ${r.version}…", android.widget.Toast.LENGTH_LONG).show()
        val app = a.applicationContext
        Thread {
            val file = try { download(app, r) { } } catch (_: Exception) { null }
            a.runOnUiThread {
                if (file == null) { android.widget.Toast.makeText(app, "Couldn't download the update.", android.widget.Toast.LENGTH_LONG).show(); return@runOnUiThread }
                if (!a.isDestroyed) install(a, file)
            }
        }.start()
    }

    /** Baixa o APK para `cacheDir/updates` (primeiro como .part). [onProgress] recebe 0 a 100. */
    fun download(ctx: Context, r: Release, onProgress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // APKs antigos
        val file = File(dir, "ttml_downloader_${r.version}.apk")
        val part = File(file.path + ".part")
        var url = URL(r.apkUrl)
        var con = url.openConnection() as HttpURLConnection
        // O GitHub redireciona o download para outro endereço
        var hops = 0
        while (con.responseCode in 301..308 && hops++ < 5) {
            val next = con.getHeaderField("Location") ?: break
            con.disconnect()
            url = URL(url, next)
            con = url.openConnection() as HttpURLConnection
        }
        try {
            if (con.responseCode != 200) error("HTTP ${con.responseCode}")
            val total = con.contentLengthLong
            con.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
        } finally { con.disconnect() }
        if (!part.renameTo(file)) error("could not save the update")
        return file
    }

    /**
     * Abre a instalação do Android. Sem a permissão de instalar apps desta fonte, leva a pessoa à
     * tela do sistema e guarda o APK em [pending] para tentar de novo quando ela voltar.
     */
    fun install(a: Activity, file: File) {
        if (!a.packageManager.canRequestPackageInstalls()) {
            pending = file
            a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            return
        }
        pending = null
        val uri = Uri.parse("content://$AUTHORITY/${file.name}")
        a.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Entrega o APK baixado ([Updater]) para o instalador do Android, só para leitura e só para quem
 * recebeu a permissão no Intent. Faz o papel do FileProvider (o app não usa bibliotecas além do
 * Android) e só serve arquivos de `cacheDir/updates`.
 */
class ApkProvider : ContentProvider() {
    override fun onCreate() = true

    private fun fileOf(uri: Uri): File {
        val name = File(uri.lastPathSegment ?: throw FileNotFoundException()).name
        val f = File(File(context!!.cacheDir, "updates"), name)
        if (!f.isFile || !name.endsWith(".apk")) throw FileNotFoundException(name)
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileOf(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri) = "application/vnd.android.package-archive"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = fileOf(uri)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>(f.name, f.length())) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
