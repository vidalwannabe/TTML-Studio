package com.vidal.ttmldownloader.ui.main

import com.vidal.ttmldownloader.ui.download.ProgressPanel
import com.vidal.ttmldownloader.ui.download.RoundReportContent
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.download.JobState
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.rememberLastWhile
import java.text.NumberFormat

internal enum class Panel { NONE, PROGRESS, REPORT, PICKER }
private enum class TopSlot { NONE, PROGRESS, SELECTION }

/**
 * Cartão flutuante preso embaixo da tela: mostra o progresso do download, o relatório da rodada,
 * o seletor de letra (quando a música tem TTML e LRC) e a fileira de botões (Download/Stop,
 * Pause/Resume e lixeira).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DownloadDock(
    hasFolders: Boolean,
    selectedCount: Int,
    selectedCensoredCount: Int,
    jobState: JobState,
    reportCat: String?,
    lyricsPick: Track?,
    byTags: Boolean,
    covers: CoverLoader,
    nf: NumberFormat,
    showCopy: Boolean,
    onStartDownload: () -> Unit,
    onStartCopyContent: () -> Unit,
    onFixCensored: () -> Unit,
    onStopDownload: () -> Unit,
    onTogglePause: () -> Unit,
    onDeleteLyrics: () -> Unit,
    onSelectReportCat: (String?) -> Unit,
    onCloseReport: () -> Unit,
    onCloseLyricsPick: () -> Unit,
    onPickLyricsFile: (Track, String, String) -> Unit,
    onOpenPreview: (Track) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onHeightChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val extraSlidePx = with(LocalDensity.current) { 48.dp.roundToPx() }

    val running = jobState.running
    val rawPanelMode = when {
        running -> Panel.PROGRESS
        lyricsPick != null -> Panel.PICKER
        jobState.finished -> Panel.REPORT
        else -> Panel.NONE
    }
    val visible = hasFolders && (running || showCopy || selectedCount > 0 || rawPanelMode != Panel.NONE)

    // Congela o conteúdo enquanto o cartão desliza para fora, evitando piscar os botões ao fechar
    val panelMode = rememberLastWhile(visible, rawPanelMode)
    val shownSelected = rememberLastWhile(visible, selectedCount)
    val shownCensored = rememberLastWhile(visible, selectedCensoredCount)
    val effRunning = rememberLastWhile(visible, running)
    val shownLyricsPick = rememberLastWhile(visible && lyricsPick != null, lyricsPick)

    val displaySelected = rememberLastWhile(shownSelected > 0, shownSelected.coerceAtLeast(1))
    val labelSelected = if (shownSelected > 0) shownSelected else displaySelected

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) { it + extraSlidePx } + fadeIn(tween(180)),
        exit = slideOutVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) { it + extraSlidePx } + fadeOut(tween(140)),
        modifier = modifier.fillMaxWidth().onSizeChanged { if (visible) onHeightChanged(it.height) },
    ) {
        DisposableEffect(Unit) {
            onDispose { onHeightChanged(0) }
        }
        val dockBg by animateColorAsState(
            targetValue = if (panelMode == Panel.REPORT || panelMode == Panel.PICKER) surfaces.dock else colors.primaryContainer,
            animationSpec = tween(180),
            label = "dock bg",
        )
        val reportListOpen = panelMode == Panel.REPORT && reportCat != null
        val dockBottomPad by animateDpAsState(
            if (reportListOpen) 0.dp else 12.dp,
            spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
            label = "dock bottom pad",
        )
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = dockBg,
                shadowElevation = 12.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = dockBottomPad)) {
                    val contentKind = when (panelMode) {
                        Panel.REPORT -> 1
                        Panel.PICKER -> 2
                        else -> 0
                    }
                    AnimatedContent(
                        targetState = contentKind,
                        // O conteúdo novo entra enquanto o anterior sai; SizeTransform faz contorno e sombra acompanharem
                        transitionSpec = {
                            (fadeIn(tween(160, delayMillis = 40)) togetherWith fadeOut(tween(90)))
                                .using(SizeTransform(clip = true) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                        },
                        contentAlignment = Alignment.TopCenter,
                        label = "dock report switch",
                    ) { kind ->
                        when (kind) {
                            1 -> RoundReportContent(
                                jobState = jobState,
                                reportCat = reportCat,
                                byTags = byTags,
                                covers = covers,
                                nf = nf,
                                onSelectCat = onSelectReportCat,
                                onCloseReport = onCloseReport,
                                onOpenPreview = onOpenPreview,
                            )
                            2 -> if (shownLyricsPick != null) {
                                LyricsFilePickerContent(
                                    track = shownLyricsPick,
                                    onClose = onCloseLyricsPick,
                                    onPickFile = { id, name -> onPickLyricsFile(shownLyricsPick, id, name) },
                                )
                            }
                            else -> {
                            val topSlot = when {
                                panelMode == Panel.PROGRESS -> TopSlot.PROGRESS
                                shownSelected > 0 && !effRunning -> TopSlot.SELECTION
                                else -> TopSlot.NONE
                            }
                            Column(Modifier.fillMaxWidth()) {
                                // Slot único evita que Selection e Progress fiquem empilhados
                                // ao mesmo tempo durante a transição ao clicar em Download
                                AnimatedContent(
                                    targetState = topSlot,
                                    transitionSpec = {
                                        val enter = fadeIn(tween(140, delayMillis = if (initialState == TopSlot.NONE) 0 else 40))
                                        val exit = fadeOut(tween(80))
                                        (enter togetherWith exit).using(
                                            SizeTransform(clip = true) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) },
                                        )
                                    },
                                    contentAlignment = Alignment.TopCenter,
                                    label = "dock top slot",
                                ) { slot ->
                                    when (slot) {
                                        TopSlot.PROGRESS -> ProgressPanel(jobState, nf)
                                        TopSlot.SELECTION -> SelectionDockRow(
                                            selectedCount = labelSelected,
                                            nf = nf,
                                            onClear = onClearSelection,
                                            onSelectAll = onSelectAll,
                                            onInvert = onInvertSelection,
                                        )
                                        TopSlot.NONE -> Spacer(Modifier.fillMaxWidth().height(0.dp))
                                    }
                                }

                                val showFixRow = !effRunning && shownSelected > 0 && shownCensored > 0 && !(visible && jobState.finished)
                                AnimatedVisibility(
                                    visible = showFixRow,
                                    enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Bottom) + fadeIn(tween(140)),
                                    exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Bottom) + fadeOut(tween(90)),
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                        val view = LocalView.current
                                        FilledTonalButton(
                                            onClick = {
                                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                                onFixCensored()
                                            },
                                            shapes = ButtonDefaults.shapes(shape = CircleShape),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = colors.onPrimaryContainer.copy(alpha = 0.14f),
                                                contentColor = colors.onPrimaryContainer,
                                            ),
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            modifier = Modifier.fillMaxWidth().height(44.dp),
                                        ) {
                                            Icon(painterResource(R.drawable.ic_edit), contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                "Fix censored words",
                                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                DockButtonsRow(
                                    running = effRunning || (visible && jobState.finished),
                                    stop = jobState.stop,
                                    paused = jobState.paused,
                                    selectedCount = shownSelected,
                                    showCopy = showCopy,
                                    nf = nf,
                                    onDownloadClick = {
                                        if (effRunning) onStopDownload()
                                        else if (!(jobState.finished && !jobState.running)) onStartDownload()
                                    },
                                    onCopyClick = onStartCopyContent,
                                    onPauseClick = onTogglePause,
                                    onDeleteClick = onDeleteLyrics,
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LyricsFilePickerContent(
    track: Track,
    onClose: () -> Unit,
    onPickFile: (String, String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val view = LocalView.current

    data class Option(val id: String, val fileName: String, val format: String, val kind: String, val facts: Track.Facts?)

    val options = buildList {
        if (track.hasEmbedded) {
            add(Option("", "Embedded lyrics", "Embedded", "Embedded", track.embeddedFacts))
        }
        track.ttmlId?.let { id ->
            add(Option(id, track.ttmlFile, formatLabel(track.ttmlName, "TTML"), "TTML", track.ttmlFacts))
        }
        track.lrcId?.let { id ->
            add(Option(id, track.lrcFile, formatLabel(track.lrcName, "LRC"), "LRC", track.lrcFacts))
        }
    }

    Column(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, end = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).background(surfaces.inset, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_lyrics), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.shownTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("Choose lyrics file", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = colors.onSurfaceVariant)
            }
            IconButton(
                onClick = onClose,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(40.dp),
            ) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = "Close", tint = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (opt in options) {
                Surface(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onPickFile(opt.id, opt.fileName)
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = surfaces.inset,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            opt.fileName,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        FlowRow(
                            modifier = Modifier.padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            val (bg, fg) = syncColors(opt.facts, colors.onSurfaceVariant, surfaces.card)
                            LyricPillBadge(opt.format, syncLabel(opt.facts, opt.kind), bg, fg)
                            if (opt.facts?.byApp == true) {
                                StatusPill(
                                    "by app",
                                    colors.primary.copy(alpha = 0.12f),
                                    colors.primary,
                                    modifier = Modifier.semantics { contentDescription = "Downloaded by TTML Studio" },
                                )
                            }
                            if (opt.facts?.voicesEdited == true) {
                                EditedPill(colors.primary.copy(alpha = 0.12f), colors.primary)
                            }
                            if (opt.facts?.wordsFixed == true) {
                                UncensoredPill()
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SelectionDockRow(
    selectedCount: Int,
    nf: NumberFormat,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val fg = colors.onPrimaryContainer
    val btnBg = colors.onPrimaryContainer.copy(alpha = 0.12f)
    val iAll = remember { MutableInteractionSource() }
    val iInv = remember { MutableInteractionSource() }
    val lead = ButtonGroupDefaults.connectedLeadingButtonShapes().let { ButtonDefaults.shapes(shape = it.shape, pressedShape = it.pressedShape) }
    val trail = ButtonGroupDefaults.connectedTrailingButtonShapes().let { ButtonDefaults.shapes(shape = it.shape, pressedShape = it.pressedShape) }

    Row(
        Modifier.fillMaxWidth().padding(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClear()
            },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(36.dp),
        ) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear selection", tint = fg, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(4.dp))
        Text(
            "${nf.format(selectedCount)} selected",
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        ButtonGroup(
            overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
            expandedRatio = 0f,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            customItem(
                buttonGroupContent = {
                    FilledTonalButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onSelectAll()
                        },
                        shapes = lead,
                        interactionSource = iAll,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = btnBg, contentColor = fg),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text("Select all", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), maxLines = 1)
                    }
                },
                menuContent = {},
            )
            customItem(
                buttonGroupContent = {
                    FilledTonalButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onInvert()
                        },
                        shapes = trail,
                        interactionSource = iInv,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = btnBg, contentColor = fg),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text("Invert", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), maxLines = 1)
                    }
                },
                menuContent = {},
            )
        }
    }
}
