package com.vidal.ttmldownloader.scan

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.util.Locale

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

private fun le32(b: ByteArray, p: Int): Int =
    (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
        ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)

private fun synchsafe(b: ByteArray, p: Int): Int =
    ((b[p].toInt() and 0x7F) shl 21) or ((b[p + 1].toInt() and 0x7F) shl 14) or
        ((b[p + 2].toInt() and 0x7F) shl 7) or (b[p + 3].toInt() and 0x7F)

private fun be32(b: ByteArray, p: Int): Int =
    ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
        ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)

private fun be24(b: ByteArray, p: Int): Int =
    ((b[p].toInt() and 0xFF) shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p + 2].toInt() and 0xFF)

private fun id3Charset(enc: Int) = when (enc) {
    1 -> Charsets.UTF_16
    2 -> Charsets.UTF_16BE
    3 -> Charsets.UTF_8
    else -> Charsets.ISO_8859_1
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

private fun walkId3Frames(s: DataInputStream, want: Set<String>, onFrame: (id: String, data: ByteArray, from: Int, to: Int) -> Boolean) {
    val h = ByteArray(10)
    s.readFully(h)
    if (String(h, 0, 3, Charsets.ISO_8859_1) != "ID3") return
    val ver = h[3].toInt()
    val flags = h[5].toInt()
    val size = synchsafe(h, 6)
    if (size <= 0 || size > 64 * 1024 * 1024) return
    val rawTag = ByteArray(size)
    s.readFully(rawTag)
    val tag = if (ver < 4 && (flags and 0x80) != 0) deunsync(rawTag) else rawTag
    var p = 0
    if (ver >= 3 && (flags and 0x40) != 0) {
        if (tag.size < 4) return
        p = if (ver == 4) synchsafe(tag, 0) else 4 + be32(tag, 0)
        if (p < 4 || p > tag.size) return
    }
    val head = if (ver == 2) 6 else 10
    while (p + head <= tag.size) {
        val id = String(tag, p, if (ver == 2) 3 else 4, Charsets.ISO_8859_1)
        if (id[0] == '\u0000') break
        val len = when (ver) {
            2 -> be24(tag, p + 3)
            4 -> synchsafe(tag, p + 4)
            else -> be32(tag, p + 4)
        }
        if (len < 0 || len > tag.size - (p + head)) break
        if (len == 0) { p += head; continue }
        val to = p + head + len
        if (id in want) {
            var from = p + head
            var data = tag
            var dTo = to
            var ok = true
            if (ver >= 4) {
                val f2 = tag[p + 9].toInt()
                if ((f2 and 0x0C) != 0) ok = false
                else {
                    if ((f2 and 0x40) != 0) from += 1
                    if ((f2 and 0x01) != 0) from += 4
                    if (from >= to) ok = false
                    else if ((f2 and 0x02) != 0 || (flags and 0x80) != 0) {
                        data = deunsync(tag, from, to)
                        from = 0
                        dTo = data.size
                    }
                }
            }
            if (ok && onFrame(id, data, from, dTo)) return
        }
        p = to
    }
}

private fun flacVorbisBlock(s: DataInputStream): ByteArray? {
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
            return block
        }
        skipFully(s, len.toLong())
        if (last) return null
    }
}

private fun oggVorbisBlock(s: DataInputStream): ByteArray? {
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
            if (index == 1) {
                if (packet.size() + len > 64 * 1024 * 1024) return null
                packet.write(body, p, len)
            }
            p += len
            if (len < 255) {
                if (index == 1) {
                    val b = packet.toByteArray()
                    val skip = when {
                        b.size >= 8 && String(b, 0, 8, Charsets.ISO_8859_1) == "OpusTags" -> 8
                        b.size >= 7 && b[0].toInt() == 3 && String(b, 1, 6, Charsets.ISO_8859_1) == "vorbis" -> 7
                        else -> return null
                    }
                    return b.copyOfRange(skip, b.size)
                }
                index++
            }
        }
    }
}

private inline fun walkVorbisComments(b: ByteArray, onEntry: (key: String, value: String) -> Unit) {
    if (b.size < 4) return
    var p = 0
    val vendor = le32(b, p)
    if (vendor < 0 || vendor > b.size - 8) return
    p += 4 + vendor
    val count = le32(b, p); p += 4
    if (count < 0) return
    for (i in 0 until count) {
        if (p + 4 > b.size) return
        val l = le32(b, p)
        if (l < 0 || l > b.size - (p + 4)) return
        p += 4
        val c = String(b, p, l, Charsets.UTF_8); p += l
        val eq = c.indexOf('=')
        if (eq > 0) onEntry(c.substring(0, eq), c.substring(eq + 1))
    }
}

private fun mp4Type(b: ByteArray, p: Int) = String(b, p, 4, Charsets.ISO_8859_1)

