package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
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
import com.vidal.ttmldownloader.ui.CoverLoader
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import java.text.NumberFormat

internal enum class Panel { NONE, PROGRESS, REPORT, FIX }

/**
 * Cartão flutuante preso embaixo da tela: mostra o progresso do download, o relatório da rodada
 * (ou o botão "Fix censored words") e a fileira de botões (Download/Stop, Pause/Resume e lixeira).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DownloadDock(
    hasFolders: Boolean,
    scanning: Boolean,
    activeKeys: Set<String>,
    selectedCount: Int,
    jobState: JobState,
    reportCat: String?,
    byTags: Boolean,
    covers: CoverLoader,
    nf: NumberFormat,
    onStartDownload: () -> Unit,
    onStopDownload: () -> Unit,
    onTogglePause: () -> Unit,
    onDeleteLyrics: () -> Unit,
    onConfirmFix: () -> Unit,
    onSelectReportCat: (String?) -> Unit,
    onCloseReport: () -> Unit,
    onOpenPreview: (Track) -> Unit,
    onHeightChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme

    val running = jobState.running
    val panelMode = when {
        running -> Panel.PROGRESS
        jobState.finished -> Panel.REPORT
        activeKeys == setOf(Filter.CENSORED.key) && !scanning && hasFolders -> Panel.FIX
        else -> Panel.NONE
    }
    val visible = hasFolders && (running || selectedCount > 0 || panelMode != Panel.NONE)

    LaunchedEffect(visible) {
        if (!visible) onHeightChanged(0)
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(motion.defaultSpatialSpec()) { it / 2 + 120 } + fadeIn(motion.defaultEffectsSpec()),
        exit = slideOutVertically(motion.fastEffectsSpec()) { it / 2 + 120 } + fadeOut(motion.fastEffectsSpec()),
        modifier = modifier.fillMaxWidth().onSizeChanged { onHeightChanged(if (visible) it.height else 0) },
    ) {
        val dockBg by animateColorAsState(
            targetValue = if (panelMode == Panel.REPORT || panelMode == Panel.FIX) surfaces.dock else colors.primaryContainer,
            animationSpec = motion.defaultEffectsSpec(),
            label = "dock bg",
        )
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = dockBg,
                shadowElevation = 12.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .animateContentSize(motion.defaultSpatialSpec()),
                ) {
                    AnimatedContent(
                        targetState = panelMode,
                        transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "dock panel",
                    ) { mode ->
                        when (mode) {
                            Panel.PROGRESS -> ProgressPanel(jobState, nf)
                            Panel.REPORT -> RoundReportContent(
                                jobState = jobState,
                                reportCat = reportCat,
                                byTags = byTags,
                                covers = covers,
                                nf = nf,
                                onSelectCat = onSelectReportCat,
                                onCloseReport = onCloseReport,
                                onOpenPreview = onOpenPreview,
                            )
                            Panel.FIX -> FixCensoredCard(onClick = onConfirmFix)
                            Panel.NONE -> Spacer(Modifier.fillMaxWidth())
                        }
                    }

                    AnimatedVisibility(
                        visible = panelMode != Panel.REPORT,
                        enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
                        exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        DockButtonsRow(
                            running = running,
                            stop = jobState.stop,
                            paused = jobState.paused,
                            selectedCount = selectedCount,
                            nf = nf,
                            onDownloadClick = { if (running) onStopDownload() else onStartDownload() },
                            onPauseClick = onTogglePause,
                            onDeleteClick = onDeleteLyrics,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProgressPanel(jobState: JobState, nf: NumberFormat) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val done = jobState.done
    val total = jobState.total
    val progressTarget = if (total == 0) 0f else done / total.toFloat()
    val progress by animateFloatAsState(progressTarget, motion.defaultSpatialSpec(), label = "dock progress")
    val pct = if (total == 0) "" else "${done * 100 / total}%"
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
                    fontSize = 36.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.onPrimaryContainer,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = title,
                    transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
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
        LinearWavyProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = colors.primary,
            trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
            amplitude = { if (!jobState.paused) 1f else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DockButtonsRow(
    running: Boolean,
    stop: Boolean,
    paused: Boolean,
    selectedCount: Int,
    nf: NumberFormat,
    onDownloadClick: () -> Unit,
    onPauseClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val tones = LocalAppTones.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current

    val partner = running && !stop
    val leadingConnected = ButtonGroupDefaults.connectedLeadingButtonShapes()
    val trailingConnected = ButtonGroupDefaults.connectedTrailingButtonShapes()
    val mainShape = if (partner) ButtonDefaults.shapes(shape = leadingConnected.shape, pressedShape = leadingConnected.pressedShape)
    else ButtonDefaults.shapes(shape = CircleShape)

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

    // Um único valor limitado entre 0 e 1 evita que a mola espacial passe do alvo e corte os botões
    val trashSpace = animateFloatAsState(if (running) 0f else 1f, motion.defaultSpatialSpec(), label = "trash space").value.coerceIn(0f, 1f)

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
            Icon(painterResource(mainIcon), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(mainLabel, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        AnimatedVisibility(
            visible = partner,
            enter = expandHorizontally(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
            exit = shrinkHorizontally(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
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

        if (trashSpace > 0f) {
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
                        .alpha((trashSpace * 2f - 1f).coerceIn(0f, 1f)),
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
