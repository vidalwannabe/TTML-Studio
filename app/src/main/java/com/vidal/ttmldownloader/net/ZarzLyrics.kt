package com.vidal.ttmldownloader.net

import org.json.JSONObject

/**
 * Busca letras do Apple Music via `https://api.zarz.moe/apple-music/lyrics?id=...&v=2`.
 * Atua como fonte intermediária entre `lrc.red` e `LRCLIB`. Não depende do Android.
 */
class ZarzLyrics(
    private val userAgent: String,
    private val pace: () -> Unit = defaultPacer(),
) {

    class Result(
        val ttml: ByteArray,
        val syncType: String?,
        val isrc: String?,
        val durationSec: Double?,
    )

    /**
     * Baixa o TTML da música [trackId]. Com [syllableOnly], pede apenas `variant=syllable` (retorna
     * null se só houver linha). Devolve null em 400/404 ou resposta sem TTML válido.
     */
    fun fetch(trackId: Long, syllableOnly: Boolean = false): Result? {
        val variant = if (syllableOnly) "syllable" else "auto"
        val url = "https://api.zarz.moe/apple-music/lyrics?id=$trackId&v=2&variant=$variant"
        var tries = 0
        while (true) {
            pace()
            val con = Net.open(url)
            con.setRequestProperty("User-Agent", userAgent)
            con.connectTimeout = 20000
            con.readTimeout = 30000
            try {
                when (val code = con.responseCode) {
                    200 -> {
                        val body = con.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
                        return parseJson(body)
                    }
                    400, 404 -> return null
                    429 -> {
                        val errBody = runCatching { con.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) } }.getOrNull()
                        val retrySec = parseRetryAfterSec(con.getHeaderField("Retry-After"), errBody)
                        if (tries == 0 && retrySec != null && retrySec in 1L..15L) {
                            tries++
                            Thread.sleep(retrySec * 1000L)
                            continue
                        }
                        throw HttpStatusException(429, "Apple Music (Zarz) rate limit")
                    }
                    else -> throw HttpStatusException(code, "Apple Music (Zarz) returned HTTP $code")
                }
            } finally {
                Net.release(con)
            }
        }
    }

    companion object {
        fun defaultPacer(): () -> Unit {
            var last = 0L
            return {
                val wait = 1050L - (System.currentTimeMillis() - last)
                if (wait > 0L) Thread.sleep(wait)
                last = System.currentTimeMillis()
            }
        }

        private fun parseRetryAfterSec(header: String?, errBody: String?): Long? {
            header?.trim()?.toLongOrNull()?.let { return it }
            if (errBody.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(errBody)
                val v = o.optLong("retry_after")
                if (v > 0L) v else null
            }.getOrNull()
        }

        private fun JSONObject.optStr(k: String): String? =
            if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }

        fun parseJson(body: String): Result? {
            val o = JSONObject(body)
            val ttml = o.optStr("ttmlContent") ?: return null
            if (!ttml.contains("<tt")) return null
            val syncType = o.optStr("syncType")
            val ti = o.optJSONObject("trackInfo")
            val isrc = ti?.optStr("isrc")
            val ms = ti?.optLong("durationInMillis") ?: 0L
            val durationSec = if (ms > 0L) ms / 1000.0 else null
            return Result(ttml.toByteArray(Charsets.UTF_8), syncType, isrc, durationSec)
        }
    }
}
