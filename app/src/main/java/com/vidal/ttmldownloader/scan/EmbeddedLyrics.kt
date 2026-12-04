package com.vidal.ttmldownloader.scan

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Letra guardada dentro do arquivo de música, para a tela de letra quando a música não tem um
 * arquivo de letra ao lado. Devolve o texto (LRC quando a letra tem tempo; texto puro sem tempo):
 * - .mp3: ID3v2 SYLT (com tempo, em ms; vira LRC) ou USLT (texto, às vezes já em LRC);
 * - .flac, .ogg e .opus: comentário Vorbis LYRICS, SYNCEDLYRICS ou UNSYNCEDLYRICS;
 * - .m4a: item ©lyr.
 * Não depende do Android.
 */
object EmbeddedLyrics {

    fun read(name: String, input: InputStream): String? = input.use {
        val lower = name.lowercase()
        try {
            val s = DataInputStream(it.buffered())
            when {
                lower.endsWith(".mp3") -> id3(s)
                lower.endsWith(".flac") -> flac(s)
                lower.endsWith(".m4a") -> mp4(s)
                lower.endsWith(".opus") || lower.endsWith(".ogg") -> ogg(s)
                else -> null
            }
        } catch (_: java.io.EOFException) { null } catch (_: IndexOutOfBoundsException) { null }
    }?.replace("\r\n", "\n")?.replace('\r', '\n')?.trim()?.takeIf { it.isNotEmpty() }

    private val LRC_TIME = Regex("""^\[\d{1,3}:\d{2}""", RegexOption.MULTILINE)

    /**
     * A letra embutida tem tempos de LRC ("[mm:ss" no começo de uma linha): a tela de letra a lê
     * como LRC; sem eles, como texto. Antes era um regex da própria tela (o device-check o testava
     * carregando a classe da tela).
     */
    fun looksSynced(text: String): Boolean = LRC_TIME.containsMatchIn(text)

    // ---------------------------------------------------------------- MP3 (ID3v2)

