package com.vidal.ttmldownloader.model

import com.vidal.ttmldownloader.lyrics.Sync

/**
 * Filtro da lista (um por vez).
 * [slow]: depende de abrir as letras ([TrackInfoReader]); até a leitura terminar, o chip mostra um
 * indicador de carregamento. [hideEmpty]: o chip some quando não há nenhuma música.
 */
class Filter(val key: String, val label: String, val slow: Boolean = false, val hideEmpty: Boolean = false, val test: (Track) -> Boolean) {
    companion object {
        val ALL = Filter("all", "All") { true }
        val WITH = Filter("with", "With lyrics", hideEmpty = true) { it.hasLyrics }
        val WITHOUT = Filter("missing", "Missing", hideEmpty = true) { !it.hasLyrics }
        val ERRORS = Filter("errors", "Errors", hideEmpty = true) { it.state == State.ERROR }
        val TTML = Filter("ttml", "TTML", hideEmpty = true) { it.ttmlId != null }
        val LRC = Filter("lrc", "LRC", hideEmpty = true) { it.lrcId != null }
        val BOTH = Filter("both", "Both", hideEmpty = true) { it.ttmlId != null && it.lrcId != null }
        val WORD = Filter("word", "Word-synced", slow = true, hideEmpty = true) { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.WORD }
        val LINE = Filter("line", "Line-synced", slow = true, hideEmpty = true) { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.LINE }
        val PLAIN = Filter("plain", "Plain lyrics", slow = true, hideEmpty = true) { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.NONE }
        val UNKNOWN = Filter("unknown", "Unknown format", slow = true, hideEmpty = true) { it.lyricsRead && it.unknownFormat }
        val CENSORED = Filter("censored", "Censored", slow = true, hideEmpty = true) { it.lyricsRead && it.censored }

        /** Filtros fixos, na ordem dos chips. Os filtros por pasta vêm depois ([folder]). */
        val FIXED = listOf(ALL, WITH, WITHOUT, ERRORS, TTML, LRC, BOTH, WORD, LINE, PLAIN, UNKNOWN, CENSORED)

        /** Só as músicas de uma das pastas escolhidas. */
        fun folder(f: MusicFolder) = Filter("folder:" + f.docId, f.name, hideEmpty = true) { it.root == f.docId }
    }
}

/** Ordem dos álbuns. [natural]: direção usada ao escolher a opção (true = crescente). */
enum class Sort(val key: String, val label: String, val natural: Boolean) {
    ALBUM("album", "Name", true),
    ARTIST("artist", "Artist", true),
    MODIFIED("modified", "Date modified", false),
    MISSING("missing", "Most missing lyrics", false),
    SONGS("songs", "Most songs", false);

    companion object {
        fun of(key: String?) = values().firstOrNull { it.key == key } ?: ALBUM
    }
}
