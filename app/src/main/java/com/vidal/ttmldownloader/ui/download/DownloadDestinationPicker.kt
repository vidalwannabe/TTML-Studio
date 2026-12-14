package com.vidal.ttmldownloader.ui.download

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import com.vidal.ttmldownloader.download.*

internal class PendingDestination : ViewModel() {
    var request by mutableStateOf<DownloadRequest?>(null)
    var picking by mutableStateOf(false)
    var fromDock = false
}

internal class DownloadDestinationPicker(
    activity: ComponentActivity,
    private val ready: (DownloadPlan, Boolean) -> Unit,
) {
    private val pending by activity.viewModels<PendingDestination>()
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val request = pending.request
        pending.request = null
        pending.picking = false
        if (tree != null && request != null) ready(DownloadPlan(request.copy(destination = Destination.Elsewhere(tree))), pending.fromDock)
    }

    fun choose(request: DownloadRequest, fromDock: Boolean = false) {
        if (!request.options.saveElsewhere || request.destination == Destination.Clipboard) {
            ready(DownloadPlan(request), fromDock)
        } else {
            pending.fromDock = fromDock
            pending.request = request
        }
    }

    @Composable fun Dialog() {
        val request = pending.request ?: return
        if (pending.picking) return
        AlertDialog(
            onDismissRequest = { pending.request = null },
            title = { Text("Save lyrics") },
            text = {
                androidx.compose.foundation.layout.Column {
                    ListItem(onClick = {
                        pending.request = null
                        ready(DownloadPlan(request), pending.fromDock)
                    }, supportingContent = { Text("Save alongside your music") }) { Text("Album folder") }
                    ListItem(onClick = {
                        pending.picking = true
                        launcher.launch(null)
                    }, supportingContent = { Text("Choose another folder") }) { Text("Elsewhere") }
                }
            },
            confirmButton = { TextButton(onClick = { pending.request = null }) { Text("Cancel") } },
        )
    }
}
