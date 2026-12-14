package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/** Como a letra está sincronizada. */
enum class Sync { WORD, LINE, NONE }

/** Palavras censuradas com asteriscos ("n****", "****", "mother*****"). "M*A*S*H" não conta. */
object Censor {
    val TOKEN = Regex("""[A-Za-z']*\*{2,}[A-Za-z']*""")
    private val LRC_WORD_STAMP = Regex("""<[^>]*>""")
    private val LRC_TAG = Regex("""\[[^\]]*\]""")
    fun count(text: String) = TOKEN.scan(text).count()

    /**
     * Palavras censuradas de um .lrc: tira os tempos de palavra sem deixar espaço (um tempo por
     * letra, "<00:40.50>*<00:40.59>*", ainda forma "**") e troca os de linha e as etiquetas por espaço.
     */
    fun countLrc(text: String) = count(text.replace(LRC_WORD_STAMP, "").replace(LRC_TAG, " "))
}

/** O que um .lrc tem: sincronia por palavra, por linha ou nenhuma, e as vozes (v1:, v2:…). */
class LrcInfo(val sync: Sync, val voices: Set<String>, val hasBg: Boolean = false) {
    val voiceScore get() = voices.size + if (hasBg) 1 else 0

    companion object {
        private val WORD = Regex("""<${LyricsText.LRC_T}>|^(?:\s*\[${LyricsText.LRC_T}\])+[^\[\r\n]*[^\s\[\r\n][^\r\n]*\[${LyricsText.LRC_T}\]""", RegexOption.MULTILINE)
        private val LINE = Regex("""^\s*\[${LyricsText.LRC_T}\]""", RegexOption.MULTILINE)
        private val BG = Regex("""^\s*\[bg:""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

        fun of(text: String): LrcInfo {
            val clean = text.removePrefix("\uFEFF")
            val sync = when {
                WORD.containsMatchIn(clean) -> Sync.WORD
                LINE.containsMatchIn(clean) -> Sync.LINE
                else -> Sync.NONE
            }
            return LrcInfo(sync, Lrc.voices(clean), BG.containsMatchIn(clean))
        }
    }
}

/**
 * Letras que o app não consegue ler, para a lista mostrar "Unknown format" em vez de "Plain lyrics"
 * (que é só para letra realmente sem tempo).
 */
object LyricsFormat {
    /** Algo com cara de tempo ([1:23, (1:23, <1:23 ou {1:23), para achar tempos que o LRC não reconhece. */
    private val TIME_LIKE = Regex("""[\[(<\{]\s*\d{1,3}:\d{2}""")

    /** Fechamento do elemento raiz (</tt> ou </tt:tt>): sem ele, o arquivo está cortado ou não é TTML. */
    private val TT_CLOSE = Regex("""</(?:[\w.-]+:)?tt\s*>""")

    fun ttmlUnknown(text: String): Boolean = try {
        val raw = TtmlPrep.prepare(text)
        !TT_CLOSE.containsMatchIn(raw) ||
            !TtmlStandard.allTimesReadable(raw) ||
            TtmlStandard.layout(raw) == TtmlStandard.Layout.UNKNOWN
    } catch (_: Exception) { true }

    fun lrcUnknown(text: String): Boolean = LrcInfo.of(text).sync == Sync.NONE && TIME_LIKE.containsMatchIn(text)
}

/**
 * Decodificação de texto e utilitários/regexes compartilhados pelos leitores e conversores de letras.
 * Não depende do Android.
 */
object LyricsText {

    const val LRC_T = """\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?"""

    val TAG = Regex("""<(/?)([A-Za-z_][\w:.-]*)((?:\s+[^\s=>/]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(/?)>""")
    val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    val CDATA = Regex("""<!\[CDATA\[(.*?)\]\]>""", RegexOption.DOT_MATCHES_ALL)
    val WS = Regex("""\s+""")
    val MARKS = Regex("""\p{M}""")
    val NUM_ENTITY = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")

    val LRC_STAMP = Regex("""\[(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?\]""")
    val LRC_WORD = Regex("""<(\d{1,3}):(\d{2})(?::(\d{2}))?(?:([.:])(\d{1,3}))?>""")
    val LRC_HEADER = Regex("""^\[[A-Za-z#][\w#]*:.*\]$""")
    val LRC_BG = Regex("""^\[bg:\s*(.*)\]$""", RegexOption.IGNORE_CASE)
    val LRC_OFFSET = Regex("""^\s*\[offset\s*:\s*([+-]?\d+)\s*\]\s*$""", RegexOption.IGNORE_CASE)
    val LRC_VOICE = Regex("""^\s*(v\d+|M|F|D)\s*:\s*""")

    /** Mascara comentários e marcadores CDATA preservando exatamente os índices do texto original. */
    fun maskCommentsAndCdata(text: String): String {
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

    /** Milissegundos de um timestamp LRC capturado por [LRC_STAMP] ou [LRC_WORD]. */
    fun parseLrcMs(m: MatchResult): Long {
        val (a, b, c, _, frac) = m.destructured
        val fracMs = { f: String -> if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong() }
        return when {
            c.isNotEmpty() && frac.isNotEmpty() -> (a.toLong() * 3600 + b.toLong() * 60 + c.toLong()) * 1000 + fracMs(frac)
            c.isNotEmpty() -> (a.toLong() * 60 + b.toLong()) * 1000 + fracMs(c)
            else -> (a.toLong() * 60 + b.toLong()) * 1000 + fracMs(frac)
        }
    }

    /** Milissegundos em `hh:mm:ss.fff` (negativo vira zero). */
    fun formatClockMs(ms: Long): String {
        val m = ms.coerceAtLeast(0L)
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", m / 3_600_000, (m / 60_000) % 60, (m / 1000) % 60, m % 1000)
    }

    /** Segundos em `hh:mm:ss.fff` (negativo vira zero). */
    fun formatClockSec(sec: Double): String = formatClockMs(Math.rint(sec * 1000).toLong())

    fun escapeXml(s: String, attr: Boolean = true): String {
        val base = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return if (attr) base.replace("\"", "&quot;") else base
    }

    internal fun lineEnding(text: String): String = when {
        "\r\n" in text -> "\r\n"
        '\r' in text -> "\r"
        else -> "\n"
    }

    internal class Encoding(private val charset: Charset, private val bom: Boolean = false) {
        private fun bytes(text: String) = (if (bom) "\uFEFF$text" else text).toByteArray(charset)

        fun encode(text: String): ByteArray {
            val encoded = bytes(text)
            check(decode(encoded, keepUtf8Bom = true) == text) { "The original character encoding would change the lyrics." }
            return encoded
        }

        fun matches(text: String, original: ByteArray) = bytes(text).contentEquals(original)
    }

    internal class Decoded(val text: String, val encoding: Encoding) {
        /** Rejeita edições se a decodificação perdeu bytes do arquivo original. */
        fun encodingForEdit(original: ByteArray) = encoding.takeIf { it.matches(text, original) }
    }

    fun decode(b: ByteArray, keepUtf8Bom: Boolean = false) = read(b, keepUtf8Bom).text

    internal fun read(b: ByteArray, keepUtf8Bom: Boolean = true): Decoded {
        fun decoded(cs: Charset, skip: Int = 0) =
            Decoded(String(b, skip, b.size - skip, cs), Encoding(cs, skip != 0))
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return decoded(Charsets.UTF_8, if (keepUtf8Bom) 0 else 3)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return decoded(Charsets.UTF_16LE, 2)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return decoded(Charsets.UTF_16BE, 2)
        utf16WithoutBom(b)?.let { cs -> strict(b, cs)?.let { return Decoded(it, Encoding(cs)) } }
        strict(b, Charsets.UTF_8)?.let { return Decoded(it, Encoding(Charsets.UTF_8)) }
        // Não é UTF-8: GBK quando o resultado tem cara de chinês; senão, Windows-1252
        val gbkCharset = runCatching { Charset.forName("GBK") }.getOrNull()
        val gbk = gbkCharset?.let { strict(b, it) }
        if (gbk != null) {
            val nonAscii = gbk.count { it.code > 127 }
            val cjk = gbk.count { it in '\u4E00'..'\u9FFF' || it in '\u3040'..'\u30FF' || it in '\u3000'..'\u303F' || it in '\uFF00'..'\uFFEF' }
            if (nonAscii > 0 && cjk * 10 >= nonAscii * 8) return Decoded(gbk, Encoding(gbkCharset))
        }
        return decoded(runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1))
    }

    private fun strict(b: ByteArray, cs: Charset): String? = try {
        cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) { null }

    /** UTF-16 sem BOM: texto quase todo ASCII tem um byte zero em cada par (no começo = BE, no fim = LE). */
    private fun utf16WithoutBom(b: ByteArray): Charset? {
        if (b.size < 8) return null
        val n = minOf(b.size / 2, 2000)
        var evenZero = 0; var oddZero = 0
        for (i in 0 until n) {
            if (b[2 * i] == 0.toByte()) evenZero++
            if (b[2 * i + 1] == 0.toByte()) oddZero++
        }
        return when {
            oddZero * 10 >= n * 7 && evenZero * 10 < n -> Charsets.UTF_16LE
            evenZero * 10 >= n * 7 && oddZero * 10 < n -> Charsets.UTF_16BE
            else -> null
        }
    }
}
