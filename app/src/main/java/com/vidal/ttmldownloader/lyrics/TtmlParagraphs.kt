package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

internal class PBlock(
    val paragraph: Int,
    val openStart: Int,
    val openEnd: Int,
    val closeStart: Int,
    val closeEnd: Int,
    val openTag: String,
    val inner: String,
    val startMs: Long?,
    val agent: String?,
    val main: String,
    val hasBg: Boolean,
) {
    val hasMain get() = main.isNotEmpty()
}

/**
 * Localiza todos os `<p ...>...</p>` com conteúdo visível no TTML original e calcula o
 * `startMs` de cada um (respeitando layout absoluto, relativo ou misto e unidades do [TtmlPrep]),
 * para mapear com precisão o índice da [LyricsTimeline] ao bloco `<p>` exato no arquivo.
 */
internal fun findPBlocks(text: String, markup: LyricsVoice.Markup): List<PBlock> {
    val rates = TtmlPrep.ratesOf(text)
    val layout = try {
        TtmlStandard.layout(TtmlPrep.prepare(text, absolutize = false).removePrefix("\uFEFF"))
    } catch (_: Exception) {
        try { TtmlStandard.layout(text.removePrefix("\uFEFF")) } catch (_: Exception) { TtmlStandard.Layout.ABSOLUTE }
    }
    val relative = layout == TtmlStandard.Layout.RELATIVE
    val mixed = layout == TtmlStandard.Layout.UNKNOWN
    val scanText = LyricsText.maskCommentsAndCdata(text)

    data class Frame(val abs: Double, val end: Double?, val bg: Boolean, val skip: Boolean)
    val stack = ArrayDeque<Frame>().apply { addLast(Frame(0.0, null, false, false)) }

    val out = mutableListOf<PBlock>()
    var paragraph = -1
    var inP = false
    var pOpenStart = 0; var pOpenEnd = 0
    var pStart: Double? = null; var pFirstWord: Double? = null; var pAgent: String? = null
    val mainBuf = StringBuilder(); val bgBuf = StringBuilder()
    var last = 0

    for (m in LyricsText.TAG.scan(scanText)) {
        val between = scanText.substring(last, m.range.first)
        last = m.range.last + 1
        val top = stack.last()
        if (inP && between.isNotEmpty() && !top.skip) {
            (if (top.bg) bgBuf else mainBuf).append(between)
        }
        val (closing, name, attrs, self) = m.destructured
        val local = name.substringAfter(':')
        if (closing.isNotEmpty()) {
            if (local == "p" && inP) {
                inP = false
                val main = TtmlInfo.unescape(mainBuf.toString()).replace(LyricsText.WS, " ").trim()
                val bg = TtmlInfo.unescape(bgBuf.toString()).replace(LyricsText.WS, " ").trim()
                if (main.isNotEmpty() || bg.isNotEmpty()) {
                    val s = (pStart ?: pFirstWord)?.let { Math.round(it * 1000) }
                    out += PBlock(
                        paragraph = paragraph, openStart = pOpenStart, openEnd = pOpenEnd,
                        closeStart = m.range.first, closeEnd = m.range.last + 1,
                        openTag = text.substring(pOpenStart, pOpenEnd),
                        inner = text.substring(pOpenEnd, m.range.first),
                        startMs = s, agent = pAgent,
                        main = main, hasBg = bg.isNotEmpty(),
                    )
                }
                mainBuf.setLength(0); bgBuf.setLength(0)
            }
            if (stack.size > 1) stack.removeLast()
            continue
        }
        val bStr = attrVal(TTML_BEGIN.find(attrs))
        val b = bStr?.let { TtmlPrep.seconds(it, rates) }
        val eStr = attrVal(TTML_END.find(attrs))
        val e = eStr?.let { TtmlPrep.seconds(it, rates) }
        val abs = when {
            b == null -> top.abs
            mixed -> {
                val inside = b >= top.abs - 0.05 && (top.end == null || (e ?: b) <= top.end + 0.05)
                if (inside || top.abs == 0.0) b else top.abs + b
            }
            relative -> top.abs + b
            else -> b
        }
        val absEnd = when {
            e == null -> null
            mixed -> {
                val inside = b != null && b >= top.abs - 0.05 && (top.end == null || e <= top.end + 0.05)
                if (inside || top.abs == 0.0) e else top.abs + e
            }
            relative -> top.abs + e
            else -> e
        }
        val role = markup.role(attrs)
        val extra = role == "x-translation" || role == "x-roman"
        val skip = top.skip || extra
        val bg = top.bg || role == "x-bg"

        when (local) {
            "p" -> if (self.isEmpty()) {
                paragraph++
                inP = true
                pOpenStart = m.range.first; pOpenEnd = m.range.last + 1
                pStart = if (b != null) abs else null
                pFirstWord = null
                pAgent = markup.agent(attrs)
                mainBuf.setLength(0); bgBuf.setLength(0)
            }
            "span" -> if (inP && !skip && b != null) {
                val pf = pFirstWord
                if (pf == null || abs < pf) pFirstWord = abs
            }
        }
        if (self.isEmpty()) stack.addLast(Frame(abs, absEnd, bg, skip))
    }
    return out
}
