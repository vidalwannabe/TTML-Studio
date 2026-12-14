package com.vidal.ttmldownloader.download.output

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import com.vidal.ttmldownloader.download.Job

internal fun copyLyrics(ctx: Context, text: String) {
    val clipboard = checkNotNull(ctx.getSystemService(ClipboardManager::class.java))
    clipboard.setPrimaryClip(ClipData.newPlainText("Lyrics", text))
    if (Build.VERSION.SDK_INT < 33) Job.main.post {
        Toast.makeText(ctx, "Lyrics copied", Toast.LENGTH_SHORT).show()
    }
}
