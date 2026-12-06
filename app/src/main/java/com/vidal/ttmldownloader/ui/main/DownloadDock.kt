package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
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
import com.vidal.ttmldownloader.download.JobState
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.ui.theme.CleanDownloadButton
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import java.text.NumberFormat
import kotlin.math.roundToInt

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
    showClean: Boolean,
    onStartDownload: () -> Unit,
    onStartCleanDownload: () -> Unit,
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
    val visible = hasFolders && (running || selectedCount > 0 || rawPanelMode != Panel.NONE)

    // Congela o conteúdo enquanto o cartão desliza para fora, evitando piscar os botões ao fechar
    var lastPanelMode by remember { mutableStateOf(rawPanelMode) }
    var lastSelectedCount by remember { mutableIntStateOf(selectedCount) }
    var lastSelectedCensoredCount by remember { mutableIntStateOf(selectedCensoredCount) }
    var lastRunning by remember { mutableStateOf(running) }
    var lastLyricsPick by remember { mutableStateOf(lyricsPick) }
    SideEffect {
        if (visible) {
            lastPanelMode = rawPanelMode
            lastSelectedCount = selectedCount
            lastSelectedCensoredCount = selectedCensoredCount
            lastRunning = running
            if (lyricsPick != null) lastLyricsPick = lyricsPick
        }
    }
    val panelMode = if (visible) rawPanelMode else lastPanelMode
    val shownSelected = if (visible) selectedCount else lastSelectedCount
    val shownCensored = if (visible) selectedCensoredCount else lastSelectedCensoredCount
    val effRunning = if (visible) running else lastRunning
    val shownLyricsPick = if (visible && lyricsPick != null) lyricsPick else lastLyricsPick

    var displaySelected by remember { mutableIntStateOf(shownSelected.coerceAtLeast(1)) }
    SideEffect {
        if (shownSelected > 0) displaySelected = shownSelected
    }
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
                                            onSurface = false,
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
                                    showClean = showClean,
                                    nf = nf,
                                    onDownloadClick = {
                                        if (effRunning) onStopDownload()
                                        else if (!(jobState.finished && !jobState.running)) onStartDownload()
                                    },
                                    onCleanClick = onStartCleanDownload,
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
    onSurface: Boolean,
    nf: NumberFormat,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val view = LocalView.current
    val fg = if (onSurface) colors.onSurface else colors.onPrimaryContainer
    val btnBg = if (onSurface) surfaces.inset else colors.onPrimaryContainer.copy(alpha = 0.12f)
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProgressPanel(jobState: JobState, nf: NumberFormat) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val done = jobState.done
    val total = jobState.total
    val progressTarget = if (total == 0) 0f else done / total.toFloat()
    val progressState = animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "dock progress",
    )
    val pct = if (total == 0) "0%" else "${(progressState.value * 100f).roundToInt().coerceIn(0, 100)}%"
    val title = when {
        jobState.stop -> "Stopping after this song…"
        jobState.paused -> "Paused"
        jobState.fixing -> "Fixing censored words…"
        else -> "Downloading lyrics…"
    }
    val detail = "${nf.format(done)} of ${nf.format(total)}" + (jobState.current?.let { "  ·  ${it.shownTitle}" } ?: "")

    Column(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, end = 6.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pct,
                style = MaterialTheme.typography.displaySmallEmphasized.copy(
                    fontFamily = LocalAppFonts.current.numbers,
                    fontSize = 36.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.onPrimaryContainer,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = title,
                    transitionSpec = { (fadeIn(tween(120)) togetherWith fadeOut(tween(80))).using(null) },
                    modifier = Modifier.fillMaxWidth(),
                    label = "progress title",
                ) { t ->
                    Text(
                        t,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        AnimatedContent(
            targetState = done == 0 && !jobState.paused,
            transitionSpec = { (fadeIn(tween(150)) togetherWith fadeOut(tween(120))).using(null) },
            label = "dock progress mode",
        ) { indeterminate ->
            if (indeterminate) {
                LinearWavyProgressIndicator(
                    color = colors.primary,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearWavyProgressIndicator(
                    progress = { progressState.value.coerceIn(0f, 1f) },
                    color = colors.primary,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                    amplitude = { if (!jobState.paused) 1f else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockButtonsRow(
    running: Boolean,
    stop: Boolean,
    paused: Boolean,
    selectedCount: Int,
    showClean: Boolean,
    nf: NumberFormat,
    onDownloadClick: () -> Unit,
    onCleanClick: () -> Unit,
    onPauseClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val tones = LocalAppTones.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current

    val showPause = running && !stop
    val showCleanBtn = !running && showClean
    val partner = showPause || showCleanBtn
    val leadingConnected = ButtonGroupDefaults.connectedLeadingButtonShapes()
    val trailingConnected = ButtonGroupDefaults.connectedTrailingButtonShapes()
    val trailingRadius by animateDpAsState(if (partner) 8.dp else 28.dp, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "dl trailing radius")
    val mainShape = ButtonDefaults.shapes(
        shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = trailingRadius, bottomEnd = trailingRadius),
        pressedShape = leadingConnected.pressedShape,
    )

    val mainBg by animateColorAsState(
        when {
            running && stop -> surfaces.inset
            running -> colors.errorContainer
            else -> colors.primary
        },
        motion.defaultEffectsSpec(),
        label = "dl btn bg",
    )
    val mainFg by animateColorAsState(
        when {
            running && stop -> colors.onSurfaceVariant
            running -> colors.error
            else -> colors.onPrimary
        },
        motion.defaultEffectsSpec(),
        label = "dl btn fg",
    )
    val mainIcon = when {
        running && stop -> R.drawable.ic_hourglass
        running -> R.drawable.ic_stop
        else -> R.drawable.ic_download
    }
    val mainLabel = when {
        running && stop -> "Stopping after this song…"
        running -> "Stop"
        selectedCount > 0 -> "Download ${nf.format(selectedCount)} " + if (selectedCount == 1) "lyric" else "lyrics"
        else -> "Download lyrics"
    }

    // Um único valor limitado entre 0 e 1 com mola crítica evita corte na borda esquerda da lixeira
    val trashSpace = animateFloatAsState(if (running) 0f else 1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "trash space").value.coerceIn(0f, 1f)

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Button(
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onDownloadClick()
            },
            shapes = mainShape,
            colors = ButtonDefaults.buttonColors(containerColor = mainBg, contentColor = mainFg),
            contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier.weight(1f).height(56.dp),
        ) {
            AnimatedContent(
                targetState = mainIcon to mainLabel,
                transitionSpec = { (fadeIn(tween(110)) togetherWith fadeOut(tween(70))).using(null) },
                contentAlignment = Alignment.Center,
                label = "dl btn label",
            ) { (icon, label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        AnimatedVisibility(
            visible = showCleanBtn,
            enter = expandHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Start, clip = true) + fadeIn(tween(140)),
            exit = shrinkHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Start, clip = true) + fadeOut(tween(90)),
        ) {
            Row {
                Spacer(Modifier.width(2.dp))
                CleanDownloadButton(
                    onClick = onCleanClick,
                    height = 56.dp,
                    width = 56.dp,
                    iconSize = 22.dp,
                    contentDescription = if (selectedCount > 0) "Clean download ${nf.format(selectedCount)} lyrics" else "Clean download lyrics",
                )
            }
        }

        AnimatedVisibility(
            visible = showPause,
            enter = expandHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Start, clip = true) + fadeIn(tween(140)),
            exit = shrinkHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Start, clip = true) + fadeOut(tween(90)),
        ) {
            val pauseBg by animateColorAsState(if (paused) tones.successContainer else tones.warningContainer, motion.fastEffectsSpec(), label = "pause bg")
            val pauseFg by animateColorAsState(if (paused) tones.success else tones.warning, motion.fastEffectsSpec(), label = "pause fg")
            Row {
                Spacer(Modifier.width(2.dp))
                Button(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onPauseClick()
                    },
                    shapes = ButtonDefaults.shapes(shape = trailingConnected.shape, pressedShape = trailingConnected.pressedShape),
                    colors = ButtonDefaults.buttonColors(containerColor = pauseBg, contentColor = pauseFg),
                    contentPadding = PaddingValues(start = 16.dp, end = 18.dp),
                    modifier = Modifier.height(56.dp).semantics { contentDescription = if (paused) "Resume" else "Pause" },
                ) {
                    Icon(painterResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (paused) "Resume" else "Pause", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1)
                }
            }
        }

        if (trashSpace > 0.01f) {
            val btnScale = ((trashSpace - 0.35f) / 0.65f).coerceIn(0f, 1f)
            Box(
                Modifier.width((48.dp + 6.dp) * trashSpace).height(48.dp).clipToBounds(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                FilledTonalIconButton(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onDeleteClick()
                    },
                    shapes = IconButtonDefaults.shapes(shape = CircleShape),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = colors.errorContainer, contentColor = colors.error),
                    modifier = Modifier
                        .requiredSize(48.dp)
                        .graphicsLayer {
                            scaleX = btnScale
                            scaleY = btnScale
                            alpha = btnScale
                        },
                ) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = if (selectedCount > 0) "Delete the selected lyrics" else "Delete all lyrics",
                    )
                }
            }
        }
    }
}
