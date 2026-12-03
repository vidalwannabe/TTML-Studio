package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/** O que um .lrc tem: sincronia por palavra, por linha ou nenhuma, e as vozes (v1:, v2:…). */
class LrcInfo(val sync: Sync, val voices: Set<String>) {
    val voiceScore get() = voices.size

    companion object {
        // Também com horas ([01:02:03.45]), como o LyricsTimeline lê
        private val WORD = Regex("""<\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?>""")
        private val LINE = Regex("""^\[\d{1,3}:\d{2}(?::\d{2})?(?:[.:]\d{1,3})?]""", RegexOption.MULTILINE)
        private val VOICE = Regex("""^(?:\[[^\]]*])*\s*(v\d+):""", RegexOption.MULTILINE)

        fun of(text: String): LrcInfo {
            val clean = text.removePrefix("\uFEFF")
            val sync = when {
                WORD.containsMatchIn(clean) -> Sync.WORD
                LINE.containsMatchIn(clean) -> Sync.LINE
                else -> Sync.NONE
            }
            return LrcInfo(sync, VOICE.scan(clean).map { it.groupValues[1] }.toSet())
        }
    }
}
