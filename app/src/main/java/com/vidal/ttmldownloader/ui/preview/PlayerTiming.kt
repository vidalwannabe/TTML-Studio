@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import android.view.HapticFeedbackConstants
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces

/** Área do slider e relógio isolada para [Player] não recompor a cada frame de áudio. */
@Composable
private fun LyricsPreviewActivity.PlayerPosition(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Slider(
            value = (if (dragging) dragPos else sliderPos).toFloat(),
            onValueChange = { v ->
                if (!dragging) dragging = true
                dragPos = v.toLong()
                timeText = fmt(dragPos) + " / " + fmt(duration)
                update()
            },
            onValueChangeFinished = {
                dragging = false
                playback?.seekTo(dragPos); update()
                syncTick()
                // A letra assenta na nova posição e volta a seguir
                following = true
                settleRequest++
            },
            enabled = playback != null && !draggingSelect,
            valueRange = 0f..maxOf(1L, duration).toFloat(),
            modifier = Modifier.semantics { contentDescription = "Song position" },
        )
        Text(
            timeText,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
            modifier = Modifier.align(Alignment.Start).padding(start = 6.dp),
        )
    }
}

/** Slider arrastável + tempo à esquerda e controles de player (anterior, tocar/pausar, próximo) à direita. */
@Composable
internal fun LyricsPreviewActivity.Player(editProgress: Float) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val controller = if (follow) followed?.controller else null
    val tonalColors = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    )
    val sideBtnSize = lerp(44.dp, 36.dp, editProgress)
    val playBtnSize = lerp(48.dp, 40.dp, editProgress)
    val sideShapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(lerp(14.dp, 11.dp, editProgress)), pressedShape = RoundedCornerShape(10.dp))
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = lerp(10.dp, 5.dp, editProgress)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerPosition(Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        FilledTonalIconButton(
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (controller != null) controller.transportControls.skipToPrevious()
                else {
                    playback?.seekTo(0L)
                    update()
                    following = true
                    settleRequest++
                }
            },
            shapes = sideShapes,
            colors = tonalColors,
            modifier = Modifier.size(sideBtnSize),
        ) {
            Icon(painterResource(R.drawable.ic_prev), contentDescription = if (controller != null) "Previous song" else "Restart song")
        }
        Spacer(Modifier.width(6.dp))
        FilledIconToggleButton(
            checked = playing,
            onCheckedChange = { togglePlay() },
            shapes = IconButtonDefaults.toggleableShapes(shape = CircleShape, checkedShape = RoundedCornerShape(lerp(14.dp, 11.dp, editProgress))),
            colors = IconButtonDefaults.filledIconToggleButtonColors(
                containerColor = colors.primary, contentColor = colors.onPrimary,
                checkedContainerColor = colors.primary, checkedContentColor = colors.onPrimary,
            ),
            modifier = Modifier.size(playBtnSize),
        ) {
            Crossfade(playing, animationSpec = tween(140), label = "play icon") { on ->
                Icon(painterResource(if (on) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = if (on) "Pause" else "Play")
            }
        }
        if (controller != null) {
            Spacer(Modifier.width(6.dp))
            FilledTonalIconButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    controller.transportControls.skipToNext()
                },
                shapes = sideShapes,
                colors = tonalColors,
                modifier = Modifier.size(sideBtnSize),
            ) {
                Icon(painterResource(R.drawable.ic_skip), contentDescription = "Next song")
            }
        }
    }
}

