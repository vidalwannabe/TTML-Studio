package com.vidal.ttmldownloader.download

import android.net.Uri
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.preferences.DownloadPreferences

internal sealed interface Destination {
    data object Album : Destination
    data object Clipboard : Destination
    data class Elsewhere(val tree: Uri) : Destination
}

internal data class DownloadRequest(
    val tracks: List<Track>,
    val options: DownloadPreferences,
    val destination: Destination = Destination.Album,
) {
    init { require(destination != Destination.Clipboard || tracks.size == 1) }
}
