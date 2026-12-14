package com.vidal.ttmldownloader.preferences

import android.content.SharedPreferences
import com.vidal.ttmldownloader.lyrics.LyricOptions

// New keys intentionally ignore pre-5.2 "force" and pre-release "translationFormat".
// Users can opt back in after upgrading, without resetting preferences on every launch.
private const val REPLACE = "replaceExistingLyrics"

internal data class DownloadPreferences(
    val lrcred: Boolean = true,
    val zarz: Boolean = true,
    val lrclib: Boolean = true,
    val apple: Boolean = false,
    val replace: Boolean = false,
    val smart: Boolean = true,
    val copyContent: Boolean = false,
    val saveElsewhere: Boolean = false,
    val sync: String = "word",
    val type: String = "both",
    val extras: LyricOptions = LyricOptions(),
) {
    val sourcesOff get() = !lrcred && !zarz && !lrclib
}

internal fun SharedPreferences.downloadPreferences() = DownloadPreferences(
    getBoolean("lrcred", true), getBoolean("zarz", true), getBoolean("lrclib", true),
    getBoolean("apple", false), getBoolean(REPLACE, false), getBoolean("smartMerge", true),
    getBoolean("copyContent", false), getBoolean("saveElsewhere", false),
    getString("syncPref", null) ?: "word", getString("lyricsType", null) ?: "both", lyricOptions()
)

internal fun SharedPreferences.Editor.putDownloads(p: DownloadPreferences) =
    putBoolean("lrcred", p.lrcred).putBoolean("zarz", p.zarz).putBoolean("lrclib", p.lrclib)
        .putBoolean("apple", p.apple).putBoolean(REPLACE, p.replace).putBoolean("smartMerge", p.smart)
        .putBoolean("copyContent", p.copyContent).putBoolean("saveElsewhere", p.saveElsewhere)
        .putString("syncPref", p.sync).putString("lyricsType", p.type).putLyrics(p.extras)
