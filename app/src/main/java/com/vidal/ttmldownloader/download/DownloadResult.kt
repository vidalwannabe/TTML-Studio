package com.vidal.ttmldownloader.download

internal data class DownloadResult(val text: String, val ttml: Boolean, val note: String) {
    val extension get() = if (ttml) ".ttml" else ".lrc"
}
