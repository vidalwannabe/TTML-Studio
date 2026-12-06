package com.vidal.ttmldownloader.net

import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random
import org.json.JSONObject

class HttpStatusException(val code: Int, message: String) : java.io.IOException(message)

internal fun JSONObject.optNonBlank(k: String): String? =
    if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }

/**
 * Conexões abertas pelo download (lrc.red e LRCLIB). A pausa ([Job.paused]) fecha todas de uma
 * vez com [abortAll]: a leitura em andamento falha na hora e o download para sem esperar a
 * música terminar.
 */
object Net {
    /**
     * Com o download pausado, novas conexões falham na hora (para a música não continuar).
     * Ligado e desligado por [Job.pause] e [Job.resume]; fica aqui, e não no Job, para este
     * arquivo não depender do Android e poder rodar nos testes do PC.
     */
    @Volatile var blocked = false

    private val open = HashSet<HttpURLConnection>()

    fun pacer(intervalMs: Long): () -> Unit {
        val lock = Any()
        var last = 0L
        return {
            synchronized(lock) {
                val wait = intervalMs - (System.currentTimeMillis() - last)
                if (wait > 0L) Thread.sleep(wait)
                last = System.currentTimeMillis()
            }
        }
    }

    fun get(
        url: String,
        userAgent: String,
        label: String,
        pace: () -> Unit = {},
        connectTimeoutMs: Int = 30_000,
        readTimeoutMs: Int = 60_000,
        max429Retries: Int = 3,
        extraNullCodes: Set<Int> = emptySet(),
        forbiddenIsRateLimit: Boolean = false,
        jitter429: Boolean = false,
        retryAfter: ((HttpURLConnection) -> Long?)? = null,
        on429: ((Long) -> Unit)? = null,
    ): ByteArray? {
        var tries = 0
        while (true) {
            pace()
            val con = open(url)
            con.setRequestProperty("User-Agent", userAgent)
            con.connectTimeout = connectTimeoutMs
            con.readTimeout = readTimeoutMs
            try {
                when (val code = con.responseCode) {
                    200 -> return con.inputStream.use { it.readBytes() }
                    404 -> return null
                    429 -> {
                        val s = if (retryAfter != null) {
                            retryAfter(con) ?: throw HttpStatusException(429, "$label rate limit")
                        } else {
                            (con.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 60L).coerceIn(1L, 120L)
                        }
                        if (++tries > max429Retries) throw HttpStatusException(429, "$label rate limit")
                        on429?.invoke(s)
                        val ms = if (jitter429) (s * 1000 * (1 + Random.nextDouble(0.3))).toLong() else s * 1000L
                        Thread.sleep(ms)
                    }
                    else -> {
                        if (code in extraNullCodes) return null
                        if (forbiddenIsRateLimit && code == 403) throw HttpStatusException(code, "$label rate limit (HTTP $code)")
                        throw HttpStatusException(code, "$label returned HTTP $code")
                    }
                }
            } finally {
                release(con)
            }
        }
    }

    /** Abre uma conexão (com o download pausado, falha na hora, para a música não continuar). */
    fun open(url: String): HttpURLConnection {
        if (blocked) throw java.io.IOException("paused")
        val con = URL(url).openConnection() as HttpURLConnection
        synchronized(open) {
            if (blocked) {
                Thread { try { con.disconnect() } catch (_: Exception) { } }.start()
                throw java.io.IOException("paused")
            }
            open += con
        }
        return con
    }

    fun release(con: HttpURLConnection) {
        synchronized(open) { open -= con }
        try { con.disconnect() } catch (_: Exception) { }
    }

    fun abortAll() {
        val all = synchronized(open) {
            val snap = open.toList()
            open.clear()
            snap
        }
        if (all.isEmpty()) return
        Thread {
            for (c in all) try { c.disconnect() } catch (_: Exception) { }
        }.start()
    }
}
