package com.vidal.ttmldownloader.net

import java.net.URLEncoder
import kotlin.math.abs
import org.json.JSONObject

/**
 * Busca IDs de músicas e álbuns na API pública da iTunes Search (`itunes.apple.com/search` e
 * `/lookup`) para alimentar o provedor Apple Music (Zarz). Não depende do Android.
 */
class ItunesSearch(
    private val userAgent: String,
    private val pace: () -> Unit = defaultPacer(),
) {

    class ItunesTrack(
        val trackId: Long,
        val collectionId: Long?,
        val title: String,
        val artist: String,
        val album: String?,
        val durationSec: Double?,
        val explicitness: String?,
    )

    class ItunesAlbum(
        val collectionId: Long,
        val name: String,
        val artist: String,
        val trackCount: Int,
        val explicitness: String?,
    )

    /** Busca uma música isolada pelo título, artista, álbum e duração (±[MAX_DIFF] s). */
    fun searchTrack(title: String, artist: String, album: String?, durationSec: Double?): ItunesTrack? {
        if (durationSec == null) return null
        val t = Lrclib.cleanTitle(title)
        val main = Lrclib.mainArtist(artist)
        val firstTerm = if (main.isNotEmpty()) "$main $t" else t
        val firstBody = request("https://itunes.apple.com/search?term=${URLEncoder.encode(firstTerm, "UTF-8")}&media=music&entity=song&limit=15")
        val firstTracks = firstBody?.let(::parseTracks).orEmpty()
        pickTrack(firstTracks, title, artist, album, durationSec)?.let { return it }
        if (firstTracks.isEmpty() && main.isNotEmpty() && t != firstTerm) {
            val secondBody = request("https://itunes.apple.com/search?term=${URLEncoder.encode(t, "UTF-8")}&media=music&entity=song&limit=15")
            val secondTracks = secondBody?.let(::parseTracks).orEmpty()
            return pickTrack(secondTracks, title, artist, album, durationSec)
        }
        return null
    }

    /** Busca o `collectionId` do álbum e devolve todas as faixas dele via `/lookup`. */
    fun searchAlbumTracks(artist: String, album: String, expectedTrackCount: Int? = null): List<ItunesTrack> {
        val main = Lrclib.mainArtist(artist)
        val cleanAlb = cleanAlbum(album)
        val term = if (main.isNotEmpty()) "$main $cleanAlb" else cleanAlb
        val body = request("https://itunes.apple.com/search?term=${URLEncoder.encode(term, "UTF-8")}&media=music&entity=album&limit=10")
            ?: return emptyList()
        val picked = pickAlbums(parseAlbums(body), artist, album, expectedTrackCount).firstOrNull() ?: return emptyList()
        return lookupAlbumTracks(picked.collectionId)
    }

    /** Consulta todas as faixas de um álbum conhecido pelo `collectionId`. */
    fun lookupAlbumTracks(collectionId: Long): List<ItunesTrack> {
        val body = request("https://itunes.apple.com/lookup?id=$collectionId&entity=song&limit=200") ?: return emptyList()
        return parseTracks(body)
    }

    private fun request(url: String): String? = Net.get(
        url = url,
        userAgent = userAgent,
        label = "iTunes",
        pace = pace,
        connectTimeoutMs = 20_000,
        readTimeoutMs = 30_000,
        max429Retries = 0,
        forbiddenIsRateLimit = true,
    )?.let { String(it, Charsets.UTF_8) }

    companion object {
        const val MAX_DIFF = 2.0
        private val ALBUM_EDITION = Regex(
            """\s*[\(\[]\s*(?:deluxe|expanded|explicit|clean|remaster(?:ed)?|special|bonus|anniversary|edition|version)[^\)\]]*[\)\]]\s*$|\s*-\s*(?:ep|single|deluxe|remaster(?:ed)?).*$""",
            RegexOption.IGNORE_CASE,
        )

        /** Espaça pedidos públicos ao iTunes (~1 a cada 3,1 s) para ficar dentro de ~20 req/min. */
        fun defaultPacer(): () -> Unit = Net.pacer(3100L)

        fun parseTracks(body: String): List<ItunesTrack> {
            val o = JSONObject(body)
            val arr = o.optJSONArray("results") ?: return emptyList()
            val out = ArrayList<ItunesTrack>(arr.length())
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                val wrapper = h.optNonBlank("wrapperType")
                if (wrapper != null && wrapper != "track") continue
                val trackId = h.optLong("trackId")
                if (trackId <= 0L) continue
                val collectionId = h.optLong("collectionId").takeIf { it > 0L }
                val title = h.optNonBlank("trackName") ?: continue
                val artist = h.optNonBlank("artistName") ?: continue
                val album = h.optNonBlank("collectionName")
                val ms = h.optLong("trackTimeMillis")
                val durationSec = if (ms > 0L) ms / 1000.0 else null
                val explicitness = h.optNonBlank("trackExplicitness")
                out += ItunesTrack(trackId, collectionId, title, artist, album, durationSec, explicitness)
            }
            return out
        }

        fun parseAlbums(body: String): List<ItunesAlbum> {
            val o = JSONObject(body)
            val arr = o.optJSONArray("results") ?: return emptyList()
            val out = ArrayList<ItunesAlbum>(arr.length())
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                val wrapper = h.optNonBlank("wrapperType")
                if (wrapper != null && wrapper != "collection") continue
                val collectionId = h.optLong("collectionId")
                if (collectionId <= 0L) continue
                val name = h.optNonBlank("collectionName") ?: continue
                val artist = h.optNonBlank("artistName") ?: continue
                val trackCount = h.optLong("trackCount").toInt()
                val explicitness = h.optNonBlank("collectionExplicitness")
                out += ItunesAlbum(collectionId, name, artist, trackCount, explicitness)
            }
            return out
        }

        private fun cleanAlbum(s: String) = ALBUM_EDITION.replace(s, "").trim().ifEmpty { s.trim() }

        /**
         * Escolhe a melhor faixa entre os resultados: mesmo título limpo, mesmo artista e duração
         * dentro de ±[MAX_DIFF] s. Prefere versões não-`cleaned`, álbum igual e menor diferença de duração.
         */
        fun pickTrack(
            tracks: List<ItunesTrack>,
            title: String,
            artist: String,
            album: String?,
            durationSec: Double?,
        ): ItunesTrack? {
            if (durationSec == null) return null
            val wantTitle = LrcRedSearch.norm(Lrclib.cleanTitle(title))
            if (wantTitle.isEmpty() || LrcRedSearch.norm(Lrclib.mainArtist(artist)).isEmpty()) return null
            val wantAlbum = album?.trim()?.takeIf { it.isNotEmpty() }?.let { LrcRedSearch.norm(cleanAlbum(it)) }
            class Ranked(val track: ItunesTrack, val notCleaned: Int, val albumMatch: Int, val diffBucket: Int, val explicit: Int, val diff: Double)
            return tracks.mapNotNull { tr ->
                val d = tr.durationSec ?: return@mapNotNull null
                val diff = abs(d - durationSec)
                if (diff > MAX_DIFF) return@mapNotNull null
                if (LrcRedSearch.norm(Lrclib.cleanTitle(tr.title)) != wantTitle) return@mapNotNull null
                if (!LrcRedSearch.sameArtist(tr.artist, artist)) return@mapNotNull null
                val candAlb = tr.album?.let { LrcRedSearch.norm(cleanAlbum(it)) }
                val albMatch = if (wantAlbum != null && candAlb != null && candAlb == wantAlbum) 1 else 0
                Ranked(
                    track = tr,
                    notCleaned = if (tr.explicitness == "cleaned") 0 else 1,
                    albumMatch = albMatch,
                    diffBucket = (diff * 2.0).toInt(),
                    explicit = if (tr.explicitness == "explicit") 1 else 0,
                    diff = diff,
                )
            }.minWithOrNull(
                compareByDescending<Ranked> { it.notCleaned }
                    .thenByDescending { it.albumMatch }
                    .thenBy { it.diffBucket }
                    .thenByDescending { it.explicit }
                    .thenBy { it.diff },
            )?.track
        }

        /** Ordena álbuns candidatos compatíveis com artista e nome do álbum. */
        fun pickAlbums(
            albums: List<ItunesAlbum>,
            artist: String,
            album: String,
            expectedTrackCount: Int? = null,
        ): List<ItunesAlbum> {
            val wantExact = LrcRedSearch.norm(album)
            val wantClean = LrcRedSearch.norm(cleanAlbum(album))
            if (wantExact.isEmpty() || LrcRedSearch.norm(Lrclib.mainArtist(artist)).isEmpty()) return emptyList()
            class Ranked(val album: ItunesAlbum, val exactName: Int, val notCleaned: Int, val enoughTracks: Int, val explicit: Int, val countDiff: Int)
            return albums.mapNotNull { alb ->
                if (!LrcRedSearch.sameArtist(alb.artist, artist)) return@mapNotNull null
                val candExact = LrcRedSearch.norm(alb.name)
                val candClean = LrcRedSearch.norm(cleanAlbum(alb.name))
                val exactMatch = candExact == wantExact
                if (!exactMatch && candClean != wantClean) return@mapNotNull null
                val enough = if (expectedTrackCount != null && alb.trackCount >= expectedTrackCount) 1 else 0
                val cDiff = if (expectedTrackCount != null) abs(alb.trackCount - expectedTrackCount) else 0
                Ranked(
                    album = alb,
                    exactName = if (exactMatch) 1 else 0,
                    notCleaned = if (alb.explicitness == "cleaned") 0 else 1,
                    enoughTracks = enough,
                    explicit = if (alb.explicitness == "explicit") 1 else 0,
                    countDiff = cDiff,
                )
            }.sortedWith(
                compareByDescending<Ranked> { it.exactName }
                    .thenByDescending { it.notCleaned }
                    .thenByDescending { it.enoughTracks }
                    .thenByDescending { it.explicit }
                    .thenBy { it.countDiff },
            ).map { it.album }
        }
    }
}
