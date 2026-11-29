package com.vidal.ttmldownloader

/** Como a letra está sincronizada. */
enum class Sync { WORD, LINE, NONE }

/**
 * O que um TTML (já no padrão) tem: tipo de sincronia, vozes, backing vocals, palavras
 * censuradas e o início de cada linha em segundos (contado do início da música).
 */
class TtmlInfo(
    val sync: Sync,
    val voices: Set<String>,
    val hasBg: Boolean,
    val lines: Int,
    val censored: Int,
    val lineStarts: List<Pair<String, Double>>,
) {
    /** Pontos de "vozes": cada cantor marcado conta 1, backing vocals contam mais 1. */
    val voiceScore get() = voices.size + if (hasBg) 1 else 0

    companion object {
        private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*"[^"]*")*)\s*(/?)>""")
        private val BEGIN = Regex("""\bbegin="([^"]+)"""")
        private val AGENT = Regex("""\bttm:agent="([^"]+)"""")
        private val TIMING = Regex("""\blrc:timing="(\w+)"""")
        private val SPACES = Regex("\\s+")
        private val P_BLOCK = Regex("""<p\b[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        private val EXTRA_SPAN = Regex("""<span\b[^>]*ttm:role="x-(translation|roman)"[^>]*>.*?</span>""", RegexOption.DOT_MATCHES_ALL)
        private val ANY_TAG = Regex("<[^>]+>")

        fun of(text: String): TtmlInfo {
            var sync = Sync.NONE
            val voices = mutableSetOf<String>()
            var lines = 0
            val starts = mutableListOf<Pair<String, Double>>()
            // Pilha com o início absoluto de cada elemento aberto (tempos relativos, padrão TTML).
            val stack = ArrayDeque<Pair<String, Double>>().apply { addLast("" to 0.0) }
            var inP = false
            var pStart = 0.0
            var pHasTime = false
            val pText = StringBuilder()
            var last = 0
            for (m in TAG.findAll(text)) {
                if (inP) pText.append(text, last, m.range.first)
                last = m.range.last + 1
                val (closing, name, attrs, self) = m.destructured
                val local = name.substringAfter(':')
                if (closing.isNotEmpty()) {
                    if (local == "p" && inP) {
                        inP = false
                        val line = unescape(pText.toString()).replace(SPACES, " ").trim()
                        if (pHasTime && line.isNotEmpty()) starts += line to pStart
                    }
                    if (stack.size > 1) stack.removeLast()
                    continue
                }
                val parent = stack.last().second
                val b = BEGIN.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
                val abs = if (b != null) parent + b else parent
                when (local) {
                    "p" -> {
                        lines++
                        AGENT.find(attrs)?.let { voices += it.groupValues[1] }
                        if (b != null && sync == Sync.NONE) sync = Sync.LINE
                        inP = true; pStart = abs; pHasTime = b != null; pText.setLength(0)
                    }
                    "span" -> if (inP && b != null) sync = Sync.WORD
                }
                if (self.isEmpty()) stack.addLast(local to abs)
            }
            // O lrc.red também declara o tipo; "None" quer dizer letra sem tempo.
            when (TIMING.find(text)?.groupValues?.get(1)) {
                "None" -> sync = Sync.NONE
                "Line" -> if (sync == Sync.WORD) sync = Sync.LINE
            }
            return TtmlInfo(
                sync, voices, text.contains("ttm:role=\"x-bg\""), lines,
                Censor.count(P_BLOCK.findAll(text)
                    .joinToString(" ") { textOf(it.groupValues[1]) }),
                starts,
            )
        }

        /** Texto de um trecho de XML, sem as tags e sem as traduções/romanizações. */
        fun textOf(xml: String): String = unescape(
            xml.replace(EXTRA_SPAN, " ")
                .replace(ANY_TAG, ""),
        )

        fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")
    }
}

/** O que um .lrc tem: sincronia por palavra, por linha ou nenhuma, e as vozes (v1:, v2:…). */
class LrcInfo(val sync: Sync, val voices: Set<String>) {
    val voiceScore get() = voices.size

    companion object {
        private val WORD = Regex("""<\d{1,2}:\d{2}(?:[.:]\d{1,3})?>""")
        private val LINE = Regex("""^\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?]""", RegexOption.MULTILINE)
        private val VOICE = Regex("""^(?:\[[^\]]*])*\s*(v\d+):""", RegexOption.MULTILINE)

        fun of(text: String): LrcInfo {
            val sync = when {
                WORD.containsMatchIn(text) -> Sync.WORD
                LINE.containsMatchIn(text) -> Sync.LINE
                else -> Sync.NONE
            }
            return LrcInfo(sync, VOICE.findAll(text).map { it.groupValues[1] }.toSet())
        }
    }
}

/** Palavras censuradas com asteriscos ("n****", "****", "mother*****"). "M*A*S*H" não conta. */
object Censor {
    val TOKEN = Regex("""[A-Za-z']*\*{2,}[A-Za-z']*""")
    fun count(text: String) = TOKEN.findAll(text).count()
}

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
        val raw = text.removePrefix("\uFEFF")
        !TT_CLOSE.containsMatchIn(raw) ||
            !TtmlStandard.allTimesReadable(raw) ||
            TtmlStandard.layout(raw) == TtmlStandard.Layout.UNKNOWN
    } catch (_: Exception) { true }

    /** LRC sem nenhum tempo reconhecido, mas com algo que parece tempo (num formato que o app não lê). */
    fun lrcUnknown(text: String): Boolean = LrcInfo.of(text).sync == Sync.NONE && TIME_LIKE.containsMatchIn(text)
}
