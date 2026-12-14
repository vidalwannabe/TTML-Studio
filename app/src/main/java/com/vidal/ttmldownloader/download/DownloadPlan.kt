package com.vidal.ttmldownloader.download

import com.vidal.ttmldownloader.model.Track

internal fun canCopy(enabled: Boolean, count: Int) = enabled && count == 1

internal fun shouldSkip(destination: Destination, replace: Boolean, exists: Boolean) =
    destination != Destination.Clipboard && !replace && exists

internal class DownloadPlan(val request: DownloadRequest, val fixing: Boolean = false) {
    // Exported files must be checked on the worker after resolving the external directory.
    val skipped: List<Track>
    val todo: List<Track>
    init {
        val (skip, run) = request.tracks.partition {
            !fixing && request.destination == Destination.Album &&
                shouldSkip(request.destination, request.options.replace, it.hasLyrics)
        }
        skipped = skip
        todo = run
    }
}
