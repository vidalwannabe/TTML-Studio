package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.groupCorners
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GroupRow(
    row: Library.Row.Group,
    segIdx: Int,
    segCount: Int,
    topGap: Dp,
    overrideTopGapPx: Float?,
    library: Library,
    selectedKeys: Set<String>,
    selecting: Boolean,
    filtered: Boolean,
    byTags: Boolean,
    canSelect: Boolean,
    renderTick: Long,
    coverVersion: Long,
    covers: CoverLoader,
    onToggleOpen: () -> Unit,
    onToggleGroup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current

    val first = row.tracks.first()
    val shown = row.shown
    val (title, sub) = remember(row.key, row.tracks.size, row.artist, byTags, renderTick) {
        val withLyrics = row.tracks.count { it.hasLyrics }
        val counts = "$withLyrics of ${row.tracks.size} with lyrics"
        val t = if (row.artist) library.artistOf(first) else first.albumName
        val s = if (row.artist) {
            val albums = row.tracks.map { it.albumKey }.distinct().size
            "${if (albums == 1) "1 album" else "$albums albums"}  ·  $counts"
        } else {
            if (first.artistName.isEmpty() || row.depth > 0) counts else "${first.artistName}  ·  $counts"
        }
        t to s
    }

    val selCount = remember(shown, selectedKeys) { shown.count { it.key in selectedKeys } }
    val allSel = selCount > 0 && selCount == shown.size
    val (working, errors) = remember(row.key, renderTick) {
        row.tracks.any { it.state == State.WORKING } to row.tracks.count { it.state == State.ERROR }
    }
    val pillNow: GroupPill = when {
        allSel -> GroupPill.All
        selCount > 0 -> GroupPill.Selected(selCount)
        working -> GroupPill.Downloading
        errors > 0 -> GroupPill.Errors(errors)
        else -> GroupPill.None
    }
    // Entre uma música e a próxima do mesmo grupo, nenhuma fica "baixando" por um instante: a pill
    // "Downloading" espera um pouco antes de sair, para não piscar a cada troca de música
    var pillState by remember { mutableStateOf(pillNow) }
    LaunchedEffect(pillNow) {
        if (pillState == GroupPill.Downloading && pillNow == GroupPill.None) delay(600L)
        pillState = pillNow
    }
    var hadPill by remember { mutableStateOf(pillNow != GroupPill.None) }
    if (pillNow != GroupPill.None) hadPill = true

    val angle by animateFloatAsState(
        targetValue = if (row.open) 90f else 0f,
        animationSpec = CHEVRON_SPEC,
        label = "group chevron",
    )
    val desc = "$title, $sub, " + (if (row.open) "expanded" else "collapsed") +
        (if (allSel) ", selected" else if (selCount > 0) ", $selCount selected" else "") + ". Long press to select"

    val selFg = remember(surfaces.selection, surfaces.onSelection) { contrastOn(surfaces.selection, surfaces.onSelection) }
    val baseBg = if (row.depth > 0) surfaces.cardChild else surfaces.card
    val selT by animateFloatAsState(if (allSel) 1f else 0f, motion.fastEffectsSpec(), label = "group sel")
    val cardBg = lerp(baseBg, surfaces.selection, selT)
    val titleColor = lerp(colors.onSurface, selFg, selT)
    val subColor = lerp(colors.onSurfaceVariant, selFg.copy(alpha = 0.78f), selT)
    val matchColor = lerp(colors.primary, selFg, selT)
    val chevronBg = lerp(surfaces.screen, selFg.copy(alpha = 0.14f), selT)
    val chevronFg = lerp(colors.onSurfaceVariant, selFg, selT)

    val minHeight = if (row.artist) 72.dp else 64.dp
    val coverSize = when {
        row.artist -> 52.dp
        row.depth > 0 -> 44.dp
        else -> 48.dp
    }
    val coverCorner = if (row.artist) 12.dp else 10.dp
    val vPad = if (row.artist) 8.dp else 6.dp

    val scope = rememberCoroutineScope()
    val interactionSource = remember(scope) { DelayedPressInteractionSource(scope, delayMs = 120L) }
    SideEffect { interactionSource.delayMs = if (selecting) 0L else 120L }

    val animGap by animateDpAsState(topGap, GROUP_GAP_SPEC, label = "group top gap")
    val gap = if (overrideTopGapPx != null) with(LocalDensity.current) { overrideTopGapPx.toDp() } else animGap
    Box(modifier.fillMaxWidth().padding(start = (10 * row.depth).dp, top = gap.coerceAtLeast(0.dp))) {
        SegmentedListItem(
            onClick = { if (selecting) onToggleGroup() else onToggleOpen() },
            onLongClick = if (canSelect) {
                {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onToggleGroup()
                }
            } else null,
            interactionSource = interactionSource,
            shapes = animatedGroupShapes(segIdx, segCount, big = 24.dp, small = 6.dp),
            colors = groupItemColors(cardBg),
            contentPadding = PaddingValues(start = 10.dp, top = vPad, end = 12.dp, bottom = vPad),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { TrackCover(first, byTags, covers, size = coverSize, corner = coverCorner, coverVersion = coverVersion) },
            supportingContent = {
                Column {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 16.sp),
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = filtered,
                        enter = expandVertically(tween(180), expandFrom = Alignment.Top) + fadeIn(tween(150)),
                        exit = shrinkVertically(tween(150), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                    ) {
                        val n = shown.size
                        val word = if (shown.all { it.hasLyrics }) (if (n == 1) "lyric" else "lyrics") else (if (n == 1) "song" else "songs")
                        Text(
                            "$n $word ${if (n == 1) "matches" else "match"} filter",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
                            color = matchColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hadPill) {
                        AnimatedContent(
                            targetState = pillState,
                            transitionSpec = {
                                (fadeIn(tween(90)) togetherWith fadeOut(tween(70))).using(null)
                            },
                            contentAlignment = Alignment.CenterEnd,
                            contentKey = { it.kindKey },
                            label = "group pill",
                        ) { pill ->
                            when (pill) {
                                GroupPill.None -> Unit
                                GroupPill.All -> {
                                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = selFg, modifier = Modifier.size(22.dp))
                                }
                                is GroupPill.Selected -> StatusPill("${pill.count} selected", surfaces.selection, selFg)
                                GroupPill.Downloading -> StatusPill("Downloading", colors.primaryContainer, contrastOn(colors.primaryContainer, colors.onPrimaryContainer))
                                is GroupPill.Errors -> {
                                    StatusPill(if (pill.count == 1) "1 error" else "${pill.count} errors", colors.errorContainer, colors.error)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledTonalIconButton(
                        onClick = onToggleOpen,
                        shapes = IconButtonDefaults.shapes(shape = CircleShape, pressedShape = RoundedCornerShape(12.dp)),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = chevronBg,
                            contentColor = chevronFg,
                        ),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            contentDescription = "Open or close",
                            modifier = Modifier.graphicsLayer { rotationZ = angle },
                        )
                    }
                }
            },
            modifier = Modifier.heightIn(min = minHeight).semantics { contentDescription = desc },
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


private fun contrastRatio(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    return (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)
}

internal fun contrastOn(bg: Color, preferred: Color): Color {
    if (contrastRatio(bg, preferred) >= 4.5f) return preferred
    val whiteRatio = contrastRatio(bg, Color.White)
    val dark = Color(0xFF141218)
    val darkRatio = contrastRatio(bg, dark)
    return if (whiteRatio >= darkRatio) Color.White else dark
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun animatedGroupShapes(segIdx: Int, segCount: Int, big: Dp, small: Dp): ListItemShapes {
    val topTarget = if (segCount <= 1 || segIdx == 0) big else small
    val bottomTarget = if (segCount <= 1 || segIdx == segCount - 1) big else small
    val top by animateDpAsState(topTarget, CORNER_SPEC, label = "group top corner")
    val bottom by animateDpAsState(bottomTarget, CORNER_SPEC, label = "group bottom corner")
    return groupCorners(segIdx, segCount, top.coerceAtLeast(0.dp), bottom.coerceAtLeast(0.dp))
}

private sealed interface GroupPill {
    val kindKey: String get() = when (this) {
        None -> ""
        All -> "all"
        is Selected -> "sel"
        Downloading -> "dl"
        is Errors -> "err"
    }
    data object None : GroupPill
    data object All : GroupPill
    data class Selected(val count: Int) : GroupPill
    data object Downloading : GroupPill
    data class Errors(val count: Int) : GroupPill
}
