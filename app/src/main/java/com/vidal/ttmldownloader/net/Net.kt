package com.vidal.ttmldownloader.net

import java.net.HttpURLConnection
import java.net.URL

class HttpStatusException(val code: Int, message: String) : java.io.IOException(message)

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
