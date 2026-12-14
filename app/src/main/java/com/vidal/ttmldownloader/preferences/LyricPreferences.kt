package com.vidal.ttmldownloader.preferences

import android.content.SharedPreferences
import com.vidal.ttmldownloader.lyrics.*

internal const val DEFAULT_TRANSLATION_LANGUAGE = "en-US"

internal fun SharedPreferences.lyricOptions(): LyricOptions {
    fun format(key: String) = ExtraFormat.entries.find { it.name == getString(key, null) } ?: ExtraFormat.ORIGINAL
    val language = getString("translationLanguage", null)?.takeIf { it.isNotBlank() }
        ?: DEFAULT_TRANSLATION_LANGUAGE
    return LyricOptions(
        Translation(getBoolean("translations", true), language, format("translationFormat")),
        Romanization(getBoolean("romanizations", true), format("romanizationFormat"))
    )
}

internal fun SharedPreferences.Editor.putLyrics(o: LyricOptions) = this
    .putBoolean("translations", o.translation.enabled)
    .putString("translationLanguage", o.translation.language)
    .putString("translationFormat", o.translation.format.name)
    .putBoolean("romanizations", o.romanization.enabled)
    .putString("romanizationFormat", o.romanization.format.name)
