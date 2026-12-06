package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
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
        private val NUM_ENTITY = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")

        fun of(text: String): TtmlInfo {
            val isAbsolute = TtmlStandard.layout(text) == TtmlStandard.Layout.ABSOLUTE
            var sync = Sync.NONE
            val voices = mutableSetOf<String>()
            var lines = 0
            val starts = mutableListOf<Pair<String, Double>>()
            // Pilha com o início absoluto de cada elemento aberto e se está em tradução/romanização ou x-bg.
            class Frame(val abs: Double, val extra: Boolean, val bg: Boolean)
            val stack = ArrayDeque<Frame>().apply { addLast(Frame(0.0, false, false)) }
            var inP = false
            var pStart = 0.0
            var pHasTime = false
            var pFirstWord: Double? = null
            val pText = StringBuilder()
            var last = 0
            for (m in TAG.scan(text)) {
                val top = stack.last()
                if (inP && !top.extra && !top.bg) pText.append(text, last, m.range.first)
                last = m.range.last + 1
                val (closing, name, attrs, self) = m.destructured
                val local = name.substringAfter(':')
                if (closing.isNotEmpty()) {
                    if (local == "p" && inP) {
                        inP = false
                        val line = unescape(pText.toString()).replace(SPACES, " ").trim()
                        val effectiveStart = if (pHasTime) pStart else pFirstWord
                        if (effectiveStart != null && line.isNotEmpty()) starts += line to effectiveStart
                    }
                    if (stack.size > 1) stack.removeLast()
                    continue
                }
                val parent = top.abs
                val b = BEGIN.find(attrs)?.let { TtmlStandard.secs(it.groupValues[1]) }
                val abs = if (b != null) (if (isAbsolute) b else parent + b) else parent
                val role = ROLE.find(attrs)?.groupValues?.get(1)
                val extra = top.extra || role in setOf("x-translation", "x-roman")
                val bg = top.bg || role == "x-bg"
                when (local) {
                    "p" -> {
                        lines++
                        AGENT.find(attrs)?.let { voices += it.groupValues[1] }
                        if (b != null && sync == Sync.NONE) sync = Sync.LINE
                        if (self.isEmpty()) {
                            inP = true; pStart = abs; pHasTime = b != null; pFirstWord = null; pText.setLength(0)
                        }
                    }
                    "span" -> if (inP && !extra && b != null) {
                        sync = Sync.WORD
                        val cur = pFirstWord
                        if (!bg && (cur == null || abs < cur)) pFirstWord = abs
                    }
                }
                if (self.isEmpty()) stack.addLast(Frame(abs, extra, bg))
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
        fun textOf(xml: String): String {
            val sb = StringBuilder(xml.length)
            var extraDepth = 0
            var last = 0
            for (m in TAG.scan(xml)) {
                if (extraDepth == 0) sb.append(xml, last, m.range.first)
                last = m.range.last + 1
                val (closing, name, attrs, self) = m.destructured
                val local = name.substringAfter(':')
                if (closing.isNotEmpty()) {
                    if (local == "span" && extraDepth > 0) {
                        extraDepth--
                        if (extraDepth == 0) sb.append(' ')
                    }
                } else if (local == "span" && self.isEmpty()) {
                    val isExtra = ROLE.find(attrs)?.groupValues?.get(1) in setOf("x-translation", "x-roman")
                    if (extraDepth > 0 || isExtra) extraDepth++
                } else if (local == "br" && extraDepth == 0) {
                    sb.append(' ')
                }
            }
            if (extraDepth == 0 && last < xml.length) sb.append(xml, last, xml.length)
            return unescape(sb.toString())
        }

        fun unescape(s: String): String {
            var out = s
            if ("&#" in out) out = NUM_ENTITY.replaceEach(out) { m ->
                val code = m.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull(16) ?: m.groupValues[2].toIntOrNull() ?: return@replaceEach m.value
                if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else m.value
            }
            return out.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&")
        }
    }
}
