// Testes das partes do app que não dependem do Android, rodando o próprio código do app no
// computador. Rode com tools/pc-tests/run.sh [--online] [--corpus].
//
// O que NÃO dá para testar aqui (precisa do celular): telas, leitura e gravação de arquivos pelo
// Android (pastas, .part, renomear), procura de músicas (Scanner), serviço de download e leitura
// de título/artista/duração (MediaMetadataRetriever).

import com.google.gson.JsonParser
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.net.*
import com.vidal.ttmldownloader.scan.*
import com.vidal.ttmldownloader.util.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.system.exitProcess

private var pass = 0
private var fail = 0
private val failures = mutableListOf<String>()

private fun section(name: String) = println("\n== $name")

private fun test(name: String, block: () -> Unit) {
    try {
        block(); pass++; println("  ok    $name")
    } catch (e: Throwable) {
        fail++; failures += "$name: ${e.message}"; println("  FALHA $name\n        ${e.message}")
    }
}

private fun eq(actual: Any?, expected: Any?, what: String = "") {
    if (actual != expected) throw AssertionError("$what esperado <$expected>, veio <$actual>")
}

private fun yes(cond: Boolean, what: String) { if (!cond) throw AssertionError(what) }

private fun attr(text: String, tag: String, index: Int, name: String): String =
    Regex("<$tag\\b[^>]*\\b$name=\"([^\"]+)\"").findAll(text).toList()[index].groupValues[1]

// ---------------------------------------------------------------- amostras

/** TTML como o lrc.red manda: tempos absolutos, alguns em m:ss e em segundos soltos. */
private val RAW_WORD = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" lrc:timing="Word" xml:lang="en"><head><metadata><ttm:agent type="person" xml:id="v1"/><ttm:agent type="person" xml:id="v2"/></metadata></head><body dur="3:11.605"><div begin="17.206" end="34.396"><p begin="17.206" end="19.579" ttm:agent="v1"><span begin="17.206" end="17.388">Hello</span> <span begin="17.388" end="18.000">world</span></p><p begin="20.000" end="22.000" ttm:agent="v2"><span begin="20.000" end="20.500">Shit,</span> <span begin="20.500" end="21.000">n****</span> <span begin="21.000" end="22.000">please</span><span ttm:role="x-bg"><span begin="21.500" end="22.000">(yeah)</span></span></p></div><div begin="1:05.000" end="1:10.000"><p begin="1:05.000" end="1:10.000" ttm:agent="v1"><span begin="1:05.000" end="1:06.000">Last</span> <span begin="1:06.000" end="1:10.000">line</span></p></div></body></tt>"""

private val RAW_LINE = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" lrc:timing="Line" xml:lang="en"><head><metadata><ttm:agent type="person" xml:id="v1"/></metadata></head><body dur="2:00.000"><div begin="10.000" end="30.000"><p begin="10.000" end="15.000" ttm:agent="v1">Take a look in the pool</p><p begin="16.000" end="20.000" ttm:agent="v1">In the dark depths</p><p begin="21.000" end="30.000" ttm:agent="v1">Can't you see them</p></div></body></tt>"""

private val RAW_NONE = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" lrc:timing="None" xml:lang="en"><head><metadata/></head><body dur="2:00.000"><div><p>Only text</p><p>No timing here</p></div></body></tt>"""

/** Lyricsfile do LRCLIB (YAML), com as mesmas linhas do RAW_LINE e tempos que batem com ele. */
private fun lyricsfile(offsetMs: Long = 0) = """version: '1.0'
metadata:
  title: Test
  artist: Tester
lines:
- text: Take a look in the pool
  start_ms: ${10000 + offsetMs}
  end_ms: ${15000 + offsetMs}
  words:
  - text: 'Take '
    start_ms: ${10000 + offsetMs}
  - text: 'a '
    start_ms: ${10600 + offsetMs}
  - text: 'look '
    start_ms: ${11000 + offsetMs}
  - text: 'in '
    start_ms: ${12000 + offsetMs}
  - text: 'the '
    start_ms: ${12500 + offsetMs}
  - text: pool
    start_ms: ${13000 + offsetMs}
- text: In the dark depths
  start_ms: ${16000 + offsetMs}
  end_ms: ${20000 + offsetMs}
  words:
  - text: 'In '
    start_ms: ${16000 + offsetMs}
  - text: 'the '
    start_ms: ${16500 + offsetMs}
  - text: 'dark '
    start_ms: ${17000 + offsetMs}
  - text: depths
    start_ms: ${18000 + offsetMs}
- text: Can't you see them
  start_ms: ${21000 + offsetMs}
  end_ms: ${30000 + offsetMs}
  words:
  - text: 'Can''t '
    start_ms: ${21000 + offsetMs}
  - text: 'you '
    start_ms: ${22000 + offsetMs}
  - text: 'see '
    start_ms: ${23000 + offsetMs}
  - text: them
    start_ms: ${24000 + offsetMs}
"""

private const val LINE_LRC = "[00:10.000]Take a look in the pool\n[00:16.000]In the dark depths\n[00:21.000]Can't you see them\n"
private const val WORD_LRC = "[00:42.207]<00:42.207>When <00:42.387>this <00:42.607>began<00:43.276>\n[00:43.486]<00:43.486>I <00:43.696>had<00:44.046>\n"
private const val VOICE_LRC = "[00:14.420]v1:<00:14.420>Mum <00:14.674>bought<00:15.262>\n[00:20.463]v2:<00:20.463>You <00:20.738>wore<00:21.300>\n"

private fun std(raw: String) = String(TtmlStandard.standardize(raw.toByteArray()).data)

private fun lyrics(text: String, synced: Boolean, file: String? = null, word: Boolean = false, plain: String? = null) =
    Lrclib.Lyrics(text, synced, 1, plain, file, word)

// ---------------------------------------------------------------- testes

