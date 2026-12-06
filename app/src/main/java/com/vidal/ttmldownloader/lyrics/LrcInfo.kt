package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/** O que um .lrc tem: sincronia por palavra, por linha ou nenhuma, e as vozes (v1:, v2:…). */
class LrcInfo(val sync: Sync, val voices: Set<String>, val hasBg: Boolean = false) {
    val voiceScore get() = voices.size + if (hasBg) 1 else 0

    companion object {
        // Também com horas ([01:02:03.45]) e timestamps de palavra inline ([mm:ss.xx]), como o LyricsTimeline lê
        private const val T = """\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?"""
        private val WORD = Regex("""<$T>|^(?:\s*\[$T\])+[^\[\r\n]*[^\s\[\r\n][^\r\n]*\[$T\]""", RegexOption.MULTILINE)
        private val LINE = Regex("""^\s*\[$T\]""", RegexOption.MULTILINE)
        private val VOICE = Regex("""^(?:\s*\[[^\]]*\])*\s*(v\d+|M|F|D)\s*:""", RegexOption.MULTILINE)
        private val BG = Regex("""^\s*\[bg:""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

        fun of(text: String): LrcInfo {
            val clean = text.removePrefix("\uFEFF")
            val sync = when {
                WORD.containsMatchIn(clean) -> Sync.WORD
                LINE.containsMatchIn(clean) -> Sync.LINE
                else -> Sync.NONE
            }
            return LrcInfo(sync, VOICE.scan(clean).map { it.groupValues[1] }.toSet(), BG.containsMatchIn(clean))
        }
    }
}
