package com.vidal.ttmldownloader.lyrics

data class Romanization(
    val enabled: Boolean = true,
    val format: ExtraFormat = ExtraFormat.ORIGINAL,
) {
    // Keep the returned language (e.g. ja-Latn), regardless of the requested script.
    val script get() = if (enabled) "en-Latn" else null
}