private fun testConverter() {
    section("Conversor de TTML (TtmlStandard)")
    test("tempos em m:ss e em segundos soltos viram segundos") {
        // Compara em milissegundos: é a precisão com que o app grava os tempos
        fun ms(v: String) = Math.round(TtmlStandard.secs(v) * 1000)
        eq(ms("2:59.467"), 179467L); eq(ms("5.493"), 5493L); eq(ms("00:01:02.500"), 62500L); eq(ms("12.5s"), 12500L); eq(ms("1500ms"), 1500L)
    }
    test("formato hh:mm:ss.fff, com tempo negativo virando zero") {
        eq(TtmlStandard.fmt(3723.5), "01:02:03.500"); eq(TtmlStandard.fmt(-1.0), "00:00:00.000"); eq(TtmlStandard.fmt(0.0005), "00:00:00.000")
    }
    test("o TTML cru do lrc.red é reconhecido como tempos absolutos") {
        eq(TtmlStandard.layout(RAW_WORD), TtmlStandard.Layout.ABSOLUTE)
    }
    val s = std(RAW_WORD)
    test("converte para o padrão: cada tempo conta a partir do elemento de cima") {
        eq(TtmlStandard.standardize(RAW_WORD.toByteArray()).action, TtmlStandard.Action.CONVERTED)
        eq(attr(s, "body", 0, "dur"), "00:03:11.605", "dur do body")
        eq(attr(s, "div", 0, "begin"), "00:00:17.206", "1ª estrofe")
        eq(attr(s, "p", 0, "begin"), "00:00:00.000", "1ª linha")
        eq(attr(s, "p", 0, "end"), "00:00:02.373", "fim da 1ª linha")
        eq(attr(s, "span", 1, "begin"), "00:00:00.182", "2ª palavra")
        eq(attr(s, "p", 1, "begin"), "00:00:02.794", "2ª linha")
        eq(attr(s, "div", 1, "begin"), "00:01:05.000", "2ª estrofe")
        eq(TtmlStandard.layout(s), TtmlStandard.Layout.RELATIVE)
    }
    test("um arquivo já no padrão não é convertido de novo") {
        val r = TtmlStandard.standardize(s.toByteArray())
        eq(r.action, TtmlStandard.Action.UNCHANGED); eq(String(r.data), s)
    }
    test("tempos já relativos mas em segundos (12.5s): só o formato muda") {
        val secsFmt = s.replace(Regex("""\b(begin|end|dur)="([^"]+)"""")) { "${it.groupValues[1]}=\"${"%.3f".format(java.util.Locale.ROOT, TtmlStandard.secs(it.groupValues[2]))}s\"" }
        val r = TtmlStandard.standardize(secsFmt.toByteArray())
        eq(r.action, TtmlStandard.Action.FORMAT_ONLY); eq(String(r.data), s)
    }
    test("formato Apple: tempos absolutos, marca do Apple e volta igual ao padrão") {
        val a = TtmlStandard.toApple(s)
        yes(a.contains("xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\""), "falta a marca do Apple")
        yes(a.contains("itunes:timing=\"Word\""), "falta itunes:timing")
        eq(attr(a, "p", 1, "begin"), "00:00:20.000", "2ª linha em tempo absoluto")
        eq(attr(a, "span", 4, "begin"), "00:00:21.000", "palavra em tempo absoluto")
        eq(TtmlStandard.layout(a), TtmlStandard.Layout.ABSOLUTE)
        eq(std(a), s, "Apple -> padrão")
    }
    test("letra sem tempo é reconhecida e não muda") {
        eq(TtmlStandard.layout(RAW_NONE), TtmlStandard.Layout.UNTIMED)
        eq(TtmlStandard.standardize(RAW_NONE.toByteArray()).action, TtmlStandard.Action.FORMAT_ONLY) // o dur="2:00.000" vira 00:02:00.000
    }
    test("aceita arquivo com BOM no começo") {
        eq(std("﻿" + RAW_WORD), s)
    }
    test("XML quebrado é recusado (não grava)") {
        yes(runCatching { TtmlStandard.standardize(RAW_WORD.dropLast(8).toByteArray()) }.isFailure, "devia lançar erro")
    }
    test("Apple com div antes do 1º p (ambíguo abs/rel) e itunes:key/songPart converte sem UNKNOWN") {
        val apple = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Line"><head><metadata><iTunesMetadata><translations><translation xml:lang="pt"><text for="L1">Oi</text></translation></translations></iTunesMetadata></metadata></head><body><div begin="5s" end="30s" itunes:songPart="Verse"><p begin="12s" end="15s" itunes:key="L1">Hello</p></div></body></tt>"""
        val out = std(apple)
        yes(!out.contains("xmlns:itunes") && !out.contains("itunes:"), "sem prefixo itunes solto")
        yes(out.contains("key=\"L1\""), "preservou key para tradução")
        eq(TtmlStandard.layout(out), TtmlStandard.Layout.RELATIVE)
        val parsed = LyricsTimeline.parseText("a.ttml", out)
        eq(parsed.first().startMs, 12000L)
        eq(parsed.first().translation, "Oi")
    }
    test("Apple com iTunesMetadata xmlns: padroniza sem erro ABSOLUTE e prepareApple preserva atributos") {
        val zarzApple = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word"><head><metadata><ttm:agent type="person" xml:id="v1"/><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal" leadingSilence="0"><translations><translation xml:lang="pt"><text for="L1">Oi</text></translation></translations><songwriters><songwriter>Sample Writer</songwriter></songwriters></iTunesMetadata></metadata></head><body><div begin="00:00:05.000" end="00:00:20.000" itunes:songPart="Verse"><p begin="00:00:05.000" end="00:00:08.000" ttm:agent="v1" itunes:key="L1"><span begin="00:00:05.000" end="00:00:06.500">Hello</span> <span begin="00:00:06.500" end="00:00:08.000">world</span></p></div></body></tt>"""
        val standardOut = std(zarzApple)
        eq(TtmlStandard.layout(standardOut), TtmlStandard.Layout.RELATIVE)
        yes(!standardOut.contains("music.apple.com/lyric-ttml-internal"), "remove xmlns também do iTunesMetadata")
        yes(standardOut.contains("<songwriters><songwriter>Sample Writer</songwriter></songwriters>"), "preserva songwriters")

        val appleRes = TtmlStandard.prepareApple(zarzApple.toByteArray())
        eq(appleRes.action, TtmlStandard.Action.UNCHANGED)
        val appleText = String(appleRes.data)
        yes(appleText.contains("itunes:songPart=\"Verse\""), "prepareApple preserva itunes:songPart")
        yes(appleText.contains("itunes:key=\"L1\""), "prepareApple preserva itunes:key")
        eq(TtmlStandard.layout(appleText), TtmlStandard.Layout.ABSOLUTE)

        val appleInfo = TtmlInfo.of(appleText)
        eq(appleInfo.sync, Sync.WORD)
        eq(appleInfo.lineStarts.first(), "Hello world" to 5.0)

        val merged = LyricsMerge.merge(
            appleText,
            true,
            "old.lrc",
            "[00:05.00]Hello world\n[bg: (yeah)]\n",
        )
        yes(merged.text.contains("begin=\"00:00:05.000\" end=\"00:00:08.000\">(yeah)<"), "LyricsMerge grava bgSpan absoluto")
    }
}

private fun testInfo() {
    section("Análise de letras (TtmlInfo, LrcInfo, Censor)")
    val w = TtmlInfo.of(std(RAW_WORD))
    test("TTML por palavra: vozes, backing vocals, asteriscos e início das linhas") {
        eq(w.sync, Sync.WORD); eq(w.voices, setOf("v1", "v2")); eq(w.hasBg, true); eq(w.censored, 1); eq(w.lines, 3)
        eq(w.lineStarts.first(), "Hello world" to 17.206); eq(w.lineStarts.last().second, 65.0)
        eq(w.voiceScore, 3)
    }
    test("TTML por linha e sem tempo") {
        eq(TtmlInfo.of(std(RAW_LINE)).sync, Sync.LINE)
        eq(TtmlInfo.of(std(RAW_NONE)).sync, Sync.NONE)
    }
    test(".lrc por palavra, por linha, sem tempo e com vozes") {
        eq(LrcInfo.of(WORD_LRC).sync, Sync.WORD); eq(LrcInfo.of(LINE_LRC).sync, Sync.LINE)
        eq(LrcInfo.of("Only text\nNo timing").sync, Sync.NONE); eq(LrcInfo.of(VOICE_LRC).voices, setOf("v1", "v2"))
    }
    test("conta palavras censuradas, sem contar M*A*S*H") {
        eq(Censor.count("n**** f*** mother***** M*A*S*H ****"), 4)
    }
}

private fun testUncensor() {
    section("Troca de asteriscos (Uncensor)")
    val s = std(RAW_WORD)
    test("troca n**** pela palavra do LRCLIB quando o contexto bate") {
        val r = Uncensor.apply(s, "Hello world\nShit, nigga please (yeah)\nLast line")
        eq(r.replaced, 1); eq(r.pairs, listOf("n****" to "nigga")); yes(r.text.contains(">nigga<"), "palavra não entrou no TTML")
        eq(TtmlStandard.layout(r.text), TtmlStandard.Layout.RELATIVE, "os tempos não podem mudar")
    }
    test("não troca quando o LRCLIB também está censurado") {
        eq(Uncensor.apply(s, "Hello world\nShit, n**** please (yeah)\nLast line").replaced, 0)
    }
    test("não troca quando a letra do LRCLIB é diferente demais") {
        eq(Uncensor.apply(s, "Completely different song lyrics here").replaced, 0)
    }
    test("não troca por uma palavra que não combina com as letras visíveis") {
        val t = s.replace(">n****<", ">b****<")
        eq(Uncensor.apply(t, "Hello world\nShit, nigga please (yeah)\nLast line").replaced, 0)
    }
    test("funciona em letra só por linha (texto direto no <p>)") {
        val line = std(RAW_LINE).replace("In the dark depths", "In the f***ing dark")
        val r = Uncensor.apply(line, "Take a look in the pool\nIn the fucking dark\nCan't you see them")
        eq(r.pairs, listOf("f***ing" to "fucking"))
    }
    test("ignora palavras comuns de outro tamanho (passes/helloo/titles) e lê <p> com <br/> e tradução") {
        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="1s" end="3s">In the p***<br/>f***ing h****<span ttm:role="x-translation"><span>Extra</span></span></p><p begin="3s" end="5s">Open the t****</p></div></body></tt>"""
        val r = Uncensor.apply(ttml, "In the passes fucking helloo Open the titles")
        eq(r.pairs, listOf("f***ing" to "fucking"))
    }
    test("TTML aceita palavra fora da lista com o tamanho e as letras da censurada") {
        val ttml = std(RAW_LINE).replace("In the dark depths", "In the l*** depths")
        eq(Uncensor.apply(ttml, "Take a look in the pool\nIn the lean depths\nCan't you see them").pairs, listOf("l***" to "lean"))
    }
    test("censura sem letras visíveis: só palavrão, a não ser que a fonte já tenha trocado outra") {
        val base = std(RAW_LINE).replace("In the dark depths", "In the **** depths")
        eq(Uncensor.apply(base, "Take a look in the pool\nIn the lean depths\nCan't you see them").replaced, 0)
        val two = base.replace("Take a look in the pool", "Take a f***ing look in the pool")
        eq(Uncensor.apply(two, "Take a fucking look in the pool\nIn the lean depths\nCan't you see them").pairs,
            listOf("f***ing" to "fucking", "****" to "lean"))
    }
    test("palavra comum nunca entra no lugar de uma censura (that)") {
        val ttml = std(RAW_LINE).replace("In the dark depths", "In the **** **** depths")
        eq(Uncensor.apply(ttml, "Take a look in the pool\nIn the fuck that depths\nCan't you see them").pairs, listOf("****" to "fuck"))
    }
    test("TTML recusa substituto de versão clean do mesmo tamanho (darn)") {
        val ttml = std(RAW_LINE).replace("In the dark depths", "In the d**n depths")
        eq(Uncensor.apply(ttml, "Take a look in the pool\nIn the darn depths\nCan't you see them").replaced, 0)
    }
    test("pontuação solta não conta no alinhamento") {
        val ttml = std(RAW_LINE).replace("In the dark depths", "In the — f***ing — depths")
        val r = Uncensor.apply(ttml, "Take a look in the pool — —\nIn the fucking depths ...\nCan't you see them")
        eq(r.pairs, listOf("f***ing" to "fucking"))
        eq(r.similarity, 1.0)
    }
}

private fun testUncensorLrc() {
    section("Troca de asteriscos em .lrc (UncensorLrc)")
    val src = "Paper boats are drifting\nWhat the fuck is this\nShit, the river runs\nAll the way home"
    test("LRC por linha: troca a palavra e mantém os tempos e as etiquetas") {
        val lrc = "[ar:Nobody]\n[00:01.00]Paper boats are drifting\n[00:04.00]What the f*** is this\n[00:07.00]S***, the river runs\n[00:10.00]All the way home\n"
        val r = UncensorLrc.applyLrc(lrc, src)
        eq(r.censored, 2); eq(r.replaced, 2)
        eq(r.text, lrc.replace("f***", "fuck").replace("S***", "Shit"))
    }
    test("LRC por palavra: troca entre os tempos <mm:ss.xx>") {
        val lrc = "[00:01.00]<00:01.00>Paper <00:01.50>boats <00:02.00>are <00:02.50>drifting\n[00:04.00]<00:04.00>What <00:04.40>the <00:04.80>f*** <00:05.20>is <00:05.60>this\n"
        val r = UncensorLrc.applyLrc(lrc, src)
        eq(r.replaced, 1); eq(r.text, lrc.replace("f***", "fuck"))
        eq(LrcInfo.of(r.text).sync, Sync.WORD, "continua por palavra")
    }
    test("LRC com voz (v2:), fundo ([bg:]) e tradução no mesmo tempo") {
        val lrc = "[00:01.00]v1: Paper boats are drifting\n[bg: (drifting)]\n[00:01.00]Barcos de papel\n[00:04.00]v2: What the f*** is this\n"
        val r = UncensorLrc.applyLrc(lrc, "Paper boats are drifting (drifting) What the fuck is this")
        eq(r.replaced, 1); eq(r.text, lrc.replace("f***", "fuck"))
    }
    test("palavra censurada partida por um tempo: a palavra fica num tempo só") {
        val lrc = "[00:04.00]<00:04.00>What <00:04.40>the <00:04.80>f*<00:05.00>** <00:05.20>is <00:05.60>this\n"
        val r = UncensorLrc.applyLrc(lrc, src)
        eq(r.replaced, 1); eq(r.text, lrc.replace("f*<00:05.00>**", "fuck"))
    }
    test("um tempo por letra (<t>*<t>*): detecta e põe a palavra no tempo do primeiro asterisco") {
        val lrc = "[00:01.00]<00:01.00>Paper <00:01.50>boats <00:02.00>are <00:02.50>drifting\n" +
            "[00:04.00]<00:04.00>What <00:04.40>the <00:04.80>*<00:04.90>*<00:05.00>*<00:05.10>* <00:05.20>is <00:05.60>this\n" +
            "[00:07.00]<00:07.00>Mother<00:07.30>*<00:07.40>*<00:07.50>*<00:07.60>*<00:07.70>, <00:08.00>the <00:08.20>river <00:08.50>runs\n" +
            "[00:10.00]<00:10.00>All <00:10.30>the <00:10.60>way <00:10.90>home\n"
        eq(Censor.count(lrc), 0, "o texto bruto não tem ** seguidos")
        eq(Censor.countLrc(lrc), 2, "countLrc vê as duas")
        val r = UncensorLrc.applyLrc(lrc, "Paper boats are drifting\nWhat the fuck is this\nMotherfucker, the river runs\nAll the way home")
        eq(r.replaced, 2)
        yes(r.text.contains("<00:04.80>fuck <00:05.20>is"), "um tempo só, do primeiro asterisco")
        yes(r.text.contains("<00:07.00>Mother<00:07.30>fucker<00:07.70>, "), "Mother e a vírgula ficam com os tempos deles; palavrão de outro tamanho entra")
        eq(LrcInfo.of(r.text).sync, Sync.WORD, "continua por palavra")
        eq(Censor.countLrc(r.text), 0)
    }
    val base = "[00:01.00]Paper boats are drifting\n[00:04.00]Hold the ***** tight tonight\n[00:07.00]All the way home\n"
    test("palavra fora da lista de palavrões entra quando tem o mesmo tamanho e a fonte é confiável") {
        // Sozinha, uma censura sem letras visíveis só aceita palavrão
        eq(UncensorLrc.applyLrc(base, "Paper boats are drifting\nHold the balls tight tonight\nAll the way home").replaced, 0)
        val lrc = base + "[00:10.00]What the f***ing night\n"
        val r = UncensorLrc.applyLrc(lrc, "Paper boats are drifting\nHold the balls tight tonight\nAll the way home\nWhat the fucking night")
        eq(r.pairs, listOf("f***ing" to "fucking", "*****" to "balls"))
    }
    test("versão clean (outra palavra no lugar do palavrão) é descartada inteira") {
        val lrc = base + "[00:10.00]What the f***ing night\n"
        val r = UncensorLrc.applyLrc(lrc, "Paper boats are drifting\nHold the balls tight tonight\nAll the way home\nWhat the freaking night")
        yes(r.cleanSource, "fonte clean"); eq(r.replaced, 0, "nem a palavra que encaixava entra"); eq(r.text, lrc)
    }
    test("palavrão de outro tamanho entra (censura que não preserva o tamanho)") {
        val lrc = "[00:01.00]Paper boats are drifting\n[00:04.00]My n**** said go home\n[00:07.00]Hold the ***** tight tonight\n"
        val r = UncensorLrc.applyLrc(lrc, "Paper boats are drifting\nMy niggas said go home\nHold the balls tight tonight")
        yes(!r.cleanSource, "não é clean"); eq(r.pairs, listOf("n****" to "niggas", "*****" to "balls"))
    }
    test("palavra comum de outro tamanho não entra e marca a fonte como clean") {
        val lrc = "[00:01.00]Paper boats are drifting\n[00:04.00]Hold the ***** tight tonight\n"
        val r = UncensorLrc.applyLrc(lrc, "Paper boats are drifting\nHold the rope tight tonight")
        yes(r.cleanSource, "fonte clean"); eq(r.replaced, 0)
    }
    test("trecho curto: a censurada recebe também a palavra que faltava") {
        val lrc = "[00:01.00]Paper boats are drifting\n[00:04.00]<00:04.00>What <00:04.40>the <00:04.80>**** <00:05.20>you <00:05.60>doing\n[00:07.00]All the way home\n"
        val r = UncensorLrc.applyLrc(lrc, "Paper boats are drifting\nWhat the fuck are you doing\nAll the way home")
        eq(r.replaced, 1); eq(r.text, lrc.replace("<00:04.80>****", "<00:04.80>fuck are"))
    }
    test("alinhamento (opcodes) acha a maior sequência comum, como a conta de referência") {
        val rnd = java.util.Random(7)
        repeat(300) {
            val a = List(rnd.nextInt(30)) { listOf("a", "the", "boat", "river", "\u0000")[rnd.nextInt(5)] }
            val b = List(rnd.nextInt(30)) { listOf("a", "the", "boat", "river", "home")[rnd.nextInt(5)] }
            val dp = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices.reversed()) for (j in b.indices.reversed())
                dp[i][j] = if (a[i] == b[j] && a[i] != "\u0000") dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            val ops = Uncensor.opcodes(a, b)
            val same = ops.filter { it[0] == 0 }.sumOf { it[2] - it[1] }
            if (same != dp[0][0]) throw AssertionError("esperado ${dp[0][0]} iguais, veio $same em a=$a b=$b")
        }
    }
    test("palavras iguais antes da censurada não entram no bloco de troca") {
        val lrc = "[00:01.00]and a boat I'd rather **** a river\n[00:04.00]a boat and a river and a boat\n"
        val r = UncensorLrc.applyLrc(lrc, "and a boat I'd rather fuck a river\na boat and a river and a boat")
        eq(r.pairs, listOf("****" to "fuck"))
    }
    test("TTML recusa palavra fora da lista com outro tamanho") {
        val ttml = std(RAW_LINE).replace("In the dark depths", "In the ****** depths")
        eq(Uncensor.apply(ttml, "Take a look in the pool\nIn the balls depths\nCan't you see them").replaced, 0)
    }
    test("não troca quando a outra letra também está censurada ou é diferente") {
        val lrc = "[00:04.00]What the f*** is this\n"
        eq(UncensorLrc.applyLrc(lrc, "What the f*** is this").replaced, 0)
        eq(UncensorLrc.applyLrc(lrc, "Completely different words here").replaced, 0)
    }
    test("marca Words fixed: pill Uncensored, sem by app nem lápis") {
        val l = AppMark.markWordsFixedLrc("[00:04.00]What the fuck is this\n")
        yes(AppMark.wordsFixedLrc(l) && !AppMark.inLrc(l) && !AppMark.editedLrc(l), "LRC")
        eq(LrcInfo.of(l).sync, Sync.LINE, "a etiqueta não muda a leitura")
        val t = AppMark.markWordsFixedTtml(AppMark.markTtml(std(RAW_LINE)))
        yes(AppMark.wordsFixedTtml(t) && AppMark.inTtml(t) && !AppMark.editedTtml(t), "TTML baixado e corrigido")
        yes(!AppMark.wordsFixedTtml(AppMark.markTtml(std(RAW_LINE))), "sem a marca")
    }
}

private fun testWordLrc() {
    section("Sincronia por palavra do LRCLIB (WordLrc)")
    val lines = WordLrc.parse(lyricsfile())
    test("lê o Lyricsfile: linhas, palavras e aspas ''") {
        yes(lines != null, "não leu"); eq(lines!!.size, 3); eq(lines.sumOf { it.words.size }, 14)
        eq(lines[2].words[0].text, "Can't ", "aspas simples dobradas")
    }
    test("escreve .lrc por palavra no formato dos .lrc antigos") {
        val lrc = WordLrc.toLrc(lines!!, "Test", "Tester")
        yes(lrc.startsWith("[ti:Test]\n[ar:Tester]\n[by:LRCLIB]\n"), "cabeçalho")
        yes(lrc.contains("[00:10.000]<00:10.000>Take <00:10.600>a <00:11.000>look "), "linha 1: $lrc")
        yes(lrc.contains("them<00:30.000>\n"), "fim da linha com o tempo final")
        eq(LrcInfo.of(lrc).sync, Sync.WORD)
    }
    test("aceita quando os tempos batem com a referência") {
        yes(WordLrc.agrees(lines!!, WordLrc.lrcLineStarts(LINE_LRC)), "devia aceitar")
    }
    test("recusa quando os tempos estão 13 s fora (outra versão da música)") {
        yes(!WordLrc.agrees(WordLrc.parse(lyricsfile(13000))!!, WordLrc.lrcLineStarts(LINE_LRC)), "devia recusar")
    }
    test("YAML quebrado ou sem palavras não é aceito") {
        eq(WordLrc.parse("version: '1.0'\nlines:\n- text: Só a linha\n  start_ms: 1000\n"), null)
        eq(WordLrc.parse("isso não é yaml"), null)
    }
    test("start_ms decimal no YAML e múltiplos tempos / horas em lrcLineStarts") {
        val decYaml = lyricsfile().replace("start_ms: 10000", "start_ms: 10000.0")
        val parsed = WordLrc.parse(decYaml)
        yes(parsed != null && parsed[0].startMs == 10000L, "aceita start_ms decimal")
        val multi = WordLrc.lrcLineStarts("[00:10.00][01:02:03.50]Sample chorus\n[00:05.00]Opening line\n")
        eq(multi.map { it.first }, listOf("Opening line", "Sample chorus", "Sample chorus"))
        eq(Math.round(multi[2].second * 1000), 3723500L, "tempo com horas")
    }
}

