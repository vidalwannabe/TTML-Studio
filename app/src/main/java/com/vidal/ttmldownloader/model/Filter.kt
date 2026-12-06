package com.vidal.ttmldownloader.model

import com.vidal.ttmldownloader.lyrics.Sync

/**
 * Filtro da lista. All, With lyrics, Missing e Instrumental valem um por vez ([exclusive]); os
 * outros podem ser escolhidos juntos: os do mesmo [group] somam (TTML ou LRC) e grupos diferentes
 * se cruzam (TTML e Word = os TTML com tempo por palavra).
 * [slow]: depende de abrir as letras ([TrackInfoReader]); até a leitura terminar, o chip mostra um
 * indicador de carregamento. [hideEmpty]: o chip some quando não há nenhuma música.
 */
class Filter(val key: String, val label: String, val slow: Boolean = false, val hideEmpty: Boolean = false, val group: String = key, val test: (Track) -> Boolean) {
    /** All, With lyrics, Missing e Instrumental: um por vez, sem combinar com os outros. */
    val exclusive get() = key == "all" || key == "with" || key == "missing" || key == "instrumental"

    companion object {
        val ALL = Filter("all", "All") { true }
        val WITH = Filter("with", "With lyrics", hideEmpty = true) { it.hasLyrics }
        val WITHOUT = Filter("missing", "Missing", hideEmpty = true) { !it.hasLyrics }
        val ERRORS = Filter("errors", "Errors", hideEmpty = true) { it.state == State.ERROR }
        /** Sem letra e instrumental no LRCLIB (a mesma regra da pill rosa da lista). */
        val INSTRUMENTAL = Filter("instrumental", "Instrumental", hideEmpty = true) { !it.hasLyrics && (it.instrumental || it.state == State.INSTRUMENTAL) }
        val TTML = Filter("ttml", "TTML", hideEmpty = true, group = "format") { it.ttmlId != null }
        val LRC = Filter("lrc", "LRC", hideEmpty = true, group = "format") { it.lrcId != null }
        val EMBEDDED = Filter("embedded", "Embedded", slow = true, hideEmpty = true, group = "format") { it.embeddedChecked && it.hasEmbedded }
        val BOTH = Filter("both", "Both", hideEmpty = true, group = "format") { it.ttmlId != null && it.lrcId != null }
        val WORD = Filter("word", "Word", slow = true, hideEmpty = true, group = "sync") { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.WORD }
        val LINE = Filter("line", "Line", slow = true, hideEmpty = true, group = "sync") { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.LINE }
        val PLAIN = Filter("plain", "Plain", slow = true, hideEmpty = true, group = "sync") { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.NONE }
        val UNKNOWN = Filter("unknown", "Unknown format", slow = true, hideEmpty = true, group = "sync") { it.lyricsRead && it.unknownFormat }
        val CENSORED = Filter("censored", "Censored", slow = true, hideEmpty = true) { it.lyricsRead && it.censored }

        /** Filtros fixos, na ordem dos chips. Os filtros por pasta vêm depois ([folder]). */
        val FIXED = listOf(ALL, WITH, WITHOUT, ERRORS, TTML, LRC, EMBEDDED, BOTH, WORD, LINE, PLAIN, INSTRUMENTAL, UNKNOWN, CENSORED)

        /** Só as músicas de uma das pastas escolhidas. */
        fun folder(f: MusicFolder) = Filter("folder:" + f.docId, f.name, hideEmpty = true, group = "folder") { it.root == f.docId }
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