private fun mp4Moov(s: DataInputStream, maxSkipBytes: Long = Long.MAX_VALUE): ByteArray? {
    var skipped = 0L
    while (true) {
        val size32 = s.readInt().toLong() and 0xFFFFFFFFL
        val h = ByteArray(4); s.readFully(h)
        val t = String(h, Charsets.ISO_8859_1)
        var header = 8L
        val size = when (size32) {
            1L -> { header = 16; s.readLong() }
            0L -> return null
            else -> size32
        }
        if (size < header) return null
        val body = size - header
        if (t == "moov") {
            if (body > 64L * 1024 * 1024) return null
            val b = ByteArray(body.toInt()); s.readFully(b)
            return b
        }
        skipped += body
        if (skipped > maxSkipBytes) return null
        skipFully(s, body)
    }
}

private fun mp4Children(b: ByteArray, from: Int, to: Int): List<Triple<String, Int, Int>> {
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
        out += Triple(mp4Type(b, p + 4), p + header, (p + size).toInt())
        p = (p + size).toInt()
    }
    return out
}

private fun mp4Child(b: ByteArray, from: Int, to: Int, t: String) = mp4Children(b, from, to).firstOrNull { it.first == t }

private fun mp4DataValue(b: ByteArray, d: Triple<String, Int, Int>): String? =
    if (d.third - d.second < 8) null else String(b, d.second + 8, d.third - d.second - 8, Charsets.UTF_8)