private fun flac(isrcKey: String, isrc: String): ByteArray {
    val out = ByteArrayOutputStream()
    fun le(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    out.write("fLaC".toByteArray())
    out.write(byteArrayOf(0, 0, 0, 34)); out.write(ByteArray(34)) // STREAMINFO
    val vendor = "test".toByteArray(); val c1 = "TITLE=Song".toByteArray(); val c2 = "$isrcKey=$isrc".toByteArray()
    val block = ByteArrayOutputStream().apply {
        write(le(vendor.size)); write(vendor); write(le(2)); write(le(c1.size)); write(c1); write(le(c2.size)); write(c2)
    }.toByteArray()
    out.write(byteArrayOf((0x80 or 4).toByte(), (block.size shr 16).toByte(), (block.size shr 8).toByte(), block.size.toByte()))
    out.write(block); out.write(ByteArray(64))
    return out.toByteArray()
}

private fun id3(ver: Int, enc: Int, isrc: String, frameId: String = "TSRC"): ByteArray {
    val text = when (enc) { 1 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + isrc.toByteArray(Charsets.UTF_16LE); 3 -> isrc.toByteArray(Charsets.UTF_8); else -> isrc.toByteArray(Charsets.ISO_8859_1) }
    val body = byteArrayOf(enc.toByte()) + text
    fun syncsafe(n: Int) = byteArrayOf(((n shr 21) and 0x7F).toByte(), ((n shr 14) and 0x7F).toByte(), ((n shr 7) and 0x7F).toByte(), (n and 0x7F).toByte())
    fun be(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    val frame = frameId.toByteArray() + (if (ver >= 4) syncsafe(body.size) else be(body.size)) + byteArrayOf(0, 0) + body
    val tag = frame + ByteArray(32)
    return "ID3".toByteArray() + byteArrayOf(ver.toByte(), 0, 0) + syncsafe(tag.size) + tag + ByteArray(128)
}

private fun testTags() {
    section("Leitura do ISRC (Tags)")
    fun read(name: String, bytes: ByteArray) = Tags.isrc(name, ByteArrayInputStream(bytes))
    test("FLAC com ISRC") { eq(read("a.flac", flac("ISRC", "USUM71700626")), "USUM71700626") }
    test("FLAC com a chave em minúsculas e o valor com espaço e minúsculas") { eq(read("a.flac", flac("isrc", " usum71700626 ")), "USUM71700626") }
    test("FLAC com ISRC inválido é ignorado") { eq(read("a.flac", flac("ISRC", "NOTANISRC")), null) }
    test("MP3 com ID3v2.3 (TSRC, Latin-1)") { eq(read("a.mp3", id3(3, 0, "GBAHS1600463")), "GBAHS1600463") }
    test("MP3 com ID3v2.4 (TSRC, UTF-8)") { eq(read("a.mp3", id3(4, 3, "GBAHS1600463")), "GBAHS1600463") }
    test("MP3 com ID3v2.3 em UTF-16") { eq(read("a.mp3", id3(3, 1, "GBAHS1600463")), "GBAHS1600463") }
    test("MP3 sem tag ID3 dá null (vai para o LRCLIB)") { eq(read("a.mp3", ByteArray(256)), null) }
    test("outros formatos (.wav) dão null") { eq(read("a.wav", flac("ISRC", "USUM71700626")), null) }
    test("Opus com OpusTags numa página") { eq(read("a.opus", ogg("OpusTags".toByteArray(), "USUM71700626", 0)), "USUM71700626") }
    test("Opus com OpusTags em várias páginas (foto grande antes do ISRC)") { eq(read("a.opus", ogg("OpusTags".toByteArray(), "USUM71700626", 200_000)), "USUM71700626") }
    test("Ogg Vorbis (pacote 0x03 vorbis)") { eq(read("a.ogg", ogg(byteArrayOf(3) + "vorbis".toByteArray(), "USUM71700626", 0)), "USUM71700626") }
    test("Opus sem ISRC e arquivo que não é Ogg dão null") {
        eq(read("a.opus", ogg("OpusTags".toByteArray(), null, 0)), null)
        eq(read("a.opus", ByteArray(100)), null)
    }
    test("MP3 com ID3v2.2 (TRC)") { eq(read("a.mp3", id3v22("GBAHS1600463")), "GBAHS1600463") }
    test("MP3 com tag APEv2 no fim (com e sem ID3v1 depois)") {
        val bytes = ByteArray(300) + ape("ISRC", "USUM71700626")
        eq(Tags.isrc("a.mp3", ByteArrayInputStream(bytes)) { n -> bytes.copyOfRange(maxOf(0, bytes.size - n), bytes.size) }, "USUM71700626")
        val v1 = bytes + ("TAG".toByteArray() + ByteArray(125))
        eq(Tags.isrc("a.mp3", ByteArrayInputStream(v1)) { n -> v1.copyOfRange(maxOf(0, v1.size - n), v1.size) }, "USUM71700626")
        eq(Tags.isrc("a.mp3", ByteArrayInputStream(bytes)), null, "sem leitor do fim")
    }
    test("M4A com ----:com.apple.iTunes:ISRC (moov depois do mdat)") { eq(read("a.m4a", m4a(freeform = "USUM71700626")), "USUM71700626") }
    test("M4A só com xid ") { eq(read("a.m4a", m4a(xid = "UMG:isrc:USUM71700626")), "USUM71700626") }
    test("M4A sem ISRC dá null") { eq(read("a.m4a", m4a()), null) }
}

/**
 * Ogg montado no teste: página 1 com o cabeçalho (OpusHead), depois o pacote de comentários
 * ([magic] + Vorbis comment) dividido em páginas de até 255 segmentos, e uma página de áudio.
 * [picture]: tamanho de um comentário METADATA_BLOCK_PICTURE falso antes do ISRC.
 */
private fun ogg(magic: ByteArray, isrc: String?, picture: Int): ByteArray {
    val out = ByteArrayOutputStream()
    var seq = 0
    fun page(segments: List<Int>, body: ByteArray, type: Int) {
        out.write("OggS".toByteArray()); out.write(0); out.write(type)
        out.write(ByteArray(8)); out.write(le32b(1234)); out.write(le32b(seq++)); out.write(ByteArray(4))
        out.write(segments.size); segments.forEach { out.write(it) }; out.write(body)
    }
    /** Divide um pacote em segmentos (255 + resto) e em páginas de até 255 segmentos. */
    fun packet(data: ByteArray, firstType: Int) {
        val segs = mutableListOf<Int>(); var left = data.size
        while (left >= 255) { segs += 255; left -= 255 }; segs += left
        var pos = 0; var first = true
        for (chunk in segs.chunked(255)) {
            val len = chunk.sum()
            page(chunk, data.copyOfRange(pos, pos + len), if (first) firstType else 1)
            pos += len; first = false
        }
    }
    packet("OpusHead".toByteArray() + ByteArray(11), 2)
    val list = mutableListOf("TITLE=Song".toByteArray())
    if (picture > 0) list += "METADATA_BLOCK_PICTURE=".toByteArray() + ByteArray(picture) { 'A'.code.toByte() }
    if (isrc != null) list += "ISRC=$isrc".toByteArray()
    val vendor = "test".toByteArray()
    var tags = magic + le32b(vendor.size) + vendor + le32b(list.size)
    for (c in list) tags += le32b(c.size) + c
    packet(tags, 0)
    packet(ByteArray(300), 0)
    return out.toByteArray()
}

private fun id3v22(isrc: String): ByteArray {
    val body = byteArrayOf(0) + isrc.toByteArray(Charsets.ISO_8859_1)
    val frame = "TRC".toByteArray() + byteArrayOf((body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte()) + body
    val tag = frame + ByteArray(16)
    fun syncsafe(n: Int) = byteArrayOf(((n shr 21) and 0x7F).toByte(), ((n shr 14) and 0x7F).toByte(), ((n shr 7) and 0x7F).toByte(), (n and 0x7F).toByte())
    return "ID3".toByteArray() + byteArrayOf(2, 0, 0) + syncsafe(tag.size) + tag + ByteArray(64)
}

private fun le32b(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
private fun be32b(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

private fun ape(key: String, value: String): ByteArray {
    fun item(k: String, v: String) = le32b(v.toByteArray().size) + le32b(0) + k.toByteArray() + byteArrayOf(0) + v.toByteArray()
    val items = item("Title", "Song") + item(key, value)
    val size = items.size + 32
    val footer = "APETAGEX".toByteArray() + le32b(2000) + le32b(size) + le32b(2) + le32b(0) + ByteArray(8)
    return items + footer
}

private fun atom(type: String, body: ByteArray) = be32b(body.size + 8) + type.toByteArray(Charsets.ISO_8859_1) + body

private fun m4a(freeform: String? = null, xid: String? = null): ByteArray {
    fun data(v: String) = atom("data", be32b(1) + be32b(0) + v.toByteArray())
    var items = atom("aART", data("Artist"))
    if (freeform != null) items += atom("----", atom("mean", ByteArray(4) + "com.apple.iTunes".toByteArray()) + atom("name", ByteArray(4) + "ISRC".toByteArray()) + data(freeform))
    if (xid != null) items += atom("xid ", data(xid))
    val meta = atom("meta", ByteArray(4) + atom("hdlr", ByteArray(25)) + atom("ilst", items))
    val moov = atom("moov", atom("mvhd", ByteArray(100)) + atom("udta", meta))
    return atom("ftyp", "M4A ".toByteArray() + ByteArray(8)) + atom("mdat", ByteArray(5000)) + moov
}

private fun testDecision() {
    section("Regras de decisão (Decision)")
    val word = TtmlInfo.of(std(RAW_WORD))
    val line = TtmlInfo.of(std(RAW_LINE))
    val none = TtmlInfo.of(std(RAW_NONE))
    val wordLrc = LrcInfo.of(WORD_LRC)
    val libLine = lyrics(LINE_LRC, true)
    val libWord = lyrics(LINE_LRC, true, lyricsfile(), true)
    val libWordOff = lyrics(LINE_LRC, true, lyricsfile(13000), true)
    fun name(c: Decision.Choice) = c::class.simpleName
    test("regra 1: TTML por palavra é gravado, mesmo com LRCLIB por palavra") {
        val c = Decision.choose(word, null, true, libWord, "T", "")
        eq(name(c), "Ttml"); eq((c as Decision.Choice.Ttml).how, "", "sem texto extra na mensagem")
    }
    test("regra 5: .lrc por palavra fica se o TTML não tem mais vozes") {
        val oneVoice = TtmlInfo.of(std(RAW_WORD.replace("ttm:agent=\"v2\"", "ttm:agent=\"v1\"").replace("<span ttm:role=\"x-bg\"><span begin=\"21.500\" end=\"22.000\">(yeah)</span></span>", "")))
        eq(Decision.keepWordLrc(oneVoice, wordLrc), true)
    }
    test("regra 5: TTML com mais vozes substitui o .lrc por palavra") {
        eq(Decision.keepWordLrc(word, wordLrc), false) // 2 vozes + backing vocals contra 0
        eq(Decision.keepWordLrc(word, LrcInfo.of(LINE_LRC)), false, ".lrc por linha não entra na regra 5")
    }
    test("regra 2: TTML sem tempo perde para o .lrc sincronizado que já existe") {
        eq(name(Decision.choose(none, LrcInfo.of(LINE_LRC), false, libLine, "T", "")), "Keep")
    }
    test("regra 2: TTML sem tempo perde para o LRCLIB sincronizado") {
        val c = Decision.choose(none, null, true, libLine, "T", "")
        eq(name(c), "Lrc"); eq((c as Decision.Choice.Lrc).how, "the lrc.red TTML had no timing")
    }
    test("regra 2: sem tempo em nenhum lugar, grava o TTML pelo texto") {
        val c = Decision.choose(none, null, true, null, "T", "")
        eq(name(c), "Ttml"); eq((c as Decision.Choice.Ttml).how, "")
        eq(name(Decision.choose(none, null, false, libLine, "T", "")), "Ttml", "não pode trocar o .lrc que já existe")
    }
    test("regra 3: TTML por linha perde para o LRCLIB por palavra com tempos certos") {
        val c = Decision.choose(line, null, true, libWord, "T", "")
        eq(name(c), "Lrc"); eq(LrcInfo.of((c as Decision.Choice.Lrc).text).sync, Sync.WORD)
    }
    test("regra 3: LRCLIB por palavra com tempos de outra versão é recusado") {
        eq(name(Decision.choose(line, null, true, libWordOff, "T", "")), "Ttml")
    }
    test("regra 3: sem poder gravar .lrc (já existe um), fica o TTML") {
        eq(name(Decision.choose(line, null, false, libWord, "T", "")), "Ttml")
    }
    test("regra 4: os dois por linha, grava o TTML") {
        val c = Decision.choose(line, null, true, libLine, "T", ", 1 of 1 censored words fixed")
        eq((c as Decision.Choice.Ttml).how, ", 1 of 1 censored words fixed")
    }
    test("o LRCLIB só é consultado quando ajuda") {
        eq(Decision.needsLrclib(word), false, "TTML por palavra com asteriscos (a descensura faz a própria busca)")
        eq(Decision.needsLrclib(TtmlInfo.of(std(RAW_WORD.replace("n****", "nope")))), false, "TTML por palavra sem asteriscos")
        eq(Decision.needsLrclib(line), true); eq(Decision.needsLrclib(none), true)
    }
    test("no fallback, LRCLIB por palavra só entra se bater com o LRC por linha dele mesmo") {
        eq(Decision.bestLrc(libWord, WordLrc.lrcLineStarts(LINE_LRC), "T").second, true)
        eq(Decision.bestLrc(libWordOff, WordLrc.lrcLineStarts(LINE_LRC), "T").second, false)
    }
}

private fun testLrclibOffline() {
    section("Busca no LRCLIB, sem internet (nomes e seleção)")
    test("título sem \"(feat. ...)\"") {
        eq(Lrclib.cleanTitle("Love The Way You Lie (feat. Rihanna)"), "Love The Way You Lie")
        eq(Lrclib.cleanTitle("Song - feat. Someone"), "Song"); eq(Lrclib.cleanTitle("Plain"), "Plain")
        eq(Lrclib.cleanTitle("Sample Track feat. Guest"), "Sample Track")
    }
    test("artista principal") {
        eq(Lrclib.mainArtist("Eminem, Dido"), "Eminem"); eq(Lrclib.mainArtist("Kanye West feat. Dwele"), "Kanye West")
        eq(Lrclib.mainArtist("Nas"), "Nas"); eq(Lrclib.mainArtist("AC/DC"), "AC/DC")
    }
    test("hasRealSync rejeita texto puro ou só 1 linha de cabeçalho no campo syncedLyrics") {
        eq(Lrclib.hasRealSync("[00:01.00]Line one\n[00:04.00]Line two\n"), true)
        eq(Lrclib.hasRealSync("Line one\nLine two\nLine three\n"), false, "texto puro sem tempos")
        eq(Lrclib.hasRealSync("[00:00.00]Track - Artist\nLine one\nLine two\nLine three\n"), false, "só 1 timestamp no topo")
    }
    test("pickFromSearch rejeita syncedLyrics falso, ignora placeholder e prioriza word-sync / álbum limpo") {
        val searchJson = """[
            {"id":1,"albumName":"","duration":200.0,"instrumental":false,"syncedLyrics":"No timestamps here\nStill plain text\n","plainLyrics":"No timestamps here\nStill plain text\n"},
            {"id":2,"albumName":"Fake","duration":200.0,"instrumental":false,"syncedLyrics":"[99:00.00]Artist: Demo\n[99:01.00]Title: Sample","plainLyrics":"Artist: Demo"},
            {"id":3,"albumName":"","duration":200.0,"instrumental":false,"syncedLyrics":"[00:00.00]Sample - Demo\n[00:00.50]Lyrics by：Author\n[00:05.00]First line\n[00:09.00]Second line","plainLyrics":"First line\nSecond line"},
            {"id":4,"albumName":"Target Album","duration":200.2,"instrumental":false,"syncedLyrics":"[00:05.00]First line\n[00:09.00]Second line","plainLyrics":"First line\nSecond line"}
        ]"""
        val picked = Lrclib.pickFromSearch(searchJson, 200.0, "Target Album")
        eq(picked.best?.id, 4L, "álbum limpo vence scraper sem álbum e ignora fake/placeholder")
        eq(picked.sawPlaceholder, true, "registrou placeholder ignorado")

        val withWord = """[
            {"id":10,"albumName":"Target Album","duration":200.0,"instrumental":false,"syncedLyrics":"[00:05.00]First line\n[00:09.00]Second line","hasWordSync":false},
            {"id":11,"albumName":"Other","duration":201.0,"instrumental":false,"syncedLyrics":"[00:05.00]First line\n[00:09.00]Second line","hasWordSync":true,"lyricsfile":"version: '1.0'\nlines:\n- text: First line\n  start_ms: 5000\n"}
        ]"""
        eq(Lrclib.pickFromSearch(withWord, 200.0, "Target Album").best?.id, 11L, "word-sync vence line-sync dentro de ±2s")
    }
    test("uncensorSourcesFromSearch coloca versões sem asteriscos antes das censuradas") {
        val body = """[
            {"id":1,"albumName":"Album","duration":180.0,"instrumental":false,"plainLyrics":"Line with s*** word"},
            {"id":2,"albumName":"Album","duration":180.4,"instrumental":false,"plainLyrics":"Line with real word"}
        ]"""
        val sources = Lrclib.uncensorSourcesFromSearch(body, 180.0, "Album")
        eq(sources.first(), "Line with real word")
    }
}

private fun testLrcRedSearchOffline() {
    section("Busca no lrc.red por título, sem internet (escolha do resultado)")
    val body = """{"hits":[
      {"isrc":"GBAYE9200070","title":"Creep","artist":"Radiohead","album":"Pablo Honey","duration":238.64},
      {"isrc":"GBAYE0800001","title":"Creep (Acoustic)","artist":"Radiohead","duration":259.0},
      {"isrc":"USXXX0000001","title":"Creep","artist":"TLC","duration":268.0},
      {"isrc":"GBAYE9999999","title":"Creep","artist":"Radiohead","duration":300.0}],"next":"p24"}"""
    val hits = LrcRedSearch.parse(body)
    test("lê os resultados da busca") { eq(hits.size, 4); eq(hits[0].isrc, "GBAYE9200070"); eq(hits[0].duration, 238.64) }
    test("aceita mesmo título, mesmo artista e duração até 2 s") {
        eq(LrcRedSearch.pick(hits, "Creep", "Radiohead", 237.9)?.isrc, "GBAYE9200070")
    }
    test("recusa outra versão, outro artista ou duração muito diferente") {
        eq(LrcRedSearch.pick(hits, "Creep", "Radiohead", 250.0), null, "duração 11 s fora")
        eq(LrcRedSearch.pick(hits, "Creep", "Kanye West", 238.6), null, "outro artista")
    }
    test("ignora (feat. ...) e diferenças de maiúsculas, acentos e pontuação") {
        val h = LrcRedSearch.parse("""{"hits":[{"isrc":"USUM70000001","title":"São Paulo","artist":"The Weeknd, Anitta","duration":301.0}]}""")
        eq(LrcRedSearch.pick(h, "Sao Paulo (feat. Anitta)", "The Weeknd", 300.2)?.isrc, "USUM70000001")
    }
    test("artistas curtos não casam por substring dentro de outro nome; AC/DC e barras funcionam") {
        val h = LrcRedSearch.parse("""{"hits":[
            {"isrc":"USXXX0000002","title":"Sample Song","artist":"Jonas Brothers","duration":200.0},
            {"isrc":"USXXX0000003","title":"Thunder","artist":"AC/DC","duration":210.0},
            {"isrc":"USXXX0000004","title":"Duet Song","artist":"Alpha/Beta","duration":190.0}
        ]}""")
        eq(LrcRedSearch.pick(h, "Sample Song", "Nas", 200.0), null, "Nas não casa Jonas Brothers")
        eq(LrcRedSearch.pick(h, "Thunder", "AC/DC", 210.0)?.isrc, "USXXX0000003", "AC/DC casa exato")
        eq(LrcRedSearch.pick(h, "Duet Song", "Alpha", 190.0)?.isrc, "USXXX0000004", "barra entre dois artistas")
    }
    test("resposta sem resultados") { eq(LrcRedSearch.parse("""{"hits":[]}""").size, 0) }
}

private fun testLrcRedSearchOnline() {
    section("Busca no lrc.red por título, com internet")
    var last = 0L
    // Mesmo User-Agent fixo do app (Downloader.LRCRED_UA, que não compila fora do Android)
    val s = LrcRedSearch("TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader; your_email@example.com)") {
        val w = 1050 - (System.currentTimeMillis() - last); if (w > 0) Thread.sleep(w); last = System.currentTimeMillis()
    }
    test("Creep (Radiohead), 238,6 s: acha o ISRC GBAYE9200070") { eq(s.find("Creep", "Radiohead", 238.6), "GBAYE9200070") }
    test("a mesma música com duração errada não é aceita") { eq(s.find("Creep", "Radiohead", 300.0), null) }
}

private fun testTimeline() {
    section("Letra com tempos para a prévia em estilo karaokê (LyricsTimeline)")
    test("TTML do lrc.red: linhas e palavras em milissegundos, com backing vocals marcados") {
        val l = LyricsTimeline.parse("a.ttml", RAW_WORD.toByteArray())
        eq(l.size, 3); eq(l[0].text, "Hello world"); eq(l[0].startMs, 17206L)
        eq(l[0].words.map { it.text to it.startMs }, listOf("Hello" to 17206L, "world" to 17388L))
        val bg = l[1].words.last(); eq(bg.text, "(yeah)"); eq(bg.background, true); eq(bg.startMs, 21500L)
        eq(l[2].startMs, 65000L)
    }
    test("o mesmo resultado no padrão e no formato Apple") {
        val a = LyricsTimeline.parse("a.ttml", std(RAW_WORD).toByteArray())
        val b = LyricsTimeline.parse("a.ttml", TtmlStandard.toApple(std(RAW_WORD)).toByteArray())
        eq(a.map { it.startMs to it.words.map { w -> w.startMs } }, b.map { it.startMs to it.words.map { w -> w.startMs } })
    }
    test("TTML por linha e sem tempo") {
        eq(LyricsTimeline.parse("a.ttml", RAW_LINE.toByteArray()).map { it.startMs }, listOf(10000L, 16000L, 21000L))
        eq(LyricsTimeline.parse("a.ttml", RAW_NONE.toByteArray()).map { it.startMs }, listOf(null, null))
    }
    test(".lrc por palavra (com vozes v1:) e por linha") {
        val w = LyricsTimeline.parse("a.lrc", VOICE_LRC.toByteArray())
        eq(w.size, 2); eq(w[0].text, "Mum bought"); eq(w[0].words.map { it.startMs }, listOf(14420L, 14674L)); eq(w[0].endMs, 20463L)
        eq(LyricsTimeline.parse("a.lrc", LINE_LRC.toByteArray()).map { it.startMs }, listOf(10000L, 16000L, 21000L))
    }
    test("linha tocando agora") {
        val l = LyricsTimeline.parse("a.lrc", LINE_LRC.toByteArray())
        eq(LyricsTimeline.currentLine(l, 5000), -1); eq(LyricsTimeline.currentLine(l, 16000), 1); eq(LyricsTimeline.currentLine(l, 99000), 2)
    }
}

private fun testNewFormats() {
    section("Formatos novos da 3.45 (LyricsTimeline, TtmlPrep, LyricsText, EmbeddedLyrics)")
    fun lines(name: String, text: String) = LyricsTimeline.parseText(name, text)
    fun shown(l: LyricsTimeline.Line) = l.words.filter { !it.background }.joinToString("") { it.text + if (it.spaceAfter) " " else "" }.trim()
    val tt = { body: String, head: String -> """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:ttp="http://www.w3.org/ns/ttml#parameter"$head><head><metadata><ttm:agent type="person" xml:id="v1"/><ttm:agent type="person" xml:id="v2"/><ttm:agent type="group" xml:id="v1000"/></metadata></head><body><div>$body</div></body></tt>""" }
    test("TTML: sílabas coladas ficam juntas; palavras com espaço, separadas") {
        val l = lines("a.ttml", tt("""<p begin="00:00:01.000" end="00:00:03.000"><span begin="00:00:01.000" end="00:00:01.500">Good</span> <span begin="00:00:01.500" end="00:00:02.000">morn</span><span begin="00:00:02.000" end="00:00:03.000">ing</span></p>""", ""))
        eq(shown(l[0]), "Good morning")
    }
    test("TTML: lado de quem canta (v1 esquerda, v2 direita, grupo no meio)") {
        val l = lines("a.ttml", tt("""<p begin="1s" end="2s" ttm:agent="v1">A</p><p begin="2s" end="3s" ttm:agent="v2">B</p><p begin="3s" end="4s" ttm:agent="v1000">C</p>""", ""))
        eq(l.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT, LyricsTimeline.Side.CENTER))
    }
    test("TTML: vocal de fundo separado do principal") {
        val l = lines("a.ttml", tt("""<p begin="1s" end="3s"><span begin="1s" end="2s">Hey</span> <span ttm:role="x-bg"><span begin="2s" end="3s">(yeah)</span></span></p>""", ""))
        eq(l[0].text, "Hey"); eq(l[0].bgText, "(yeah)")
    }
    test("TTML: quadros, SMPTE e ticks viram segundos; dur vira end") {
        val l = lines("a.ttml", tt("""<p begin="00:00:10:15" dur="2s">A</p><p begin="25f" end="50f">B</p><p begin="20000t" end="30000t">C</p>""", """ ttp:frameRate="30" ttp:tickRate="10000""""))
        eq(l.map { it.startMs }, listOf(833L, 2000L, 10500L))
        eq(l.first { it.text == "A" }.endMs, 12500L)
    }
    test("TTML: aspas simples, comentário, CDATA, entidade numérica e <br/>") {
        val l = lines("a.ttml", tt("""<!-- nota --><p begin='1s' end='2s'>Caf&#233; <![CDATA[e]]><br/>p&#xE3;o</p>""", ""))
        eq(l[0].startMs, 1000L); eq(l[0].text, "Café e pão")
    }
    test("TTML: linha sem begin usa a primeira palavra") {
        val l = lines("a.ttml", tt("""<p><span begin="5s" end="6s">Oi</span></p>""", ""))
        eq(l[0].startMs, 5000L)
    }
    test("TTML: tradução e romanização do <head> (Apple) pela chave da linha") {
        val text = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal"><head><metadata><iTunesMetadata><translations><translation type="replacement" xml:lang="en"><text for="L1">Hello</text></translation></translations><transliterations><transliteration xml:lang="ja-Latn"><text for="L1">Konnichiwa</text></transliteration></transliterations></iTunesMetadata></metadata></head><body><div begin="00:00:01.000" end="00:00:03.000"><p begin="00:00:01.000" end="00:00:03.000" itunes:key="L1">こんにちは</p></div></body></tt>"""
        val l = lines("a.ttml", text)
        eq(l[0].translation, "Hello"); eq(l[0].roman, "Konnichiwa")
    }
    test("LRC: [offset:], horas, sílabas, linha vazia, [bg:], vozes e [Chorus]") {
        val l = lines("a.lrc", "[offset:+500]\n[00:10.00]v2:<00:10.00>Good <00:10.50>morn<00:11.00>ing<00:11.50>\n[bg: <00:11.00>(oh)]\n[00:12.00]\n[01:00:01.00]Late\n")
        eq(l[0].startMs, 9500L); eq(shown(l[0]), "Good morning"); eq(l[0].side, LyricsTimeline.Side.RIGHT)
        eq(l[0].bgText, "(oh)"); eq(l[0].endMs, 11500L); eq(l[1].isGap, true); eq(l[2].startMs, 3601000L - 500L)
        eq(lines("b.lrc", "[Chorus]\nla la").map { it.text }, listOf("[Chorus]", "la la"))
    }
    test("LRC: tempo de palavra entre colchetes e tradução no mesmo tempo") {
        val l = lines("a.lrc", "[00:01.00]Hi [00:01.50]there\n[00:01.00]Olá aí\n[00:03.00]End")
        eq(l[0].words.map { it.startMs }, listOf(1000L, 1500L)); eq(l[0].translation, "Olá aí"); eq(l.size, 2)
    }
    test("SRT, WebVTT (com tempo de palavra) e YRC") {
        eq(lines("a.srt", "1\n00:00:01,000 --> 00:00:02,500\n<i>Line one</i>\n\n2\n00:00:03,000 --> 00:00:04,000\nLine two\n").map { it.text to it.startMs }, listOf("Line one" to 1000L, "Line two" to 3000L))
        val v = lines("a.vtt", "WEBVTT\n\n00:01.000 --> 00:03.000\n<00:01.000>Hel<00:01.500>lo <00:02.000>you\n")
        eq(v[0].startMs, 1000L); eq(shown(v[0]), "Hello you")
        val y = lines("a.yrc", "{\"t\":0}\n[1000,2000](1000,500,0)Hel(1500,500,0)lo (2000,1000,0)you\n")
        eq(y[0].text, "Hello you"); eq(y[0].endMs, 3000L)
    }
    test("Codificação: UTF-16 com BOM, Latin-1 e BOM do UTF-8") {
        eq(LyricsText.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Olá".toByteArray(Charsets.UTF_16LE)), "Olá")
        eq(LyricsText.decode("Olá".toByteArray(Charsets.ISO_8859_1)), "Olá")
        eq(LyricsText.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "[00:01.00]A".toByteArray()), "[00:01.00]A")
    }
    test("Letra embutida: comentário LYRICS do FLAC e Vorbis com count corrompido não trava") {
        val comment = "LYRICS=[00:01.00]Hi".toByteArray()
        val vendor = "x".toByteArray()
        fun le(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte())
        val block = le(vendor.size) + vendor + le(1) + le(comment.size) + comment
        val header = byteArrayOf((0x80 or 4).toByte(), (block.size shr 16).toByte(), (block.size shr 8).toByte(), block.size.toByte())
        eq(EmbeddedLyrics.read("a.flac", ("fLaC".toByteArray() + header + block).inputStream()), "[00:01.00]Hi")

        val corrupt = le(vendor.size) + vendor + le(Int.MAX_VALUE) + le(comment.size) + comment
        val cHeader = byteArrayOf((0x80 or 4).toByte(), (corrupt.size shr 16).toByte(), (corrupt.size shr 8).toByte(), corrupt.size.toByte())
        eq(EmbeddedLyrics.read("a.flac", ("fLaC".toByteArray() + cHeader + corrupt).inputStream()), "[00:01.00]Hi")
    }
}

private fun testLrclibOnline() {
    section("Busca no LRCLIB, com internet (pedidos reais)")
    val lib = Lrclib(Downloader_UA)
    test("Still Life (Iron Maiden): acha LRC e sincronia por palavra; a por palavra está fora de versão") {
        val r = lib.find("Still Life", "Iron Maiden", "Piece of Mind", 297.0)
        yes(r is Lrclib.Outcome.Found, "não achou: $r")
        val l = (r as Lrclib.Outcome.Found).lyrics
        yes(l.synced, "devia vir sincronizada"); yes(l.hasWordSync, "devia ter sincronia por palavra")
        eq(Decision.bestLrc(l, WordLrc.lrcLineStarts(l.text), "Still Life").second, false, "a por palavra está 13 s fora; devia usar a por linha")
    }
    test("Rat Salad (Black Sabbath) é instrumental") {
        eq(lib.find("Rat Salad", "Black Sabbath", "Paranoid", 150.0)::class.simpleName, "Instrumental")
    }
    test("música inexistente não é encontrada") {
        eq(lib.find("Zzqx Nonexistent Track 9183", "Nobody Qwxz", null, 200.0)::class.simpleName, "NotFound")
    }
}

/** User-Agent do app para o LRCLIB (o mesmo do Downloader). */
private const val Downloader_UA = "TtmlDownloader/1.0 (+https://github.com/vidalwannabe/ttml-downloader)"

private fun testCorpus() {
    section("Arquivos reais da biblioteca (se existirem neste PC)")
    val run = File(System.getProperty("user.home"), "Documents/musica_projeto/ttml_run")
    if (!run.isDirectory) { println("  (pulado: $run não existe)"); return }
    run.resolve("ttml").listFiles { f -> f.name.endsWith(".ttml") }?.toList()?.let { files ->
        test("ttml: ${files.size} TTML lidos pela tela de letra (3.45) sem erro, com tempo e com as sílabas coladas") {
            var bad = 0; val first = mutableListOf<String>()
            for (f in files) {
                val ok = try {
                    val l = LyricsTimeline.parse(f.name, f.readBytes())
                    // Toda palavra está no texto da linha (sílabas coladas, palavras separadas como no arquivo)
                    l.isNotEmpty() && l.all { line -> line.words.filter { !it.background }.joinToString("") { it.text + if (it.spaceAfter) " " else "" }.let { w -> w.filterNot(Char::isWhitespace).let { it.isEmpty() || line.text.filterNot(Char::isWhitespace).contains(it) } } }
                } catch (e: Exception) { false }
                if (!ok) { bad++; if (first.size < 3) first += f.name
                }
            }
            eq(bad, 0, first.joinToString())
        }
    }
    for (dir in listOf("ttml_orig", "ttml", "illmatic_apple_backup")) {
        val files = File(run, dir).listFiles { f -> f.name.endsWith(".ttml") }?.toList() ?: continue
        test("$dir: ${files.size} TTML do lrc.red convertidos e de volta, sem erro e nenhum como formato desconhecido") {
            var bad = 0; val first = mutableListOf<String>()
            for (f in files) {
                val raw = f.readText()
                val s = String(TtmlStandard.standardize(raw.toByteArray()).data)
                val ok = TtmlStandard.layout(s) != TtmlStandard.Layout.UNKNOWN && std(TtmlStandard.toApple(s)) == s &&
                    !LyricsFormat.ttmlUnknown(raw) && !LyricsFormat.ttmlUnknown(s) && !LyricsFormat.ttmlUnknown(TtmlStandard.toApple(s))
                if (!ok) { bad++; if (first.size < 3) first += f.name }
            }
            eq(bad, 0, "arquivos com problema ${first}")
        }
    }
    File(run, "ttml_padrao_backup").takeIf { it.isDirectory }?.let { dir ->
        val files = dir.walkTopDown().filter { it.name.endsWith(".ttml") }.toList()
        test("ttml_padrao_backup: ${files.size} TTML do backup — os do padrão não mudam, os do formato Apple voltam ao padrão") {
            val apple = files.filter { it.readText().contains("music.apple.com/lyric-ttml-internal") }
            val standard = files - apple.toSet()
            eq(standard.count { TtmlStandard.standardize(it.readBytes()).action != TtmlStandard.Action.UNCHANGED }, 0, "do padrão que mudaram")
            eq(apple.count { TtmlStandard.standardize(it.readBytes()).action != TtmlStandard.Action.CONVERTED }, 0, "do formato Apple que não foram convertidos")
            println("        ${standard.size} no padrão, ${apple.size} no formato Apple")
        }
    }
    val cache = File(run, "lrclib")
    if (cache.isDirectory) test("asteriscos: as trocas batem com o resultado final da sessão anterior (≥ 98%)") {
        var same = 0; var diff = 0
        for (f in File(run, "ttml_orig").listFiles()!!) {
            val c = File(cache, f.name.removeSuffix(".ttml") + ".json"); val fin = File(run, "ttml/" + f.name)
            if (!c.exists() || !fin.exists()) continue
            val found = JsonParser.parseString(c.readText()).asJsonObject.get("found")?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val src = found.get("plainLyrics")?.takeIf { !it.isJsonNull }?.asString ?: continue
            val out = Uncensor.apply(f.readText(), src).text
            fun toks(t: String) = Regex(">([^<]+)<").findAll(t).flatMap { it.groupValues[1].split(Regex("\\s+")).filter { w -> w.isNotEmpty() } }.toList()
            val a = toks(f.readText()); val b = toks(out); val z = toks(fin.readText())
            if (a.size != b.size || b.size != z.size) continue
            for (i in a.indices) if ('*' in a[i] && '*' !in b[i]) { if (b[i].lowercase().trimEnd('?', ',', '.') == z[i].lowercase().trimEnd('?', ',', '.')) same++ else if ('*' !in z[i]) diff++ }
        }
        println("        $same iguais, $diff só com outra grafia")
        yes(same + diff > 0 && same * 100 >= (same + diff) * 98, "concordância abaixo de 98%: $same × $diff")
    }
}

private fun testShift() {
    section("Ajuste de tempo da prévia (LyricsShift)")
    test("TTML Apple (tempos absolutos): soma em todos os begin/end, sem converter") {
        val apple = TtmlStandard.toApple(std(RAW_WORD))
        val out = LyricsShift.shiftTtml(apple, 350)
        eq(TtmlStandard.layout(out), TtmlStandard.Layout.ABSOLUTE)
        eq(attr(out, "p", 0, "begin"), "00:00:17.556"); eq(attr(out, "span", 0, "begin"), "00:00:17.556")
        eq(attr(out, "span", 0, "end"), "00:00:17.738")
        val a = LyricsTimeline.parse("a.ttml", apple.toByteArray()); val b = LyricsTimeline.parse("a.ttml", out.toByteArray())
        eq(b.map { it.startMs }, a.map { it.startMs!! + 350 })
        eq(b[0].words.map { it.startMs }, a[0].words.map { it.startMs + 350 })
    }
    test("TTML padrão (relativos): só os de cima mudam e as palavras acompanham") {
        val s = std(RAW_WORD)
        val out = LyricsShift.shiftTtml(s, -200)
        eq(attr(out, "span", 0, "begin"), attr(s, "span", 0, "begin"), "span relativo")
        val a = LyricsTimeline.parse("a.ttml", s.toByteArray()); val b = LyricsTimeline.parse("a.ttml", out.toByteArray())
        eq(b.map { it.startMs }, a.map { it.startMs!! - 200 })
        eq(b[1].words.map { it.startMs }, a[1].words.map { it.startMs - 200 })
    }
    test("formato de escrita mantido (m:ss.fff e segundos soltos)") {
        val out = LyricsShift.shiftTtml(RAW_LINE.replace("begin=\"10.000\" end=\"30.000\"", "begin=\"1:10.000\" end=\"1:30.000\""), 50)
        yes(out.contains("begin=\"1:10.050\""), "m:ss.fff mantido")
        eq(LyricsShift.formatLike("12.5s", 12.55, 50), "12.55s"); eq(LyricsShift.formatLike("1500ms", 1.55, 50), "1550ms")
    }
    test("TTML: tempo negativo vira zero") {
        val out = LyricsShift.shiftTtml(TtmlStandard.toApple(std(RAW_WORD)), -20000)
        eq(attr(out, "p", 0, "begin"), "00:00:00.000")
    }
    test("LRC por linha: desloca, negativo vira zero, [ar:]/[ti:]/[offset:] intactos") {
        val lrc = "[ar:Someone]\n[ti:Song]\n[offset:+100]\n[00:01.00]First\n[00:12.34]Second\n"
        val out = LyricsShift.shiftLrc(lrc, -1500)
        eq(out, "[ar:Someone]\n[ti:Song]\n[offset:+100]\n[00:00.00]First\n[00:10.84]Second\n")
    }
    test("LRC por palavra: tempos de linha e de palavra") {
        val out = LyricsShift.shiftLrc("[00:14.42]v1:<00:14.42>Mum <00:14.67>bought\n", 350)
        eq(out, "[00:14.77]v1:<00:14.77>Mum <00:15.02>bought\n")
    }
    test("letra sem tempo: não salva") {
        yes(runCatching { LyricsShift.shiftTtml(RAW_NONE, 100) }.isFailure, "devia falhar")
    }
    test("TTML relativo com deslocamento negativo além de div.begin repassa a sobra aos filhos") {
        val rel = """<tt xmlns="http://www.w3.org/ns/ttml"><body dur="20.000"><div begin="00:00:01.000" end="00:00:10.000"><p begin="00:00:04.000" end="00:00:09.000">Line</p></div></body></tt>"""
        val out = LyricsShift.shiftTtml(rel, -3000)
        eq(attr(out, "div", 0, "begin"), "00:00:00.000")
        eq(attr(out, "div", 0, "end"), "00:00:07.000")
        eq(attr(out, "p", 0, "begin"), "00:00:02.000")
        eq(attr(out, "p", 0, "end"), "00:00:07.000")
        val lines = LyricsTimeline.parseText("a.ttml", out)
        eq(lines[0].startMs, 2000L)
        eq(lines[0].endMs, 7000L)
    }
    test("LRC com horas, BOM na linha 1 e word-sync [mm:ss.xx] inline desloca tudo") {
        val lrc = "\uFEFF[00:10.00]Hi [00:10.50]there\n[01:02:03.50]Late\n"
        val out = LyricsShift.shiftLrc(lrc, 500)
        eq(out, "\uFEFF[00:10.50]Hi [00:11.00]there\n[01:02:04.00]Late\n")
    }
}

private fun testAppMark() {
    section("Marca do app nas letras gravadas (AppMark)")
    test("TTML: comentário depois da declaração XML, sem mudar a leitura") {
        val s = std(RAW_WORD)
        val withDecl = AppMark.markTtml("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n$s")
        yes(withDecl.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- TTML Downloader -->"), "depois da declaração")
        val m = AppMark.markTtml(s)
        yes(AppMark.inTtml(m) && !AppMark.inTtml(s), "detecta")
        eq(AppMark.markTtml(m), m, "não marca duas vezes")
        eq(TtmlStandard.layout(m), TtmlStandard.layout(s))
        eq(String(TtmlStandard.standardize(m.toByteArray()).data), m, "continua padrão")
        val i = TtmlInfo.of(m); eq(i.sync, Sync.WORD); eq(i.censored, 1)
        eq(LyricsTimeline.parse("a.ttml", m.toByteArray()).map { it.startMs }, LyricsTimeline.parse("a.ttml", s.toByteArray()).map { it.startMs })
        val apple = AppMark.markTtml(TtmlStandard.toApple(s))
        eq(TtmlStandard.layout(apple), TtmlStandard.Layout.ABSOLUTE)
        yes(LyricsShift.shiftTtml(apple, 100).contains(AppMark.TTML_COMMENT), "LyricsShift mantém")
        yes(Uncensor.apply(m, "Shit, nigga please").text.contains(AppMark.TTML_COMMENT), "Uncensor mantém")
    }
    test("LRC: [re:TTML Downloader] no topo, sem mudar a leitura") {
        val m = AppMark.markLrc(LINE_LRC)
        yes(m.startsWith("[re:TTML Downloader]\n") && AppMark.inLrc(m) && !AppMark.inLrc(LINE_LRC), "marca")
        eq(LrcInfo.of(m).sync, LrcInfo.of(LINE_LRC).sync)
        eq(LyricsTimeline.parse("a.lrc", m.toByteArray()).map { it.text }, LyricsTimeline.parse("a.lrc", LINE_LRC.toByteArray()).map { it.text })
        yes(LyricsShift.shiftLrc(m, 100).startsWith("[re:TTML Downloader]\n"), "LyricsShift não mexe")
    }
    test("TTML: <!-- Voices edited --> com/sem AppMark, BOM e declaração XML") {
        val s = std(RAW_WORD)
        val noDecl = AppMark.markVoicesEditedTtml(s)
        yes(noDecl.startsWith("<!-- Voices edited -->\n") && AppMark.voicesEditedTtml(noDecl) && !AppMark.voicesEditedTtml(s), "sem declaração")
        eq(AppMark.markVoicesEditedTtml(noDecl), noDecl, "idempotente sem declaração")
        val withDecl = AppMark.markVoicesEditedTtml("\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n$s")
        yes(withDecl.startsWith("\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- Voices edited -->\n"), "BOM + declaração")
        val withApp = AppMark.markVoicesEditedTtml(AppMark.markTtml("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n$s"))
        yes(AppMark.inTtml(withApp) && AppMark.voicesEditedTtml(withApp), "com AppMark existente")
        eq(AppMark.markVoicesEditedTtml(withApp), withApp, "idempotente com AppMark")
        yes(!LyricsFormat.ttmlUnknown(withApp), "XML válido")
        eq(TtmlInfo.of(withApp).sync, TtmlInfo.of(s).sync, "TtmlInfo preservado")
        eq(LyricsTimeline.parse("a.ttml", withApp.toByteArray()).map { it.startMs }, LyricsTimeline.parse("a.ttml", s.toByteArray()).map { it.startMs }, "Timeline preservada")
        val shifted = LyricsShift.shiftTtml(withApp, 100)
        yes(AppMark.voicesEditedTtml(shifted), "LyricsShift mantém")
        val voiced = LyricsVoiceEdit.apply("a.ttml", withApp, mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        yes(AppMark.voicesEditedTtml(voiced), "LyricsVoiceEdit mantém")
        yes(AppMark.voicesEditedTtml(Uncensor.apply(withApp, "Shit, nigga please").text), "Uncensor mantém")
    }
    test("LRC: [#:Voices edited] com/sem AppMark e BOM") {
        val noMark = AppMark.markVoicesEditedLrc(LINE_LRC)
        yes(noMark.startsWith("[#:Voices edited]\n") && AppMark.voicesEditedLrc(noMark) && !AppMark.voicesEditedLrc(LINE_LRC), "sem AppMark")
        eq(AppMark.markVoicesEditedLrc(noMark), noMark, "idempotente sem AppMark")
        val bomWithMark = AppMark.markVoicesEditedLrc("\uFEFF[re:TTML Downloader]\n$LINE_LRC")
        yes(bomWithMark.startsWith("\uFEFF[re:TTML Downloader]\n[#:Voices edited]\n"), "BOM + AppMark")
        yes(AppMark.inLrc(bomWithMark) && AppMark.voicesEditedLrc(bomWithMark), "detecta ambos com BOM")
        eq(AppMark.markVoicesEditedLrc(bomWithMark), bomWithMark, "idempotente com BOM + AppMark")
        eq(LrcInfo.of(bomWithMark).sync, LrcInfo.of(LINE_LRC).sync, "LrcInfo preservado")
        eq(LyricsTimeline.parse("a.lrc", bomWithMark.toByteArray()).map { it.text }, LyricsTimeline.parse("a.lrc", LINE_LRC.toByteArray()).map { it.text }, "Timeline preservada")
        yes(AppMark.voicesEditedLrc(LyricsShift.shiftLrc(bomWithMark, 100)), "LyricsShift mantém")
        yes(AppMark.voicesEditedLrc(LyricsVoiceEdit.apply("a.lrc", bomWithMark, mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))), "LyricsVoiceEdit mantém")
    }
    test("TTML/LRC: Timing edited com/sem AppMark, BOM e preservação") {
        val s = std(RAW_WORD)
        val ttMark = AppMark.markTimingEditedTtml("\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n$s")
        yes(ttMark.startsWith("\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- Timing edited -->\n"), "TTML BOM + decl")
        yes(AppMark.timingEditedTtml(ttMark) && AppMark.editedTtml(ttMark) && !AppMark.voicesEditedTtml(ttMark), "TTML detecta")
        eq(AppMark.markTimingEditedTtml(ttMark), ttMark, "TTML idempotente")
        yes(!LyricsFormat.ttmlUnknown(ttMark), "TTML válido")
        yes(AppMark.editedTtml(LyricsShift.shiftTtml(ttMark, 100)), "LyricsShift TTML mantém")
        yes(AppMark.editedTtml(LyricsVoiceEdit.apply("a.ttml", ttMark, mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))), "LyricsVoiceEdit TTML mantém")

        val lrcMark = AppMark.markTimingEditedLrc("\uFEFF[re:TTML Downloader]\n$LINE_LRC")
        yes(lrcMark.startsWith("\uFEFF[re:TTML Downloader]\n[#:Timing edited]\n"), "LRC BOM + AppMark")
        yes(AppMark.timingEditedLrc(lrcMark) && AppMark.editedLrc(lrcMark) && !AppMark.voicesEditedLrc(lrcMark), "LRC detecta")
        eq(AppMark.markTimingEditedLrc(lrcMark), lrcMark, "LRC idempotente")
        yes(AppMark.editedLrc(LyricsShift.shiftLrc(lrcMark, 100)), "LyricsShift LRC mantém")
        yes(AppMark.editedLrc(LyricsVoiceEdit.apply("a.lrc", lrcMark, mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))), "LyricsVoiceEdit LRC mantém")
    }
}

private fun testFormat() {
    section("Formato desconhecido (LyricsFormat)")
    test("TTML do lrc.red, no padrão, no formato Apple e sem tempo: o app lê") {
        yes(!LyricsFormat.ttmlUnknown(RAW_WORD), "lrc.red")
        yes(!LyricsFormat.ttmlUnknown(std(RAW_WORD)), "padrão")
        yes(!LyricsFormat.ttmlUnknown(TtmlStandard.toApple(std(RAW_WORD))), "Apple")
        yes(!LyricsFormat.ttmlUnknown(RAW_NONE), "sem tempo")
    }
    test("TTML quebrado: formato desconhecido; com tempos em quadros (desde a 3.45): o app lê") {
        yes(LyricsFormat.ttmlUnknown("<tt><body><p begin=\"1.0\">a</p></body"), "XML quebrado")
        yes(!LyricsFormat.ttmlUnknown(RAW_WORD.replace("begin=\"17.206\"", "begin=\"10f\"")), "quadros")
    }
    test("LRC por linha, por palavra e texto puro: o app lê") {
        yes(!LyricsFormat.lrcUnknown(LINE_LRC), "por linha")
        yes(!LyricsFormat.lrcUnknown("[00:01.00]<00:01.00>Hello <00:01.50>world"), "por palavra")
        yes(!LyricsFormat.lrcUnknown("Hello\nworld"), "texto puro")
    }
    test("LRC com tempos que o app não lê: formato desconhecido (com horas, desde a 3.45, o app lê)") {
        yes(!LyricsFormat.lrcUnknown("[1:02:03.00]Hello"), "com horas")
        yes(LyricsFormat.lrcUnknown("(00:12.34) Hello"), "entre parênteses")
    }
}

private fun mainTexts(lines: List<LyricsTimeline.Line>) = lines.map { it.text.trim() }.filter { it.isNotEmpty() }

private fun testConvert() {
    section("Conversões de Sync preference e Lyrics type (LyricsConvert, 3.73)")
    val word = std(RAW_WORD)
    val wordLrc = "[00:01.00]<00:01.00>Hello <00:01.50>world<00:02.00>\n[00:03.00]<00:03.00>Second <00:03.40>line<00:04.00>\n"
    test("TTML por palavra → por linha: só os tempos das palavras saem; texto e vozes ficam") {
        val line = LyricsConvert.ttmlToLine(word)
        eq(TtmlInfo.of(line).sync, Sync.LINE)
        eq(mainTexts(LyricsTimeline.parseText("x.ttml", line)), mainTexts(LyricsTimeline.parseText("x.ttml", word)))
        eq(LyricsTimeline.parseText("x.ttml", line).map { it.side }, LyricsTimeline.parseText("x.ttml", word).map { it.side }, "vozes")
        yes(!LyricsFormat.ttmlUnknown(line) && !LyricsFormat.ttmlUnknown(TtmlStandard.toApple(line)), "o app lê (padrão e Apple)")
    }
    test("TTML → sem tempos: continua TTML, com o mesmo texto") {
        val plain = LyricsConvert.ttmlToPlain(word)
        eq(TtmlInfo.of(plain).sync, Sync.NONE)
        eq(mainTexts(LyricsTimeline.parseText("x.ttml", plain)), mainTexts(LyricsTimeline.parseText("x.ttml", word)))
        yes(!LyricsFormat.ttmlUnknown(plain), "o app lê")
    }
    test("TTML → LRC por palavra, por linha e sem tempos") {
        val w = LyricsConvert.ttmlToLrc(word, words = true).text
        eq(LrcInfo.of(w).sync, Sync.WORD)
        eq(mainTexts(LyricsTimeline.parseText("x.lrc", w)), mainTexts(LyricsTimeline.parseText("x.ttml", word)))
        eq(LrcInfo.of(LyricsConvert.ttmlToLrc(word, words = false).text).sync, Sync.LINE)
        eq(LrcInfo.of(LyricsConvert.ttmlToLrc(LyricsConvert.ttmlToPlain(word), words = false).text).sync, Sync.NONE)
    }
    test("LRC → TTML por linha e por palavra, nos mesmos tempos") {
        val line = LyricsConvert.lrcToTtml(LINE_LRC)
        eq(TtmlInfo.of(line).sync, Sync.LINE)
        val a = LyricsTimeline.parseText("x.lrc", LINE_LRC).filter { it.text.isNotBlank() }
        val b = LyricsTimeline.parseText("x.ttml", line)
        eq(mainTexts(b), mainTexts(a))
        yes(a.zip(b).all { (x, y) -> kotlin.math.abs((x.startMs ?: 0) - (y.startMs ?: 0)) <= 10 }, "tempos das linhas")
        val w = LyricsConvert.lrcToTtml(wordLrc)
        eq(TtmlInfo.of(w).sync, Sync.WORD)
        eq(mainTexts(LyricsTimeline.parseText("x.ttml", w)), listOf("Hello world", "Second line"))
        yes(!LyricsFormat.ttmlUnknown(w) && !LyricsFormat.ttmlUnknown(TtmlStandard.toApple(w)), "o app lê (padrão e Apple)")
        eq(TtmlInfo.of(LyricsConvert.lrcToTtml("Hello\nworld\n")).sync, Sync.NONE)
    }
    test("LRC por palavra → por linha → sem tempos") {
        eq(LrcInfo.of(LyricsConvert.lrcToLine(wordLrc)).sync, Sync.LINE)
        eq(LyricsConvert.lrcToLine(wordLrc).lines().first(), "[00:01.00]Hello world")
        val plain = LyricsConvert.lrcToPlain("[ar:Someone]\n" + wordLrc)
        eq(plain, "Hello world\nSecond line\n")
        eq(LrcInfo.of(plain).sync, Sync.NONE)
    }
    // Casos diferentes entre si (poucos, cada um cobrindo uma situação)
    val head = "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\" xmlns:lrc=\"http://lrc.red/lyric-ttml-internal\" lrc:timing=\"Line\"><head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/><ttm:agent type=\"person\" xml:id=\"v2\"/></metadata></head><body dur=\"30.000\">"
    test("Caso 1, dueto com voz de fundo: linha, sem tempos e LRC mantêm cantores e fundo") {
        val line = LyricsConvert.ttmlToLine(word)
        yes(line.contains("ttm:agent=\"v2\"") && line.contains("x-bg"), "linha mantém v2 e fundo")
        val plain = LyricsConvert.ttmlToPlain(word)
        yes(plain.contains("ttm:agent=\"v2\"") && plain.contains("x-bg"), "sem tempos mantém v2 e fundo")
        val r = LyricsConvert.ttmlToLrc(word, words = true)
        yes(!r.lostBackground && !r.lostSingers, "nada sai do LRC: ${r.lost}")
        val back = LyricsTimeline.parseText("x.lrc", r.text).filter { it.text.isNotBlank() }
        eq(back.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT, LyricsTimeline.Side.LEFT), "cantores no LRC")
        eq(back[1].bgText, "(yeah)", "fundo no LRC")
        eq(LrcInfo.of(r.text).sync, Sync.WORD, "tempos por palavra")
    }
    test("Agente type=\"other\" (v2000, do Apple Music) fica no meio, como o grupo") {
        val t = "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"><head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"><ttm:name type=\"full\">A</ttm:name></ttm:agent><ttm:agent type=\"other\" xml:id=\"v2000\"/></metadata></head><body><div><p begin=\"1.000\" end=\"2.000\" ttm:agent=\"v1\">One</p><p begin=\"3.000\" end=\"4.000\" ttm:agent=\"v2000\">All</p></div></body></tt>"
        eq(LyricsTimeline.parseText("x.ttml", t).map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.CENTER))
    }
    test("Caso 2, linhas que se cruzam fora de ordem no arquivo: sem tempos fica na ordem de tempo") {
        val raw = head + "<div begin=\"50.000\" end=\"70.000\"><p begin=\"60.000\" end=\"64.000\" ttm:agent=\"v1\">Line A</p><p begin=\"59.000\" end=\"61.000\" ttm:agent=\"v2\">Line B</p></div></body></tt>"
        val s = std(raw)
        eq(mainTexts(LyricsTimeline.parseText("x.ttml", s)), listOf("Line B", "Line A"), "com tempos")
        eq(mainTexts(LyricsTimeline.parseText("x.ttml", LyricsConvert.ttmlToPlain(s))), listOf("Line B", "Line A"), "sem tempos")
    }
    test("Caso 3, duas linhas no mesmo instante: o LRC mantém as duas (não vira tradução)") {
        val raw = head + "<div begin=\"20.000\" end=\"25.000\"><p begin=\"20.000\" end=\"22.000\" ttm:agent=\"v1\">Main line</p><p begin=\"20.000\" end=\"21.000\" ttm:agent=\"v2\">Echo line</p></div></body></tt>"
        val lrc = LyricsConvert.ttmlToLrc(std(raw), words = false).text
        eq(mainTexts(LyricsTimeline.parseText("x.lrc", lrc)), listOf("Main line", "Echo line"))
    }
    test("Caso 4, LRC com segundo cantor (v2:), grupo (D:), fundo ([bg:]) e tradução: TTML preserva tudo") {
        val src = "[00:05.00]First singer\n[00:08.00]v2: Second singer\n[bg: (echo)]\n[00:08.00]Segundo cantor\n[00:12.00]D: All together\n"
        val t = LyricsConvert.lrcToTtml(src)
        yes(t.contains("ttm:agent=\"v2\""), "agente v2")
        yes(t.contains("ttm:agent=\"v1000\""), "agente de grupo v1000")
        yes(t.contains("ttm:role=\"x-bg\""), "vocal de fundo x-bg")
        yes(t.contains("ttm:role=\"x-translation\""), "tradução x-translation")
        val back = LyricsTimeline.parseText("x.ttml", t)
        eq(back.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT, LyricsTimeline.Side.CENTER))
        eq(back[1].bgText, "(echo)")
        eq(back[1].translation, "Segundo cantor")
        yes(!LyricsFormat.ttmlUnknown(t), "XML válido")
    }
    test("Marca de convertida: TTML e LRC, junto com a do app") {
        val t = AppMark.markTtml(word, converted = true)
        yes(AppMark.inTtml(t) && AppMark.convertedTtml(t) && !AppMark.convertedTtml(AppMark.markTtml(word)), "TTML")
        eq(TtmlInfo.of(t).sync, Sync.WORD)
        val l = AppMark.markLrc(LINE_LRC, converted = true)
        yes(AppMark.inLrc(l) && AppMark.convertedLrc(l) && !AppMark.convertedLrc(AppMark.markLrc(LINE_LRC)), "LRC")
        eq(mainTexts(LyricsTimeline.parseText("x.lrc", l)), mainTexts(LyricsTimeline.parseText("x.lrc", LINE_LRC)))
    }
}

private fun testMerge() {
    section("Download and replace soma o que a letra atual tem (LyricsMerge, 4.0)")
    val head1 = "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\" xmlns:lrc=\"http://lrc.red/lyric-ttml-internal\" lrc:timing=\"Line\"><head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/></metadata></head><body dur=\"20.000\">"
    val newTtml = std(head1 + "<div begin=\"5.000\" end=\"14.000\"><p begin=\"5.000\" end=\"7.000\" ttm:agent=\"v1\">First singer here</p><p begin=\"8.000\" end=\"10.000\" ttm:agent=\"v1\">What the f*** is this</p><p begin=\"11.000\" end=\"13.000\" ttm:agent=\"v1\">All of us together</p></div></body></tt>")
    val oldLrc = "[00:05.00]First singer here\n[00:05.00]Primeiro cantor aqui\n[00:08.00]v2: What the fuck is this\n[00:11.00]D: All of us together\n"
    test("TTML novo de um cantor e censurado, LRC atual com dueto, grupo e tradução: tudo entra") {
        // Como no download: a descensura (com a letra atual como fonte) vem antes do merge
        val fixed = Uncensor.apply(newTtml, oldLrc)
        eq(fixed.replaced, 1)
        val r = LyricsMerge.merge(fixed.text, true, "x.lrc", oldLrc)
        val lines = LyricsTimeline.parseText("x.ttml", r.text)
        eq(lines.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT, LyricsTimeline.Side.CENTER), "cantores")
        eq(lines[0].translation, "Primeiro cantor aqui", "tradução")
        eq(lines[1].text, "What the fuck is this", "palavra censurada")
        eq(TtmlInfo.of(r.text).sync, Sync.LINE, "tempos")
        yes(!LyricsFormat.ttmlUnknown(r.text) && !LyricsFormat.ttmlUnknown(TtmlStandard.toApple(r.text)), "o app lê (padrão e Apple)")
    }
    val newLrc = "[00:05.00]<00:05.00>First <00:05.50>singer <00:06.00>here\n[00:08.00]<00:08.00>What <00:08.50>the <00:09.00>fuck\n"
    val oldLrc2 = "[00:05.00]First singer here\n[bg: (here)]\n[00:05.00]Primeiro cantor aqui\n[00:08.00]v2: What the fuck\n"
    test("LRC novo por palavra, LRC atual com fundo, segundo cantor e tradução: entram sem mudar os tempos") {
        val r = LyricsMerge.merge(newLrc, false, "x.lrc", oldLrc2)
        val lines = LyricsTimeline.parseText("x.lrc", r.text)
        eq(lines.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT), "cantores")
        eq(lines[0].bgText, "(here)", "fundo")
        eq(lines[0].translation, "Primeiro cantor aqui", "tradução")
        eq(LrcInfo.of(r.text).sync, Sync.WORD, "tempos")
        eq(r.added, listOf("singers", "background vocals", "translations"))
    }
    test("TTML novo com um cantor de outro id (voice1): o primeiro cantor fica à esquerda e o segundo à direita") {
        val t = newTtml.replace("xml:id=\"v1\"", "xml:id=\"voice1\"").replace("ttm:agent=\"v1\"", "ttm:agent=\"voice1\"")
        val r = LyricsMerge.merge(t, true, "x.lrc", "[00:08.00]v2: What the fuck is this\n")
        eq(LyricsTimeline.parseText("x.ttml", r.text).map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT, LyricsTimeline.Side.LEFT))
    }
    test("LRC novo que já tem fundo: a tradução entra depois do fundo e os dois continuam na linha certa") {
        val r = LyricsMerge.merge("[00:05.00]First singer here\n[bg: (oh)]\n[00:08.00]What the fuck\n", false, "x.lrc", oldLrc2)
        val lines = LyricsTimeline.parseText("x.lrc", r.text)
        eq(lines.map { it.text }, listOf("First singer here", "What the fuck"))
        eq(lines[0].bgText, "(oh)", "fundo da letra nova")
        eq(lines[0].translation, "Primeiro cantor aqui", "tradução")
    }
}

