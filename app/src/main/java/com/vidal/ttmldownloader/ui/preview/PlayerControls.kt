@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.groupItemShapes
import com.vidal.ttmldownloader.ui.theme.rememberLastWhile
import kotlin.math.roundToInt

@Composable
internal fun LyricsPreviewActivity.LandscapePanel(modifier: Modifier, p: Float) {
    val slot = bottomSlot
    val surfaces = LocalAppSurfaces.current
    BoxWithConstraints(modifier) {
        val width = maxWidth
        val compact = maxHeight < 312.dp
        val shortLabels = width < 370.dp || LocalDensity.current.fontScale > 1.15f
        Column(Modifier.fillMaxSize().padding(bottom = 12.dp)) {
            TopBar(landscape = true)
            // O player e a barra superior são medidos antes da área central.
            Column(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
                if (slot == LyricsPreviewActivity.BottomSlot.REPORT) {
                    Surface(
                        shape = groupItemShapes(0, 2).shape,
                        color = surfaces.dock,
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 3.dp),
                    ) {
                        BoxWithConstraints {
                            val reportHeight = maxHeight
                            Box(Modifier.verticalScroll(rememberScrollState())) {
                                BottomReportContent(panelHeight = reportHeight)
                            }
                        }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (slot == LyricsPreviewActivity.BottomSlot.DOWNLOAD) {
                            if (!dockDownloading) Box(Modifier.onlyIfFits()) { TitleBlock(1f, width) }
                        } else {
                            val extra = loaded?.run { byApp || edited || wordsFixed || converted } == true
                            val small = compact || extra || LocalDensity.current.fontScale > 1.15f
                            Box(Modifier.verticalScroll(rememberScrollState())) {
                                LandscapeTitle(p, editing = false, width, compact = small)
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        ControlPills(Modifier.align(Alignment.End), landscape = true, compact = shortLabels)
                        // A sombra fica fora do recorte de rolagem e da animação.
                        if (slot == LyricsPreviewActivity.BottomSlot.DOWNLOAD) {
                            Surface(
                                shape = groupItemShapes(0, 2).shape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shadowElevation = 6.dp,
                                modifier = Modifier.padding(bottom = 3.dp),
                            ) {
                                Box(Modifier.verticalScroll(rememberScrollState(), reverseScrolling = true)) {
                                    BottomDownloadContent()
                                }
                            }
                        } else if (p > 0f) {
                            Surface(
                                shape = groupItemShapes(0, 2).shape,
                                color = surfaces.card,
                                shadowElevation = 6.dp * p,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 3.dp * p),
                            ) {
                                Box(Modifier.revealHeight(p).verticalScroll(rememberScrollState())) {
                                    Timing(landscape = true, compact = compact)
                                }
                            }
                        }
                    }
                }
            }
            Box(Modifier.padding(horizontal = 16.dp)) {
                PlayerCard(if (compact) 1f else p, slot != LyricsPreviewActivity.BottomSlot.NONE)
            }
        }
    }
}

