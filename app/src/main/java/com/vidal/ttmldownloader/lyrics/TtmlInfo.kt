package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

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
        private val ROLE = Regex("""\bttm:role="([^"]+)"""")
        private val TIMING = Regex("""\b(?:lrc|itunes):timing="(\w+)"""")
        private val SPACES = Regex("\\s+")
        private val P_BLOCK = Regex("""<p\b[^>]*?(?<!/)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        private val EXTRA_SPAN = Regex("""<span\b[^>]*ttm:role="x-(translation|roman)"[^>]*>.*?</span>""", RegexOption.DOT_MATCHES_ALL)
        private val ANY_TAG = Regex("<[^>]+>")

        fun of(text: String): TtmlInfo {
            val isAbsolute = TtmlStandard.layout(text) == TtmlStandard.Layout.ABSOLUTE
            var sync = Sync.NONE
            val voices = mutableSetOf<String>()
            var lines = 0
            val starts = mutableListOf<Pair<String, Double>>()
            // Pilha com o início absoluto de cada elemento aberto e se está em tradução/romanização.
            class Frame(val abs: Double, val extra: Boolean)
            val stack = ArrayDeque<Frame>().apply { addLast(Frame(0.0, false)) }
            var inP = false
            var pStart = 0.0
            var pHasTime = false
            val pText = StringBuilder()
            var last = 0
            for (m in TAG.scan(text)) {
                val top = stack.last()
                if (inP && !top.extra) pText.append(text, last, m.range.first)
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
                val parent = top.abs
                val b = BEGIN.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
                val abs = if (b != null) (if (isAbsolute) b else parent + b) else parent
                val extra = top.extra || ROLE.find(attrs)?.groupValues?.get(1) in setOf("x-translation", "x-roman")
                when (local) {
                    "p" -> {
                        lines++
                        AGENT.find(attrs)?.let { voices += it.groupValues[1] }
                        if (b != null && sync == Sync.NONE) sync = Sync.LINE
                        if (self.isEmpty()) {
                            inP = true; pStart = abs; pHasTime = b != null; pText.setLength(0)
                        }
                    }
                    "span" -> if (inP && !extra && b != null) sync = Sync.WORD
                }
                if (self.isEmpty()) stack.addLast(Frame(abs, extra))
            }
            // O lrc.red também declara o tipo; "None" quer dizer letra sem tempo.
            when (TIMING.find(text)?.groupValues?.get(1)) {
                "None" -> sync = Sync.NONE
                "Line" -> if (sync == Sync.WORD) sync = Sync.LINE
            }
            return TtmlInfo(
                sync, voices, text.contains("ttm:role=\"x-bg\""), lines,
                Censor.count(P_BLOCK.scan(text)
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