private fun mp4Ilst(b: ByteArray): Pair<Int, Int>? {
    val udta = mp4Child(b, 0, b.size, "udta") ?: return null
    val meta = mp4Child(b, udta.second, udta.third, "meta") ?: return null
    val start = if (meta.third - meta.second >= 8 && mp4Type(b, meta.second + 4) == "hdlr") meta.second else meta.second + 4
    val ilst = mp4Child(b, start, meta.third, "ilst") ?: return null
    return ilst.second to ilst.third
}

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
            val s = DataInputStream(it.buffered())
            when {
                lower.endsWith(".flac") -> flacVorbisBlock(s)?.let(::vorbisIsrc)
                lower.endsWith(".mp3") -> valid(id3(s)) ?: tail?.let { t -> ape(t) }
                lower.endsWith(".m4a") -> mp4Moov(s)?.let(::moov)
                lower.endsWith(".opus") || lower.endsWith(".ogg") -> oggVorbisBlock(s)?.let(::vorbisIsrc)
                else -> null
            }
        } catch (_: java.io.EOFException) { null
        } catch (_: IndexOutOfBoundsException) { null // tags corrompidas (FLAC): a música vai para a busca por título
        } catch (_: IllegalArgumentException) { null }
    }.let { valid(it) }

    /** O texto é um ISRC válido (12 caracteres: país, registrante, ano e número). */
    fun isIsrc(s: String): Boolean = s.matches(ISRC)

    private fun valid(s: String?): String? =
        s?.replace("-", "")?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.matches(ISRC) }

    private fun vorbisIsrc(b: ByteArray): String? {
        var found: String? = null
        walkVorbisComments(b) { key, value ->
            if (found == null && key.equals("ISRC", ignoreCase = true)) found = value
        }
        return found
    }

    private fun id3(s: DataInputStream): String? {
        var out: String? = null
        walkId3Frames(s, setOf("TRC", "TSRC")) { _, data, from, to ->
            if (to > from + 1) {
                out = String(data, from + 1, to - from - 1, id3Charset(data[from].toInt())).trim('\u0000', ' ')
            }
            true
        }
        return out
    }

    /**
     * Tag APEv2: o rodapé de 32 bytes ("APETAGEX") fica no fim do arquivo ou logo antes da tag
     * ID3v1 (128 bytes, "TAG"). O tamanho do rodapé conta os itens e o próprio rodapé.
     */
    private fun ape(tail: (Int) -> ByteArray?): String? {
        val end = tail(160) ?: return null
        if (end.size < 32) return null
        val footer = listOf(end.size - 32, end.size - 160).firstOrNull { it >= 0 && String(end, it, 8, Charsets.ISO_8859_1) == "APETAGEX" } ?: return null
        val after = end.size - (footer + 32)
        val size = le32(end, footer + 12)
        val count = le32(end, footer + 16)
        if (size < 32 || size > 16 * 1024 * 1024) return null
        val all = tail(size + after) ?: return null
        if (all.size < size + after) return null
        var p = all.size - after - size
        val stop = all.size - after - 32
        repeat(count) {
            if (p + 8 > stop) return null
            val len = le32(all, p); p += 8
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

    private fun moov(b: ByteArray): String? {
        val ilst = mp4Ilst(b) ?: return null
        var xid: String? = null
        for (item in mp4Children(b, ilst.first, ilst.second)) {
            when (item.first) {
                "----" -> {
                    val parts = mp4Children(b, item.second, item.third)
                    val name = parts.firstOrNull { it.first == "name" }?.let { n ->
                        if (n.third - n.second >= 4) String(b, n.second + 4, n.third - n.second - 4, Charsets.UTF_8) else null
                    }
                    if (name.equals("ISRC", ignoreCase = true)) {
                        parts.firstOrNull { it.first == "data" }?.let { d -> mp4DataValue(b, d)?.let { v -> valid(v)?.let { return it } } }
                    }
                }
                "xid " -> {
                    val v = mp4Children(b, item.second, item.third).firstOrNull { it.first == "data" }?.let { mp4DataValue(b, it) }
                    if (v != null) xid = XID_ISRC.find(v)?.groupValues?.get(1)
                }
            }
        }
        return xid
    }

    internal fun deunsync(b: ByteArray, from: Int = 0, to: Int = b.size): ByteArray =
        com.vidal.ttmldownloader.scan.deunsync(b, from, to)
}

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
                lower.endsWith(".flac") -> flacVorbisBlock(s)?.let(::vorbis)
                lower.endsWith(".m4a") -> mp4Moov(s, maxSkipBytes = 16L * 1024 * 1024)?.let(::moov)
                lower.endsWith(".opus") || lower.endsWith(".ogg") -> oggVorbisBlock(s)?.let(::vorbis)
                else -> null
            }
        } catch (_: java.io.EOFException) { null } catch (_: IndexOutOfBoundsException) { null }
    }?.replace("\r\n", "\n")?.replace('\r', '\n')?.trim()?.takeIf { it.isNotEmpty() }

    private val LRC_TIME = Regex("""^\[\d{1,3}:\d{2}""", RegexOption.MULTILINE)

    fun looksSynced(text: String): Boolean = LRC_TIME.containsMatchIn(text)

    private fun end(b: ByteArray, from: Int, to: Int, enc: Int): Int {
        var i = from
        if (enc == 1 || enc == 2) {
            while (i + 1 < to && !(b[i] == 0.toByte() && b[i + 1] == 0.toByte())) i += 2
            return minOf(i, to)
        }
        while (i < to && b[i] != 0.toByte()) i++
        return i
    }

    private fun id3(s: DataInputStream): String? {
        var synced: String? = null
        var syncedUslt: String? = null
        var plain: String? = null
        walkId3Frames(s, setOf("USLT", "ULT", "SYLT", "SLT")) { id, data, from, to ->
            when (id) {
                "USLT", "ULT" -> uslt(data, from, to)?.let { u ->
                    if (looksSynced(u)) {
                        if (syncedUslt == null) syncedUslt = u
                    } else if (plain == null) {
                        plain = u
                    }
                }
                "SYLT", "SLT" -> if (synced == null) synced = sylt(data, from, to)
            }
            synced != null
        }
        return synced ?: syncedUslt ?: plain
    }

    private fun uslt(b: ByteArray, from: Int, to: Int): String? {
        if (to - from < 5) return null
        val enc = b[from].toInt()
        val textStart = end(b, from + 4, to, enc) + if (enc == 1 || enc == 2) 2 else 1
        return if (to <= textStart) null
        else String(b, textStart, to - textStart, id3Charset(enc)).trim('\u0000', '\uFEFF').takeIf { it.isNotBlank() }
    }

    private fun sylt(b: ByteArray, from: Int, to: Int): String? {
        if (to - from < 7) return null
        val enc = b[from].toInt()
        if (b[from + 4].toInt() != 2) return null
        val zero = if (enc == 1 || enc == 2) 2 else 1
        var p = end(b, from + 6, to, enc) + zero
        val items = mutableListOf<Pair<String, Long>>()
        while (p < to) {
            val e = end(b, p, to, enc)
            if (e + zero + 4 > to) break
            val text = if (e > p) String(b, p, e - p, id3Charset(enc)).replace("\uFEFF", "") else ""
            val time = be32(b, e + zero).toLong() and 0xFFFFFFFFL
            items += text to time
            p = e + zero + 4
        }
        if (items.isEmpty()) return null
        val breaks = items.count { it.first.startsWith("\n") || it.first.startsWith("\r") }
        val hasWordPieces = breaks in 1 until items.size && items.drop(1).any { !it.first.startsWith("\n") && !it.first.startsWith("\r") }
        val out = StringBuilder()
        if (hasWordPieces) {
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

    private fun ts(ms: Long, open: Char, close: Char) =
        String.format(Locale.ROOT, "%c%02d:%02d.%02d%c", open, ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10, close)

    private fun vorbis(b: ByteArray): String? {
        val found = mutableListOf<String>()
        val keys = setOf("LYRICS", "SYNCEDLYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")
        walkVorbisComments(b) { key, value ->
            if (key.uppercase(Locale.ROOT) in keys) found += value
        }
        return found.firstOrNull { LRC_TIME.containsMatchIn(it) } ?: found.firstOrNull { it.isNotBlank() }
    }

    private fun moov(b: ByteArray): String? {
        val ilst = mp4Ilst(b) ?: return null
        val item = mp4Child(b, ilst.first, ilst.second, "©lyr") ?: return null
        val d = mp4Child(b, item.second, item.third, "data") ?: return null
        return mp4DataValue(b, d)
    }
}
