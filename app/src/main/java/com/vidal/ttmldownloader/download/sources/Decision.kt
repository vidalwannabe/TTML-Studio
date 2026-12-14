package com.vidal.ttmldownloader.download.sources

import com.vidal.ttmldownloader.download.processing.syncRank
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.net.Lrclib
import com.vidal.ttmldownloader.preferences.DownloadPreferences

/** Collect enabled sources before selecting a base. Network failures are handled by the caller. */
internal object Decision {
    fun collect(
        options: DownloadPreferences,
        title: String,
        red: () -> SourceLyrics?,
        apple: () -> SourceLyrics?,
        library: () -> Lrclib.Outcome?,
    ): Sources {
        val results = mutableListOf<SourceLyrics>()
        if (options.lrcred) red()?.let(results::add)
        val sync = results.firstOrNull()?.info?.sync
        val extras = options.extras
        val supplements = !extras.original && (extras.translation.enabled || extras.romanization.enabled)
        val needApple = options.smart || sync == null || supplements ||
            (sync != Sync.WORD && (options.sync == "word" || options.sync == "line" && sync == Sync.NONE))
        if (options.zarz && needApple) apple()?.let(results::add)
        val best = results.maxWithOrNull(compareBy<SourceLyrics> { syncRank(it.info!!.sync) }
            .thenBy { if (options.smart) it.info!!.voiceScore else 0 })
        val ttml = best?.info
        val outcome = if (options.lrclib && (options.smart || ttml?.sync != Sync.WORD)) library() else null
        val lrc = (outcome as? Lrclib.Outcome.Found)?.lyrics
        var primary = best
        if (lrc != null) {
            val reference = ttml?.lineStarts?.takeIf { it.isNotEmpty() } ?: WordLrc.lrcLineStarts(lrc.text)
            val (text, words) = if (lrc.synced) bestLrc(lrc, reference, title) else lrc.text.trimEnd() + "\n" to false
            val candidate = SourceLyrics("LRCLIB", text)
            results += candidate
            if (ttml == null || ttml.sync == Sync.NONE && lrc.synced || ttml.sync == Sync.LINE && words)
                primary = candidate
        }
        return Sources(listOfNotNull(primary) + results.filter { it !== primary }, outcome is Lrclib.Outcome.Instrumental)
    }

    /**
     * O melhor .lrc do LRCLIB: por palavra, se os tempos baterem com a referência; senão, por linha.
     * Devolve o texto e se é por palavra.
     */
    private fun bestLrc(lib: Lrclib.Lyrics, reference: List<Pair<String, Double>>, title: String?): Pair<String, Boolean> {
        val words = lib.takeIf { it.hasWordSync }?.lyricsfile?.let { WordLrc.parse(it) }
        if (words != null && WordLrc.agrees(words, reference)) return WordLrc.toLrc(words, title, null) to true
        return lib.text to false
    }
}
