package com.vidal.ttmldownloader.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

internal fun ContentResolver.readLyricsBytes(uri: Uri) = openInputStream(uri)?.use { it.readBytes() }

internal fun ContentResolver.removeLyricsFile(uri: Uri) =
    try { DocumentsContract.deleteDocument(this, uri) } catch (_: Exception) { false }
