@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.download.CopyAction
import com.vidal.ttmldownloader.ui.download.ProgressPanel
import com.vidal.ttmldownloader.ui.download.RoundReportContent
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import java.text.NumberFormat

/** Cartão de download igual ao da home (sem lixeira e sem controles de seleção). */
@Composable
internal fun LyricsPreviewActivity.BottomDownloadContent() {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current
    val jobState by Job.state.collectAsState()
    val nf = remember { NumberFormat.getIntegerInstance() }
    val running = dockDownloading
    val stop = jobState.stop

    val mainBg by animateColorAsState(
        when {
            running && stop -> surfaces.inset
            running -> colors.errorContainer
            else -> colors.primary
        },
        motion.defaultEffectsSpec(),
        label = "preview dl bg",
    )
    val mainFg by animateColorAsState(
        when {
            running && stop -> colors.onSurfaceVariant
            running -> colors.error
            else -> colors.onPrimary
        },
        motion.defaultEffectsSpec(),
        label = "preview dl fg",
    )
    val mainIcon = when {
        running && stop -> R.drawable.ic_hourglass
        running -> R.drawable.ic_stop
        else -> R.drawable.ic_download
    }
    val mainLabel = when {
        running && stop -> "Stopping after this song…"
        running -> "Stop"
        else -> "Download lyrics"
    }

    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        AnimatedVisibility(
            visible = running,
            enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) + fadeIn(tween(140)),
            exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) + fadeOut(tween(90)),
        ) {
            ProgressPanel(jobState, nf)
        }
        val showCopyDock = !running && copyContentEnabled
        val dockTrailingRadius by animateDpAsState(if (showCopyDock) 8.dp else 28.dp, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "preview dl trailing radius")
        val leadingConnected = ButtonGroupDefaults.connectedLeadingButtonShapes()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    if (deleting) return@Button
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (running) Job.stopNow() else requestDownload(dock = true, copy = false)
                },
                enabled = !deleting,
                shapes = ButtonDefaults.shapes(
                    shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = dockTrailingRadius, bottomEnd = dockTrailingRadius),
                    pressedShape = leadingConnected.pressedShape,
                ),
                colors = ButtonDefaults.buttonColors(containerColor = mainBg, contentColor = mainFg),
                contentPadding = PaddingValues(horizontal = 18.dp),
                modifier = Modifier.weight(1f).height(56.dp),
            ) {
                AnimatedContent(
                    targetState = mainIcon to mainLabel,
                    transitionSpec = { (fadeIn(tween(110)) togetherWith fadeOut(tween(70))).using(null) },
                    contentAlignment = Alignment.Center,
                    label = "preview dl label",
                ) { (icon, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            CopyAction(showCopyDock) {
                if (!deleting) requestDownload(dock = true, copy = true)
            }
        }
    }
}

internal fun LyricsPreviewActivity.closeReport() {
    dockReportCat = null
    dockReport = false
}

/** Relatório da rodada no mesmo formato da home; fechar devolve o botão de download no topo. */
@Composable
internal fun LyricsPreviewActivity.BottomReportContent(panelHeight: Dp? = null) {
    val jobState by Job.state.collectAsState()
    val nf = remember { NumberFormat.getIntegerInstance() }
    val bottomPad by animateDpAsState(
        if (dockReportCat != null) 0.dp else 12.dp,
        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
        label = "preview report bottom pad",
    )
    Box(Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = bottomPad)) {
        RoundReportContent(
            jobState = jobState,
            reportCat = dockReportCat,
            byTags = prefs.getBoolean("byTags", false),
            covers = reportCovers,
            nf = nf,
            onSelectCat = { dockReportCat = it },
            onCloseReport = { closeReport() },
            onOpenPreview = { closeReport() },
            panelHeight = panelHeight,
            clickablePills = true,
        )
    }
}