private fun testVoiceEdit() {
    section("Edição de vozes (LyricsVoiceEdit)")
    val baseTtml = std(
        "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">" +
            "<head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/></metadata></head>" +
            "<body dur=\"25.000\"><div begin=\"5.000\" end=\"20.000\">" +
            "<p begin=\"5.000\" end=\"8.000\" ttm:agent=\"v1\"><span begin=\"5.000\" end=\"6.000\">Static</span> <span begin=\"6.000\" end=\"7.500\">fades</span></p>" +
            "<p begin=\"9.000\" end=\"12.000\" ttm:agent=\"v1\"><span begin=\"9.000\" end=\"10.000\">Meet</span> <span begin=\"10.000\" end=\"11.500\">me</span></p>" +
            "<p begin=\"12.500\" end=\"15.000\" ttm:agent=\"v1\"><span begin=\"12.500\" end=\"13.500\">Hold</span> <span begin=\"13.500\" end=\"14.500\">on</span></p>" +
            "<p begin=\"15.500\" end=\"18.000\" ttm:agent=\"v1\">Keep moving</p>" +
            "<p begin=\"18.500\" end=\"20.000\" ttm:agent=\"v1\">Translated line</p>" +
            "</div></body></tt>"
    )
    test("TTML por palavra: v1 → v2, bg e gp preservam word-sync e layout") {
        val edited = LyricsVoiceEdit.apply(
            "x.ttml", baseTtml,
            mapOf(
                1 to LyricsVoiceEdit.VoiceTag.V2,
                2 to LyricsVoiceEdit.VoiceTag.BG,
                3 to LyricsVoiceEdit.VoiceTag.GP,
            ),
        )
        val lines = LyricsTimeline.parseText("x.ttml", edited)
        eq(lines.size, 5, "todas as linhas mantidas")
        eq(lines[0].side, LyricsTimeline.Side.LEFT, "v1 esquerda")
        eq(lines[1].side, LyricsTimeline.Side.RIGHT, "v2 direita")
        eq(lines[1].words.size, 2, "word-sync mantido em v2")
        eq(lines[2].text, "", "linha bg sem vocal principal")
        eq(lines[2].bgText, "Hold on", "texto em bg")
        eq(lines[2].words.count { it.background }, 2, "word-sync mantido em bg")
        eq(lines[3].side, LyricsTimeline.Side.CENTER, "gp no meio")
        eq(TtmlInfo.of(edited).sync, Sync.WORD, "continua word-sync")
        yes(!LyricsFormat.ttmlUnknown(edited), "o app lê")
        eq(
            LyricsVoiceEdit.readTags("x.ttml", edited),
            listOf(LyricsVoiceEdit.VoiceTag.V1, LyricsVoiceEdit.VoiceTag.V2, LyricsVoiceEdit.VoiceTag.BG, LyricsVoiceEdit.VoiceTag.GP, LyricsVoiceEdit.VoiceTag.V1),
            "readTags bate com o editado",
        )
    }
    test("TTML: desfazer bg → v2 desembrulha x-bg sem perder tempos das palavras") {
        val withBg = LyricsVoiceEdit.apply("x.ttml", baseTtml, mapOf(1 to LyricsVoiceEdit.VoiceTag.BG))
        val back = LyricsVoiceEdit.apply("x.ttml", withBg, mapOf(1 to LyricsVoiceEdit.VoiceTag.V2))
        val lines = LyricsTimeline.parseText("x.ttml", back)
        eq(lines[1].text, "Meet me", "voltou para vocal principal")
        eq(lines[1].bgText, "", "sem bg residual")
        eq(lines[1].side, LyricsTimeline.Side.RIGHT, "agora em v2")
        eq(lines[1].words.count { !it.background }, 2, "word-sync intacto")
    }
    test("TTML sem <head> e sem xmlns:ttm: adicionar v2 e gp injeta namespace e agentes na ordem certa") {
        val bare = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1.000\" end=\"2.000\">One</p><p begin=\"3.000\" end=\"4.000\">Two</p><p begin=\"5.000\" end=\"6.000\">Three</p></div></body></tt>"
        val edited = LyricsVoiceEdit.apply("x.ttml", bare, mapOf(1 to LyricsVoiceEdit.VoiceTag.V2, 2 to LyricsVoiceEdit.VoiceTag.GP))
        yes(edited.contains("xmlns:ttm="), "namespace ttm")
        val lines = LyricsTimeline.parseText("x.ttml", edited)
        eq(lines.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT, LyricsTimeline.Side.CENTER))
        yes(!LyricsFormat.ttmlUnknown(edited), "o app lê")
    }
    test("TTML com linhas fora de ordem no arquivo: edita o índice certo da timeline") {
        val crossed = std(
            "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">" +
                "<head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/></metadata></head>" +
                "<body dur=\"30.000\"><div begin=\"10.000\" end=\"25.000\">" +
                "<p begin=\"15.000\" end=\"18.000\" ttm:agent=\"v1\">Second in time</p>" +
                "<p begin=\"11.000\" end=\"14.000\" ttm:agent=\"v1\">First in time</p>" +
                "</div></body></tt>"
        )
        val edited = LyricsVoiceEdit.apply("x.ttml", crossed, mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        val lines = LyricsTimeline.parseText("x.ttml", edited)
        eq(lines[0].text, "First in time")
        eq(lines[0].side, LyricsTimeline.Side.RIGHT, "linha 0 da timeline virou v2")
        eq(lines[1].text, "Second in time")
        eq(lines[1].side, LyricsTimeline.Side.LEFT, "linha 1 continuou v1")
    }
    test("TTML + AppMark + LyricsShift combinados funcionam sem corromper o XML") {
        val marked = AppMark.markTtml(baseTtml)
        val voiced = LyricsVoiceEdit.apply("x.ttml", marked, mapOf(1 to LyricsVoiceEdit.VoiceTag.V2, 2 to LyricsVoiceEdit.VoiceTag.BG))
        val shifted = LyricsShift.shift("x.ttml", voiced, 250L)
        yes(AppMark.inTtml(shifted), "AppMark mantido")
        yes(!LyricsFormat.ttmlUnknown(shifted), "XML válido")
        val lines = LyricsTimeline.parseText("x.ttml", shifted)
        eq(lines[0].startMs, 5250L, "tempo deslocado")
        eq(lines[1].side, LyricsTimeline.Side.RIGHT, "voz mantida")
        eq(lines[2].bgText, "Hold on", "bg mantido")
    }
    test("LRC por palavra e por linha: v1, v2, gp, bg, none e múltiplos timestamps") {
        val lrc = "[ar:Test]\n[re:TTML Downloader]\n[00:05.00]<00:05.00>First <00:05.50>line\n[00:08.00]<00:08.00>Second <00:08.50>line\n[00:10.00]Backing part\n[00:12.00]Group part\n"
        val edited = LyricsVoiceEdit.apply(
            "x.lrc", lrc,
            mapOf(
                0 to LyricsVoiceEdit.VoiceTag.V1,
                1 to LyricsVoiceEdit.VoiceTag.V2,
                2 to LyricsVoiceEdit.VoiceTag.BG,
                3 to LyricsVoiceEdit.VoiceTag.GP,
            ),
        )
        yes(AppMark.inLrc(edited), "AppMark mantido")
        val lines = LyricsTimeline.parseText("x.lrc", edited)
        eq(lines.size, 3, "bg acoplado à linha de cima")
        eq(lines[0].side, LyricsTimeline.Side.LEFT, "v1")
        eq(lines[1].side, LyricsTimeline.Side.RIGHT, "v2")
        eq(lines[1].bgText, "Backing part", "bg na linha anterior")
        eq(lines[2].side, LyricsTimeline.Side.CENTER, "gp (D:)")
        eq(LrcInfo.of(edited).sync, Sync.WORD, "word-sync preservado")

        // Múltiplos timestamps numa mesma linha: editar só o segundo expande sem mexer no primeiro
        val multi = "[00:10.00][00:40.00]Chorus line\n"
        val multiEd = LyricsVoiceEdit.apply("x.lrc", multi, mapOf(1 to LyricsVoiceEdit.VoiceTag.V2))
        val mLines = LyricsTimeline.parseText("x.lrc", multiEd)
        eq(mLines.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT))
    }
    test("TTML e LRC: promover bg embutido (x-bg / [bg:]) para voz própria sem afetar a linha de cima") {
        val ttmlWithBg = std(
            "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">" +
                "<head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/></metadata></head>" +
                "<body dur=\"20.000\"><div begin=\"5.000\" end=\"12.000\">" +
                "<p begin=\"5.000\" end=\"10.000\" ttm:agent=\"v1\"><span begin=\"5.000\" end=\"7.000\">Main</span> <span begin=\"7.000\" end=\"8.500\">vocal</span> <span ttm:role=\"x-bg\"><span begin=\"8.500\" end=\"9.800\">(echo)</span></span></p>" +
                "</div></body></tt>"
        )
        val promotedT = LyricsVoiceEdit.apply("x.ttml", ttmlWithBg, emptyMap(), mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        val tLines = LyricsTimeline.parseText("x.ttml", promotedT)
        eq(tLines.size, 2, "bg virou linha própria no TTML")
        eq(tLines[0].text, "Main vocal", "linha principal intacta")
        eq(tLines[0].bgText, "", "bg saiu da linha principal")
        eq(tLines[0].side, LyricsTimeline.Side.LEFT, "principal continua v1")
        eq(tLines[1].text, "(echo)", "bg promovido para vocal principal")
        eq(tLines[1].side, LyricsTimeline.Side.RIGHT, "bg promovido virou v2")
        eq(TtmlInfo.of(promotedT).sync, Sync.WORD, "word-sync mantido")
        yes(!LyricsFormat.ttmlUnknown(promotedT), "XML válido")

        val lrcWithBg = "[00:05.00]<00:05.00>Main <00:06.00>vocal\n[bg: <00:07.00>(echo)]\n"
        val promotedL = LyricsVoiceEdit.apply("x.lrc", lrcWithBg, emptyMap(), mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        val lLines = LyricsTimeline.parseText("x.lrc", promotedL)
        eq(lLines.size, 2, "bg virou linha própria no LRC")
        eq(lLines[0].text, "Main vocal")
        eq(lLines[0].bgText, "")
        eq(lLines[1].text, "(echo)")
        eq(lLines[1].side, LyricsTimeline.Side.RIGHT)
    }
    test("TTML: prioriza type=\"group\" (v1000) sobre type=\"other\" (v2000) ao aplicar gp") {
        val bothGroups = std(
            "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">" +
                "<head><metadata>" +
                "<ttm:agent type=\"person\" xml:id=\"v1\"/>" +
                "<ttm:agent type=\"other\" xml:id=\"v2000\"/>" +
                "<ttm:agent type=\"group\" xml:id=\"v1000\"/>" +
                "</metadata></head>" +
                "<body dur=\"20.000\"><div begin=\"5.000\" end=\"10.000\">" +
                "<p begin=\"5.000\" end=\"8.000\" ttm:agent=\"v1\">Chorus line</p>" +
                "</div></body></tt>"
        )
        val edited = LyricsVoiceEdit.apply("x.ttml", bothGroups, mapOf(0 to LyricsVoiceEdit.VoiceTag.GP))
        yes(edited.contains("ttm:agent=\"v1000\""), "escolheu v1000 em vez de v2000")
    }
    test("TTML e LRC: v4 e v5 são lidos e gravados fielmente") {
        val t = LyricsVoiceEdit.apply("x.ttml", baseTtml, mapOf(1 to LyricsVoiceEdit.VoiceTag.V4, 2 to LyricsVoiceEdit.VoiceTag.V5))
        eq(
            LyricsVoiceEdit.readTags("x.ttml", t),
            listOf(LyricsVoiceEdit.VoiceTag.V1, LyricsVoiceEdit.VoiceTag.V4, LyricsVoiceEdit.VoiceTag.V5, LyricsVoiceEdit.VoiceTag.V1, LyricsVoiceEdit.VoiceTag.V1),
            "readTags TTML lê v4 e v5",
        )
        val tLines = LyricsTimeline.parseText("x.ttml", t)
        eq(tLines[1].side, LyricsTimeline.Side.RIGHT, "v4 à direita")
        eq(tLines[2].side, LyricsTimeline.Side.LEFT, "v5 à esquerda")

        val lrc = "[00:05.00]Line one\n[00:08.00]Line two\n[00:11.00]Line three\n"
        val lEd = LyricsVoiceEdit.apply("x.lrc", lrc, mapOf(1 to LyricsVoiceEdit.VoiceTag.V4, 2 to LyricsVoiceEdit.VoiceTag.V5))
        eq(LyricsVoiceEdit.readTags("x.lrc", lEd), listOf(LyricsVoiceEdit.VoiceTag.NONE, LyricsVoiceEdit.VoiceTag.V4, LyricsVoiceEdit.VoiceTag.V5))
    }
    test("TTML relativo: promover x-bg com begin próprio preserva o tempo exato") {
        val relBg = std(
            "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">" +
                "<head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/></metadata></head>" +
                "<body dur=\"20.000\"><div begin=\"5.000\" end=\"15.000\">" +
                "<p begin=\"5.000\" end=\"12.000\" ttm:agent=\"v1\"><span begin=\"5.000\" end=\"7.000\">Lead</span> <span ttm:role=\"x-bg\" begin=\"8.000\" end=\"10.000\"><span begin=\"8.000\" end=\"10.000\">(reply)</span></span></p>" +
                "</div></body></tt>"
        )
        val promoted = LyricsVoiceEdit.apply("x.ttml", relBg, emptyMap(), mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        val lines = LyricsTimeline.parseText("x.ttml", promoted)
        eq(lines.size, 2)
        eq(lines[0].startMs, 5000L, "linha principal em 5s")
        eq(lines[1].startMs, 8000L, "bg promovido começa em 8s (não adiantou para 5s)")
        eq(lines[1].words.first().startMs, 8000L, "palavra do bg promovido começa em 8s")
    }
    test("TTML: virar bg remove ttm:agent e separa principal + bg embutido sem fundir") {
        val v2Line = LyricsVoiceEdit.apply("x.ttml", baseTtml, mapOf(1 to LyricsVoiceEdit.VoiceTag.V2))
        val asBg = LyricsVoiceEdit.apply("x.ttml", v2Line, mapOf(1 to LyricsVoiceEdit.VoiceTag.BG))
        val lines = LyricsTimeline.parseText("x.ttml", asBg)
        eq(lines[1].side, LyricsTimeline.Side.LEFT, "bg não mantém alinhamento à direita de v2")
        eq(lines[1].bgText, "Meet me")

        val combo = std(
            "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\">" +
                "<head><metadata><ttm:agent type=\"person\" xml:id=\"v1\"/></metadata></head>" +
                "<body dur=\"20.000\"><div begin=\"5.000\" end=\"12.000\">" +
                "<p begin=\"5.000\" end=\"10.000\" ttm:agent=\"v1\">Main part <span ttm:role=\"x-bg\">(echo part)</span></p>" +
                "</div></body></tt>"
        )
        val bothBg = LyricsVoiceEdit.apply("x.ttml", combo, mapOf(0 to LyricsVoiceEdit.VoiceTag.BG))
        val cLines = LyricsTimeline.parseText("x.ttml", bothBg)
        eq(cLines.size, 2, "principal e bg embutido ficaram em duas linhas bg separadas")
        eq(cLines[0].bgText, "Main part")
        eq(cLines[1].bgText, "(echo part)")
    }
    test("LRC: promover [bg:] sem word-sync avança +10ms e 1ª linha não vira bg") {
        val lrcNoWord = "[00:05.00]Main line\n[bg: (echo)]\n[00:10.00]Next line\n"
        val promoted = LyricsVoiceEdit.apply("x.lrc", lrcNoWord, emptyMap(), mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        val lines = LyricsTimeline.parseText("x.lrc", promoted)
        eq(lines.size, 3, "bg promovido sem word-sync não virou tradução")
        eq(lines[1].text, "(echo)")
        eq(lines[1].startMs, 5010L, "avançou +10ms")

        val firstBg = LyricsVoiceEdit.apply("x.lrc", "[00:05.00]First line\n[00:10.00]Second line\n", mapOf(0 to LyricsVoiceEdit.VoiceTag.BG))
        val fLines = LyricsTimeline.parseText("x.lrc", firstBg)
        eq(fLines.size, 2, "1ª linha do LRC não sumiu")
        eq(fLines[0].text, "First line")
    }
    test("LRC >= 60min ao promover [bg:] não soma +1h e multi-timestamp preserva tradução") {
        val lrc65 = "[65:10.00]Main line\n[bg: (echo)]\n"
        val promoted = LyricsVoiceEdit.apply("x.lrc", lrc65, emptyMap(), mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        val lines = LyricsTimeline.parseText("x.lrc", promoted)
        eq(lines.size, 2)
        eq(lines[1].startMs, 65L * 60_000 + 10_010L)

        val lrcMulti = "[00:10.00][00:40.00]Sample chorus\n[00:40.00]Tradução\n"
        val edited = LyricsVoiceEdit.apply("x.lrc", lrcMulti, mapOf(0 to LyricsVoiceEdit.VoiceTag.V2))
        val eLines = LyricsTimeline.parseText("x.lrc", edited)
        eq(eLines.size, 2)
        eq(eLines[1].translation, "Tradução")
    }
    test("TTML com comentário contendo <p> e tempos em frames edita a linha certa") {
        val tt = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttp="http://www.w3.org/ns/ttml#parameter" ttp:frameRate="30"><body><div><!-- <p>fake</p> --><p begin="30f" end="60f">First</p><p begin="90f" end="120f">Second</p></div></body></tt>"""
        val ed = LyricsVoiceEdit.apply("x.ttml", tt, mapOf(1 to LyricsVoiceEdit.VoiceTag.V2))
        val lines = LyricsTimeline.parseText("x.ttml", ed)
        eq(lines.map { it.side }, listOf(LyricsTimeline.Side.LEFT, LyricsTimeline.Side.RIGHT))
    }
}

fun testEdgeCasesMedium() {
    section("Edge cases de parsers, tags e LRC/TTML")
    test("Lrclib.placeholder aceita [HH:MM:SS.xx] além da duração") {
        val ph = "[01:00:05.00]Instrumental sample line\n"
        yes(Lrclib.placeholder(ph, 200.0), "1h no placeholder detectada como > 200s")
        yes(!Lrclib.placeholder("[00:01:05.00]Actual vocal line\n", 200.0), "1m05s dentro de 200s")
    }
    test("EmbeddedLyrics SYLT word-sync vs line-sync e ID3v2 Extended Header + frame len 0") {
        fun id3v24WithExtAndSylt(syltPairs: List<Pair<String, Int>>): ByteArray {
            val payload = ByteArrayOutputStream().apply {
                write(0); write('e'.code); write('n'.code); write('g'.code); write(2); write(1); write(0)
                for ((txt, ms) in syltPairs) {
                    write(txt.toByteArray(Charsets.ISO_8859_1)); write(0)
                    write((ms ushr 24) and 0xFF); write((ms ushr 16) and 0xFF); write((ms ushr 8) and 0xFF); write(ms and 0xFF)
                }
            }.toByteArray()
            val body = ByteArrayOutputStream().apply {
                // Extended Header synchsafe size = 6 (inclui os 4 bytes de tamanho)
                write(0); write(0); write(0); write(6); write(0); write(0)
                // Frame vazio TIT2 (len = 0) antes do SYLT
                write("TIT2".toByteArray()); write(0); write(0); write(0); write(0); write(0); write(0)
                // SYLT frame (ver 2.4 synchsafe)
                val sz = payload.size
                write("SYLT".toByteArray())
                write((sz ushr 21) and 0x7F); write((sz ushr 14) and 0x7F); write((sz ushr 7) and 0x7F); write(sz and 0x7F)
                write(0); write(0)
                write(payload)
            }.toByteArray()
            val total = body.size
            return ByteArrayOutputStream().apply {
                write("ID3".toByteArray()); write(4); write(0); write(0x40) // v2.4 + Extended Header flag
                write((total ushr 21) and 0x7F); write((total ushr 14) and 0x7F); write((total ushr 7) and 0x7F); write(total and 0x7F)
                write(body)
            }.toByteArray()
        }
        val wordMp3 = id3v24WithExtAndSylt(listOf("One " to 1000, "two" to 1500, "\nThree " to 2000, "four" to 2500))
        val wordOut = EmbeddedLyrics.read("a.mp3", ByteArrayInputStream(wordMp3)) ?: ""
        yes(wordOut.contains("<00:01.00>One "), "SYLT word-sync lido com Extended Header e len=0")
        yes(wordOut.contains("<00:01.50>two"), "SYLT segunda sílaba mantida")

        val lineMp3 = id3v24WithExtAndSylt(listOf("\nFirst line" to 1000, "\nSecond line" to 2000, "\nThird line" to 3000))
        val lineOut = EmbeddedLyrics.read("b.mp3", ByteArrayInputStream(lineMp3)) ?: ""
        yes(!lineOut.contains("<00:01.00>"), "SYLT todo quebrado por linha fica line-sync")
        yes(lineOut.contains("[00:02.00]Second line"), "SYLT segunda linha lida")
    }
    test("LyricsConvert: lrc:timing atualizado, bgMin < first, BOM em lrcToPlain e div aninhado") {
        val tt = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/ns" lrc:timing="Word"><body><div begin="00:00:02.000"><div><p begin="00:00:08.000" end="00:00:10.000"><span begin="00:00:00.000" end="00:00:01.000">Later</span></p><p begin="00:00:01.000" end="00:00:02.000">Earlier</p></div></div></body></tt>"""
        val lineTt = LyricsConvert.ttmlToLine(tt)
        yes(lineTt.contains("""lrc:timing="Line""""), "ttmlToLine atualiza lrc:timing")
        val plainTt = LyricsConvert.ttmlToPlain(tt)
        yes(plainTt.contains("""lrc:timing="None""""), "ttmlToPlain atualiza lrc:timing")
        yes(plainTt.indexOf("Earlier") < plainTt.indexOf("Later"), "div aninhado preserva ordem de tempo")

        val plainLrc = LyricsConvert.lrcToPlain("\uFEFF[ar:Sample Artist]\n[00:05.00]Hello line\n")
        yes(!plainLrc.contains("Sample Artist"), "BOM na linha 1 não quebra filtro de cabeçalho")
        eq(plainLrc.trim(), "Hello line")

        val lrcWithBgBefore = "[00:08.00]<00:08.00>Main\n[bg: <00:06.00>(early bg)]\n"
        val convTtml = LyricsConvert.lrcToTtml(lrcWithBgBefore)
        val parsed = LyricsTimeline.parseText("x.ttml", convTtml)
        eq(parsed[0].words.minOf { it.startMs }, 6000L, "bg antes da linha principal preserva 6s")
    }
    test("LyricsMerge: <metadata> com atributo, colisão v1000 e <p/> self-closing") {
        val newTtml = std("""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><head><metadata xml:lang="en"><ttm:agent type="person" xml:id="v1000"/></metadata></head><body><div><p begin="1.000" end="3.000" ttm:agent="v1000">Solo part</p><p begin="3.000" end="4.000"/><p begin="4.000" end="6.000" ttm:agent="v1000">Together now</p></div></body></tt>""")
        val oldLrc = "[00:01.00]Solo part\n[00:04.00]D: Together now\n"
        val merged = LyricsMerge.merge(newTtml, newTtml = true, "old.lrc", oldLrc)
        val lines = LyricsTimeline.parseText("x.ttml", merged.text)
        eq(lines.size, 2, "<p/> self-closing ignorado sem engolir linhas")
        eq(lines[0].side, LyricsTimeline.Side.LEFT)
        eq(lines[1].side, LyricsTimeline.Side.CENTER, "groupId diferente de v1000 aplicado")
    }
    test("TtmlInfo / LyricsTimeline: <p/> self-closing, x-translation fora de lineStarts e YRC com (") {
        val tt = std("""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="1.000" end="2.000"/><p begin="3.000" end="5.000">Hello world <span ttm:role="x-translation">Ola mundo</span></p></div></body></tt>""")
        val info = TtmlInfo.of(tt)
        eq(info.lineStarts.size, 1, "<p/> self-closing não engole <p> seguinte")
        eq(info.lineStarts[0].first, "Hello world", "x-translation não entra em lineStarts")
        val tLines = LyricsTimeline.parseText("x.ttml", tt)
        eq(tLines.size, 1)

        val yrc = "[1000,2000](1000,1000,0)(ooh) (2000,1000,0)yeah\n"
        val yLines = LyricsTimeline.parseText("x.yrc", yrc)
        eq(yLines.size, 1)
        eq(yLines[0].words.map { it.text }, listOf("(ooh)", "yeah"), "parênteses em YRC preservado")
    }
    test("WordLrc: [offset:], agrees com refrão repetido, e LrcInfo/AppMark com BOM") {
        val lrcOffset = "[offset:1000]\n[00:10.00]First line\n[00:20.00]Second line\n"
        val starts = WordLrc.lrcLineStarts(lrcOffset)
        eq(starts[0].second, 9.0, "[offset:1000] adianta em 1s como LyricsTimeline")

        val ref = listOf("Chorus line" to 10.0, "Verse line" to 14.0, "Bridge line" to 18.0, "Chorus line" to 22.0)
        val wl = listOf(
            WordLrc.Line("Chorus line", 10_000L, 12_000L, listOf(WordLrc.Word("Chorus ", 10_000L))),
            WordLrc.Line("Verse line", 14_000L, 16_000L, listOf(WordLrc.Word("Verse ", 14_000L))),
            WordLrc.Line("Bridge line", 18_000L, 20_000L, listOf(WordLrc.Word("Bridge ", 18_000L))),
            WordLrc.Line("Chorus line", 22_000L, 24_000L, listOf(WordLrc.Word("Chorus ", 22_000L))),
        )
        yes(WordLrc.agrees(wl, ref), "agrees casa refrão repetido por LCS")

        val bomLrc = "\uFEFF[re:TTML Downloader]\n[#:Converted from TTML]\n[00:05.00]v2:Sample\n"
        yes(AppMark.inLrc(bomLrc), "AppMark.inLrc com BOM na linha 1")
        yes(AppMark.convertedLrc(bomLrc), "AppMark.convertedLrc com BOM")
        val lInfo = LrcInfo.of(bomLrc)
        eq(lInfo.sync, Sync.LINE, "LrcInfo lê BOM na linha 1")
        eq(lInfo.voices, setOf("v2"))
    }
}

private fun testZarzAndItunes() {
    section("iTunes Search & Apple Music (Zarz)")
    test("ItunesSearch.parseTracks e pickTrack: prefere versão não-cleaned, álbum igual e duração ±2 s") {
        val json = """{
            "resultCount": 4,
            "results": [
                {"wrapperType":"track","trackId":101,"collectionId":900,"trackName":"Silver Horizon","artistName":"Echo Pilot","collectionName":"Skyline (Clean)","trackTimeMillis":200000,"trackExplicitness":"cleaned"},
                {"wrapperType":"track","trackId":102,"collectionId":901,"trackName":"Silver Horizon","artistName":"Echo Pilot","collectionName":"Other Compilation","trackTimeMillis":200100,"trackExplicitness":"explicit"},
                {"wrapperType":"track","trackId":103,"collectionId":902,"trackName":"Silver Horizon","artistName":"Echo Pilot","collectionName":"Skyline","trackTimeMillis":200400,"trackExplicitness":"explicit"},
                {"wrapperType":"track","trackId":104,"collectionId":903,"trackName":"Silver Horizon","artistName":"Echo Pilot","collectionName":"Skyline","trackTimeMillis":208000,"trackExplicitness":"explicit"}
            ]
        }"""
        val tracks = ItunesSearch.parseTracks(json)
        eq(tracks.size, 4)
        val picked = ItunesSearch.pickTrack(tracks, "Silver Horizon", "Echo Pilot", "Skyline", 200.0)
        eq(picked?.trackId, 103L, "deve escolher a faixa explícita do álbum certo dentro de ±2 s")
        val tooFar = ItunesSearch.pickTrack(tracks, "Silver Horizon", "Echo Pilot", "Skyline", 220.0)
        eq(tooFar, null, "fora de ±2 s deve retornar null")
    }
    test("ItunesSearch.parseAlbums e pickAlbums: escolhe edição compatível") {
        val json = """{
            "resultCount": 2,
            "results": [
                {"wrapperType":"collection","collectionId":501,"collectionName":"Skyline (Clean)","artistName":"Echo Pilot","trackCount":10,"collectionExplicitness":"cleaned"},
                {"wrapperType":"collection","collectionId":502,"collectionName":"Skyline (Deluxe Edition)","artistName":"Echo Pilot","trackCount":14,"collectionExplicitness":"explicit"}
            ]
        }"""
        val albums = ItunesSearch.parseAlbums(json)
        val picked = ItunesSearch.pickAlbums(albums, "Echo Pilot", "Skyline", expectedTrackCount = 12)
        eq(picked.firstOrNull()?.collectionId, 502L)
    }
    test("ZarzLyrics.parseJson: extrai TTML, syncType, isrc e durationSec") {
        val ok = """{
            "syncType": "Syllable",
            "ttmlContent": "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><p begin=\"00:01.000\" end=\"00:02.000\">Sample line</p></body></tt>",
            "trackInfo": {"isrc": "XX1234567890", "durationInMillis": 185000}
        }"""
        val res = ZarzLyrics.parseJson(ok)
        yes(res != null, "parseJson válido não pode ser null")
        eq(res!!.syncType, "Syllable")
        eq(res.isrc, "XX1234567890")
        eq(res.durationSec, 185.0)
        eq(ZarzLyrics.parseJson("""{"syncType":"Unsynced","ttmlContent":""}"""), null, "ttmlContent vazio retorna null")
    }
    test("Decision.choose aceita sourceLabel customizado") {
        val info = TtmlInfo.of(std(RAW_NONE))
        val lib = Lrclib.Lyrics("[00:10.00]Sample line\n", synced = true, id = 1L)
        val ch = Decision.choose(info, old = null, canWriteLrc = true, lib = lib, title = "Sample", note = "", sourceLabel = "Apple Music (Zarz)")
        yes(ch is Decision.Choice.Lrc && ch.how.contains("Apple Music (Zarz)"), "deve citar Apple Music (Zarz) na mensagem")
    }
}

private fun testCoronaFixes() {
    section("Correções da lista Corona")
    test("TtmlStandard: preserva prefixo <tt:tt>, detecta UNTIMED com namespace Apple e pai sem end") {
        val prefixed = """<tt:tt xmlns:tt="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><tt:body><tt:div begin="00:00:05.000" end="00:00:10.000"><tt:p begin="00:00:01.000" end="00:00:02.000">Bright morning light</tt:p></tt:div></tt:body></tt:tt>"""
        val apple = TtmlStandard.toApple(prefixed)
        yes(apple.contains("<tt:tt ") && !apple.contains("<tt xmlns"), "não deve corromper <tt:tt> para <tt")

        val appleUntimed = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="None"><body><div><p>Only plain sample</p></div></body></tt>"""
        eq(TtmlStandard.layout(appleUntimed), TtmlStandard.Layout.UNTIMED)

        val relNoParentEnd = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div begin="00:00:10.000"><p begin="00:00:01.000" end="00:00:03.000">Open sky</p></div></body></tt>"""
        eq(TtmlStandard.layout(relNoParentEnd), TtmlStandard.Layout.RELATIVE)
    }
    test("TtmlPrep: preserva &#39; em texto e remove entidades numéricas ilegais XML 1.0") {
        val raw = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin='00:01.000' end='00:02.000'>It&#39;s&#7;&#x0B; clear now</p></div></body></tt>"
        val prep = TtmlPrep.prepare(raw)
        yes(prep.contains("It&#39;s clear now") && !prep.contains("&#7;") && !prep.contains('\u0007') && !prep.contains('\u000B'), "&#39; mantido e entidades ilegais removidas")
    }
    test("Timeline e Shift: 4 partes hh:mm:ss:ff, dueto simultâneo e overflow decimal") {
        val frameLrc = "[01:02:03:25]First cue\n[01:02:05:10]Second cue\n"
        val lines = LyricsTimeline.parseText("a.lrc", frameLrc)
        eq(lines.size, 2)
        eq(lines[0].startMs, 3723250L)
        val shifted = LyricsShift.shiftLrc(frameLrc, 1000)
        yes(shifted.contains("[01:02:04:25]"), "shift preserva hh:mm:ss:ff")

        val duet = "[00:10.00]v1:Left singer line\n[00:10.00]v2:Right singer line\n"
        val duetLines = LyricsTimeline.parseText("a.lrc", duet)
        eq(duetLines.size, 2, "dueto simultâneo não vira tradução")
        eq(LyricsShift.formatLike("12.1234567890s", 12.25, 100), "12.250000s")
    }
    test("WordLrc: decodifica escapes \\n e \\\\ sem corromper e aceita lista indentada") {
        val yaml = "lines:\n  - text: First\\\\nSecond\n    start_ms: 1000\n    end_ms: 2500\n    words:\n    - text: \"First\\\\n\"\n      start_ms: 1000\n    - text: Second\n      start_ms: 1500\n"
        val parsed = WordLrc.parse(yaml)!!
        eq(parsed.size, 1)
        eq(parsed[0].words.size, 2)
        yes(parsed[0].text.contains("\\n"), "barra dupla vira literal \\n em vez de quebra de linha")
    }
    test("Uncensor & Merge: des-censura dentro de x-bg sem perder contexto") {
        val doc = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div begin="00:00:10.000" end="00:00:15.000"><p begin="00:00:00.000" end="00:00:04.000" ttm:agent="v1"><span begin="00:00:00.000" end="00:00:01.000">Watch</span> <span begin="00:00:01.000" end="00:00:02.000">this</span> <span ttm:role="x-bg"><span begin="00:00:02.500" end="00:00:03.500">d***</span></span> <span begin="00:00:03.500" end="00:00:04.000">now</span></p></div></body></tt>"""
        val res = Uncensor.apply(doc, "Watch this damn now")
        yes(res.replaced > 0 && res.text.contains("damn") && !res.text.contains("d***"), "palavra em x-bg foi trocada")
    }
    test("Lrclib: valida título/artista em pickFromSearch e corrige placeholder longo") {
        val body = """[
            {"id":1,"trackName":"Wrong Track","artistName":"Other Band","albumName":"Other","duration":200,"syncedLyrics":"[00:10.00]Other words"},
            {"id":2,"trackName":"Paper Lantern","artistName":"North Harbor","albumName":"Coast","duration":200,"syncedLyrics":"[00:10.00]Warm lantern glow"}
        ]"""
        val wrongFirst = Lrclib.pickFromSearch(body, 200.0, "Coast", title = "Paper Lantern", artist = "North Harbor")
        eq(wrongFirst.best?.id, 2L, "rejeita resultado de outra música mesmo com duração igual")
        yes(!Lrclib.placeholder("[01:02:05.00]Sample late line\n", 3800.0), "1h02m dentro de 3800s não é placeholder")
    }
    test("Tags: lê ISRC com hífens e desfaz unsync ID3v2") {
        val raw = byteArrayOf(0xFF.toByte(), 0x00.toByte(), 0x41, 0xFF.toByte(), 0x00.toByte(), 0xFF.toByte())
        val dec = com.vidal.ttmldownloader.scan.Tags.deunsync(raw)
        eq(dec.toList(), listOf(0xFF.toByte(), 0x41, 0xFF.toByte(), 0xFF.toByte()))
    }
    test("LrcInfo: múltiplos timestamps sem palavra inline não vira Word") {
        eq(LrcInfo.of("[00:10.00][00:45.00]Chorus line\n").sync, Sync.LINE)
        eq(LrcInfo.of("[00:10.00][00:45.00][01:20.00]Chorus line\n").sync, Sync.LINE)
        eq(LrcInfo.of("[00:10.00]Word [00:10.50]two\n").sync, Sync.WORD)
        eq(LrcInfo.of("[00:10.00][00:45.00]Word [00:10.50]two\n").sync, Sync.WORD)
    }
    test("LyricsVoiceEdit: promoção parcial de [bg:] em linha com múltiplos timestamps") {
        val src = "[00:10.00][00:40.00]Chorus line\n[bg: (echo)]\n"
        val edited = LyricsVoiceEdit.apply("x.lrc", src, edits = emptyMap(), bgEdits = mapOf(1 to LyricsVoiceEdit.VoiceTag.V2))
        val lines = LyricsTimeline.parseText("x.lrc", edited)
        eq(lines.size, 3)
        eq(lines[0].bgText, "(echo)")
        eq(lines[1].bgText, "")
        eq(lines[2].side, LyricsTimeline.Side.RIGHT)
        eq(lines[2].text, "(echo)")
    }
}

fun main(args: Array<String>) {
    println("Testes do TTML Downloader no computador (código do app, sem o Android)")
    testConverter(); testInfo(); testUncensor(); testUncensorLrc(); testWordLrc(); testTags(); testDecision(); testLrclibOffline(); testLrcRedSearchOffline(); testZarzAndItunes(); testTimeline(); testNewFormats(); testShift(); testVoiceEdit(); testAppMark(); testFormat(); testConvert(); testMerge(); testEdgeCasesMedium(); testCoronaFixes()
    if ("--online" in args) { testLrclibOnline(); testLrcRedSearchOnline() } else println("\n(sem --online: pulei os pedidos reais ao LRCLIB e ao lrc.red)")
    if ("--corpus" in args) testCorpus() else println("(sem --corpus: pulei os arquivos reais da biblioteca)")
    println("\nResultado: $pass ok, $fail com falha")
    failures.forEach { println("  - $it") }
    exitProcess(if (fail == 0) 0 else 1)
}
