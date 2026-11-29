package com.vidal.ttmldownloader

import java.net.HttpURLConnection
import java.net.URL

/**
 * Conexões abertas pelo download (lrc.red e LRCLIB). A pausa ([Job.paused]) fecha todas de uma
 * vez com [abortAll]: a leitura em andamento falha na hora e o download para sem esperar a
 * música terminar.
 */
object Net {
    private val open: MutableSet<HttpURLConnection> = java.util.Collections.synchronizedSet(HashSet())

    /** Abre uma conexão (com o download pausado, falha na hora, para a música não continuar). */
    fun open(url: String): HttpURLConnection {
        if (Job.paused) throw java.io.IOException("paused")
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
