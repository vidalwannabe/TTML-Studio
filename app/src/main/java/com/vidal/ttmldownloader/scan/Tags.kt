package com.vidal.ttmldownloader.scan

import java.io.DataInputStream
import java.io.InputStream

/**
 * Lê só as tags do arquivo de áudio para achar o ISRC. Não lê o áudio.
 * - .flac: comentário Vorbis ISRC;
 * - .mp3: ID3v2.2 (TRC), v2.3/v2.4 (TSRC) e, se não achar, a tag APEv2 no fim do arquivo (chave ISRC);
 * - .m4a: átomo moov/udta/meta/ilst, item "----:com.apple.iTunes:ISRC" ou, sem ele, "xid ";
 * - .opus (e .ogg com Vorbis): o pacote de comentários do Ogg (OpusTags ou Vorbis), com ISRC=.
 * Não depende do Android (dá para testar no computador).
 */
object Tags {

    /** Extensões das músicas que o app lista (Scanner e seletor de pastas). */
    val AUDIO_EXTENSIONS = listOf(".flac", ".mp3", ".m4a", ".opus", ".ogg")

    fun isAudio(name: String) = AUDIO_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) }

    private val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}\\d{7}")
    private val XID_ISRC = Regex("(?i)isrc:([A-Z0-9]{12})")

    /**
     * [tail]: lê os últimos n bytes do arquivo (para a tag APE do .mp3); nulo = sem APE.
     */
    fun isrc(name: String, input: InputStream, tail: ((Int) -> ByteArray?)? = null): String? = input.use {
        val lower = name.lowercase()
        try {
            when {
                lower.endsWith(".flac") -> flac(DataInputStream(it.buffered()))
                lower.endsWith(".mp3") -> valid(id3(DataInputStream(it.buffered()))) ?: tail?.let { t -> ape(t) }
                lower.endsWith(".m4a") -> mp4(DataInputStream(it.buffered()))
                lower.endsWith(".opus") || lower.endsWith(".ogg") -> ogg(DataInputStream(it.buffered()))
                else -> null
            }
        } catch (_: java.io.EOFException) { null
        } catch (_: IndexOutOfBoundsException) { null // tags corrompidas (FLAC): a música vai para a busca por título
        } catch (_: IllegalArgumentException) { null }
    }.let { valid(it) }

    /** O texto é um ISRC válido (12 caracteres: país, registrante, ano e número). */
    fun isIsrc(s: String): Boolean = s.matches(ISRC)

    private fun valid(s: String?): String? =
        s?.replace("-", "")?.trim()?.uppercase(java.util.Locale.ROOT)?.takeIf { it.matches(ISRC) }

    private fun skipFully(s: DataInputStream, n: Long) {
        var left = n
        while (left > 0) {
            val k = s.skip(left)
            if (k <= 0) {
                if (s.read() < 0) return
                left -= 1
            } else left -= k
        }
    }

    private fun flac(s: DataInputStream): String? {
        val magic = ByteArray(4)
        s.readFully(magic)
        if (String(magic, Charsets.US_ASCII) != "fLaC") return null
        while (true) {
            val h = s.readInt()
            val last = (h ushr 31) == 1
            val type = (h ushr 24) and 0x7F
            val len = h and 0xFFFFFF
            if (type == 4) {
                val block = ByteArray(len)
                s.readFully(block)
                return vorbis(block)
            }
            skipFully(s, len.toLong())
            if (last) return null
        }
    }

    private fun le32(b: ByteArray, p: Int): Int =
        (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
            ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)

    private fun vorbis(b: ByteArray): String? {
        var p = 0
        val vendor = le32(b, p); p += 4 + vendor
        val count = le32(b, p); p += 4
        repeat(count) {
            if (p + 4 > b.size) return null
            val l = le32(b, p); p += 4
            if (l < 0 || p + l > b.size) return null
            val c = String(b, p, l, Charsets.UTF_8); p += l
            val eq = c.indexOf('=')
            if (eq > 0 && c.substring(0, eq).equals("ISRC", ignoreCase = true)) return c.substring(eq + 1)
        }
        return null
    }

    private fun synchsafe(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0x7F) shl 21) or ((b[p + 1].toInt() and 0x7F) shl 14) or
            ((b[p + 2].toInt() and 0x7F) shl 7) or (b[p + 3].toInt() and 0x7F)

    private fun be32(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
            ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)

    private fun be24(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0xFF) shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p + 2].toInt() and 0xFF)

    private fun text(tag: ByteArray, p: Int, len: Int): String {
        val enc = tag[p].toInt()
        val cs = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
        return String(tag, p + 1, len - 1, cs).trim('\u0000', ' ')
    }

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
        val tag = if (ver < 4 && (flags and 0x80) != 0) deunsync(rawTag) else rawTag
        var p = 0
        if (ver >= 3 && (flags and 0x40) != 0) {
            if (tag.size < 4) return null
            p = if (ver == 4) synchsafe(tag, 0) else 4 + be32(tag, 0)
            if (p < 4 || p > tag.size) return null
        }
        if (ver == 2) {
            // ID3v2.2: frames com nome de 3 letras e tamanho de 3 bytes; o ISRC é o TRC
            var q = 0
            while (q + 6 <= tag.size) {
                val id = String(tag, q, 3, Charsets.ISO_8859_1)
                if (id[0] == '\u0000') break
                val len = be24(tag, q + 3)
                if (len < 0 || len > tag.size - (q + 6)) break
                if (len == 0) { q += 6; continue }
                if (id == "TRC") return text(tag, q + 6, len)
                q += 6 + len
            }
            return null
        }
        while (p + 10 <= tag.size) {
            val id = String(tag, p, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val len = if (ver >= 4) synchsafe(tag, p + 4) else be32(tag, p + 4)
            if (len < 0 || len > tag.size - (p + 10)) break
            if (len == 0) { p += 10; continue }
            val to = p + 10 + len
            if (id == "TSRC") {
                if (ver >= 4) {
                    val f2 = tag[p + 9].toInt()
                    if ((f2 and 0x0C) == 0) {
                        var off = p + 10
                        if ((f2 and 0x40) != 0) off += 1
                        if ((f2 and 0x01) != 0) off += 4
                        if (off < to) {
                            val d = if ((f2 and 0x02) != 0 || (flags and 0x80) != 0) deunsync(tag, off, to) else tag
                            val start = if (d === tag) off else 0
                            val dLen = if (d === tag) to - off else d.size
                            return text(d, start, dLen)
                        }
                    }
                } else {
                    return text(tag, p + 10, len)
                }
            }
            p = to
        }
        return null
    }

    // ---------------------------------------------------------------- Ogg (.opus e .ogg)

    /**
     * Lê as páginas Ogg ("OggS" + cabeçalho de 27 bytes + tabela de segmentos) do primeiro fluxo e
     * remonta os pacotes: um pacote termina num segmento com menos de 255 bytes e pode passar por
     * várias páginas (com fotos METADATA_BLOCK_PICTURE grandes). O segundo pacote tem os
     * comentários: "OpusTags" (Opus) ou 0x03 "vorbis" (Vorbis), seguidos do mesmo Vorbis comment do
     * FLAC (vendor e lista de comentários, little-endian).
     */
    private fun ogg(s: DataInputStream): String? {
        val head = ByteArray(27)
        var serial: Int? = null
        val packet = java.io.ByteArrayOutputStream()
        var index = 0 // número do pacote que está sendo montado
        while (true) {
            s.readFully(head)
            if (String(head, 0, 4, Charsets.ISO_8859_1) != "OggS") return null
            val pageSerial = le32(head, 14)
            val segments = head[26].toInt() and 0xFF
            val table = ByteArray(segments); s.readFully(table)
            val bodySize = table.sumOf { it.toInt() and 0xFF }
            if (serial != null && pageSerial != serial) { skipFully(s, bodySize.toLong()); continue } // outro fluxo
            serial = pageSerial
            val body = ByteArray(bodySize); s.readFully(body)
            var p = 0
            for (seg in table) {
                val len = seg.toInt() and 0xFF
                if (index == 1) {
                    if (packet.size() + len > 64 * 1024 * 1024) return null
                    packet.write(body, p, len)
                }
                p += len
                if (len < 255) {
                    // Fim de um pacote
                    if (index == 1) return comments(packet.toByteArray())
                    index++
                }
            }
        }
    }

    /** Pacote de comentários do Ogg: tira a marca (OpusTags ou 0x03 vorbis) e lê como Vorbis comment. */
    private fun comments(b: ByteArray): String? {
        val skip = when {
            b.size >= 8 && String(b, 0, 8, Charsets.ISO_8859_1) == "OpusTags" -> 8
            b.size >= 7 && b[0].toInt() == 3 && String(b, 1, 6, Charsets.ISO_8859_1) == "vorbis" -> 7
            else -> return null
        }
        return try { vorbis(b.copyOfRange(skip, b.size)) } catch (_: IndexOutOfBoundsException) { null }
    }

    // ---------------------------------------------------------------- APEv2 (fim do .mp3)

    /**
     * Tag APEv2: o rodapé de 32 bytes ("APETAGEX") fica no fim do arquivo ou logo antes da tag
     * ID3v1 (128 bytes, "TAG"). O tamanho do rodapé conta os itens e o próprio rodapé.
     */
    private fun ape(tail: (Int) -> ByteArray?): String? {
        val end = tail(160) ?: return null
        if (end.size < 32) return null
        val footer = listOf(end.size - 32, end.size - 160).firstOrNull { it >= 0 && String(end, it, 8, Charsets.ISO_8859_1) == "APETAGEX" } ?: return null
        val after = end.size - (footer + 32) // bytes depois do rodapé (0 ou os 128 do ID3v1)
        val size = le32(end, footer + 12)
        val count = le32(end, footer + 16)
        if (size < 32 || size > 16 * 1024 * 1024) return null
        val all = tail(size + after) ?: return null
        if (all.size < size + after) return null
        val items = all.size - after - size // começo dos itens
        var p = items
        val stop = all.size - after - 32
        repeat(count) {
            if (p + 8 > stop) return null
            val len = le32(all, p); p += 8 // tamanho do valor e flags
            var k = p
            while (k < stop && all[k] != 0.toByte()) k++
            if (k >= stop || len < 0 || k + 1 + len > stop) return null
            val key = String(all, p, k - p, Charsets.US_ASCII)
            val value = String(all, k + 1, len, Charsets.UTF_8)
            if (key.equals("ISRC", ignoreCase = true)) return value.trim('\u0000', ' ')
            p = k + 1 + len
        }
        return null
    }

    // ---------------------------------------------------------------- MP4 / M4A

    private fun type(b: ByteArray, p: Int) = String(b, p, 4, Charsets.ISO_8859_1)

    /** Procura o átomo moov (pulando os outros, como o mdat com o áudio) e lê o ISRC dele. */
    private fun mp4(s: DataInputStream): String? {
        while (true) {
            val size32 = s.readInt().toLong() and 0xFFFFFFFFL
            val h = ByteArray(4); s.readFully(h)
            val t = String(h, Charsets.ISO_8859_1)
            var header = 8L
            val size = when (size32) {
                1L -> { header = 16; s.readLong() }
                0L -> return null // vai até o fim do arquivo
                else -> size32
            }
            if (size < header) return null
            val body = size - header
            if (t == "moov") {
                if (body > 64L * 1024 * 1024) return null
                val b = ByteArray(body.toInt()); s.readFully(b)
                return moov(b)
            }
            skipFully(s, body)
        }
    }

    /** Filhos de um átomo entre [from] e [to]: (tipo, começo do corpo, fim). */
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
            out += Triple(type(b, p + 4), p + header, (p + size).toInt())
            p = (p + size).toInt()
        }
        return out
    }

    private fun child(b: ByteArray, from: Int, to: Int, t: String) = children(b, from, to).firstOrNull { it.first == t }

    /** Valor de um átomo "data" (tipo e local nos 8 primeiros bytes). */
    private fun dataValue(b: ByteArray, d: Triple<String, Int, Int>): String? =
        if (d.third - d.second < 8) null else String(b, d.second + 8, d.third - d.second - 8, Charsets.UTF_8)

    private fun moov(b: ByteArray): String? {
        val udta = child(b, 0, b.size, "udta") ?: return null
        val meta = child(b, udta.second, udta.third, "meta") ?: return null
        // O meta costuma ter 4 bytes de versão/flags antes dos filhos (no estilo QuickTime, não)
        val start = if (meta.third - meta.second >= 8 && type(b, meta.second + 4) == "hdlr") meta.second else meta.second + 4
        val ilst = child(b, start, meta.third, "ilst") ?: return null
        var xid: String? = null
        for (item in children(b, ilst.second, ilst.third)) {
            when (item.first) {
                "----" -> {
                    val parts = children(b, item.second, item.third)
                    val name = parts.firstOrNull { it.first == "name" }?.let { n ->
                        if (n.third - n.second >= 4) String(b, n.second + 4, n.third - n.second - 4, Charsets.UTF_8) else null
                    }
                    if (name.equals("ISRC", ignoreCase = true)) {
                        parts.firstOrNull { it.first == "data" }?.let { d -> dataValue(b, d)?.let { v -> valid(v)?.let { return it } } }
                    }
                }
                "xid " -> {
                    // Formato do Apple: "<fornecedor>:isrc:<ISRC>"
                    val v = children(b, item.second, item.third).firstOrNull { it.first == "data" }?.let { dataValue(b, it) }
                    if (v != null) xid = XID_ISRC.find(v)?.groupValues?.get(1)
                }
            }
        }
        return xid
    }

    internal fun deunsync(b: ByteArray, from: Int = 0, to: Int = b.size): ByteArray {
        val out = ByteArray((to - from).coerceAtLeast(0))
        var n = 0
        var i = from
        while (i < to) {
            val v = b[i++]
            out[n++] = v
            if (v == 0xFF.toByte() && i < to && b[i] == 0x00.toByte()) i++
        }
        return if (n == out.size) out else out.copyOf(n)
    }
}
