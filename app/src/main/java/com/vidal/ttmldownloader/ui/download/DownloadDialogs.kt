package com.vidal.ttmldownloader.ui.download

import android.content.Intent
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.vidal.ttmldownloader.ui.settings.SettingsActivity

@Composable
internal fun ExistingLyricsDialog(single: Boolean, dismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (single) "This song already has lyrics" else "These songs already have lyrics") },
        text = { Text("Turn on “Replace” in Settings to replace existing lyrics.") },
        confirmButton = {
            TextButton(onClick = {
                dismiss()
                context.startActivity(Intent(context, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_DOWNLOADS_END, true))
            }) { Text("Open settings") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
