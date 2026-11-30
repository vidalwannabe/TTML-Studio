package com.vidal.ttmldownloader.net

import java.io.IOException
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject

/**
 * Procura letras no LRCLIB (lrclib.net) pelo título, artista, álbum e duração da música.
 *
 * Regras do LRCLIB (lrclib.net/docs): User-Agent com nome, versão e endereço do app; pedidos um de
 * cada vez, com uma pausa entre eles; respeitar o Retry-After quando ele responder 429.
 * A letra só serve se a duração bater com a da música (até 2 s de diferença).
 */
class Lrclib(private val userAgent: String) {

    /**
     * Uma letra do LRCLIB. [text] é o LRC por linha (ou o texto puro, se não houver tempo).
     * [lyricsfile] é o formato próprio do LRCLIB; quando [hasWordSync], ele tem tempo por palavra.
     */
    class Lyrics(
        val text: String,
        val synced: Boolean,
        val id: Long,
        val plain: String? = null,
        val lyricsfile: String? = null,
        val hasWordSync: Boolean = false,
    )

    sealed class Outcome {
        class Found(val lyrics: Lyrics) : Outcome()
        object Instrumental : Outcome()
        object NotFound : Outcome()
    }

    private var last = 0L

    /**
     * Procura a letra. Uma letra falsa de música instrumental ([placeholder]) conta como
     * instrumental e não é gravada.
     */
    fun find(title: String, artist: String, album: String?, durationSec: Double?): Outcome {
        val r = findAny(title, artist, album, durationSec)
        if (r is Outcome.Found && placeholder(r.lyrics.text, durationSec)) return Outcome.Instrumental
        return r
    }

    private fun findAny(title: String, artist: String, album: String?, durationSec: Double?): Outcome {
        // 1. Busca exata: título, artista, álbum e duração.
        val exact = get(title, artist, album, durationSec)
        if (exact != null) {
            if (exact.optBoolean("instrumental")) return Outcome.Instrumental
            val l = lyricsOf(exact)
            if (l != null && l.synced) return Outcome.Found(l)
            // Só texto: tenta achar uma versão sincronizada na busca antes de aceitar.
            return search(title, artist, durationSec)?.takeIf { it.synced }?.let { Outcome.Found(it) }
                ?: l?.let { Outcome.Found(it) }
                ?: Outcome.NotFound
        }
        // 2. Busca aberta: título sem "(feat. ...)" e só o artista principal, conferindo a duração.
        return search(title, artist, durationSec)?.let { Outcome.Found(it) } ?: Outcome.NotFound
    }

    private fun lyricsOf(o: JSONObject): Lyrics? {
        val synced = o.optStringOrNull("syncedLyrics")
        val plain = o.optStringOrNull("plainLyrics")
        val id = o.optLong("id")
        val file = o.optStringOrNull("lyricsfile")
        val word = o.optBoolean("hasWordSync") && file != null
        return when {
            synced != null -> Lyrics(synced, true, id, plain, file, word)
            plain != null -> Lyrics(plain, false, id, plain, file, word)
            else -> null
        }
    }

    private fun get(title: String, artist: String, album: String?, durationSec: Double?): JSONObject? {
        val q = mutableListOf("track_name" to title, "artist_name" to artist)
        if (!album.isNullOrBlank()) q += "album_name" to album
        if (durationSec != null && durationSec in 1.0..3600.0) q += "duration" to Math.round(durationSec).toString()
        return request("/api/get", q)?.let { JSONObject(it) }
    }

    /**
     * Busca aberta com o título sem "(feat. ...)": primeiro com o artista como está nas tags, depois
     * só com o artista principal ("Eminem, Dido" → "Eminem"), se for diferente.
     */
    private fun search(title: String, artist: String, durationSec: Double?): Lyrics? {
        if (durationSec == null) return null // sem a duração não dá para conferir se é a mesma versão
        val t = cleanTitle(title)
        val main = mainArtist(artist)
        return searchOnce(t, artist, durationSec)
            ?: if (main != artist) searchOnce(t, main, durationSec) else null
    }

