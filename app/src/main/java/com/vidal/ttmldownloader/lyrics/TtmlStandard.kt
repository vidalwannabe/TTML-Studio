package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.replaceEach
import com.vidal.ttmldownloader.util.scan
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Deixa o TTML no padrão TTML, como o to_standard_ttml.py da sessão "music metadata 4 - ttml".
 *
 * O lrc.red escreve todos os tempos contados do início da música (tempos absolutos) e às vezes
 * fora do formato (2:59.467, 5.493). No padrão, o begin/end de cada elemento conta a partir do
 * begin do elemento de cima com tempo (div → p → span → span de fundo), no formato hh:mm:ss.fff.
 * O dur é uma duração e só muda de formato. Também tira a marca do Apple Music (xmlns:itunes e
 * itunes:timing). Texto e estrutura não mudam.
 *
 * Antes de mexer, [standardize] verifica como os tempos estão contados ([layout]). Assim, um
 * arquivo que já está no padrão nunca é convertido de novo, o que estragaria os tempos.
 */
object TtmlStandard {

    private val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*"[^"]*")*)\s*(/?)>""")
    private val ITUNES_KEY = Regex("""\bitunes:(key=")""")
    private val APPLE = Regex("""\s+xmlns(?::itunes)?="http://music\.apple\.com/lyric-ttml-internal"|\s+itunes:[A-Za-z_][\w.-]*="[^"]*"""")
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")
    private val END = Regex("""\bend="([^"]+)"""")
    private val BEGIN_END = Regex("""\b(begin|end)="([^"]+)"""")
    private val DUR = Regex("""\bdur="([^"]+)"""")
    private val ANY_TIME = Regex("""\b(?:begin|end|dur)="([^"]+)"""")
    private val STANDARD_TIME = Regex("""\d{2}:\d{2}:\d{2}\.\d{3}""")
    private val LRC_TIMING = Regex("""\blrc:timing="(\w+)"""")
    private val TT_OPEN = Regex("""<((?:[\w.-]+:)?tt)(?=[\s/>])""")

    /** Folga, em segundos, para tempos arredondados ou um pouco fora do elemento de cima. */
    private const val TOL = 0.05

    /** Como os tempos do arquivo estão contados. */
    enum class Layout {
        /** Do início da música (o lrc.red e o Apple Music). Precisa converter. */
        ABSOLUTE,
        /** Do elemento de cima, como pede o padrão. Não pode converter. */
        RELATIVE,
        /** Todo elemento com filhos começa em zero: as duas contagens dão o mesmo resultado. */
        SAME,
        /** A letra não tem tempo. */
        UNTIMED,
        /** Não deu para saber. */
        UNKNOWN,
    }

    /** O que [standardize] fez com o arquivo. */
    enum class Action(val label: String) {
        CONVERTED("converted to standard TTML"),
        FORMAT_ONLY("times were already standard, fixed the format only"),
        UNCHANGED("already standard TTML"),
    }

    class Result(val data: ByteArray, val layout: Layout, val action: Action)

    /** Número de um tempo: só dígitos e ponto (o toDouble do Java aceitaria "10f" e "10d" como 10). */
    private val NUMBER = Regex("""\d+(\.\d*)?|\.\d+""")

    private fun num(x: String): Double {
        require(NUMBER.matches(x)) { "time not understood: $x" }
        return x.toDouble()
    }

    /**
     * Aceita 12.5s, 1500ms, 5.493, 2:59.467 e 00:02:59.467. Devolve segundos. Outros formatos
     * (quadros como "10f", ticks como "10t", horas "1h") lançam erro: a letra fica como formato
     * desconhecido, em vez de ter os tempos lidos errado.
     */
    fun secs(value: String): Double {
        val v = value.trim()
        if (v.endsWith("ms")) return num(v.dropLast(2)) / 1000
        if (v.endsWith("s")) return num(v.dropLast(1))
        val parts = v.split(":")
        // hh:mm:ss:qq (SMPTE, com quadros) não é lido aqui: daria um tempo errado ([TtmlPrep] converte)
        require(parts.size <= 3) { "time not understood: $v" }
        var s = 0.0
        for (p in parts) s = s * 60 + num(p)
        return s
    }

    /** Segundos em hh:mm:ss.fff. Tempo negativo vira zero. */
    fun fmt(x: Double): String {
        // Math.rint arredonda o meio para o par, como o round() do Python.
        var ms = maxOf(0L, Math.rint(x * 1000).toLong())
        val h = ms / 3600000; ms %= 3600000
        val m = ms / 60000; ms %= 60000
        val s = ms / 1000; ms %= 1000
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", h, m, s, ms)
    }

    /**
     * Descobre como os tempos estão contados, comparando cada elemento com o elemento de cima.
     *
     * Com tempos absolutos, o filho fica dentro do intervalo do pai: begin do pai ≤ begin do filho
     * e end do filho ≤ end do pai. Com tempos relativos, o filho fica entre zero e a duração do pai.
     * Só os pais que começam depois do zero separam os dois casos. O arquivo precisa ser
     * coerente: se algum elemento só se encaixa numa contagem e outro só na outra, dá UNKNOWN.
     */
    fun layout(text: String): Layout {
        val hasAppleNs = text.contains(APPLE_ITUNES_NS)
        // Para cada elemento aberto: begin e end (como estão escritos) do elemento de cima com tempo.
        val stack = ArrayDeque<Pair<Double, Double?>?>().apply { addLast(null) }
        var timed = 0; var absOnly = 0; var relOnly = 0; var both = 0; var neither = 0
        for (m in TAG.scan(text)) {
            val (closing, _, attrs, selfClose) = m.destructured
            if (closing.isNotEmpty()) {
                if (stack.size > 1) stack.removeLast()
                continue
            }
            val parent = stack.last()
            var mine = parent
            val b = BEGIN.find(attrs)
            if (b != null) {
                timed++
                val cb = secs(b.groupValues[1])
                val e = END.find(attrs)?.let { secs(it.groupValues[1]) }
                val ce = e ?: cb
                mine = cb to e
                val pe = parent?.second
                if (parent != null && parent.first > 0) {
                    val pb = parent.first
                    // Com o pai começando quase no zero, a folga diminui para não confundir as contagens.
                    val tol = minOf(TOL, pb / 2)
                    if (pe != null) {
                        val abs = cb >= pb - tol && ce <= pe + tol
                        val rel = cb >= -tol && ce <= pe - pb + tol
                        when {
                            abs && !rel -> absOnly++
                            rel && !abs -> relOnly++
                            abs && rel -> both++
                            else -> neither++
                        }
                    } else {
                        if (cb < -tol) neither++
                        else if (cb < pb - tol) relOnly++
                        else both++
                    }
                }
            }
            if (selfClose.isEmpty()) stack.addLast(mine)
        }
        return when {
            timed == 0 -> Layout.UNTIMED
            absOnly > 0 && relOnly == 0 -> Layout.ABSOLUTE
            relOnly > 0 && absOnly == 0 -> Layout.RELATIVE
            absOnly == 0 && relOnly == 0 && neither == 0 && both == 0 -> if (hasAppleNs) Layout.ABSOLUTE else Layout.SAME
            // Todos os filhos cabem nas duas contagens (ex.: div 5..30 com único <p> 7..10 após padronizar)
            absOnly == 0 && relOnly == 0 && neither == 0 && both > 0 -> if (hasAppleNs) Layout.ABSOLUTE else Layout.RELATIVE
            else -> Layout.UNKNOWN
        }
    }

    /** Todos os tempos (begin, end e dur) estão num formato que [secs] lê. */
    fun allTimesReadable(text: String): Boolean =
        ANY_TIME.scan(text).all { runCatching { secs(it.groupValues[1]) }.isSuccess }

    /** Verdadeiro se algum tempo não está em hh:mm:ss.fff ou se o arquivo tem a marca do Apple. */
    fun needsFormat(text: String): Boolean =
        APPLE.containsMatchIn(text) ||
            ANY_TIME.scan(text).any { !STANDARD_TIME.matches(it.groupValues[1].trim()) }

    /**
     * Reescreve os tempos em hh:mm:ss.fff e tira a marca do Apple. Com [shift], também passa os
     * tempos absolutos para relativos ao elemento de cima (o to_standard_ttml.py faz isso). Sem
     * [shift], os tempos continuam contados como estão e só muda o formato.
     */
    fun convert(input: String, shift: Boolean = true): String {
        // Preserva itunes:key como key= (usado pelas traduções/romanizações) antes de remover xmlns:itunes e demais atributos itunes:*
        val text = APPLE.replace(ITUNES_KEY.replace(input, "$1"), "")
        val stack = ArrayDeque<Double>().apply { addLast(0.0) } // início absoluto do elemento de cima com tempo
        val out = StringBuilder(text.length + text.length / 8)
        var last = 0
        for (m in TAG.scan(text)) {
            out.append(text, last, m.range.first)
            last = m.range.last + 1
            val (closing, name, attrs, selfClose) = m.destructured
            if (closing.isNotEmpty()) {
                if (stack.size > 1) stack.removeLast()
                out.append(m.value)
                continue
            }
            val parent = if (shift) stack.last() else 0.0
            val mine = BEGIN.find(attrs)?.let { secs(it.groupValues[1]) } ?: parent
            var newAttrs = BEGIN_END.replaceEach(attrs) {
                "${it.groupValues[1]}=\"${fmt(secs(it.groupValues[2]) - parent)}\""
            }
            newAttrs = DUR.replaceEach(newAttrs) { "dur=\"${fmt(secs(it.groupValues[1]))}\"" }
            out.append('<').append(name).append(newAttrs).append(if (selfClose.isNotEmpty()) "/>" else ">")
            if (selfClose.isEmpty()) stack.addLast(mine)
        }
        out.append(text, last, text.length)
        return out.toString()
    }

    private const val APPLE_NS = "http://music.apple.com/lyric-ttml-internal"
    private const val APPLE_ITUNES_NS = "xmlns:itunes=\"$APPLE_NS\""

    private fun formatTimesOnly(input: String): String {
        val out = StringBuilder(input.length + input.length / 8)
        var last = 0
        for (m in TAG.scan(input)) {
            out.append(input, last, m.range.first)
            last = m.range.last + 1
            val (closing, name, attrs, selfClose) = m.destructured
            if (closing.isNotEmpty() || !ANY_TIME.containsMatchIn(attrs)) {
                out.append(m.value)
                continue
            }
            var newAttrs = BEGIN_END.replaceEach(attrs) {
                "${it.groupValues[1]}=\"${fmt(secs(it.groupValues[2]))}\""
            }
            newAttrs = DUR.replaceEach(newAttrs) { "dur=\"${fmt(secs(it.groupValues[1]))}\"" }
            out.append('<').append(name).append(newAttrs).append(if (selfClose.isNotEmpty()) "/>" else ">")
        }
        out.append(input, last, input.length)
        return out.toString()
    }

    /**
     * Passa um TTML do padrão (tempos relativos) para o formato do Apple Music: cada begin/end
     * contado do início da música, em hh:mm:ss.fff, e a marca do Apple no <tt>
     * (xmlns:itunes e itunes:timing). É o formato que o Symfonium entende: ele lê cada begin
     * como tempo absoluto. O Gramophone também lê, porque reconhece a marca do Apple.
     */
    fun toApple(standard: String): String {
        val stack = ArrayDeque<Double>().apply { addLast(0.0) } // início absoluto do elemento de cima
        val out = StringBuilder(standard.length + 128)
        var last = 0
        for (m in TAG.scan(standard)) {
            out.append(standard, last, m.range.first)
            last = m.range.last + 1
            val (closing, name, attrs, selfClose) = m.destructured
            if (closing.isNotEmpty()) {
                if (stack.size > 1) stack.removeLast()
                out.append(m.value)
                continue
            }
            val parent = stack.last()
            val mine = BEGIN.find(attrs)?.let { parent + secs(it.groupValues[1]) } ?: parent
            val newAttrs = BEGIN_END.replaceEach(attrs) { "${it.groupValues[1]}=\"${fmt(parent + secs(it.groupValues[2]))}\"" }
            out.append('<').append(name).append(newAttrs).append(if (selfClose.isNotEmpty()) "/>" else ">")
            if (selfClose.isEmpty()) stack.addLast(mine)
        }
        out.append(standard, last, standard.length)
        var text = out.toString()
        if (!text.contains(APPLE_ITUNES_NS)) {
            val timing = LRC_TIMING.find(text)?.groupValues?.get(1)
                ?: when (TtmlInfo.of(standard).sync) { Sync.WORD -> "Word"; Sync.LINE -> "Line"; Sync.NONE -> "None" }
            TT_OPEN.find(text)?.let { m ->
                text = text.replaceRange(m.range, "<${m.groupValues[1]} $APPLE_ITUNES_NS itunes:timing=\"$timing\"")
            }
        }
        return text
    }

    /**
     * Prepara o TTML diretamente para o formato escolhido ([apple] = Apple Music, caso contrário
     * padrão TTML), evitando converter absoluto → relativo → absoluto quando o destino já é Apple.
     */
    fun prepare(body: ByteArray, apple: Boolean): Result = if (apple) prepareApple(body) else standardize(body)

    /** Prepara um TTML diretamente no formato Apple Music (tempos absolutos em hh:mm:ss.fff). */
    fun prepareApple(body: ByteArray): Result {
        val raw = String(body, Charsets.UTF_8).removePrefix("﻿")
        val before = layout(raw)
        val (text, action) = when (before) {
            Layout.ABSOLUTE -> {
                val hasBadTimes = ANY_TIME.scan(raw).any { !STANDARD_TIME.matches(it.groupValues[1].trim()) }
                var cur = if (hasBadTimes) formatTimesOnly(raw) else raw
                if (!cur.contains(APPLE_ITUNES_NS)) {
                    val timing = LRC_TIMING.find(cur)?.groupValues?.get(1)
                        ?: when (TtmlInfo.of(cur).sync) { Sync.WORD -> "Word"; Sync.LINE -> "Line"; Sync.NONE -> "None" }
                    TT_OPEN.find(cur)?.let { m ->
                        cur = cur.replaceRange(m.range, "<${m.groupValues[1]} $APPLE_ITUNES_NS itunes:timing=\"$timing\"")
                    }
                }
                cur to if (cur == raw) Action.UNCHANGED else Action.FORMAT_ONLY
            }
            Layout.RELATIVE, Layout.SAME, Layout.UNTIMED -> {
                val formatted = if (ANY_TIME.scan(raw).any { !STANDARD_TIME.matches(it.groupValues[1].trim()) }) formatTimesOnly(raw) else raw
                val converted = toApple(formatted)
                converted to if (before == Layout.UNTIMED) Action.FORMAT_ONLY else Action.CONVERTED
            }
            Layout.UNKNOWN -> error("could not tell how the times are counted")
        }
        val data = if (action == Action.UNCHANGED) body else text.toByteArray(Charsets.UTF_8)
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(data))
        return Result(data, before, action)
    }

    /**
     * Verifica o formato e só converte o que precisa:
     * - tempos absolutos: converte para relativos ([Action.CONVERTED]);
     * - já relativos, sem tempo, ou iguais nas duas contagens: só ajusta o formato, se precisar
     *   ([Action.FORMAT_ONLY]), ou não mexe ([Action.UNCHANGED]);
     * - formato desconhecido: lança erro e não devolve nada.
     * No fim, confere se o resultado está no padrão e é um XML válido.
     */
    fun standardize(body: ByteArray): Result {
        val raw = String(body, Charsets.UTF_8).removePrefix("﻿")
        val before = layout(raw)
        val (text, action) = when (before) {
            Layout.ABSOLUTE -> convert(raw, shift = true) to Action.CONVERTED
            Layout.RELATIVE, Layout.SAME, Layout.UNTIMED ->
                if (needsFormat(raw)) convert(raw, shift = false) to Action.FORMAT_ONLY
                else raw to Action.UNCHANGED
            Layout.UNKNOWN -> error("could not tell how the times are counted")
        }
        val after = layout(text)
        check(after == Layout.RELATIVE || after == Layout.SAME || after == Layout.UNTIMED) {
            "times are not standard after converting ($after)"
        }
        check(!needsFormat(text)) { "some times are not hh:mm:ss.fff after converting" }
        val data = if (action == Action.UNCHANGED) body else text.toByteArray(Charsets.UTF_8)
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(data))
        return Result(data, before, action)
    }
}
