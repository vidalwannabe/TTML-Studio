@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import kotlinx.coroutines.isActive

// ---------------------------------------------------------------- tela

@Composable
internal fun LyricsPreviewActivity.Screen() {
    val surfaces = LocalAppSurfaces.current
    // Preenchimento por palavra sincronizado no VSync da tela (60/120 Hz) enquanto toca
    LaunchedEffect(animate, playing, dragging, follow) {
        syncTick()
        if (animate && playing && !dragging) {
            while (isActive) {
                withFrameNanos { update() }
            }
        }
    }
    val editProgress = animateFloatAsState(
        targetValue = if (voiceEditorOpen) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
        label = "voice editor progress",
    )
    val p = editProgress.value.coerceIn(0f, 1f)
    val config = LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    BackHandler(enabled = dockReportCat != null || (landscape && dockReport) || voiceEditorOpen || hasPendingEdits || saving) {
        handleBack(landscape)
    }
    if (askDiscard) ConfirmDialog(
        title = "Discard changes?",
        text = "Your voice and timing changes haven't been saved.",
        confirm = "Discard",
        onConfirm = { finish() },
        onDismiss = { askDiscard = false },
    )
    // Preserve a mesma lista, inclusive durante a troca de letra e a rotação.
    val controlsRootTop = remember(landscape) { mutableFloatStateOf(0f) }
    val insets = if (landscape) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().background(surfaces.screen).then(insets)) {
        val panel = if (landscape) maxWidth / 2 else 0.dp
        val left = if (landscape) Modifier.padding(end = panel) else Modifier.statusBarsPadding()
        Column(Modifier.fillMaxSize().then(left)) {
            if (!landscape) TopBar()
            val headerHeight = remember(landscape) { mutableIntStateOf(0) }
            val lyricsWidth = this@BoxWithConstraints.maxWidth - panel
            val landscapeHeight = if (landscape) this@BoxWithConstraints.maxHeight else null
            // A lista mantém a altura do painel. Só a origem acompanha o cabeçalho.
            Layout(
                modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                content = {
                    Box { if (!landscape) TitleBlock(p) }
                    Lyrics(Modifier.fillMaxSize(), editProgress, controlsRootTop, lyricsWidth, landscapeHeight, headerHeight)
                },
            ) { children, bounds ->
                val header = children[0].measure(bounds.copy(minHeight = 0))
                headerHeight.intValue = header.height
                val lyrics = children[1].measure(bounds)
                layout(bounds.maxWidth, bounds.maxHeight) {
                    header.place(0, 0)
                    lyrics.place(0, header.height)
                }
            }
        }
        if (landscape) {
            LandscapePanel(Modifier.align(Alignment.CenterEnd).width(panel).fillMaxHeight(), p)
        } else {
            Controls(Modifier.align(Alignment.BottomCenter), p) { controlsRootTop.floatValue = it }
        }
    }
    offsetRequest?.let { request ->
        ConfirmDialog(
            title = "Add a timing offset?",
            text = "This adjustment would give separate lines the same timestamp. " +
                "Adding [offset:+${request.value}] keeps them separate. " +
                "Players that ignore this tag will play the original timing.",
            confirm = "Add and save",
            onConfirm = {
                if (lyricsId == request.file && request.edits == EditSnapshot(offsetMs, voiceEdits, bgVoiceEdits))
                    saveChanges(request.value)
            },
            onDismiss = { offsetRequest = null },
        )
    }
    if (askDelete) ConfirmDialog(
        title = "Delete lyrics?",
        text = "This deletes $lyricsName. Your music file stays. This can't be undone.",
        confirm = "Delete",
        onConfirm = { deleteLyrics() },
        onDismiss = { askDelete = false },
    )
    destinationPicker.Dialog()
    if (askReplace) confirmedPlan?.let { plan ->
        ConfirmDialog(
            title = if (hasFileNow) "Download and replace lyrics?" else "Download lyrics?",
            text = if (hasFileNow) "This replaces the current lyrics if new lyrics are available. No backup will be created."
                else "Download lyrics for this song to the album folder?",
            confirm = "Download",
            onConfirm = { runDownload(plan, false) },
            onDismiss = { askReplace = false; confirmedPlan = null },
        )
    }
    if (askHasLyrics) ExistingLyricsDialog(true) { askHasLyrics = false }
    if (showTitle) AlertDialog(
        onDismissRequest = { showTitle = false },
        text = { Text(title) },
        confirmButton = { TextButton(onClick = { showTitle = false }, shapes = ButtonDefaults.shapes()) { Text("OK") } },
    )
}

@Composable
private fun LyricsPreviewActivity.ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }, shapes = ButtonDefaults.shapes()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}
