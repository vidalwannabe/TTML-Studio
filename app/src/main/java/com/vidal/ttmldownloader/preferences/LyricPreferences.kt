package com.vidal.ttmldownloader.preferences

import android.content.SharedPreferences
import com.vidal.ttmldownloader.lyrics.*

private const val TRANSLATION_TAG = "translationTagFormat"
internal const val DEFAULT_TRANSLATION_LANGUAGE = "en-US"

internal fun SharedPreferences.lyricOptions(): LyricOptions {
    fun format(key: String, default: ExtraFormat): ExtraFormat {
        val value = getString(key, null)
        return ExtraFormat.entries.find { it.name == value } ?: default
    }
    val language = getString("translationLanguage", null)?.takeIf { it.isNotBlank() }
        ?: DEFAULT_TRANSLATION_LANGUAGE
    return LyricOptions(
        Translation(getBoolean("translations", true), language, format(TRANSLATION_TAG, ExtraFormat.INLINE)),
        Romanization(getBoolean("romanizations", true), format("romanizationFormat", ExtraFormat.ORIGINAL))
    )
}

internal fun SharedPreferences.Editor.putLyrics(o: LyricOptions) = this
    .putBoolean("translations", o.translation.enabled)
    .putString("translationLanguage", o.translation.language)
    .putString(TRANSLATION_TAG, o.translation.format.name)
    .putBoolean("romanizations", o.romanization.enabled)
    .putString("romanizationFormat", o.romanization.format.name)