/** Card unificado de edição: barra de vozes (v1–v5, gp, bg, none) + ajuste fino de Lyrics timing. */
@Composable
internal fun LyricsPreviewActivity.Timing(landscape: Boolean = false, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val view = LocalView.current
    val value = when {
        offsetMs > 0 -> "+$offsetMs ms"
        offsetMs < 0 -> "−${-offsetMs} ms"
        else -> "0 ms"
    }
    val tagOrder = remember {
        listOf(
            LyricsVoiceEdit.VoiceTag.V1,
            LyricsVoiceEdit.VoiceTag.V2,
            LyricsVoiceEdit.VoiceTag.V3,
            LyricsVoiceEdit.VoiceTag.V4,
            LyricsVoiceEdit.VoiceTag.V5,
            LyricsVoiceEdit.VoiceTag.GP,
            LyricsVoiceEdit.VoiceTag.BG,
            LyricsVoiceEdit.VoiceTag.NONE,
        )
    }
    val editLocked = editorLocked
    val tagScroll = rememberScrollState()
    Column(Modifier.padding(start = 16.dp, top = if (compact) 8.dp else 14.dp, end = 8.dp, bottom = if (compact) 6.dp else 10.dp)) {
        if (shiftName != null) {
            val hasSel = selectedTargets.isNotEmpty()
            val rowAlpha = animateFloatAsState(if (hasSel && !editLocked) 1f else 0.62f, tween(140), label = "voice row alpha")
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp, bottom = if (hasTiming && !compact) 10.dp else 4.dp)
                    // Os botões não se sobrepõem. Uma camada basta para o grupo visível.
                    .graphicsLayer { alpha = rowAlpha.value }
                    .horizontalScroll(tagScroll),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tag in tagOrder) {
                    val (bg, fg) = voiceTagColors(tag)
                    Surface(
                        onClick = {
                            if (hasSel && !editLocked) {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                applyVoiceTag(tag)
                            }
                        },
                        enabled = hasSel && !editLocked,
                        shape = CircleShape,
                        color = bg,
                        border = voiceTagBorder(tag),
                        modifier = Modifier.size(26.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                voiceTagLabel(tag),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = fg,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        if (hasTiming) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = if (landscape) Modifier.horizontalScroll(rememberScrollState()) else Modifier) {
                Text("Lyrics timing", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), color = colors.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text(
                    value,
                    style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFamily = LocalAppFonts.current.numbers, fontSize = 20.sp, fontFeatureSettings = "tnum"),
                    color = colors.onSurface,
                    modifier = (if (landscape) Modifier else Modifier.weight(1f)).semantics { contentDescription = "Lyrics timing, $offsetMs milliseconds" },
                )
            }
            if (!compact) Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tonal = IconButtonDefaults.filledTonalIconButtonColors(containerColor = surfaces.inset, contentColor = colors.onSurfaceVariant)
                FilledTonalIconButton(onClick = { nudge(-LyricsPreviewActivity.STEP) }, enabled = !editLocked, shapes = IconButtonDefaults.shapes(shape = CircleShape), colors = tonal, modifier = Modifier.size(34.dp)) {
                    Icon(painterResource(R.drawable.ic_remove), contentDescription = "50 ms earlier")
                }
                // Slider do M3 Expressive em passos de 50 ms: o meio é "sem ajuste"
                Slider(
                    value = offsetMs.toFloat(),
                    onValueChange = { v ->
                        if (!editLocked) {
                            if (!timingDragging) {
                                timingDragging = true
                                pushUndoSnapshot()
                            }
                            setOffset(Math.round(v / LyricsPreviewActivity.STEP) * LyricsPreviewActivity.STEP)
                        }
                    },
                    onValueChangeFinished = {
                        timingDragging = false
                        val top = undoStack.lastOrNull()
                        if (top != null && top.offsetMs == offsetMs && top.voiceEdits == voiceEdits && top.bgVoiceEdits == bgVoiceEdits) {
                            undoStack = undoStack.dropLast(1)
                        }
                        if (!hasPendingEdits) undoStack = emptyList()
                        flushPendingPlayerChange()
                    },
                    enabled = !editLocked,
                    valueRange = (-maxOffset).toFloat()..maxOffset.toFloat(),
                    modifier = Modifier.weight(1f).height(34.dp).padding(horizontal = 4.dp).semantics { contentDescription = "Lyrics timing" },
                )
                FilledTonalIconButton(onClick = { nudge(LyricsPreviewActivity.STEP) }, enabled = !editLocked, shapes = IconButtonDefaults.shapes(shape = CircleShape), colors = tonal, modifier = Modifier.size(34.dp)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = "50 ms later")
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}