@Composable
private fun LyricsPreviewActivity.PlayerCard(editProgress: Float, showTopCard: Boolean) {
    val surfaces = LocalAppSurfaces.current
    val playerTopRadius by animateDpAsState(
        if (showTopCard) 6.dp else 24.dp,
        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
        label = "player top radius",
    )
    Surface(
        shape = RoundedCornerShape(topStart = playerTopRadius, topEnd = playerTopRadius, bottomStart = 24.dp, bottomEnd = 24.dp),
        color = surfaces.card,
        shadowElevation = 6.dp,
    ) { Player(editProgress) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricsPreviewActivity.ControlPills(modifier: Modifier, landscape: Boolean, compact: Boolean = false) {
    val surfaces = LocalAppSurfaces.current
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val editLocked = editorLocked
    val pillAnim = spring<androidx.compose.ui.unit.IntSize>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
    val showClear = voiceEditorOpen && selectedTargets.isNotEmpty() && !dockReport && !dockDownloading
    val showFollow = hasTiming && !following && !dockReport && !dockDownloading
    val showEdit = hasFileNow && shiftName != null && hasLyricsNow && !dockReport && !dockDownloading
    val showDiscard = hasPendingEdits && !dockReport && !dockDownloading
    val anyPill = showClear || showFollow || showEdit || showDiscard
    val inset = if (compact) 8.dp else 12.dp

    // Pílulas flutuantes alinhadas à direita: [Clear selection] [Follow] [Edit lyrics / Close editor] [↺ Discard]
    AnimatedVisibility(
        visible = anyPill,
        enter = expandVertically(pillAnim, expandFrom = Alignment.Bottom) + fadeIn(tween(150)),
        exit = shrinkVertically(pillAnim, shrinkTowards = Alignment.Bottom) + fadeOut(tween(100)),
        modifier = modifier,
    ) {
        val actions: @Composable () -> Unit = {
            androidx.compose.animation.AnimatedVisibility(
                visible = showClear,
                enter = expandHorizontally(pillAnim, expandFrom = Alignment.End, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.End, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
            ) {
                Box(Modifier.padding(end = if (showFollow || showEdit || showDiscard) 6.dp else 0.dp)) {
                    Surface(
                        onClick = {
                            if (editLocked) return@Surface
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            selectedTargets = emptySet()
                        },
                        enabled = !editLocked,
                        shape = CircleShape,
                        color = surfaces.card,
                        shadowElevation = 4.dp,
                        modifier = Modifier.height(32.dp),
                    ) {
                        Box(Modifier.padding(horizontal = inset), contentAlignment = Alignment.Center) {
                            Text(
                                if (compact) "Clear" else "Clear selection",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showFollow,
                enter = expandHorizontally(pillAnim, expandFrom = Alignment.End, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.End, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
            ) {
                Box(Modifier.padding(end = if (showEdit || showDiscard) 6.dp else 0.dp)) {
                    Surface(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            following = true
                            settleRequest++
                        },
                        enabled = !draggingSelect,
                        shape = CircleShape,
                        color = colors.primaryContainer,
                        shadowElevation = 4.dp,
                        modifier = Modifier.height(32.dp),
                    ) {
                        Box(Modifier.padding(horizontal = inset), contentAlignment = Alignment.Center) {
                            Text(
                                "Follow",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                color = colors.onPrimaryContainer,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showEdit,
                enter = expandHorizontally(pillAnim, expandFrom = Alignment.End, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
                exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.End, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.88f, transformOrigin = TransformOrigin(1f, 0.5f)),
            ) {
                val editBg by animateColorAsState(
                    if (voiceEditorOpen) colors.primaryContainer else surfaces.card,
                    tween(160),
                    label = "edit pill bg",
                )
                val editFg by animateColorAsState(
                    if (voiceEditorOpen) colors.onPrimaryContainer else colors.onSurface,
                    tween(160),
                    label = "edit pill fg",
                )
                Box(Modifier.padding(end = if (showDiscard) 6.dp else 0.dp)) {
                    Surface(
                        onClick = {
                            if (editLocked) return@Surface
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            if (voiceEditorOpen) closeVoiceEditor() else voiceEditorOpen = true
                        },
                        enabled = !editLocked,
                        shape = CircleShape,
                        color = editBg,
                        shadowElevation = 4.dp,
                        modifier = Modifier.height(32.dp),
                    ) {
                        Box(Modifier.padding(horizontal = inset), contentAlignment = Alignment.Center) {
                            AnimatedContent(
                                targetState = voiceEditorOpen,
                                transitionSpec = {
                                    (fadeIn(tween(130, delayMillis = 40)) togetherWith fadeOut(tween(70)))
                                        .using(SizeTransform(clip = false) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                                },
                                contentAlignment = Alignment.Center,
                                label = "edit pill label",
                            ) { open ->
                                Text(
                                    if (open && compact) "Close" else if (open) "Close editor" else "Edit lyrics",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = editFg,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showDiscard,
                enter = expandHorizontally(pillAnim, expandFrom = Alignment.Start, clip = false) + fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.85f, transformOrigin = TransformOrigin(0f, 0.5f)),
                exit = shrinkHorizontally(pillAnim, shrinkTowards = Alignment.Start, clip = false) + fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.85f, transformOrigin = TransformOrigin(0f, 0.5f)),
            ) {
                Surface(
                    onClick = {
                        if (editLocked) return@Surface
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        undoLastEdit()
                    },
                    enabled = !editLocked,
                    shape = CircleShape,
                    color = colors.errorContainer,
                    shadowElevation = 4.dp,
                    modifier = Modifier.size(32.dp).semantics { contentDescription = "Undo last change" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painterResource(R.drawable.ic_undo),
                            contentDescription = null,
                            tint = colors.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        if (landscape && LocalConfiguration.current.screenWidthDp >= 550) {
            FlowRow(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) { actions() }
        } else {
            Row(
                Modifier.padding(bottom = 8.dp).horizontalScroll(rememberScrollState(), reverseScrolling = landscape),
                verticalAlignment = Alignment.CenterVertically,
            ) { actions() }
        }
    }
}

/** Cartões sobre a letra no modo retrato. */
@Composable
internal fun LyricsPreviewActivity.Controls(modifier: Modifier, editProgress: Float, onControlsTop: (Float) -> Unit) {
    val surfaces = LocalAppSurfaces.current
    val colors = MaterialTheme.colorScheme
    val slot = bottomSlot
    val showTopCard = slot != LyricsPreviewActivity.BottomSlot.NONE
    val shownSlot = rememberLastWhile(showTopCard, if (showTopCard) slot else LyricsPreviewActivity.BottomSlot.TIMING)

    Column(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 20.dp)
        .onGloballyPositioned { onControlsTop(it.positionInRoot().y) }) {
        ControlPills(Modifier.align(Alignment.End), landscape = false)
        val topCardProgress by animateFloatAsState(
            targetValue = if (showTopCard) 1f else 0f,
            animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
            label = "top card progress",
        )
        val t = topCardProgress.coerceIn(0f, 1f)
        Column(Modifier.fillMaxWidth()) {
            if (t > 0.002f || showTopCard) {
                val cardBg by animateColorAsState(
                    targetValue = when (shownSlot) {
                        LyricsPreviewActivity.BottomSlot.DOWNLOAD -> colors.primaryContainer
                        LyricsPreviewActivity.BottomSlot.REPORT -> surfaces.dock
                        LyricsPreviewActivity.BottomSlot.TIMING, LyricsPreviewActivity.BottomSlot.NONE -> surfaces.card
                    },
                    animationSpec = tween(180),
                    label = "bottom card bg",
                )
                Box(Modifier.fillMaxWidth().padding(bottom = 3.dp * t)) {
                    Surface(
                        shape = groupItemShapes(0, 2).shape,
                        color = cardBg,
                        shadowElevation = 6.dp * t,
                        modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = (t * 2.5f).coerceIn(0f, 1f) },
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clipToBounds()
                                .layout { measurable, constraints ->
                                    val p = measurable.measure(constraints)
                                    val h = (p.height * t).roundToInt().coerceAtLeast(0)
                                    layout(p.width, h) { p.placeRelative(0, h - p.height) }
                                },
                        ) {
                            AnimatedContent(
                                targetState = shownSlot,
                                transitionSpec = {
                                    (fadeIn(tween(160, delayMillis = 40)) togetherWith fadeOut(tween(90)))
                                        .using(SizeTransform(clip = true) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                                },
                                contentAlignment = Alignment.TopCenter,
                                label = "bottom card switch",
                            ) { slot ->
                                when (slot) {
                                    LyricsPreviewActivity.BottomSlot.TIMING -> Timing()
                                    LyricsPreviewActivity.BottomSlot.DOWNLOAD -> BottomDownloadContent()
                                    LyricsPreviewActivity.BottomSlot.REPORT -> BottomReportContent()
                                    LyricsPreviewActivity.BottomSlot.NONE -> Spacer(Modifier.fillMaxWidth().height(0.dp))
                                }
                            }
                        }
                    }
                }
            }
            PlayerCard(editProgress, showTopCard)
        }
    }
}
