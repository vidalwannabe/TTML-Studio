package com.vidal.ttmldownloader.lyrics

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Texto de um arquivo de letra em qualquer codificação comum: UTF-8 (com ou sem BOM), UTF-16 (com
 * BOM, ou sem BOM quando metade dos bytes é zero), GBK (letras chinesas) e, se nada disso servir,
 * Windows-1252 (Latin-1). O BOM nunca fica no texto. Não depende do Android.
 */
object LyricsText {

    fun decode(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE).removePrefix("﻿")
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE).removePrefix("﻿")
        utf16WithoutBom(b)?.let { return it }
        strict(b, Charsets.UTF_8)?.let { return it.removePrefix("﻿") }
        // Não é UTF-8: GBK quando o resultado tem cara de chinês; senão, Windows-1252
        val gbk = runCatching { Charset.forName("GBK") }.getOrNull()?.let { strict(b, it) }
        if (gbk != null) {
            val nonAscii = gbk.count { it.code > 127 }
            val cjk = gbk.count { it in '一'..'鿿' || it in '぀'..'ヿ' || it in '　'..'〿' || it in '＀'..'￯' }
            if (nonAscii > 0 && cjk * 10 >= nonAscii * 8) return gbk
        }
        return String(b, runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1))
    }

    private fun strict(b: ByteArray, cs: Charset): String? = try {
        cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) { null }

    /** UTF-16 sem BOM: texto quase todo ASCII tem um byte zero em cada par (no começo = BE, no fim = LE). */
    private fun utf16WithoutBom(b: ByteArray): String? {
        if (b.size < 8) return null
        val n = minOf(b.size / 2, 2000)
        var evenZero = 0; var oddZero = 0
        for (i in 0 until n) {
            if (b[2 * i] == 0.toByte()) evenZero++
            if (b[2 * i + 1] == 0.toByte()) oddZero++
        }
        return when {
            oddZero * 10 >= n * 7 && evenZero * 10 < n -> strict(b, Charsets.UTF_16LE)
            evenZero * 10 >= n * 7 && oddZero * 10 < n -> strict(b, Charsets.UTF_16BE)
            else -> null
        }
    }
}
