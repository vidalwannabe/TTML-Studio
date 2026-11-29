package com.vidal.ttmldownloader.lyrics

/**
 * Marca que o app põe nas letras que grava, para a lista mostrar quais foram baixadas por ele.
 * Não depende do Android (dá para testar no computador).
 *
 * - .lrc: a linha `[re:TTML Downloader]` no topo (etiqueta padrão do LRC para o programa que criou).
 * - .ttml: o comentário XML `<!-- TTML Downloader -->` logo depois da declaração `<?xml …?>` (ou no
 *   começo, sem declaração). Comentários não são elementos: os players, o [TtmlStandard], o
 *   [TtmlInfo], o [LyricsTimeline], o [Uncensor] e o [LyricsShift] passam por cima deles.
 */
object AppMark {
    const val NAME = "TTML Downloader"
    const val TTML_COMMENT = "<!-- $NAME -->"
    const val LRC_TAG = "[re:$NAME]"
    private val LRC_LINE = Regex("""(?m)^[ \t]*\[re:TTML Downloader]""")

    fun inTtml(text: String) = text.contains(TTML_COMMENT)

    fun inLrc(text: String) = LRC_LINE.containsMatchIn(text)

    fun markTtml(text: String): String {
        if (inTtml(text)) return text
        val bom = if (text.startsWith("﻿")) "﻿" else ""
        val body = text.removePrefix("﻿")
        if (body.startsWith("<?xml")) {
            val end = body.indexOf("?>")
            if (end >= 0) return bom + body.substring(0, end + 2) + "\n" + TTML_COMMENT + body.substring(end + 2)
        }
        return bom + TTML_COMMENT + "\n" + body
    }

    fun markLrc(text: String): String {
        if (inLrc(text)) return text
        val bom = if (text.startsWith("﻿")) "﻿" else ""
        return bom + LRC_TAG + "\n" + text.removePrefix("﻿")
    }
}
