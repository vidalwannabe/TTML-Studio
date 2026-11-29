package com.vidal.ttmldownloader.net

import java.net.HttpURLConnection
import java.net.URL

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

    private val open: MutableSet<HttpURLConnection> = java.util.Collections.synchronizedSet(HashSet())

    /** Abre uma conexão (com o download pausado, falha na hora, para a música não continuar). */
    fun open(url: String): HttpURLConnection {
        if (blocked) throw java.io.IOException("paused")
        return (URL(url).openConnection() as HttpURLConnection).also { open += it }
    }

    fun release(con: HttpURLConnection) {
        open -= con
        try { con.disconnect() } catch (_: Exception) { }
    }

    fun abortAll() {
        val all = synchronized(open) { open.toList() }
        for (c in all) try { c.disconnect() } catch (_: Exception) { }
    }
}
