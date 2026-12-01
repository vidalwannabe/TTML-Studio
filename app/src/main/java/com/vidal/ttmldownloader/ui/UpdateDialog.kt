package com.vidal.ttmldownloader.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidal.ttmldownloader.update.Updater

/**
 * Aviso "Update available" da atualização automática ([Updater.offer]). Cada tela chama este
 * diálogo dentro do próprio tema; só a tela visível o mostra (o estado é lido só com a tela na
 * frente), e "Update" baixa a versão nova a partir dela.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateDialog() {
    val activity = LocalActivity.current ?: return
    val offer by Updater.offer.collectAsStateWithLifecycle()
    val o = offer ?: return
    AlertDialog(
        onDismissRequest = { Updater.later() },
        title = { Text("Update available") },
        text = { Text("Version ${o.release.version} is available (you have ${o.current}). Download and install it now?") },
        confirmButton = {
            TextButton(onClick = { Updater.accept(activity) }, shapes = ButtonDefaults.shapes()) { Text("Update") }
        },
        dismissButton = {
            TextButton(onClick = { Updater.later() }, shapes = ButtonDefaults.shapes()) { Text("Later") }
        },
    )
}
