package com.vidal.ttmldownloader.download.sources

import android.content.Context
import com.vidal.ttmldownloader.model.*
import com.vidal.ttmldownloader.net.*
import com.vidal.ttmldownloader.download.*

internal class AppleTrackResolver(ctx: Context, private val update: (Track, State, String) -> Unit) {
    private val appleIds = AppleIdCache(ctx)
    private val itunes = ItunesSearch(Downloader.LRCLIB_UA)
    private val locals by lazy { Job.tracksSnapshot().groupBy { it.albumKey } }
    private val albumQueueCounts by lazy { Job.roundList().groupingBy { it.albumKey }.eachCount() }
    private val checkedAlbumKeys = mutableSetOf<String>()
    private val roundAlbumTracks = mutableMapOf<String, List<ItunesSearch.ItunesTrack>>()
    fun flush() = appleIds.flush()

    /**
     * Obtém o `trackId` do Apple Music para [t] sob demanda:
     * 1. Cache persistente do app (`apple_music_ids.tsv`);
     * 2. Lista de faixas já buscada para o mesmo álbum nesta rodada;
     * 3. Se houver 2+ faixas do álbum na fila, busca o `collectionId` e grava os IDs de todas as faixas casadas;
     * 4. Busca isolada pela música (ou quando a faixa não bateu na edição do álbum).
     */
    fun resolve(t: Track, m: Meta): Long? {
        appleIds.get(t.key)?.let { return it }
        if (m.title.isNullOrBlank() || m.artist.isNullOrBlank() || m.durationSec == null) return null

        roundAlbumTracks[t.albumKey]?.let { alb ->
            ItunesSearch.pickTrack(alb, m.title, m.artist, m.album, m.durationSec)?.let { hit ->
                appleIds.put(t.key, hit.trackId)
                appleIds.flush()
                return hit.trackId
            }
        }

        fun cacheAlbumSiblings(albTracks: List<ItunesSearch.ItunesTrack>) {
            if (albTracks.isEmpty()) return
            roundAlbumTracks[t.albumKey] = albTracks
            val locals = locals[t.albumKey].orEmpty()
            for (sib in locals) {
                if (appleIds.get(sib.key) != null) continue
                val sibTitle: String
                val sibArtist: String
                val sibAlbum: String?
                val sibDur: Double?
                if (sib.key == t.key) {
                    sibTitle = m.title
                    sibArtist = m.artist
                    sibAlbum = m.album
                    sibDur = m.durationSec
                } else {
                    val sm = sib.media ?: continue
                    sibTitle = sm.title?.takeIf { it.isNotBlank() } ?: continue
                    sibArtist = (sm.artist ?: sm.albumArtist)?.takeIf { it.isNotBlank() } ?: continue
                    sibAlbum = sm.album
                    sibDur = sm.durationMs?.takeIf { it > 0L }?.let { it / 1000.0 } ?: continue
                }
                ItunesSearch.pickTrack(albTracks, sibTitle, sibArtist, sibAlbum, sibDur)?.let { hit ->
                    appleIds.put(sib.key, hit.trackId)
                }
            }
            appleIds.flush()
        }

        val inAlbumBatch = (albumQueueCounts[t.albumKey] ?: 1) >= 2
        if (inAlbumBatch && t.albumKey !in checkedAlbumKeys) {
            val albName = m.album?.takeIf { it.isNotBlank() }
            if (albName != null) {
                val localCount = locals[t.albumKey].orEmpty().size
                update(t, State.WORKING, "Searching Apple Music album…")
                val albTracks = itunes.searchAlbumTracks(m.artist, albName, localCount.takeIf { it > 0 })
                checkedAlbumKeys += t.albumKey
                cacheAlbumSiblings(albTracks)
                appleIds.get(t.key)?.let { return it }
            }
        }

        update(t, State.WORKING, "Searching Apple Music…")
        val hit = itunes.searchTrack(m.title, m.artist, m.album, m.durationSec) ?: return null
        appleIds.put(t.key, hit.trackId)
        if (inAlbumBatch && hit.collectionId != null && roundAlbumTracks[t.albumKey].isNullOrEmpty()) {
            val albTracks = runCatching { itunes.lookupAlbumTracks(hit.collectionId) }.getOrDefault(emptyList())
            cacheAlbumSiblings(albTracks)
        } else {
            appleIds.flush()
        }
        return hit.trackId
    }

}
