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
        val bytes = Net.get(
            url = url,
            userAgent = userAgent,
            label = "Apple Music (Zarz)",
            pace = pace,
            connectTimeoutMs = 20_000,
            readTimeoutMs = 30_000,
            max429Retries = 1,
            extraNullCodes = setOf(400),
            retryAfter = { con ->
                val errBody = runCatching { con.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) } }.getOrNull()
                parseRetryAfterSec(con.getHeaderField("Retry-After"), errBody)?.takeIf { it in 1L..15L }
            },
        ) ?: return null
        return parseJson(String(bytes, Charsets.UTF_8))
    }

    companion object {
        fun defaultPacer(): () -> Unit = Net.pacer(1050L)

        private fun parseRetryAfterSec(header: String?, errBody: String?): Long? {
            header?.trim()?.toLongOrNull()?.let { return it }
            if (errBody.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(errBody)
                val v = o.optLong("retry_after")
                if (v > 0L) v else null
            }.getOrNull()
        }

        fun parseJson(body: String): Result? {
            val o = JSONObject(body)
            val ttml = o.optNonBlank("ttmlContent") ?: return null
            if (!ttml.contains("<tt")) return null
            val syncType = o.optNonBlank("syncType")
            val ti = o.optJSONObject("trackInfo")
            val isrc = ti?.optNonBlank("isrc")
            val ms = ti?.optLong("durationInMillis") ?: 0L
            val durationSec = if (ms > 0L) ms / 1000.0 else null
            return Result(ttml.toByteArray(Charsets.UTF_8), syncType, isrc, durationSec)
        }
    }
}
