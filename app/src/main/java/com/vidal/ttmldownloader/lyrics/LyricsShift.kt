package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
import com.vidal.ttmldownloader.util.scan

/**
 * Desloca os tempos de uma letra (TTML ou LRC) por um número de milissegundos, para o ajuste de
 * tempo da prévia. Mexe só nos números de tempo: não converte o arquivo e mantém o formato em que
 * cada tempo está escrito. Um tempo que ficaria negativo vira zero. Não depende do Android, então
 * dá para testar no computador (veja `tools/pc-tests`).
 */
object LyricsShift {

    /** Escolhe pelo nome do arquivo (.ttml ou .lrc). [ms] positivo = a letra fica mais tarde. */
    fun shift(name: String, text: String, ms: Long): String =
        if (name.endsWith(".ttml", true)) shiftTtml(text, ms) else shiftLrc(text, ms)

    // ---------------------------------------------------------------- TTML

    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val CDATA = Regex("""<!\[CDATA\[(.*?)\]\]>""", RegexOption.DOT_MATCHES_ALL)
    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(/?)>""")
    private val BEGIN = Regex("""\bbegin=(?:"([^"]+)"|'([^']+)')""")
    private val BEGIN_END = Regex("""\b(begin|end)=(?:"([^"]+)"|'([^']+)')""")

    private fun maskCommentsAndCdata(text: String): String {
        if (!text.contains("<!--") && !text.contains("<![CDATA[")) return text
        val chars = text.toCharArray()
        if (text.contains("<!--")) {
            for (m in COMMENT.scan(text)) for (k in m.range) chars[k] = ' '
        }
        if (text.contains("<![CDATA[")) {
            for (m in CDATA.scan(text)) {
                val r = m.range
                val inner = m.groups[1]!!.range
                for (k in r.first until inner.first) chars[k] = ' '
                for (k in inner) if (chars[k] == '<' || chars[k] == '>') chars[k] = ' '
                for (k in (inner.last + 1)..r.last) chars[k] = ' '
            }
        }
        return String(chars)
    }

    private fun attrVal(m: MatchResult?): String? =
        m?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.takeIf { it.isNotEmpty() }

    /**
     * TTML: detecta como os tempos estão contados ([TtmlStandard.layout]) e:
     * - formato Apple / tempos absolutos: soma o ajuste em todos os begin e end;
     * - padrão (tempos relativos ao elemento de cima): soma só nos elementos com tempo que não
     *   estão dentro de outro elemento com tempo; os de dentro acompanham;
     * - iguais nas duas contagens (todo elemento com filhos com tempo começa em zero): os elementos
     *   que começam em zero e têm filhos com tempo mudam só o end; os outros, de cima para baixo,
     *   como no padrão. Assim o arquivo continua lendo igual nas duas contagens.
     * Letra sem tempo ou contagem desconhecida: lança erro (não grava nada).
     */
    fun shiftTtml(text: String, ms: Long): String {
        if (ms == 0L) return text
        val layout = TtmlStandard.layout(text.removePrefix("﻿"))
        when (layout) {
            TtmlStandard.Layout.UNTIMED -> error("these lyrics have no timing")
            TtmlStandard.Layout.UNKNOWN -> error("could not tell how the times are counted")
            else -> {}
        }
        val scanText = maskCommentsAndCdata(text)
        val tags = TAG.scan(scanText).toList()

        // Elementos com begin que têm algum descendente com begin (só para a contagem "SAME")
        val container = BooleanArray(tags.size)
        if (layout == TtmlStandard.Layout.SAME) {
            // Para cada elemento aberto: índice do elemento com begin mais próximo (ele ou um de cima), ou -1
            val stack = ArrayDeque<Int>().apply { addLast(-1) }
            for ((i, m) in tags.withIndex()) {
                val (closing, _, attrs, self) = m.destructured
                if (closing.isNotEmpty()) { if (stack.size > 1) stack.removeLast(); continue }
                val top = stack.last()
                val timed = BEGIN.containsMatchIn(attrs)
                if (timed && top >= 0) container[top] = true
                if (self.isEmpty()) stack.addLast(if (timed) i else top)
            }
        }

        val shiftSec = ms / 1000.0
        val out = StringBuilder(text.length + 64)
        var last = 0
        // Para cada elemento aberto: deslocamento restante em segundos (repassa o que travar em 0s aos filhos)
        val remaining = ArrayDeque<Double>().apply { addLast(shiftSec) }
        for ((i, m) in tags.withIndex()) {
            out.append(text, last, m.range.first)
            last = m.range.last + 1
            val origTag = text.substring(m.range.first, m.range.last + 1)
            val (closing, _, attrs, self) = m.destructured
            if (closing.isNotEmpty()) {
                if (remaining.size > 1) remaining.removeLast()
                out.append(origTag)
                continue
            }
            val rem = remaining.last()
            val bVal = attrVal(BEGIN.find(attrs))
            var childRem = rem
            var beginShift = 0.0
            var endShift = 0.0
            when (layout) {
                TtmlStandard.Layout.ABSOLUTE -> {
                    beginShift = shiftSec
                    endShift = shiftSec
                }
                TtmlStandard.Layout.RELATIVE -> if (rem != 0.0) {
                    if (bVal != null) {
                        val oldB = TtmlStandard.secs(bVal)
                        val newB = maxOf(0.0, oldB + rem)
                        val applied = newB - oldB
                        beginShift = rem
                        endShift = rem
                        childRem = rem - applied
                    } else {
                        endShift = rem
                    }
                }
                else -> if (rem != 0.0) { // SAME
                    if (bVal != null && container[i] && TtmlStandard.secs(bVal) == 0.0) {
                        endShift = rem // começa em zero e tem filhos com tempo: só o fim muda
                    } else if (bVal != null) {
                        val oldB = TtmlStandard.secs(bVal)
                        val newB = maxOf(0.0, oldB + rem)
                        val applied = newB - oldB
                        beginShift = rem
                        endShift = rem
                        childRem = rem - applied
                    } else {
                        endShift = rem
                    }
                }
            }
            if ((beginShift != 0.0 || endShift != 0.0) && attrs.isNotEmpty()) {
                val newAttrs = BEGIN_END.replaceEach(attrs) { a ->
                    val which = a.groupValues[1]; val v = a.groupValues[2].ifEmpty { a.groupValues[3] }
                    val quote = if (a.groupValues[2].isNotEmpty()) '"' else '\''
                    val s = if (which == "begin") beginShift else endShift
                    if (s == 0.0) a.value
                    else "$which=$quote${formatLike(v, TtmlStandard.secs(v) + s, Math.round(s * 1000))}$quote"
                }
                out.append(if (newAttrs == attrs) origTag else origTag.replaceFirst(attrs, newAttrs))
            } else {
                out.append(origTag)
            }
            if (self.isEmpty()) remaining.addLast(childRem)
        }
        out.append(text, last, text.length)
        return out.toString()
    }

    /** Casas decimais que o ajuste precisa para não perder precisão (50 ms → 2). */
    private fun needed(ms: Long): Int {
        val a = Math.abs(ms)
        return when {
            a % 1000 == 0L -> 0
            a % 100 == 0L -> 1
            a % 10 == 0L -> 2
            else -> 3
        }
    }

    private fun decimals(s: String): Int = if ('.' in s) (s.length - s.indexOf('.') - 1).coerceAtMost(6) else 0

    private fun pow10(d: Int): Long { var x = 1L; repeat(d.coerceIn(0, 12)) { x *= 10 }; return x }

    /** [units] em 1/10^[d] de unidade, com a parte inteira com pelo menos [width] dígitos. */
    private fun units(units: Long, d: Int, width: Int): String {
        val scale = pow10(d)
        val whole = (units / scale).toString().padStart(width, '0')
        return if (d == 0) whole else whole + "." + (units % scale).toString().padStart(d, '0')
    }

    /**
     * Escreve [secs] (segundos, negativo vira zero) no mesmo formato de [orig]: "12.5s", "1500ms",
     * "5.493", "2:59.467" ou "00:02:59.467". Mantém as casas decimais (ou usa as que o ajuste
     * de [shiftMs] precisa, se forem mais).
     */
    fun formatLike(orig: String, secs: Double, shiftMs: Long): String {
        val v = maxOf(0.0, secs)
        val o = orig.trim()
        val need = needed(shiftMs)
        return when {
            o.endsWith("ms") -> {
                val d = decimals(o.dropLast(2)).coerceAtMost(6)
                units(Math.round(v * 1000 * pow10(d)), d, 1) + "ms"
            }
            o.endsWith("s") -> {
                val d = maxOf(decimals(o.dropLast(1)), need).coerceAtMost(6)
                units(Math.round(v * pow10(d)), d, 1) + "s"
            }
            ':' in o -> {
                val parts = o.split(":")
                val d = maxOf(decimals(parts.last()), need).coerceAtMost(6)
                val scale = pow10(d)
                val total = Math.round(v * scale)
                val secPart = total % (60 * scale)
                val minutes = total / (60 * scale)
                val secWidth = maxOf(2, parts.last().substringBefore('.').length)
                val s = units(secPart, d, secWidth)
                if (parts.size >= 3) {
                    val h = (minutes / 60).toString().padStart(parts[0].length, '0')
                    val m = (minutes % 60).toString().padStart(maxOf(2, parts[1].length), '0')
                    "$h:$m:$s"
                } else {
                    minutes.toString().padStart(parts[0].length, '0') + ":" + s
                }
            }
            else -> {
                val d = maxOf(decimals(o), need).coerceAtMost(6)
                units(Math.round(v * pow10(d)), d, 1)
            }
        }
    }

    // ---------------------------------------------------------------- LRC

    private val LRC_LINE_STAMP = Regex("""\[(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?]""")
    /** Tempos de palavra (<01:23.45> ou <01:02:03.450>), em qualquer lugar da linha. */
    private val LRC_WORD_STAMP = Regex("""<(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?>""")

    /**
     * LRC: desloca os tempos de linha ([01:23.45], inclusive com horas e inline) e de palavra
     * (<01:23.45>). Cabeçalhos como [ar:…], [ti:…] e [offset:…] não mudam, e BOM na linha 1 fica.
     */
    fun shiftLrc(text: String, ms: Long): String {
        if (ms == 0L) return text
        val lines = LRC_LINE_STAMP.replaceEach(text) { stamp(it, '[', ']', ms) }
        return LRC_WORD_STAMP.replaceEach(lines) { stamp(it, '<', '>', ms) }
    }

    private fun stamp(m: MatchResult, open: Char, close: Char, shiftMs: Long): String {
        val a = m.groupValues[1]; val b = m.groupValues[2]; val c = m.groupValues[3]
        val sep = m.groupValues[4]; val frac = m.groupValues[5]
        val hasHours = c.isNotEmpty() && frac.isNotEmpty()
        val origSep: String
        val origFracLen: Int
        val origMs: Long
        when {
            hasHours -> {
                val fracMs = (frac + "00").take(3).toLong()
                origMs = (a.toLong() * 3600 + b.toLong() * 60 + c.toLong()) * 1000 + fracMs
                origSep = sep.ifEmpty { "." }
                origFracLen = frac.length
            }
            c.isNotEmpty() -> {
                val fracMs = (c + "00").take(3).toLong()
                origMs = (a.toLong() * 60 + b.toLong()) * 1000 + fracMs
                origSep = ":"
                origFracLen = c.length
            }
            else -> {
                val fracMs = if (frac.isEmpty()) 0L else (frac + "00").take(3).toLong()
                origMs = (a.toLong() * 60 + b.toLong()) * 1000 + fracMs
                origSep = sep
                origFracLen = frac.length
            }
        }
        val total = maxOf(0L, origMs + shiftMs)
        val d = minOf(3, maxOf(origFracLen, needed(shiftMs)))
        val scale = pow10(d)
        val u = Math.round(total * scale / 1000.0)
        if (hasHours) {
            val hours = u / (3600 * scale)
            val remH = u % (3600 * scale)
            val mins = remH / (60 * scale)
            val remM = remH % (60 * scale)
            val whole = (remM / scale).toString().padStart(2, '0')
            val fracOut = if (d == 0) "" else origSep + (remM % scale).toString().padStart(d, '0')
            return open + hours.toString().padStart(a.length, '0') + ":" + mins.toString().padStart(2, '0') + ":" + whole + fracOut + close
        }
        val minutes = u / (60 * scale)
        val rest = u % (60 * scale)
        val whole = (rest / scale).toString().padStart(2, '0')
        val fracOut = if (d == 0) "" else (if (origSep.isEmpty()) "." else origSep) + (rest % scale).toString().padStart(d, '0')
        return open + minutes.toString().padStart(a.length, '0') + ":" + whole + fracOut + close
    }
}
