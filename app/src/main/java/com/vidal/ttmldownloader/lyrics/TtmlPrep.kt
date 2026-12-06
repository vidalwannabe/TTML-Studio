package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
import com.vidal.ttmldownloader.util.scan

/**
 * Prepara um TTML de qualquer origem para os leitores do app ([LyricsTimeline], [TtmlInfo] e
 * [LyricsFormat]), que esperam o formato do lrc.red. Só serve para ler: o arquivo nunca é gravado
 * assim. O que muda:
 * - comentários somem e blocos CDATA viram texto comum;
 * - entidades numéricas (&#233; e &#xE9;) viram o caractere;
 * - atributos entre aspas simples passam para aspas duplas;
 * - `<br/>` vira um espaço;
 * - tempos em horas, minutos, quadros, ticks ou SMPTE (hh:mm:ss:qq) viram hh:mm:ss.fff, com o
 *   ttp:frameRate, ttp:subFrameRate, ttp:frameRateMultiplier e ttp:tickRate do arquivo;
 * - begin com dur e sem end ganha o end (begin + dur);
 * - contagem de tempo misturada (parte do início da música, parte do elemento de cima): cada tempo
 *   é lido do jeito que cabe no elemento de cima e tudo passa a contar do início da música.
 * Não depende do Android.
 */
