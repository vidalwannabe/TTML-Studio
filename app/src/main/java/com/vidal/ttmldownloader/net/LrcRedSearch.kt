package com.vidal.ttmldownloader.net

import java.io.IOException
import java.net.URLEncoder
import kotlin.math.abs
import org.json.JSONObject

/**
 * Busca no lrc.red por título e artista (`GET https://lrc.red/search.json?q=...`, veja lrc.red/api).
 * Serve para achar o ISRC que o lrc.red usa quando a música não tem ISRC nas tags, ou quando o ISRC
 * dela não está no lrc.red (por exemplo, uma remasterização com outro código).
 *
 * Só aceita um resultado com o mesmo título (sem "(feat. ...)"), o mesmo artista e duração até
 * [MAX_DIFF] segundos diferente, para não pegar outra versão (ao vivo, remix, edit).
 */
class LrcRedSearch(private val userAgent: String, private val pace: () -> Unit = {}) {

    class Hit(val isrc: String, val title: String, val artist: String, val duration: Double?)

    /** ISRC do lrc.red para esta música, ou null se não achar um resultado confiável. */
    fun find(title: String, artist: String, durationSec: Double?): String? {
        if (durationSec == null) return null // sem a duração não dá para conferir a versão
        val t = Lrclib.cleanTitle(title)
        val main = Lrclib.mainArtist(artist)
        // 1. Artista e título juntos; 2. só o título (às vezes o artista vem escrito diferente)
        for (q in listOf("$main $t", t)) {
            // Só um ISRC válido entra no endereço do lrc.red (lrc.red/s/<isrc>.ttml)
            pick(request(q), title, artist, durationSec)?.let { h -> h.isrc.trim().uppercase().takeIf { com.vidal.ttmldownloader.scan.Tags.isIsrc(it) }?.let { return it } }
        }
        return null
    }

    private fun request(q: String): List<Hit> {
        var tries = 0
        while (true) {
            pace()
            val con = Net.open("https://lrc.red/search.json?q=" + URLEncoder.encode(q, "UTF-8"))
            con.setRequestProperty("User-Agent", userAgent)
            con.connectTimeout = 30000; con.readTimeout = 60000
            try {
                when (val code = con.responseCode) {
                    200 -> return parse(con.inputStream.use { String(it.readBytes(), Charsets.UTF_8) })
                    404 -> return emptyList()
                    429 -> {
                        if (++tries > 3) throw HttpStatusException(429, "lrc.red search rate limit")
                        val s = (con.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 60L).coerceIn(1L, 120L)
                        Thread.sleep(s * 1000L)
                    }
                    else -> throw HttpStatusException(code, "lrc.red search returned HTTP $code")
                }
            } finally {
                Net.release(con)
            }
        }
    }

    companion object {
        const val MAX_DIFF = 2.0
        private val MARKS = Regex("\\p{M}")
        private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]")
        private val ARTIST_TOKENS = Regex("""\s*(?:,|;|&|\bfeat\.?|\bft\.?|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

        fun parse(body: String): List<Hit> {
            val o = JSONObject(body)
            val arr = o.optJSONArray("hits") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val h = arr.optJSONObject(i) ?: return@mapNotNull null
                val isrc = h.optString("isrc").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Hit(isrc, h.optString("title"), h.optString("artist"), h.optDouble("duration", -1.0).takeIf { it > 0 })
            }
        }

        internal fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(MARKS, "").replace("&", "and").replace(NON_ALNUM, "")

        private fun artistParts(s: String): Set<String> {
            val out = mutableSetOf<String>()
            val full = norm(s)
            if (full.isNotEmpty()) out += full
            for (raw in ARTIST_TOKENS.split(s)) {
                val n = norm(raw)
                if (n.isNotEmpty()) out += n
                // Separa "Artista A/Artista B" sem quebrar nomes como "AC/DC"
                if ('/' in raw) {
                    val slashParts = raw.split('/').map { it.trim() }
                    if (slashParts.size >= 2 && slashParts.all { norm(it).length >= 3 }) {
                        slashParts.map { norm(it) }.filter { it.isNotEmpty() }.forEach { out += it }
                    }
                }
            }
            return out
        }

        internal fun sameArtist(hitArtist: String, wantArtist: String): Boolean {
            val hitFull = norm(hitArtist)
            val wantFull = norm(wantArtist)
            val wantMain = norm(Lrclib.mainArtist(wantArtist))
            if (hitFull.isEmpty() || wantMain.isEmpty()) return false
            if (hitFull == wantFull || hitFull == wantMain) return true
            val hitParts = artistParts(hitArtist)
            if (wantMain in hitParts || wantFull in hitParts) return true
            val wantParts = artistParts(wantArtist)
            if (hitParts.any { it in wantParts }) return true
            return false
        }

        /** O melhor resultado: mesmo título, mesmo artista e duração até [MAX_DIFF] s; o de duração mais perto. */
        fun pick(hits: List<Hit>, title: String, artist: String, durationSec: Double): Hit? {
            val wantTitle = norm(Lrclib.cleanTitle(title))
            if (wantTitle.isEmpty() || norm(Lrclib.mainArtist(artist)).isEmpty()) return null
            return hits.filter { h ->
                val d = h.duration ?: return@filter false
                norm(Lrclib.cleanTitle(h.title)) == wantTitle &&
                    sameArtist(h.artist, artist) &&
                    abs(d - durationSec) <= MAX_DIFF
            }.minByOrNull { abs(it.duration!! - durationSec) }
        }
    }
}
