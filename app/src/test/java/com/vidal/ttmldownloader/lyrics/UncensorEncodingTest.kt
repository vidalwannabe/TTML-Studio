package com.vidal.ttmldownloader.lyrics

import org.junit.Assert.*
import org.junit.Test

class UncensorEncodingTest {
    private val plain = "I know this shit is here today we sing it all together now"
    private val masked = plain.replace("shit", "s***")

    @Test fun correctionPreservesOriginalBytesOutsideWordsAndMarker() {
        for (cs in listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE, charset("windows-1252"), charset("GBK"))) {
            val title = if (cs == charset("GBK")) "你好" else "Café"
            for (bom in if (cs.name().startsWith("UTF")) listOf("", "\uFEFF") else listOf("")) {
                val body = "[ti:$title]\r\n[00:01.00]v2: $masked\r\n"
                val bytes = (bom + body).toByteArray(cs)
                val file = LyricsText.read(bytes)
                val fixed = UncensorLrc.applyLrc(file.text, plain)
                val encoded = file.encodingForEdit(bytes)!!.encode(AppMark.markWordsFixedLrc(fixed.text))
                val expected = bom + AppMark.LRC_WORDS_FIXED + "\r\n" + body.replace(masked, plain)
                assertArrayEquals(cs.name(), expected.toByteArray(cs), encoded)
            }
        }
    }

    @Test fun xmlDeclarationAndLineEndingsSurviveCorrection() {
        val header = "<?xml version=\"1.0\" encoding=\"UTF-16\"?>"
        for (nl in listOf("\r", "\r\n", "\n")) {
            val body = "<tt><body><div><p begin=\"1s\" end=\"5s\">$masked</p></div></body></tt>"
            val bytes = "\uFEFF$header$nl$body$nl".toByteArray(Charsets.UTF_16BE)
            val file = LyricsText.read(bytes)
            val fixed = Uncensor.apply(file.text, plain)
            val marked = AppMark.markWordsFixedTtml(fixed.text)
            val expected = "\uFEFF$header$nl${AppMark.TTML_WORDS_FIXED}$nl$body$nl".replace(masked, plain)
            assertArrayEquals(expected.toByteArray(Charsets.UTF_16BE), file.encodingForEdit(bytes)!!.encode(marked))
            assertEquals(marked, AppMark.markWordsFixedTtml(marked))
        }
    }

    @Test fun invalidInputAndUnrepresentableOutputCannotOverwriteOriginal() {
        val truncated = byteArrayOf(-1, -2, 65)
        assertNull(LyricsText.read(truncated).encodingForEdit(truncated))
        val bytes = "[00:01.00]Café".toByteArray(charset("windows-1252"))
        val file = LyricsText.read(bytes)
        assertThrows(IllegalStateException::class.java) {
            file.encodingForEdit(bytes)!!.encode(file.text + " 你好")
        }
    }
}
