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

    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*"[^"]*")*)\s*(/?)>""")
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val BEGIN_END = Regex("""\b(begin|end)="([^"]+)"""")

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
        val tags = TAG.scan(text).toList()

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

        val out = StringBuilder(text.length + 64)
        var last = 0
        // Para cada elemento aberto: true se os tempos de dentro já acompanham um elemento de cima
        val inside = ArrayDeque<Boolean>().apply { addLast(false) }
        for ((i, m) in tags.withIndex()) {
            out.append(text, last, m.range.first)
            last = m.range.last + 1
            val (closing, _, attrs, self) = m.destructured
            if (closing.isNotEmpty()) {
                if (inside.size > 1) inside.removeLast()
                out.append(m.value)
                continue
            }
            val top = inside.last()
            val b = BEGIN.find(attrs)
            var mine = top
            var doBegin = false; var doEnd = false
            when (layout) {
                TtmlStandard.Layout.ABSOLUTE -> { doBegin = true; doEnd = true }
                TtmlStandard.Layout.RELATIVE -> if (!top) {
                    doBegin = true; doEnd = true
                    if (b != null) mine = true
                }
                else -> if (!top) { // SAME
                    if (b != null && container[i] && TtmlStandard.secs(b.groupValues[1]) == 0.0) {
                        doEnd = true // começa em zero e tem filhos com tempo: só o fim muda
                    } else {
                        doBegin = true; doEnd = true
                        if (b != null) mine = true
                    }
                }
            }
            if ((doBegin || doEnd) && attrs.isNotEmpty()) {
                val newAttrs = BEGIN_END.replaceEach(attrs) { a ->
                    val which = a.groupValues[1]; val v = a.groupValues[2]
                    if ((which == "begin" && !doBegin) || (which == "end" && !doEnd)) a.value
                    else "$which=\"${formatLike(v, TtmlStandard.secs(v) + ms / 1000.0, ms)}\""
                }
                out.append(if (newAttrs == attrs) m.value else m.value.replaceFirst(attrs, newAttrs))
            } else {
                out.append(m.value)
            }
            if (self.isEmpty()) inside.addLast(mine)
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

    private fun decimals(s: String): Int = if ('.' in s) s.length - s.indexOf('.') - 1 else 0

    private fun pow10(d: Int): Long { var x = 1L; repeat(d) { x *= 10 }; return x }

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
                val d = decimals(o.dropLast(2))
                units(Math.round(v * 1000 * pow10(d)), d, 1) + "ms"
            }
            o.endsWith("s") -> {
                val d = maxOf(decimals(o.dropLast(1)), need)
                units(Math.round(v * pow10(d)), d, 1) + "s"
            }
            ':' in o -> {
                val parts = o.split(":")
                val d = maxOf(decimals(parts.last()), need)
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
                val d = maxOf(decimals(o), need)
                units(Math.round(v * pow10(d)), d, 1)
            }
        }
    }

    // ---------------------------------------------------------------- LRC

    /** Tempos de linha no começo da linha ([01:23.45], um ou mais seguidos). */
    private val LRC_LEAD = Regex("""(?m)^([ \t]*)((?:\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?])+)""")
    private val LRC_LINE_STAMP = Regex("""\[(\d{1,3}):(\d{2})(?:([.:])(\d{1,3}))?]""")
    /** Tempos de palavra (<01:23.45>), em qualquer lugar da linha. */
    private val LRC_WORD_STAMP = Regex("""<(\d{1,3}):(\d{2})(?:([.:])(\d{1,3}))?>""")

    /**
     * LRC: desloca os tempos de linha ([01:23.45]) e de palavra (<01:23.45>). Linhas de informação
     * como [ar:…], [ti:…] e [offset:…] não mudam.
     */
    fun shiftLrc(text: String, ms: Long): String {
        if (ms == 0L) return text
        val lines = LRC_LEAD.replaceEach(text) { m ->
            m.groupValues[1] + LRC_LINE_STAMP.replaceEach(m.groupValues[2]) { stamp(it, '[', ']', ms) }
        }
        return LRC_WORD_STAMP.replaceEach(lines) { stamp(it, '<', '>', ms) }
    }

    private fun stamp(m: MatchResult, open: Char, close: Char, shiftMs: Long): String {
        val min = m.groupValues[1]; val sec = m.groupValues[2]; val sep = m.groupValues[3]; val frac = m.groupValues[4]
        val fracMs = if (frac.isEmpty()) 0L else (frac + "00").take(3).toLong()
        val total = maxOf(0L, (min.toLong() * 60 + sec.toLong()) * 1000 + fracMs + shiftMs)
        val d = minOf(3, maxOf(frac.length, needed(shiftMs)))
        val scale = pow10(d)
        val u = Math.round(total * scale / 1000.0)
        val minutes = u / (60 * scale)
        val rest = u % (60 * scale)
        val whole = (rest / scale).toString().padStart(2, '0')
        val fracOut = if (d == 0) "" else (if (sep.isEmpty()) "." else sep) + (rest % scale).toString().padStart(d, '0')
        return open + minutes.toString().padStart(min.length, '0') + ":" + whole + fracOut + close
    }
}
