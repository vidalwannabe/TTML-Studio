package com.vidal.ttmldownloader.lyrics

enum class ExtraFormat { ORIGINAL, INLINE, APPLE }

data class Translation(
    val enabled: Boolean = true,
    val language: String = "",
    val format: ExtraFormat = ExtraFormat.ORIGINAL,
) {
    // A generic locale can serve a regional request, but never substitute another region.
    fun accepts(tag: String): Boolean = enabled && (language.isEmpty() ||
        language.equals(tag, true) || language.substringBefore('-').equals(tag, true))
}

data class LyricOptions(
    val translation: Translation = Translation(),
    val romanization: Romanization = Romanization(),
) {
    val original get() = translation == Translation() && romanization == Romanization()

    /** LRC paired lines have no verifiable language. Keep ambiguous duets untouched. */
    fun filterLrc(text: String): String {
        if (translation.accepts("")) return text
        val doc = Lrc.parse(text)
        return doc.rewrite { i, row ->
            val entries = doc.byRow[i]
            if (!entries.isNullOrEmpty() && entries.all { it.isTranslation }) emptyList() else listOf(row)
        }
    }
}