    /** Melhor resultado: com a duração certa (até 2 s), sincronizado primeiro, depois o mais perto. */
    private fun searchOnce(title: String, artist: String, durationSec: Double): Lyrics? {
        val body = request("/api/search", listOf("track_name" to title, "artist_name" to artist)) ?: return null
        val arr = JSONArray(body)
        var best: Pair<Lyrics, Double>? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("instrumental")) continue
            val diff = abs(o.optDouble("duration", -1000.0) - durationSec)
            if (diff > 2.0) continue
            val l = lyricsOf(o) ?: continue
            val b = best
            if (b == null || (l.synced && !b.first.synced) || (l.synced == b.first.synced && diff < b.second)) best = l to diff
        }
        return best?.first
    }

    /** GET no LRCLIB. Devolve o corpo (200), null se não achou (404) ou lança erro. */
    private fun request(path: String, query: List<Pair<String, String>>): String? {
        val qs = query.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        var tries = 0
        while (true) {
            val wait = 600 - (System.currentTimeMillis() - last)
            if (wait > 0) Thread.sleep(wait)
            last = System.currentTimeMillis()
            val con = Net.open("https://lrclib.net$path?$qs")
            con.setRequestProperty("User-Agent", userAgent)
            con.connectTimeout = 30000; con.readTimeout = 60000
            try {
                when (val code = con.responseCode) {
                    200 -> return con.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
                    404 -> return null
                    429 -> {
                        if (++tries > 3) throw IOException("LRCLIB rate limit")
                        // No máximo 2 minutos (um Retry-After de uma hora deixava o download parado)
                        val s = (con.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 60L).coerceIn(1L, 120L)
                        Thread.sleep((s * 1000 * (1 + Random.nextDouble(0.3))).toLong())
                    }
                    else -> throw IOException("LRCLIB returned HTTP $code")
                }
            } finally {
                Net.release(con)
            }
        }
    }

    companion object {
        private val FEAT = Regex("""\s*[(\[]\s*(feat|ft|with)\.?\s.*?[)\]]|\s+-\s+(feat|ft)\.?\s.*$""", RegexOption.IGNORE_CASE)
        private val ARTIST_SEP = Regex("""\s*(,|;|&|\bfeat\.?|\bft\.?|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

        /** Linha só com informação da música ("Artist: ...", "Album: ...", "Title: ..."). */
        private val INFO = Regex("""^(artist|album|title|composer|lyricist|writer|songwriter)s?\s*:.*""", RegexOption.IGNORE_CASE)
        /** Etiquetas de tempo ou de cabeçalho no começo da linha ([00:12.34], [ar:...]). */
        private val TAGS = Regex("""^(\s*\[[^\]]*])+""")
        /** Tempo de uma linha LRC, aceitando minutos com 3 dígitos ([100:40.00]). */
        private val TIME = Regex("""^\s*\[(\d{1,3}):(\d{2})""")

        /**
         * Letra falsa, que o LRCLIB guarda para algumas músicas instrumentais: só linhas com o
         * artista, o álbum e o título, ou com todos os tempos depois do fim da música (como
         * "[100:40:39.00]Artist: Black Sabbath").
         */
        fun placeholder(text: String, durationSec: Double?): Boolean {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val bodies = lines.map { TAGS.replace(it, "").trim() }.filter { it.isNotEmpty() }
            if (bodies.isEmpty()) return false
            if (bodies.all { INFO.matches(it) }) return true
            if (durationSec != null && durationSec > 0) {
                val times = lines.mapNotNull { l -> TIME.find(l)?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() } }
                if (times.isNotEmpty() && times.all { it > durationSec + 5 }) return true
            }
            return false
        }

        fun cleanTitle(t: String) = FEAT.replace(t, "").trim().ifEmpty { t }
        fun mainArtist(a: String) = ARTIST_SEP.split(a).firstOrNull { it.isNotBlank() }?.trim() ?: a

        private fun JSONObject.optStringOrNull(k: String): String? =
            if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
    }
}
