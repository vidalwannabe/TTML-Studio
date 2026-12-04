package com.vidal.ttmldownloader.lyrics

/**
 * Marca que o app põe nas letras que grava, para a lista mostrar quais foram baixadas por ele.
 * Não depende do Android (dá para testar no computador).
 *
 * - .lrc: a linha `[re:TTML Downloader]` no topo (etiqueta padrão do LRC para o programa que criou).
 * - .ttml: o comentário XML `<!-- TTML Downloader -->` logo depois da declaração `<?xml …?>` (ou no
 *   começo, sem declaração). Comentários não são elementos: os players, o [TtmlStandard], o
 *   [TtmlInfo], o [LyricsTimeline], o [Uncensor] e o [LyricsShift] passam por cima deles.
 * - Letra convertida de outro formato (Settings › Lyrics type): no .lrc, a linha `[#:Converted from
 *   TTML]` (comentário do LRC); no .ttml, o comentário `<!-- Converted from LRC -->`. A etiqueta da
 *   letra mostra "Converted to …".
 * - Vozes editadas pelo usuário: no .lrc, a linha `[#:Voices edited]`; no .ttml, o comentário
 *   `<!-- Voices edited -->`.
 * - Tempo editado pelo usuário: no .lrc, a linha `[#:Timing edited]`; no .ttml, o comentário
 *   `<!-- Timing edited -->`.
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

    fun inTtml(text: String) = text.contains(TTML_COMMENT)

    fun convertedTtml(text: String) = text.contains(TTML_CONVERTED)

    fun convertedLrc(text: String) = LRC_CONVERTED_LINE.containsMatchIn(text.removePrefix("\uFEFF"))

    fun voicesEditedTtml(text: String) = text.contains(TTML_VOICES_EDITED)

    fun voicesEditedLrc(text: String) = LRC_VOICES_EDITED_LINE.containsMatchIn(text.removePrefix("\uFEFF"))

    fun timingEditedTtml(text: String) = text.contains(TTML_TIMING_EDITED)

    fun timingEditedLrc(text: String) = LRC_TIMING_EDITED_LINE.containsMatchIn(text.removePrefix("\uFEFF"))

    fun editedTtml(text: String) = voicesEditedTtml(text) || timingEditedTtml(text)

    fun editedLrc(text: String) = voicesEditedLrc(text) || timingEditedLrc(text)

    /** Marca do app e, se a letra veio de um .lrc convertido, a marca da conversão. */
    fun markTtml(text: String, converted: Boolean): String {
        val marked = markTtml(text)
        if (!converted || convertedTtml(marked)) return marked
        return marked.replaceFirst(TTML_COMMENT, TTML_COMMENT + "\n" + TTML_CONVERTED)
    }

    /** Marca do app e, se a letra veio de um .ttml convertido, a marca da conversão. */
    fun markLrc(text: String, converted: Boolean): String {
        val marked = markLrc(text)
        if (!converted || convertedLrc(marked)) return marked
        return marked.replaceFirst(LRC_TAG, LRC_TAG + "\n" + LRC_CONVERTED)
    }

    fun inLrc(text: String) = LRC_LINE.containsMatchIn(text.removePrefix("\uFEFF"))

    fun markTtml(text: String): String {
        if (inTtml(text)) return text
        val bom = if (text.startsWith("\uFEFF")) "\uFEFF" else ""
        val body = text.removePrefix("\uFEFF")
        if (body.startsWith("<?xml")) {
            val end = body.indexOf("?>")
            if (end >= 0) return bom + body.substring(0, end + 2) + "\n" + TTML_COMMENT + body.substring(end + 2)
        }
        return bom + TTML_COMMENT + "\n" + body
    }

    fun markLrc(text: String): String {
        if (inLrc(text)) return text
        val bom = if (text.startsWith("\uFEFF")) "\uFEFF" else ""
        return bom + LRC_TAG + "\n" + text.removePrefix("\uFEFF")
    }

    private fun insertTtmlComment(text: String, comment: String): String {
        if (inTtml(text)) return text.replaceFirst(TTML_COMMENT, TTML_COMMENT + "\n" + comment)
        val bom = if (text.startsWith("\uFEFF")) "\uFEFF" else ""
        val body = text.removePrefix("\uFEFF")
        if (body.startsWith("<?xml")) {
            val end = body.indexOf("?>")
            if (end >= 0) return bom + body.substring(0, end + 2) + "\n" + comment + body.substring(end + 2)
        }
        return bom + comment + "\n" + body
    }

    private fun insertLrcComment(text: String, tag: String): String {
        val bom = if (text.startsWith("\uFEFF")) "\uFEFF" else ""
        val body = text.removePrefix("\uFEFF")
        val appLine = LRC_LINE.find(body)
        if (appLine != null) {
            val pos = appLine.range.last + 1
            return bom + body.substring(0, pos) + "\n" + tag + body.substring(pos)
        }
        return bom + tag + "\n" + body
    }

    /** Marca que as vozes desta letra TTML foram editadas pelo usuário. */
    fun markVoicesEditedTtml(text: String): String =
        if (voicesEditedTtml(text)) text else insertTtmlComment(text, TTML_VOICES_EDITED)

    /** Marca que as vozes desta letra LRC foram editadas pelo usuário. */
    fun markVoicesEditedLrc(text: String): String =
        if (voicesEditedLrc(text)) text else insertLrcComment(text, LRC_VOICES_EDITED)

    /** Marca que o tempo desta letra TTML foi editado pelo usuário. */
    fun markTimingEditedTtml(text: String): String =
        if (timingEditedTtml(text)) text else insertTtmlComment(text, TTML_TIMING_EDITED)

    /** Marca que o tempo desta letra LRC foi editado pelo usuário. */
    fun markTimingEditedLrc(text: String): String =
        if (timingEditedLrc(text)) text else insertLrcComment(text, LRC_TIMING_EDITED)
}