object TtmlPrep {

    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val CDATA = Regex("""<!\[CDATA\[(.*?)\]\]>""", RegexOption.DOT_MATCHES_ALL)
    private val NUM_ENTITY = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")
    private val BR = Regex("""<(?:[\w.-]+:)?br\b[^>]*>""")
    private val OPEN_TAG = Regex("""<([A-Za-z_][\w:.-]*)(\s[^<>]*?)?(/?)>""")
    private val SINGLE_ATTR = Regex("""(\s[^\s=<>]+\s*=\s*)'([^']*)'""")
    private val TIME_ATTR = Regex("""\b(begin|end|dur)="([^"]*)"""")
    private val TT_OPEN = Regex("""<(?:[\w.-]+:)?tt\b[^>]*>""")
    private val CLOCK = Regex("""^(\d+):(\d{2}):(\d{2})(?:\.(\d+)|:(\d+)(?:\.(\d+))?)?$""")
    private val OFFSET = Regex("""^(\d+(?:\.\d+)?|\.\d+)(h|m|s|ms|f|t)$""")

    fun prepare(input: String, absolutize: Boolean = true): String {
        var t = input.removePrefix("﻿")
        if (t.contains("<!--")) t = COMMENT.replace(t, "")
        if (t.contains("<![CDATA[")) t = CDATA.replaceEach(t) { escape(it.groupValues[1]) }
        if (t.contains("&#")) t = NUM_ENTITY.replaceEach(t) { m ->
            val code = m.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull(16) ?: m.groupValues[2].toIntOrNull() ?: return@replaceEach m.value
            val xmlValid = code == 0x9 || code == 0xA || code == 0xD ||
                (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD) || (code in 0x10000..0x10FFFF)
            when (code) {
                '&'.code -> "&amp;"; '<'.code -> "&lt;"; '>'.code -> "&gt;"; '"'.code -> "&quot;"; '\''.code -> "&#39;"
                else -> if (xmlValid) String(Character.toChars(code)) else ""
            }
        }
        t = BR.replace(t, " ")
        val ttTag = TT_OPEN.find(t)?.value?.let { rawTt ->
            if (rawTt.contains('\'')) SINGLE_ATTR.replaceEach(rawTt) { it.groupValues[1] + "\"" + it.groupValues[2] + "\"" } else rawTt
        } ?: ""
        val rates = Rates.of(ttTag)
        t = OPEN_TAG.replaceEach(t) { m ->
            var attrs = m.groupValues[2]
            if (attrs.isEmpty()) return@replaceEach m.value
            if (attrs.contains('\'')) attrs = SINGLE_ATTR.replaceEach(attrs) { a -> a.groupValues[1] + "\"" + a.groupValues[2].replace("\"", "&quot;") + "\"" }
            if (attrs.contains("begin=") || attrs.contains("end=") || attrs.contains("dur=")) attrs = fixTimes(attrs, rates)
            "<" + m.groupValues[1] + attrs + m.groupValues[3] + ">"
        }
        if (absolutize && runCatching { TtmlStandard.layout(t) }.getOrNull() == TtmlStandard.Layout.UNKNOWN) t = absolutize(t)
        return t
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Taxas de quadros e ticks do arquivo (padrões do TTML: 30 quadros, 1 subquadro). */
    class Rates(val frame: Double, val sub: Double, val tick: Double) {
        companion object {
            private val FRAME_RATE = Regex("""\bttp:frameRate="([^"]*)"""")
            private val FRAME_MULT = Regex("""\bttp:frameRateMultiplier="([^"]*)"""")
            private val SUB_FRAME = Regex("""\bttp:subFrameRate="([^"]*)"""")
            private val TICK_RATE = Regex("""\bttp:tickRate="([^"]*)"""")
            private val WS = Regex("\\s+")
            private fun attr(tag: String, r: Regex) = r.find(tag)?.groupValues?.get(1)?.trim()
            fun of(tt: String): Rates {
                val base = attr(tt, FRAME_RATE)?.toDoubleOrNull()?.takeIf { it > 0 } ?: 30.0
                val mult = attr(tt, FRAME_MULT)?.split(WS)?.mapNotNull { it.toDoubleOrNull() }
                    ?.takeIf { it.size == 2 && it[1] != 0.0 }?.let { it[0] / it[1] } ?: 1.0
                val frame = base * mult
                val sub = attr(tt, SUB_FRAME)?.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0
                val tick = attr(tt, TICK_RATE)?.toDoubleOrNull()?.takeIf { it > 0 }
                    ?: if (attr(tt, FRAME_RATE) != null) frame * sub else 1.0
                return Rates(frame, sub, tick)
            }
        }
    }

    fun ratesOf(input: String): Rates {
        val ttTag = TT_OPEN.find(input)?.value?.let { rawTt ->
            if (rawTt.contains('\'')) SINGLE_ATTR.replaceEach(rawTt) { it.groupValues[1] + "\"" + it.groupValues[2] + "\"" } else rawTt
        } ?: ""
        return Rates.of(ttTag)
    }

    /** Segundos de um tempo do TTML em qualquer formato; nulo se não der para ler. */
    fun seconds(value: String, r: Rates): Double? {
        val v = value.trim()
        CLOCK.find(v)?.let { m ->
            val (h, mi, s, frac, frames, subs) = m.destructured
            var x = h.toDouble() * 3600 + mi.toDouble() * 60 + s.toDouble()
            if (frac.isNotEmpty()) x += ("0.$frac").toDouble()
            if (frames.isNotEmpty()) x += (frames.toDouble() + (subs.toDoubleOrNull() ?: 0.0) / r.sub) / r.frame
            return x
        }
        OFFSET.find(v)?.let { m ->
            val n = m.groupValues[1].toDouble()
            return when (m.groupValues[2]) {
                "h" -> n * 3600; "m" -> n * 60; "s" -> n; "ms" -> n / 1000
                "f" -> n / r.frame; else -> n / r.tick
            }
        }
        return runCatching { TtmlStandard.secs(v) }.getOrNull()
    }

    private fun readable(v: String) = runCatching { TtmlStandard.secs(v) }.isSuccess

    /** Tempos que o app não lê viram hh:mm:ss.fff; com begin e dur sem end, ganha o end. */
    private fun fixTimes(attrs: String, r: Rates): String {
        var out = TIME_ATTR.replaceEach(attrs) { m ->
            val v = m.groupValues[2]
            if (readable(v)) m.value else seconds(v, r)?.let { "${m.groupValues[1]}=\"${TtmlStandard.fmt(it)}\"" } ?: m.value
        }
        val times = TIME_ATTR.scan(out).associate { it.groupValues[1] to it.groupValues[2] }
        if ("end" !in times && "dur" in times && "begin" in times) {
            val b = seconds(times.getValue("begin"), r); val d = seconds(times.getValue("dur"), r)
            if (b != null && d != null) out += " end=\"${TtmlStandard.fmt(b + d)}\""
        }
        return out
    }

    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*"[^"]*")*)\s*(/?)>""")
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val END = Regex("""\bend="([^"]+)"""")
    private val BEGIN_END = Regex("""\b(begin|end)="([^"]+)"""")
    private val TT_PREFIX = Regex("""<((?:[\w.-]+:)?tt)(?=[\s/>])""")

    /**
     * Contagem misturada: para cada elemento, o tempo que cabe dentro do intervalo do elemento de
     * cima (já contado do início) é lido como absoluto; o que não cabe, como relativo a ele. Tudo
     * é reescrito do início da música (o leitor converte depois, como faz com o Apple Music).
     */
    private fun absolutize(text: String): String {
        val stack = ArrayDeque<Pair<Double, Double?>>().apply { addLast(0.0 to null) }
        val out = StringBuilder(text.length)
        var last = 0
        for (m in TAG.scan(text)) {
            out.append(text, last, m.range.first); last = m.range.last + 1
            val (closing, name, attrs, self) = m.destructured
            if (closing.isNotEmpty()) { if (stack.size > 1) stack.removeLast(); out.append(m.value); continue }
            val (pb, pe) = stack.last()
            val cb = BEGIN.find(attrs)?.let { runCatching { TtmlStandard.secs(it.groupValues[1]) }.getOrNull() }
            val ce = END.find(attrs)?.let { runCatching { TtmlStandard.secs(it.groupValues[1]) }.getOrNull() }
            var mine = pb to pe
            var newAttrs = attrs
            if (cb != null) {
                val inside = cb >= pb - 0.05 && (pe == null || (ce ?: cb) <= pe + 0.05)
                val shift = if (inside || pb == 0.0) 0.0 else pb
                newAttrs = BEGIN_END.replaceEach(attrs) { a ->
                    val parsed = runCatching { TtmlStandard.secs(a.groupValues[2]) }.getOrNull()
                    if (parsed != null) "${a.groupValues[1]}=\"${TtmlStandard.fmt(parsed + shift)}\"" else a.value
                }
                mine = (cb + shift) to ce?.let { it + shift }
            }
            out.append('<').append(name).append(newAttrs).append(if (self.isNotEmpty()) "/>" else ">")
            if (self.isEmpty()) stack.addLast(mine)
        }
        out.append(text, last, text.length)
        var result = out.toString()
        // Marca de tempos absolutos (como o Apple Music), para o leitor converter sem dúvida
        if (!result.contains("xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\"")) {
            TT_PREFIX.find(result)?.let { m ->
                result = result.replaceRange(m.range, "<${m.groupValues[1]} xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\"")
            }
        }
        return result
    }
}
