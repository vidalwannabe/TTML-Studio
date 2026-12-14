package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.ui.download.CopyAction
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DockButtonsRow(
    running: Boolean,
    stop: Boolean,
    paused: Boolean,
    selectedCount: Int,
    showCopy: Boolean,
    nf: NumberFormat,
    onDownloadClick: () -> Unit,
    onCopyClick: () -> Unit,
    onPauseClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val tones = LocalAppTones.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current

    val showPause = running && !stop
    val showCopyBtn = !running && showCopy
    val partner = showPause || showCopyBtn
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

        CopyAction(showCopyBtn, onClick = onCopyClick)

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
