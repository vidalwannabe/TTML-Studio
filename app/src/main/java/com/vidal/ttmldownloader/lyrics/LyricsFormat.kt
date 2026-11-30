package com.vidal.ttmldownloader.lyrics

/**
 * Letras que o app não consegue ler, para a lista mostrar "Unknown format" em vez de "Plain lyrics"
 * (que é só para letra realmente sem tempo).
 */
object LyricsFormat {
    /** Algo com cara de tempo ([1:23, (1:23, <1:23 ou {1:23), para achar tempos que o LRC não reconhece. */
    private val TIME_LIKE = Regex("""[\[(<{]\s*\d{1,3}:\d{2}""")

    /** Fechamento do elemento raiz (</tt> ou </tt:tt>): sem ele, o arquivo está cortado ou não é TTML. */
    private val TT_CLOSE = Regex("</(?:[\\w.-]+:)?tt\\s*>")

    /**
     * TTML cortado (sem o </tt> do fim), cuja contagem dos tempos não dá para saber ou com tempos
     * em outro formato (quadros, ticks). Checagem leve, sem abrir como XML nem converter: roda em
     * todas as letras na leitura em segundo plano.
     */
    fun ttmlUnknown(text: String): Boolean = try {
        // Lido como o app lê: comentários, aspas simples, quadros, ticks etc. ajeitados antes ([TtmlPrep])
        val raw = TtmlPrep.prepare(text)
        !TT_CLOSE.containsMatchIn(raw) ||
            !TtmlStandard.allTimesReadable(raw) ||
            TtmlStandard.layout(raw) == TtmlStandard.Layout.UNKNOWN
    } catch (_: Exception) { true }

    /** LRC sem nenhum tempo reconhecido, mas com algo que parece tempo (num formato que o app não lê). */
    fun lrcUnknown(text: String): Boolean = LrcInfo.of(text).sync == Sync.NONE && TIME_LIKE.containsMatchIn(text)
}
