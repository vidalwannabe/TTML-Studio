package com.vidal.ttmldownloader.download.processing

import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.sources.Sources
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.preferences.DownloadPreferences

internal fun syncRank(sync: Sync) = when (sync) {
    Sync.WORD -> 2
    Sync.LINE -> 1
    Sync.NONE -> 0
}

private fun syncOf(text: String, ttml: Boolean) = if (ttml) TtmlInfo.of(text).sync else LrcInfo.of(text).sync

/** No network or filesystem access. Apply explicit output conversions after merging. */
internal fun prepareLyrics(
    options: DownloadPreferences,
    sources: Sources,
    fixed: Fixed?,
    local: List<Pair<String, String>>,
): DownloadResult {
    val primary = sources.lyrics.first()
    var ttml = primary.info != null
    val extras = DownloadExtras(options.extras)
    val (localized, details) = extras.prepare(fixed?.text ?: primary.text, ttml, primary.zarz) {
        if (options.smart) null else sources.lyrics.firstNotNullOfOrNull { it.zarz }
    }
    var body = localized
    val before = primary.info?.sync ?: syncOf(body, ttml)
    var note = if (details.isEmpty()) "" else ", $details"
    var converted = false
    val wordsFixed = fixed != null && fixed.replaced > 0
    if (wordsFixed) note += ", fixed ${fixed.replaced} of ${fixed.censored} censored words"
    val typePref = options.type
    val syncPref = options.sync
    val apple = options.apple
    var mergedExtras = false
    if (options.smart) {
        val donors = sources.lyrics.drop(1).mapNotNull { other ->
            runCatching {
                val result = extras.prepare(other.text, other.info != null,
                    other.zarz) { null }
                other.file to result.first
            }.getOrNull()
        }
        if (!ttml && (typePref == "ttml" || typePref == "both" && donors.any { it.first.endsWith(".ttml") })) {
            body = LyricsConvert.lrcToTtml(body)
            converted = true
            ttml = true
        }
        val merged = LyricsMerge.mergeAll(body, ttml, (local + donors).distinctBy { it.second }.filterNot { it.second == body })
        body = merged.text
        mergedExtras = "translations" in merged.added || "romanizations" in merged.added
        if (merged.added.isNotEmpty()) note += ", added " + merged.added.joinToString()
    }
    // O TTML sem tempos ainda comporta cantores. Converter antes de remover as marcas do LRC.
    if (typePref == "ttml" && !ttml) {
        body = LyricsConvert.lrcToTtml(body)
        ttml = true
        converted = true
        note += ", converted to TTML"
    }
    when (syncPref) {
        "line" -> if (before == Sync.WORD) body = if (ttml) LyricsConvert.ttmlToLine(body) else LyricsConvert.lrcToLine(body)
        "plain" -> if (before != Sync.NONE) {
            if (!ttml && LrcInfo.of(body).voiceScore > 0) note += ", plain LRC omits voice tags"
            body = if (ttml) LyricsConvert.ttmlToPlain(body) else LyricsConvert.lrcToPlain(body)
        }
    }
    val after = if (syncPref == "word" && !converted) before else syncOf(body, ttml)
    if (after != before) note += ", converted to " + (if (after == Sync.LINE) "line synced" else "plain lyrics")
    if (typePref == "lrc" && ttml) {
        val r = LyricsConvert.ttmlToLrc(body, words = after == Sync.WORD)
        body = r.text; ttml = false; converted = true
        note += ", converted to LRC" + if (r.lostVocals.isEmpty()) "" else " (${r.lostVocals} left out)"
    }
    if (ttml && (converted || mergedExtras) && !options.extras.original)
        body = extras.formatMerged(body)
    val out = if (ttml) {
        val finalBody = if (apple && TtmlStandard.layout(body) != TtmlStandard.Layout.ABSOLUTE) TtmlStandard.toApple(body) else body
        AppMark.markTtml(finalBody, converted).let { if (wordsFixed) AppMark.markWordsFixedTtml(it) else it }
    } else {
        AppMark.markLrc(if (body.endsWith("\n")) body else body + "\n", converted)
            .let { if (wordsFixed) AppMark.markWordsFixedLrc(it) else it }
    }
    return DownloadResult(out, ttml, note)
}
