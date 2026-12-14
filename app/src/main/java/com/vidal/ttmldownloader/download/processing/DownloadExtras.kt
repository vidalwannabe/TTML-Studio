package com.vidal.ttmldownloader.download.processing

import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.net.ZarzLyrics

/** Operates before timing/format conversion, while the original paragraph keys still exist. */
internal class DownloadExtras(private val options: LyricOptions) {
    fun prepare(
        text: String, ttml: Boolean, primary: ZarzLyrics.Result?,
        supplement: () -> ZarzLyrics.Result?,
    ): Pair<String, String> {
        if (!ttml) return options.filterLrc(text) to ""
        if (options.original && primary?.alternatives.isNullOrEmpty()) return text to ""
        return TtmlExtras(text).apply(options, primary?.alternatives.orEmpty()) {
            if (primary != null || options.original) null else supplement()?.let { res ->
                // Invalid optional data must not prevent saving a valid primary download.
                runCatching {
                    val candidate = TtmlExtras(res.ttml.decodeToString())
                    TtmlExtras(candidate.apply(options, res.alternatives).first)
                }.getOrNull()
            }
        }
    }

    /** Smart replacement can recover existing translations even if fetching new ones is off. */
    fun formatMerged(text: String): String {
        val preserve = options.copy(
            translation = options.translation.copy(enabled = true, language = ""),
            romanization = options.romanization.copy(enabled = true)
        )
        return if (preserve.original) text else TtmlExtras(text).apply(preserve).first
    }
}
