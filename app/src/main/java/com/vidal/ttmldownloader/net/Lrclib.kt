package com.vidal.ttmldownloader.net

import com.vidal.ttmldownloader.lyrics.Censor
import java.io.IOException
import java.net.URLEncoder
import java.text.Normalizer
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

    /** Resultado interno de uma busca no /api/search: melhor candidata e se houve placeholder. */
    class SearchPick(val best: Lyrics?, val rank: CandidateRank?, val sawPlaceholder: Boolean)

    /** Critério de desempate entre candidatas dentro de ±2 s. */
    class CandidateRank(
        val tier: Int,             // 2 = word-sync, 1 = line-sync, 0 = plain
        val diffBucket: Int,       // faixas de 0,5 s (menor = melhor)
        val albumMatch: Int,       // 1 se bate com o álbum pedido
        val noScraperCredits: Int, // 1 se não começa com "Lyrics by:" / créditos chineses
        val uncensored: Int,       // 1 se não tem asteriscos (***)
        val hasAlbum: Int,         // 1 se o álbum não é vazio nem "undefined"
        val diff: Double,          // diferença exata de duração (menor = melhor)
    ) : Comparable<CandidateRank> {
        override fun compareTo(other: CandidateRank): Int {
            // Valor positivo = este candidato é MELHOR que [other]
            if (tier != other.tier) return tier.compareTo(other.tier)
            if (diffBucket != other.diffBucket) return other.diffBucket.compareTo(diffBucket)
            if (albumMatch != other.albumMatch) return albumMatch.compareTo(other.albumMatch)
            if (noScraperCredits != other.noScraperCredits) return noScraperCredits.compareTo(other.noScraperCredits)
            if (uncensored != other.uncensored) return uncensored.compareTo(other.uncensored)
            if (hasAlbum != other.hasAlbum) return hasAlbum.compareTo(other.hasAlbum)
            return other.diff.compareTo(diff)
        }
    }

    private var last = 0L

    /**
     * Procura a letra. Letras falsas de música instrumental ([placeholder]) são ignoradas durante
     * a escolha para não bloquearem versões válidas; só viram [Outcome.Instrumental] se nada válido
     * for encontrado.
     */
    fun find(title: String, artist: String, album: String?, durationSec: Double?): Outcome {
        // 1. Busca exata: título, artista, álbum e duração.
        val exact = get(title, artist, album, durationSec)
        if (exact != null) {
            if (exact.optBoolean("instrumental")) return Outcome.Instrumental
            val l = lyricsOf(exact)
            if (l != null && placeholder(l.text, durationSec)) {
                // Letra falsa no /api/get: tenta achar uma letra real na busca antes de marcar instrumental.
                val s = search(title, artist, album, durationSec)
                return s.best?.let { Outcome.Found(it) } ?: Outcome.Instrumental
            }
            if (l != null && l.synced) return Outcome.Found(l)
            // Só texto (ou syncedLyrics sem tempos reais): tenta achar uma versão sincronizada na busca.
            val s = search(title, artist, album, durationSec)
            return s.best?.takeIf { it.synced }?.let { Outcome.Found(it) }
                ?: l?.let { Outcome.Found(it) }
                ?: s.best?.let { Outcome.Found(it) }
                ?: if (s.sawPlaceholder) Outcome.Instrumental else Outcome.NotFound
        }
        // 2. Busca aberta: título sem "(feat. ...)" e, se preciso, só o artista principal.
        val s = search(title, artist, album, durationSec)
        return s.best?.let { Outcome.Found(it) }
            ?: if (s.sawPlaceholder) Outcome.Instrumental else Outcome.NotFound
    }

    /**
     * Textos alternativos no /api/search para descensurar uma letra ([Uncensor]), ordenados dos
     * que têm menos asteriscos para os que têm mais. Exclui [alreadyTried] (se informado).
     */
    fun searchUncensorSources(
        title: String,
        artist: String,
        album: String?,
        durationSec: Double?,
        alreadyTried: String? = null,
    ): List<String> {
        if (durationSec == null) return emptyList()
        val t = cleanTitle(title)
        val main = mainArtist(artist)
        val out = LinkedHashSet<String>()
        fun collect(a: String) {
            val body = request("/api/search", listOf("track_name" to t, "artist_name" to a)) ?: return
            for (src in uncensorSourcesFromSearch(body, durationSec, album, title = t, artist = a)) {
                if (src != alreadyTried) out += src
            }
        }
        collect(artist)
        if (main != artist && out.none { Censor.count(it) == 0 }) collect(main)
        return out.toList()
    }

    private fun get(title: String, artist: String, album: String?, durationSec: Double?): JSONObject? {
        val q = mutableListOf("track_name" to title, "artist_name" to artist)
        if (!album.isNullOrBlank()) q += "album_name" to album
        if (durationSec != null && durationSec in 1.0..3600.0) q += "duration" to Math.round(durationSec).toString()
        return request("/api/get", q)?.let { JSONObject(it) }
    }

    /**
     * Busca aberta com o título sem "(feat. ...)": primeiro com o artista como está nas tags; se não
     * achar nada sincronizado, tenta também só com o artista principal ("Eminem, Dido" → "Eminem")
     * e fica com o melhor resultado entre as duas buscas.
     */
    private fun search(title: String, artist: String, album: String?, durationSec: Double?): SearchPick {
        if (durationSec == null) return SearchPick(null, null, false)
        val t = cleanTitle(title)
        val main = mainArtist(artist)
        val first = searchOnce(t, artist, album, durationSec)
        if (main == artist || (first.best != null && first.best.synced)) return first
        val second = searchOnce(t, main, album, durationSec)
        val pick = when {
            first.best == null -> second.best to second.rank
            second.best == null -> first.best to first.rank
            second.rank != null && (first.rank == null || second.rank > first.rank) -> second.best to second.rank
            else -> first.best to first.rank
        }
        return SearchPick(pick.first, pick.second, first.sawPlaceholder || second.sawPlaceholder)
    }

    /** Melhor resultado de uma chamada /api/search dentro de ±2 s. */
    private fun searchOnce(title: String, artist: String, album: String?, durationSec: Double): SearchPick {
        val body = request("/api/search", listOf("track_name" to title, "artist_name" to artist))
            ?: return SearchPick(null, null, false)
        return pickFromSearch(body, durationSec, album, title = title, artist = artist)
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
                        if (++tries > 3) throw HttpStatusException(429, "LRCLIB rate limit")
                        // No máximo 2 minutos (um Retry-After de uma hora deixava o download parado)
                        val s = (con.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 60L).coerceIn(1L, 120L)
                        Thread.sleep((s * 1000 * (1 + Random.nextDouble(0.3))).toLong())
                    }
                    else -> throw HttpStatusException(code, "LRCLIB returned HTTP $code")
                }
            } finally {
                Net.release(con)
            }
        }
    }

    companion object {
        private val FEAT = Regex("""\s*[(\[]\s*(?:feat|ft|with)\.?\s.*?[)\]]|\s+(?:-\s+)?(?:feat|ft)\.?\s.*$""", RegexOption.IGNORE_CASE)
        private val ARTIST_SEP = Regex("""\s*(?:,|;|&|\bfeat\.?|\bft\.?|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

        /** Linha só com informação da música ("Artist: ...", "Album: ...", "Title: ..."). */
        private val INFO = Regex("""^(artist|album|title|composer|lyricist|writer|songwriter)s?\s*:.*""", RegexOption.IGNORE_CASE)
        /** Etiquetas de tempo ou de cabeçalho no começo da linha ([00:12.34], [ar:...]). */
        private val TAGS = Regex("""^(\s*\[[^\]]*])+""")
        /** Cabeçalho LRC ([ar:...], [ti:...], [bg:...]). */
        private val LRC_HEADER = Regex("""^\[[A-Za-z#][\w#]*:.*]$""")
        /** Tempo de uma linha LRC, aceitando horas e minutos com até 3 dígitos. */
        private val SYNC_TIME = Regex("""^\s*\[\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?]""")
        /** Tempo de uma linha LRC para conferir se passa do fim da música. */
        private val TIME = Regex("""^\s*\[(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?\]""")
        /** Créditos típicos de letras raspadas de serviços chineses (QQ Music/NetEase) no topo. */
        private val SCRAPER_CREDIT = Regex("""(?i)\b(?:lyrics|composed|arranged|written|produced)\s+by\s*[:：]|(?:作词|作曲|编曲)\s*[:：]""")
        private val MARKS = Regex("\\p{M}")
        private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]")

        /**
         * Confere se [text] é realmente um LRC sincronizado (e não texto puro ou só 1 linha de
         * cabeçalho gravada por engano no campo `syncedLyrics` do LRCLIB).
         */
        fun hasRealSync(text: String): Boolean {
            var timed = 0
            var untimed = 0
            for (raw in text.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                if (SYNC_TIME.containsMatchIn(line)) timed++
                else if (!LRC_HEADER.matches(line)) untimed++
            }
            return timed > 0 && timed >= untimed
        }

        /** Verifica se as primeiras linhas úteis trazem créditos de scraper ("Lyrics by：..."). */
        fun hasScraperCredits(text: String): Boolean {
            var checked = 0
            for (raw in text.lines()) {
                val line = raw.trim()
                if (line.isEmpty() || LRC_HEADER.matches(line)) continue
                val body = TAGS.replace(line, "").trim()
                if (body.isEmpty()) continue
                if (SCRAPER_CREDIT.containsMatchIn(body)) return true
                if (++checked >= 5) break
            }
            return false
        }

        private fun normAlbum(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(MARKS, "").replace(NON_ALNUM, "")

        /** Extrai [Lyrics] de um JSON do LRCLIB, validando se `syncedLyrics` tem tempos reais. */
        fun lyricsOf(o: JSONObject): Lyrics? {
            val synced = o.optStringOrNull("syncedLyrics")
            val plain = o.optStringOrNull("plainLyrics")
            val id = o.optLong("id")
            val file = o.optStringOrNull("lyricsfile")
            val realSynced = synced != null && hasRealSync(synced)
            val word = o.optBoolean("hasWordSync") && file != null && realSynced
            return when {
                synced != null && realSynced -> Lyrics(synced, true, id, plain, file, word)
                plain != null -> Lyrics(plain, false, id, plain, file, false)
                synced != null -> Lyrics(synced, false, id, synced, file, false)
                else -> null
            }
        }

        private fun matchesTrack(o: JSONObject, wantTitle: String?, wantArtist: String?): Boolean {
            if (wantTitle != null) {
                val candTitle = o.optStringOrNull("trackName") ?: return false
                val wt = LrcRedSearch.norm(cleanTitle(wantTitle))
                if (wt.isNotEmpty() && LrcRedSearch.norm(cleanTitle(candTitle)) != wt) return false
            }
            if (wantArtist != null) {
                val candArtist = o.optStringOrNull("artistName") ?: return false
                if (!LrcRedSearch.sameArtist(candArtist, wantArtist)) return false
            }
            return true
        }

        /**
         * Escolhe o melhor resultado de um JSON do `/api/search` (até ±2 s de duração), ignorando
         * instrumentais e placeholders. Prioriza word-sync > line-sync > plain, faixas de 0,5 s de
         * duração, álbum compatível, ausência de créditos de scraper, ausência de censura e álbum preenchido.
         */
        fun pickFromSearch(
            body: String,
            durationSec: Double,
            album: String? = null,
            title: String? = null,
            artist: String? = null,
        ): SearchPick {
            val arr = JSONArray(body)
            val wantAlbum = album?.trim()?.takeIf { it.isNotEmpty() }?.let { normAlbum(it) }
            var best: Lyrics? = null
            var bestRank: CandidateRank? = null
            var sawPlaceholder = false
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optBoolean("instrumental")) continue
                if (!matchesTrack(o, title, artist)) continue
                val diff = abs(o.optDouble("duration", -1000.0) - durationSec)
                if (diff > 2.0) continue
                val l = lyricsOf(o) ?: continue
                if (placeholder(l.text, durationSec)) { sawPlaceholder = true; continue }
                val candAlbum = o.optStringOrNull("albumName")
                val albumMatch = if (wantAlbum != null && candAlbum != null && normAlbum(candAlbum) == wantAlbum) 1 else 0
                val hasAlbum = if (candAlbum != null && !candAlbum.equals("undefined", ignoreCase = true)) 1 else 0
                val tier = when {
                    l.synced && l.hasWordSync -> 2
                    l.synced -> 1
                    else -> 0
                }
                val rank = CandidateRank(
                    tier = tier,
                    diffBucket = (diff * 2.0).toInt(),
                    albumMatch = albumMatch,
                    noScraperCredits = if (hasScraperCredits(l.text)) 0 else 1,
                    uncensored = if (Censor.count(l.plain ?: l.text) == 0) 1 else 0,
                    hasAlbum = hasAlbum,
                    diff = diff,
                )
                if (bestRank == null || rank > bestRank) {
                    best = l
                    bestRank = rank
                }
            }
            return SearchPick(best, bestRank, sawPlaceholder)
        }

        /**
         * Devolve os textos válidos de um `/api/search` para descensura, ordenados por menos
         * asteriscos primeiro, depois álbum compatível e menor diferença de duração.
         */
        fun uncensorSourcesFromSearch(
            body: String,
            durationSec: Double,
            album: String? = null,
            title: String? = null,
            artist: String? = null,
        ): List<String> {
            val arr = JSONArray(body)
            val wantAlbum = album?.trim()?.takeIf { it.isNotEmpty() }?.let { normAlbum(it) }
            class Entry(val text: String, val censored: Int, val albumMatch: Int, val diff: Double)
            val entries = mutableListOf<Entry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optBoolean("instrumental")) continue
                if (!matchesTrack(o, title, artist)) continue
                val diff = abs(o.optDouble("duration", -1000.0) - durationSec)
                if (diff > 2.0) continue
                val l = lyricsOf(o) ?: continue
                if (placeholder(l.text, durationSec)) continue
                val txt = l.plain ?: l.text
                val candAlbum = o.optStringOrNull("albumName")
                val albumMatch = if (wantAlbum != null && candAlbum != null && normAlbum(candAlbum) == wantAlbum) 1 else 0
                entries += Entry(txt, Censor.count(txt), albumMatch, diff)
            }
            return entries
                .sortedWith(compareBy<Entry> { it.censored }.thenByDescending { it.albumMatch }.thenBy { it.diff })
                .map { it.text }
                .distinct()
        }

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
                val times = lines.mapNotNull { l ->
                    TIME.find(l)?.let { m ->
                        val (a, b, c, _, frac) = m.destructured
                        if (c.isNotEmpty() && frac.isNotEmpty()) a.toInt() * 3600 + b.toInt() * 60 + c.toInt()
                        else a.toInt() * 60 + b.toInt()
                    }
                }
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
