package com.vidal.ttmldownloader.scan

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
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
        val flags = h[5].toInt()
        val size = synchsafe(h, 6)
        if (size <= 0 || size > 64 * 1024 * 1024) return null
        val rawTag = ByteArray(size)
        s.readFully(rawTag)
        val tag = if (ver < 4 && (flags and 0x80) != 0) Tags.deunsync(rawTag) else rawTag
        var synced: String? = null
        var syncedUslt: String? = null
        var plain: String? = null
        var p = 0
        if (ver >= 3 && (flags and 0x40) != 0) {
            if (tag.size < 4) return null
            p = if (ver == 4) synchsafe(tag, 0) else 4 + be32(tag, 0)
            if (p < 4 || p > tag.size) return null
        }
        val head = if (ver == 2) 6 else 10
        while (p + head <= tag.size) {
            val id = String(tag, p, if (ver == 2) 3 else 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val len = when (ver) { 2 -> be24(tag, p + 3); 4 -> synchsafe(tag, p + 4); else -> be32(tag, p + 4) }
            if (len < 0 || len > tag.size - (p + head)) break
            if (len == 0) { p += head; continue }
            val to = p + head + len
            var from = p + head
            var data = tag
            var dTo = to
            if (ver == 4 && (id == "USLT" || id == "SYLT")) {
                val f2 = tag[p + 9].toInt()
                if ((f2 and 0x0C) != 0) { p = to; continue }
                if ((f2 and 0x40) != 0) from += 1
                if ((f2 and 0x01) != 0) from += 4
                if (from >= to) { p = to; continue }
                if ((f2 and 0x02) != 0 || (flags and 0x80) != 0) {
                    data = Tags.deunsync(tag, from, to)
                    from = 0
                    dTo = data.size
                }
            }
            when (id) {
                "USLT", "ULT" -> uslt(data, from, dTo)?.let { u ->
                    if (com.vidal.ttmldownloader.lyrics.LrcInfo.of(u).sync != com.vidal.ttmldownloader.lyrics.Sync.NONE) {
                        if (syncedUslt == null) syncedUslt = u
                    } else if (plain == null) {
                        plain = u
                    }
                }
                "SYLT", "SLT" -> if (synced == null) synced = sylt(data, from, dTo)
            }
            p = to
        }
        return synced ?: syncedUslt ?: plain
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
            if (eq > 0 && c.substring(0, eq).uppercase(java.util.Locale.ROOT) in setOf("LYRICS", "SYNCEDLYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")) found += c.substring(eq + 1)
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
            if (size < header || size > (to - p).toLong()) break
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
}