    private fun synchsafe(b: ByteArray, p: Int) = ((b[p].toInt() and 0x7F) shl 21) or ((b[p + 1].toInt() and 0x7F) shl 14) or
        ((b[p + 2].toInt() and 0x7F) shl 7) or (b[p + 3].toInt() and 0x7F)
    private fun be32(b: ByteArray, p: Int) = ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
        ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)
    private fun be24(b: ByteArray, p: Int) = ((b[p].toInt() and 0xFF) shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p + 2].toInt() and 0xFF)

    private fun charset(enc: Int) = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }

    /** Fim de um texto terminado em zero (dois zeros alinhados no UTF-16). */
    private fun end(b: ByteArray, from: Int, to: Int, enc: Int): Int {
        var i = from
        if (enc == 1 || enc == 2) {
            while (i + 1 < to && !(b[i] == 0.toByte() && b[i + 1] == 0.toByte())) i += 2
            return minOf(i, to)
        }
        while (i < to && b[i] != 0.toByte()) i++
        return i
    }

    private fun str(b: ByteArray, from: Int, to: Int, enc: Int) =
        if (to <= from) "" else String(b, from, to - from, charset(enc)).trim('\u0000', '﻿')

    private fun id3(s: DataInputStream): String? {
        val h = ByteArray(10)
        s.readFully(h)
        if (String(h, 0, 3, Charsets.ISO_8859_1) != "ID3") return null
        val ver = h[3].toInt()
        val size = synchsafe(h, 6)
        if (size <= 0 || size > 64 * 1024 * 1024) return null
        val tag = ByteArray(size)
        s.readFully(tag)
        var synced: String? = null
        var plain: String? = null
        var p = 0
        if (ver >= 3 && (h[5].toInt() and 0x40) != 0) {
            if (tag.size < 4) return null
            p = if (ver == 4) synchsafe(tag, 0) else 4 + be32(tag, 0)
            if (p < 4 || p > tag.size) return null
        }
        val head = if (ver == 2) 6 else 10
        while (p + head <= tag.size) {
            val id = String(tag, p, if (ver == 2) 3 else 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val len = when (ver) { 2 -> be24(tag, p + 3); 4 -> synchsafe(tag, p + 4); else -> be32(tag, p + 4) }
            if (len < 0 || p + head + len > tag.size) break
            if (len == 0) { p += head; continue }
            val from = p + head; val to = from + len
            when (id) {
                "USLT", "ULT" -> if (plain == null) plain = uslt(tag, from, to)
                "SYLT", "SLT" -> if (synced == null) synced = sylt(tag, from, to)
            }
            p = to
        }
        return synced ?: plain
    }

    /** USLT: codificação, idioma (3), descrição terminada em zero, texto. */
    private fun uslt(b: ByteArray, from: Int, to: Int): String? {
        if (to - from < 5) return null
        val enc = b[from].toInt()
        val descEnd = end(b, from + 4, to, enc)
        val textStart = descEnd + if (enc == 1 || enc == 2) 2 else 1
        return str(b, textStart, to, enc).takeIf { it.isNotBlank() }
    }

    /**
     * SYLT: codificação, idioma, formato do tempo (2 = ms), tipo, descrição; depois pares de texto
     * terminado em zero + tempo (4 bytes). Cada par vira uma linha do LRC; se a maioria dos textos
     * começa com quebra de linha, os outros são pedaços da mesma linha (tempo por palavra).
     */
    private fun sylt(b: ByteArray, from: Int, to: Int): String? {
        if (to - from < 7) return null
        val enc = b[from].toInt()
        if (b[from + 4].toInt() != 2) return null // tempos em quadros MPEG: não dá para converter sem o áudio
        val zero = if (enc == 1 || enc == 2) 2 else 1
        var p = end(b, from + 6, to, enc) + zero
        val items = mutableListOf<Pair<String, Long>>()
        while (p < to) {
            val e = end(b, p, to, enc)
            if (e + zero + 4 > to) break
            val text = if (e > p) String(b, p, e - p, charset(enc)).replace("﻿", "") else ""
            val time = be32(b, e + zero).toLong() and 0xFFFFFFFFL
            items += text to time
            p = e + zero + 4
        }
        if (items.isEmpty()) return null
        val breaks = items.count { it.first.startsWith("\n") || it.first.startsWith("\r") }
        val hasWordPieces = breaks in 1 until items.size && items.drop(1).any { !it.first.startsWith("\n") && !it.first.startsWith("\r") }
        val out = StringBuilder()
        if (hasWordPieces) {
            // Texto corrido com quebras: cada quebra começa uma linha; os pedaços ganham <tempo>
            for ((text, time) in items) {
                val t = text.trimStart('\n', '\r')
                if (text.length != t.length || out.isEmpty()) { if (out.isNotEmpty()) out.append('\n'); out.append(ts(time, '[', ']')) }
                out.append(ts(time, '<', '>')).append(t)
            }
        } else for ((text, time) in items) {
            val t = text.trim()
            if (t.isNotEmpty()) out.append(ts(time, '[', ']')).append(t).append('\n')
        }
        return out.toString()
    }

    private fun ts(ms: Long, open: Char, close: Char) = String.format(Locale.ROOT, "%c%02d:%02d.%02d%c", open, ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10, close)

    // ---------------------------------------------------------------- FLAC e Ogg (comentários Vorbis)

    private fun le32(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
        ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)

    private fun skipFully(s: DataInputStream, n: Long) {
        var left = n
        while (left > 0) {
            val k = s.skip(left)
            if (k <= 0) { if (s.read() < 0) return; left -= 1 } else left -= k
        }
    }

    private fun flac(s: DataInputStream): String? {
        val magic = ByteArray(4); s.readFully(magic)
        if (String(magic, Charsets.US_ASCII) != "fLaC") return null
        while (true) {
            val h = s.readInt()
            val last = (h ushr 31) == 1
            val type = (h ushr 24) and 0x7F
            val len = h and 0xFFFFFF
            if (type == 4) { val block = ByteArray(len); s.readFully(block); return vorbis(block) }
            skipFully(s, len.toLong())
            if (last) return null
        }
    }

    /** Comentários Vorbis: a letra com tempo (SYNCEDLYRICS, ou LYRICS em LRC) antes da sem tempo. */
    private fun vorbis(b: ByteArray): String? {
        if (b.size < 4) return null
        var p = 0
        val vendor = le32(b, p)
        if (vendor < 0 || vendor > b.size - 8) return null
        p += 4 + vendor
        val count = le32(b, p); p += 4
        if (count < 0) return null
        val found = mutableListOf<String>()
        for (i in 0 until count) {
            if (p + 4 > b.size) break
            val l = le32(b, p)
            if (l < 0 || l > b.size - (p + 4)) break
            p += 4
            val c = String(b, p, l, Charsets.UTF_8); p += l
            val eq = c.indexOf('=')
            if (eq > 0 && c.substring(0, eq).uppercase() in setOf("LYRICS", "SYNCEDLYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")) found += c.substring(eq + 1)
        }
        return found.firstOrNull { LRC_TIME.containsMatchIn(it) } ?: found.firstOrNull { it.isNotBlank() }
    }

    private fun ogg(s: DataInputStream): String? {
        val head = ByteArray(27)
        var serial: Int? = null
        val packet = ByteArrayOutputStream()
        var index = 0
        while (true) {
            s.readFully(head)
            if (String(head, 0, 4, Charsets.ISO_8859_1) != "OggS") return null
            val pageSerial = le32(head, 14)
            val segments = head[26].toInt() and 0xFF
            val table = ByteArray(segments); s.readFully(table)
            val bodySize = table.sumOf { it.toInt() and 0xFF }
            if (serial != null && pageSerial != serial) { skipFully(s, bodySize.toLong()); continue }
            serial = pageSerial
            val body = ByteArray(bodySize); s.readFully(body)
            var p = 0
            for (seg in table) {
                val len = seg.toInt() and 0xFF
                if (index == 1) { if (packet.size() + len > 64 * 1024 * 1024) return null; packet.write(body, p, len) }
                p += len
                if (len < 255) {
                    if (index == 1) {
                        val b = packet.toByteArray()
                        val skip = when {
                            b.size >= 8 && String(b, 0, 8, Charsets.ISO_8859_1) == "OpusTags" -> 8
                            b.size >= 7 && b[0].toInt() == 3 && String(b, 1, 6, Charsets.ISO_8859_1) == "vorbis" -> 7
                            else -> return null
                        }
                        return vorbis(b.copyOfRange(skip, b.size))
                    }
                    index++
                }
            }
        }
    }

    // ---------------------------------------------------------------- MP4 / M4A

    private fun mp4(s: DataInputStream): String? {
        // O moov costuma vir no começo; quando vem depois do áudio, só procura até 16 MB (a leitura
        // roda na abertura da tela de letra e não pode demorar)
        var skipped = 0L
        while (true) {
            val size32 = s.readInt().toLong() and 0xFFFFFFFFL
            val h = ByteArray(4); s.readFully(h)
            val t = String(h, Charsets.ISO_8859_1)
            var header = 8L
            val size = when (size32) { 1L -> { header = 16; s.readLong() }; 0L -> return null; else -> size32 }
            if (size < header) return null
            val body = size - header
            if (t == "moov") {
                if (body > 64L * 1024 * 1024) return null
                val b = ByteArray(body.toInt()); s.readFully(b)
                return moov(b)
            }
            skipped += body
            if (skipped > 16L * 1024 * 1024) return null
            skipFully(s, body)
        }
    }

    private fun children(b: ByteArray, from: Int, to: Int): List<Triple<String, Int, Int>> {
        val out = mutableListOf<Triple<String, Int, Int>>()
        var p = from
        while (p + 8 <= to) {
            var size = be32(b, p).toLong() and 0xFFFFFFFFL
            var header = 8
            if (size == 1L) {
                if (p + 16 > to) break
                size = (be32(b, p + 8).toLong() shl 32) or (be32(b, p + 12).toLong() and 0xFFFFFFFFL); header = 16
            } else if (size == 0L) size = (to - p).toLong()
            if (size < header || p + size > to) break
            out += Triple(String(b, p + 4, 4, Charsets.ISO_8859_1), p + header, (p + size).toInt())
            p = (p + size).toInt()
        }
        return out
    }

    private fun moov(b: ByteArray): String? {
        val udta = children(b, 0, b.size).firstOrNull { it.first == "udta" } ?: return null
        val meta = children(b, udta.second, udta.third).firstOrNull { it.first == "meta" } ?: return null
        val start = if (meta.third - meta.second >= 8 && String(b, meta.second + 4, 4, Charsets.ISO_8859_1) == "hdlr") meta.second else meta.second + 4
        val ilst = children(b, start, meta.third).firstOrNull { it.first == "ilst" } ?: return null
        val lyr = "©lyr"
        val item = children(b, ilst.second, ilst.third).firstOrNull { it.first == lyr } ?: return null
        val d = children(b, item.second, item.third).firstOrNull { it.first == "data" } ?: return null
        return if (d.third - d.second < 8) null else String(b, d.second + 8, d.third - d.second - 8, Charsets.UTF_8)
    }

    // ---------------------------------------------------------------- Escrita (FLAC, MP3, M4A, Ogg/Opus)

    private val LYRICS_KEYS = setOf("LYRICS", "SYNCEDLYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")

    /**
     * Grava [newLyrics] dentro do arquivo de áudio ([input] -> [output]), preservando o áudio
     * e os outros metadados sem carregar o arquivo inteiro na memória.
     */
    fun write(name: String, input: InputStream, output: OutputStream, newLyrics: String) {
        val lower = name.lowercase()
        when {
            lower.endsWith(".mp3") -> writeId3(input, output, newLyrics)
            lower.endsWith(".flac") -> writeFlac(input, output, newLyrics)
            lower.endsWith(".m4a") -> writeMp4(input, output, newLyrics)
            lower.endsWith(".opus") || lower.endsWith(".ogg") -> writeOgg(input, output, newLyrics)
            else -> error("Unsupported audio format: $name")
        }
        output.flush()
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
        }
    }

    private fun putBe32(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun putLe32(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun putSynchsafe(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 21) and 0x7F)
        out.write((v ushr 14) and 0x7F)
        out.write((v ushr 7) and 0x7F)
        out.write(v and 0x7F)
    }

    private fun rebuildVorbis(old: ByteArray?, newLyrics: String): ByteArray {
        var vendor = "TTML Studio".toByteArray(Charsets.UTF_8)
        val comments = mutableListOf<ByteArray>()
        if (old != null && old.size >= 8) {
            var p = 0
            val vLen = le32(old, p)
            if (vLen >= 0 && p + 4 + vLen + 4 <= old.size) {
                vendor = old.copyOfRange(p + 4, p + 4 + vLen)
                p += 4 + vLen
                val count = le32(old, p); p += 4
                if (count >= 0) {
                    for (i in 0 until count) {
                        if (p + 4 > old.size) break
                        val l = le32(old, p)
                        if (l < 0 || p + 4 + l > old.size) break
                        p += 4
                        val raw = old.copyOfRange(p, p + l)
                        p += l
                        val s = String(raw, Charsets.UTF_8)
                        val eq = s.indexOf('=')
                        if (eq <= 0 || s.substring(0, eq).uppercase() !in LYRICS_KEYS) {
                            comments += raw
                        }
                    }
                }
            }
        }
        if (newLyrics.isNotEmpty()) {
            comments += ("LYRICS=$newLyrics").toByteArray(Charsets.UTF_8)
        }
        val out = ByteArrayOutputStream(vendor.size + newLyrics.length + 128)
        putLe32(out, vendor.size)
        out.write(vendor)
        putLe32(out, comments.size)
        for (c in comments) {
            putLe32(out, c.size)
            out.write(c)
        }
        return out.toByteArray()
    }

    private fun writeFlac(input: InputStream, output: OutputStream, newLyrics: String) {
        val s = DataInputStream(input.buffered())
        val magic = ByteArray(4); s.readFully(magic)
        if (String(magic, Charsets.US_ASCII) != "fLaC") error("Not a FLAC file")
        val kept = mutableListOf<Pair<Int, ByteArray>>()
        var oldVorbis: ByteArray? = null
        while (true) {
            val h = s.readInt()
            val last = (h ushr 31) == 1
            val type = (h ushr 24) and 0x7F
            val len = h and 0xFFFFFF
            val block = ByteArray(len); s.readFully(block)
            when (type) {
                4 -> if (oldVorbis == null) oldVorbis = block
                1 -> {} // descarta PADDING antigo
                else -> kept += type to block
            }
            if (last) break
        }
        val newVorbis = rebuildVorbis(oldVorbis, newLyrics)
        if (newVorbis.size > 0xFFFFFF) error("Embedded lyrics exceed FLAC metadata block size")
        val finalBlocks = mutableListOf<Pair<Int, ByteArray>>()
        if (kept.isNotEmpty() && kept[0].first == 0) {
            finalBlocks += kept[0]
            finalBlocks += 4 to newVorbis
            for (i in 1 until kept.size) finalBlocks += kept[i]
        } else {
            finalBlocks += 4 to newVorbis
            finalBlocks += kept
        }
        output.write(magic)
        for ((i, pair) in finalBlocks.withIndex()) {
            val (type, data) = pair
            val lastBit = if (i == finalBlocks.lastIndex) 0x80 else 0
            output.write(lastBit or (type and 0x7F))
            output.write((data.size ushr 16) and 0xFF)
            output.write((data.size ushr 8) and 0xFF)
            output.write(data.size and 0xFF)
            output.write(data)
        }
        copyStream(s, output)
    }

    private fun writeId3(input: InputStream, output: OutputStream, newLyrics: String) {
        val s = input.buffered()
        val h = ByteArray(10)
        var read = 0
        while (read < 10) {
            val n = s.read(h, read, 10 - read)
            if (n < 0) break
            read += n
        }
        val hasId3 = read == 10 && String(h, 0, 3, Charsets.ISO_8859_1) == "ID3"
        val ver: Int
        val rev: Int
        val outFlags: Int
        val keptFrames = mutableListOf<ByteArray>()
        if (hasId3) {
            ver = h[3].toInt() and 0xFF
            rev = h[4].toInt() and 0xFF
            val flags = h[5].toInt() and 0xFF
            if (ver != 3 && ver != 4) error("Unsupported ID3v2.$ver tag")
            if ((flags and 0x80) != 0) error("Unsynchronised ID3v2 tag is not supported")
            outFlags = flags and 0x2F // limpa unsync, extended header e footer
            val size = synchsafe(h, 6)
            if (size < 0 || size > 64 * 1024 * 1024) error("Invalid ID3v2 tag size")
            val tag = ByteArray(size)
            DataInputStream(s).readFully(tag)
            var p = 0
            if ((flags and 0x40) != 0) {
                if (tag.size < 4) error("Invalid ID3v2 extended header")
                p = if (ver == 4) synchsafe(tag, 0) else 4 + be32(tag, 0)
                if (p < 4 || p > tag.size) error("Invalid ID3v2 extended header")
            }
            while (p + 10 <= tag.size) {
                if (tag[p] == 0.toByte()) break
                val id = String(tag, p, 4, Charsets.ISO_8859_1)
                val len = if (ver == 4) synchsafe(tag, p + 4) else be32(tag, p + 4)
                if (len < 0 || p + 10 + len > tag.size) break
                if (len > 0 && id != "USLT" && id != "SYLT") {
                    keptFrames += tag.copyOfRange(p, p + 10 + len)
                }
                p += 10 + len
            }
        } else {
            ver = 4; rev = 0; outFlags = 0
        }
        val usltPayload = ByteArrayOutputStream(newLyrics.length * 2 + 16)
        if (ver == 4) {
            usltPayload.write(3) // UTF-8
            usltPayload.write(byteArrayOf('e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0))
            usltPayload.write(newLyrics.toByteArray(Charsets.UTF_8))
        } else {
            usltPayload.write(1) // UTF-16 com BOM
            usltPayload.write(byteArrayOf('e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0, 0))
            usltPayload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            usltPayload.write(newLyrics.toByteArray(Charsets.UTF_16LE))
        }
        val payloadBytes = usltPayload.toByteArray()
        val usltFrame = ByteArrayOutputStream(10 + payloadBytes.size)
        usltFrame.write("USLT".toByteArray(Charsets.ISO_8859_1))
        if (ver == 4) putSynchsafe(usltFrame, payloadBytes.size) else putBe32(usltFrame, payloadBytes.size)
        usltFrame.write(0); usltFrame.write(0)
        usltFrame.write(payloadBytes)
        val usltBytes = usltFrame.toByteArray()

        val totalBodySize = keptFrames.sumOf { it.size } + usltBytes.size
        val header = ByteArrayOutputStream(10)
        header.write("ID3".toByteArray(Charsets.ISO_8859_1))
        header.write(ver); header.write(rev); header.write(outFlags)
        putSynchsafe(header, totalBodySize)
        output.write(header.toByteArray())
        for (f in keptFrames) output.write(f)
        output.write(usltBytes)
        if (!hasId3 && read > 0) output.write(h, 0, read)
        copyStream(s, output)
    }

    private fun mp4Box(type: String, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + body.size)
        putBe32(out, 8 + body.size)
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        return out.toByteArray()
    }

    private fun buildLyrItem(newLyrics: String): ByteArray {
        val textBytes = newLyrics.toByteArray(Charsets.UTF_8)
        val dataBody = ByteArrayOutputStream(8 + textBytes.size)
        putBe32(dataBody, 1) // UTF-8 text
        putBe32(dataBody, 0)
        dataBody.write(textBytes)
        return mp4Box("©lyr", mp4Box("data", dataBody.toByteArray()))
    }

    private class BoxSpan(val type: String, val boxStart: Int, val bodyStart: Int, val end: Int)

    private fun boxSpans(b: ByteArray, from: Int, to: Int): List<BoxSpan> {
        val out = mutableListOf<BoxSpan>()
        var p = from
        while (p + 8 <= to) {
            var size = be32(b, p).toLong() and 0xFFFFFFFFL
            var header = 8
            if (size == 1L) {
                if (p + 16 > to) break
                size = (be32(b, p + 8).toLong() shl 32) or (be32(b, p + 12).toLong() and 0xFFFFFFFFL); header = 16
            } else if (size == 0L) size = (to - p).toLong()
            if (size < header || p + size > to) break
            out += BoxSpan(String(b, p + 4, 4, Charsets.ISO_8859_1), p, p + header, (p + size).toInt())
            p = (p + size).toInt()
        }
        return out
    }

    private fun editMp4Ilst(b: ByteArray, from: Int, to: Int, newLyrics: String): ByteArray {
        val out = ByteArrayOutputStream((to - from) + newLyrics.length + 32)
        for (c in boxSpans(b, from, to)) {
            if (c.type != "©lyr") {
                out.write(b, c.boxStart, c.end - c.boxStart)
            }
        }
        if (newLyrics.isNotEmpty()) out.write(buildLyrItem(newLyrics))
        return mp4Box("ilst", out.toByteArray())
    }

    private fun editMp4Meta(b: ByteArray, from: Int, to: Int, newLyrics: String): ByteArray {
        val hasHdlrAtStart = to - from >= 8 && String(b, from + 4, 4, Charsets.ISO_8859_1) == "hdlr"
        val start = if (hasHdlrAtStart) from else from + 4
        val out = ByteArrayOutputStream((to - from) + newLyrics.length + 64)
        if (!hasHdlrAtStart && to - from >= 4) out.write(b, from, 4) else out.write(ByteArray(4))
        var sawIlst = false
        for (c in boxSpans(b, start, to)) {
            if (c.type == "ilst") {
                sawIlst = true
                out.write(editMp4Ilst(b, c.bodyStart, c.end, newLyrics))
            } else {
                out.write(b, c.boxStart, c.end - c.boxStart)
            }
        }
        if (!sawIlst) out.write(mp4Box("ilst", if (newLyrics.isNotEmpty()) buildLyrItem(newLyrics) else ByteArray(0)))
        return mp4Box("meta", out.toByteArray())
    }

    private fun defaultMp4Hdlr(): ByteArray {
        val out = ByteArrayOutputStream(25)
        putBe32(out, 0) // version + flags
        putBe32(out, 0) // pre_defined
        out.write("mdir".toByteArray(Charsets.ISO_8859_1))
        out.write("appl".toByteArray(Charsets.ISO_8859_1))
        putBe32(out, 0); putBe32(out, 0); putBe32(out, 0)
        out.write(0)
        return mp4Box("hdlr", out.toByteArray())
    }

    private fun editMp4Udta(b: ByteArray, from: Int, to: Int, newLyrics: String): ByteArray {
        val out = ByteArrayOutputStream((to - from) + newLyrics.length + 128)
        var sawMeta = false
        for (c in boxSpans(b, from, to)) {
            if (c.type == "meta") {
                sawMeta = true
                out.write(editMp4Meta(b, c.bodyStart, c.end, newLyrics))
            } else {
                out.write(b, c.boxStart, c.end - c.boxStart)
            }
        }
        if (!sawMeta) {
            val metaBody = ByteArrayOutputStream()
            metaBody.write(ByteArray(4))
            metaBody.write(defaultMp4Hdlr())
            metaBody.write(mp4Box("ilst", if (newLyrics.isNotEmpty()) buildLyrItem(newLyrics) else ByteArray(0)))
            out.write(mp4Box("meta", metaBody.toByteArray()))
        }
        return mp4Box("udta", out.toByteArray())
    }

    private fun editMp4MoovBody(b: ByteArray, newLyrics: String): ByteArray {
        val out = ByteArrayOutputStream(b.size + newLyrics.length + 160)
        var sawUdta = false
        for (c in boxSpans(b, 0, b.size)) {
            if (c.type == "udta") {
                sawUdta = true
                out.write(editMp4Udta(b, c.bodyStart, c.end, newLyrics))
            } else {
                out.write(b, c.boxStart, c.end - c.boxStart)
            }
        }
        if (!sawUdta) {
            val metaBody = ByteArrayOutputStream()
            metaBody.write(ByteArray(4))
            metaBody.write(defaultMp4Hdlr())
            metaBody.write(mp4Box("ilst", if (newLyrics.isNotEmpty()) buildLyrItem(newLyrics) else ByteArray(0)))
            out.write(mp4Box("udta", mp4Box("meta", metaBody.toByteArray())))
        }
        return mp4Box("moov", out.toByteArray())
    }

    private val MP4_CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl", "edts", "dinf")

    private fun shiftChunkOffsets(moovBox: ByteArray, from: Int, to: Int, oldMoovEnd: Long, delta: Long) {
        if (delta == 0L) return
        for (c in children(moovBox, from, to)) {
            when (c.first) {
                in MP4_CONTAINERS -> shiftChunkOffsets(moovBox, c.second, c.third, oldMoovEnd, delta)
                "stco" -> if (c.third - c.second >= 8) {
                    val count = be32(moovBox, c.second + 4)
                    var p = c.second + 8
                    for (i in 0 until count) {
                        if (p + 4 > c.third) break
                        val off = be32(moovBox, p).toLong() and 0xFFFFFFFFL
                        if (off >= oldMoovEnd) {
                            val updated = off + delta
                            if (updated < 0 || updated > 0xFFFFFFFFL) error("MP4 chunk offset overflow")
                            moovBox[p] = ((updated ushr 24) and 0xFF).toByte()
                            moovBox[p + 1] = ((updated ushr 16) and 0xFF).toByte()
                            moovBox[p + 2] = ((updated ushr 8) and 0xFF).toByte()
                            moovBox[p + 3] = (updated and 0xFF).toByte()
                        }
                        p += 4
                    }
                }
                "co64" -> if (c.third - c.second >= 8) {
                    val count = be32(moovBox, c.second + 4)
                    var p = c.second + 8
                    for (i in 0 until count) {
                        if (p + 8 > c.third) break
                        val hi = be32(moovBox, p).toLong() and 0xFFFFFFFFL
                        val lo = be32(moovBox, p + 4).toLong() and 0xFFFFFFFFL
                        val off = (hi shl 32) or lo
                        if (off >= oldMoovEnd) {
                            val updated = off + delta
                            if (updated < 0) error("MP4 chunk offset underflow")
                            moovBox[p] = ((updated ushr 56) and 0xFF).toByte()
                            moovBox[p + 1] = ((updated ushr 48) and 0xFF).toByte()
                            moovBox[p + 2] = ((updated ushr 40) and 0xFF).toByte()
                            moovBox[p + 3] = ((updated ushr 32) and 0xFF).toByte()
                            moovBox[p + 4] = ((updated ushr 24) and 0xFF).toByte()
                            moovBox[p + 5] = ((updated ushr 16) and 0xFF).toByte()
                            moovBox[p + 6] = ((updated ushr 8) and 0xFF).toByte()
                            moovBox[p + 7] = (updated and 0xFF).toByte()
                        }
                        p += 8
                    }
                }
            }
        }
    }

    private fun writeMp4(input: InputStream, output: OutputStream, newLyrics: String) {
        val s = DataInputStream(input.buffered())
        val buf = ByteArray(64 * 1024)
        var pos = 0L
        var sawMoov = false
        while (true) {
            val b0 = s.read()
            if (b0 < 0) break
            val h3 = ByteArray(7)
            s.readFully(h3)
            val hdr8 = byteArrayOf(b0.toByte(), h3[0], h3[1], h3[2], h3[3], h3[4], h3[5], h3[6])
            val size32 = be32(hdr8, 0).toLong() and 0xFFFFFFFFL
            val type = String(hdr8, 4, 4, Charsets.ISO_8859_1)
            val extHdr: ByteArray?
            val headerLen: Long
            val totalSize: Long
            when (size32) {
                1L -> {
                    extHdr = ByteArray(8); s.readFully(extHdr)
                    headerLen = 16L
                    val hi = be32(extHdr, 0).toLong() and 0xFFFFFFFFL
                    val lo = be32(extHdr, 4).toLong() and 0xFFFFFFFFL
                    totalSize = (hi shl 32) or lo
                }
                0L -> {
                    extHdr = null
                    headerLen = 8L
                    totalSize = -1L
                }
                else -> {
                    extHdr = null
                    headerLen = 8L
                    totalSize = size32
                }
            }
            if (type == "moov") {
                sawMoov = true
                if (totalSize < headerLen || totalSize - headerLen > 64L * 1024 * 1024) error("Invalid MP4 moov atom")
                val bodyLen = (totalSize - headerLen).toInt()
                val oldBody = ByteArray(bodyLen); s.readFully(oldBody)
                val newMoov = editMp4MoovBody(oldBody, newLyrics)
                val oldMoovEnd = pos + totalSize
                val delta = newMoov.size.toLong() - totalSize
                shiftChunkOffsets(newMoov, 8, newMoov.size, oldMoovEnd, delta)
                output.write(newMoov)
                pos += totalSize
            } else {
                output.write(hdr8)
                if (extHdr != null) output.write(extHdr)
                if (totalSize < 0L) {
                    copyStream(s, output)
                    break
                }
                var left = totalSize - headerLen
                while (left > 0) {
                    val n = s.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) error("Unexpected end of MP4 file")
                    output.write(buf, 0, n)
                    left -= n
                }
                pos += totalSize
            }
        }
        if (!sawMoov) error("MP4 moov atom not found")
    }

    private val OGG_CRC = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if ((r and Int.MIN_VALUE) != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    private fun oggCrc(page: ByteArray): Int {
        var crc = 0
        for (b in page) crc = (crc shl 8) xor OGG_CRC[((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
        return crc
    }

    private fun writeLe32To(dst: ByteArray, pos: Int, v: Int) {
        dst[pos] = (v and 0xFF).toByte()
        dst[pos + 1] = ((v ushr 8) and 0xFF).toByte()
        dst[pos + 2] = ((v ushr 16) and 0xFF).toByte()
        dst[pos + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun buildOggPage(
        headerType: Int,
        granule: Long,
        serial: Int,
        seq: Int,
        segments: List<Int>,
        data: ByteArray,
        offset: Int,
        len: Int,
    ): ByteArray {
        val page = ByteArray(27 + segments.size + len)
        page[0] = 'O'.code.toByte(); page[1] = 'g'.code.toByte(); page[2] = 'g'.code.toByte(); page[3] = 'S'.code.toByte()
        page[4] = 0
        page[5] = headerType.toByte()
        for (k in 0 until 8) page[6 + k] = ((granule ushr (k * 8)) and 0xFF).toByte()
        writeLe32To(page, 14, serial)
        writeLe32To(page, 18, seq)
        // CRC 22..25 zerado antes do cálculo
        page[26] = segments.size.toByte()
        for (i in segments.indices) page[27 + i] = segments[i].toByte()
        System.arraycopy(data, offset, page, 27 + segments.size, len)
        writeLe32To(page, 22, oggCrc(page))
        return page
    }

    private class OggPage(val head: ByteArray, val table: ByteArray, val body: ByteArray) {
        val serial get() = le32(head, 14)
        val seq get() = le32(head, 18)
        fun writeWithSeq(output: OutputStream, newSeq: Int) {
            if (newSeq == seq) {
                output.write(head); output.write(table); output.write(body)
                return
            }
            val page = ByteArray(head.size + table.size + body.size)
            System.arraycopy(head, 0, page, 0, head.size)
            System.arraycopy(table, 0, page, head.size, table.size)
            System.arraycopy(body, 0, page, head.size + table.size, body.size)
            writeLe32To(page, 18, newSeq)
            page[22] = 0; page[23] = 0; page[24] = 0; page[25] = 0
            writeLe32To(page, 22, oggCrc(page))
            output.write(page)
        }
    }

    private fun readOggPage(s: DataInputStream): OggPage? {
        val b0 = s.read()
        if (b0 < 0) return null
        val head = ByteArray(27)
        head[0] = b0.toByte()
        s.readFully(head, 1, 26)
        if (String(head, 0, 4, Charsets.ISO_8859_1) != "OggS") error("Invalid Ogg page")
        val segCount = head[26].toInt() and 0xFF
        val table = ByteArray(segCount); s.readFully(table)
        val bodySize = table.sumOf { it.toInt() and 0xFF }
        val body = ByteArray(bodySize); s.readFully(body)
        return OggPage(head, table, body)
    }

    private fun writeOgg(input: InputStream, output: OutputStream, newLyrics: String) {
        val s = DataInputStream(input.buffered())
        val page0 = readOggPage(s) ?: error("Empty Ogg stream")
        page0.writeWithSeq(output, page0.seq)
        val streamSerial = page0.serial

        // Lê páginas até montar o pacote 1 (OpusTags / vorbis comment)
        val packet = ByteArrayOutputStream()
        var oldCommentPages = 0
        var lastSeq = page0.seq
        var leftoverData = ByteArray(0)
        var leftoverSegs = emptyList<Int>()
        var packetDone = false
        while (!packetDone) {
            val page = readOggPage(s) ?: error("Missing Ogg comment packet")
            if (page.serial != streamSerial) error("Multiplexed Ogg streams are not supported")
            oldCommentPages++
            lastSeq = page.seq
            var p = 0
            for ((idx, segByte) in page.table.withIndex()) {
                val len = segByte.toInt() and 0xFF
                if (packet.size() + len > 64 * 1024 * 1024) error("Ogg comment packet too large")
                packet.write(page.body, p, len)
                p += len
                if (len < 255) {
                    packetDone = true
                    if (idx + 1 < page.table.size) {
                        leftoverSegs = page.table.slice((idx + 1) until page.table.size).map { it.toInt() and 0xFF }
                        leftoverData = page.body.copyOfRange(p, page.body.size)
                    }
                    break
                }
            }
        }

        val oldPkt = packet.toByteArray()
        val prefixLen = when {
            oldPkt.size >= 8 && String(oldPkt, 0, 8, Charsets.ISO_8859_1) == "OpusTags" -> 8
            oldPkt.size >= 7 && oldPkt[0].toInt() == 3 && String(oldPkt, 1, 6, Charsets.ISO_8859_1) == "vorbis" -> 7
            else -> error("Unsupported Ogg stream")
        }
        val rebuiltComments = rebuildVorbis(oldPkt.copyOfRange(prefixLen, oldPkt.size), newLyrics)
        val newPkt = ByteArray(prefixLen + rebuiltComments.size)
        System.arraycopy(oldPkt, 0, newPkt, 0, prefixLen)
        System.arraycopy(rebuiltComments, 0, newPkt, prefixLen, rebuiltComments.size)

        // Segmenta newPkt em páginas de até 255 segmentos (65.025 bytes)
        val segs = mutableListOf<Int>()
        var rem = newPkt.size
        while (rem >= 255) { segs += 255; rem -= 255 }
        segs += rem

        var seq = page0.seq + 1
        var pktOff = 0
        var newCommentPages = 0
        var segPos = 0
        while (segPos < segs.size) {
            val endSeg = minOf(segPos + 255, segs.size)
            val chunkSegs = segs.subList(segPos, endSeg)
            val chunkLen = chunkSegs.sum()
            val isFirst = newCommentPages == 0
            val isLast = endSeg == segs.size
            val pageBytes = buildOggPage(
                headerType = if (isFirst) 0 else 1,
                granule = if (isLast) 0L else -1L,
                serial = streamSerial,
                seq = seq++,
                segments = chunkSegs,
                data = newPkt,
                offset = pktOff,
                len = chunkLen,
            )
            output.write(pageBytes)
            pktOff += chunkLen
            segPos = endSeg
            newCommentPages++
        }
        if (leftoverSegs.isNotEmpty()) {
            output.write(buildOggPage(0, 0L, streamSerial, seq++, leftoverSegs, leftoverData, 0, leftoverData.size))
            newCommentPages++
        }
        val pageDelta = newCommentPages - oldCommentPages
        while (true) {
            val page = readOggPage(s) ?: break
            val targetSeq = if (page.serial == streamSerial) page.seq + pageDelta else page.seq
            page.writeWithSeq(output, targetSeq)
        }
    }
}
