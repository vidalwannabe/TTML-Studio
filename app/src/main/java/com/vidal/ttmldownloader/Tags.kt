package com.vidal.ttmldownloader

import java.io.DataInputStream
import java.io.InputStream

/** Lê só o cabeçalho do arquivo de áudio para achar o ISRC. Não lê o áudio. */
object Tags {

    fun isrc(name: String, input: InputStream): String? = input.use {
        val lower = name.lowercase()
        when {
            lower.endsWith(".flac") -> flac(DataInputStream(it.buffered()))
            lower.endsWith(".mp3") -> id3(DataInputStream(it.buffered()))
            else -> null
        }
    }?.trim()?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{2}[A-Z0-9]{3}\\d{7}")) }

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

    private fun id3(s: DataInputStream): String? {
        val h = ByteArray(10)
        s.readFully(h)
        if (String(h, 0, 3, Charsets.ISO_8859_1) != "ID3") return null
        val ver = h[3].toInt()
        val size = synchsafe(h, 6)
        if (size <= 0 || size > 64 * 1024 * 1024) return null
        val tag = ByteArray(size)
        s.readFully(tag)
        var p = 0
        while (p + 10 <= tag.size) {
            val id = String(tag, p, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val len = if (ver >= 4) synchsafe(tag, p + 4) else be32(tag, p + 4)
            if (len <= 0 || p + 10 + len > tag.size) break
            if (id == "TSRC") {
                val enc = tag[p + 10].toInt()
                val cs = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
                return String(tag, p + 11, len - 1, cs).trim('\u0000', ' ')
            }
            p += 10 + len
        }
        return null
    }
}
