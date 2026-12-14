package com.vidal.ttmldownloader.lyrics

/**
 * Marca que o app põe nas letras que grava, para a lista mostrar quais foram baixadas por ele.
 * Não depende do Android (dá para testar no computador).
 */
object AppMark {
    const val NAME = "TTML Downloader"
    const val TTML_COMMENT = "<!-- $NAME -->"
    const val LRC_TAG = "[re:$NAME]"
    private val LRC_LINE = Regex("""(?m)^[ \t]*\[re:TTML Downloader\]""")

    const val TTML_CONVERTED = "<!-- Converted from LRC -->"
    const val LRC_CONVERTED = "[#:Converted from TTML]"
    private val LRC_CONVERTED_LINE = Regex("""(?m)^[ \t]*\[#:Converted from TTML\]""")

    const val TTML_VOICES_EDITED = "<!-- Voices edited -->"
    const val LRC_VOICES_EDITED = "[#:Voices edited]"
    private val LRC_VOICES_EDITED_LINE = Regex("""(?m)^[ \t]*\[#:Voices edited\]""")

    const val TTML_TIMING_EDITED = "<!-- Timing edited -->"
    const val LRC_TIMING_EDITED = "[#:Timing edited]"
    private val LRC_TIMING_EDITED_LINE = Regex("""(?m)^[ \t]*\[#:Timing edited\]""")

    /** O app trocou palavras censuradas (asteriscos) desta letra: a pill "Uncensored". */
    const val TTML_WORDS_FIXED = "<!-- Words fixed -->"
    const val LRC_WORDS_FIXED = "[#:Words fixed]"
    private val LRC_WORDS_FIXED_LINE = Regex("""(?m)^[ \t]*\[#:Words fixed\]""")

    private fun hasLrcTag(text: String, regex: Regex) = regex.containsMatchIn(text.removePrefix("\uFEFF"))

    private fun insertTtmlComment(text: String, comment: String): String {
        if (comment in text) return text
        val nl = LyricsText.lineEnding(text)
        if (comment != TTML_COMMENT && inTtml(text)) return text.replaceFirst(TTML_COMMENT, "$TTML_COMMENT$nl$comment")
        val bom = if (text.startsWith("\uFEFF")) "\uFEFF" else ""
        val body = text.removePrefix("\uFEFF")
        if (body.startsWith("<?xml")) {
            val end = body.indexOf("?>")
            if (end >= 0) return bom + body.substring(0, end + 2) + nl + comment + body.substring(end + 2)
        }
        return "$bom$comment$nl$body"
    }

    private fun insertLrcTag(text: String, regex: Regex, tag: String): String {
        if (hasLrcTag(text, regex)) return text
        val bom = if (text.startsWith("\uFEFF")) "\uFEFF" else ""
        val body = text.removePrefix("\uFEFF")
        val nl = LyricsText.lineEnding(body)
        val appLine = if (tag != LRC_TAG) LRC_LINE.find(body) else null
        if (appLine != null) {
            val pos = appLine.range.last + 1
            return bom + body.substring(0, pos) + nl + tag + body.substring(pos)
        }
        return "$bom$tag$nl$body"
    }

    fun inTtml(text: String) = text.contains(TTML_COMMENT)
    fun convertedTtml(text: String) = text.contains(TTML_CONVERTED)
    fun voicesEditedTtml(text: String) = text.contains(TTML_VOICES_EDITED)
    fun timingEditedTtml(text: String) = text.contains(TTML_TIMING_EDITED)
    fun editedTtml(text: String) = voicesEditedTtml(text) || timingEditedTtml(text)
    fun wordsFixedTtml(text: String) = text.contains(TTML_WORDS_FIXED)

    fun inLrc(text: String) = hasLrcTag(text, LRC_LINE)
    fun convertedLrc(text: String) = hasLrcTag(text, LRC_CONVERTED_LINE)
    fun voicesEditedLrc(text: String) = hasLrcTag(text, LRC_VOICES_EDITED_LINE)
    fun timingEditedLrc(text: String) = hasLrcTag(text, LRC_TIMING_EDITED_LINE)
    fun editedLrc(text: String) = voicesEditedLrc(text) || timingEditedLrc(text)
    fun wordsFixedLrc(text: String) = hasLrcTag(text, LRC_WORDS_FIXED_LINE)

    fun markTtml(text: String): String = insertTtmlComment(text, TTML_COMMENT)
    fun markTtml(text: String, converted: Boolean): String =
        markTtml(text).let { if (converted) insertTtmlComment(it, TTML_CONVERTED) else it }

    fun markLrc(text: String): String = insertLrcTag(text, LRC_LINE, LRC_TAG)
    fun markLrc(text: String, converted: Boolean): String =
        markLrc(text).let { if (converted) insertLrcTag(it, LRC_CONVERTED_LINE, LRC_CONVERTED) else it }

    fun markVoicesEditedTtml(text: String): String = insertTtmlComment(text, TTML_VOICES_EDITED)
    fun markVoicesEditedLrc(text: String): String = insertLrcTag(text, LRC_VOICES_EDITED_LINE, LRC_VOICES_EDITED)
    fun markTimingEditedTtml(text: String): String = insertTtmlComment(text, TTML_TIMING_EDITED)
    fun markTimingEditedLrc(text: String): String = insertLrcTag(text, LRC_TIMING_EDITED_LINE, LRC_TIMING_EDITED)
    fun markWordsFixedTtml(text: String): String = insertTtmlComment(text, TTML_WORDS_FIXED)
    fun markWordsFixedLrc(text: String): String = insertLrcTag(text, LRC_WORDS_FIXED_LINE, LRC_WORDS_FIXED)
}
