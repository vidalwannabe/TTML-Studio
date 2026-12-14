package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private fun letterForFlatItem(item: FlatItem, byTags: Boolean, sort: Sort): String {
    val t = when (item) {
        is FlatItem.Group -> item.row.tracks.firstOrNull()
        is FlatItem.Song -> item.track
        is FlatItem.Curtain -> return "#"
    } ?: return "#"
    val s = if (byTags || sort == Sort.ARTIST) t.artistSort else t.albumSort
    val ch = s.firstOrNull { it.isLetterOrDigit() } ?: s.firstOrNull()
    return if (ch != null && ch in 'a'..'z') ch.uppercaseChar().toString() else "#"
}

@Composable
internal fun FastScrollbar(
    listState: LazyListState,
    flatItems: List<FlatItem>,
    byTags: Boolean,
    effectiveSort: Sort,
    topPad: Dp,
    bottomPad: Dp,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val view = LocalView.current

    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var lastLetter by remember { mutableStateOf<String?>(null) }

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) {
            visible = true
        } else if (visible) {
            delay(1400L)
            visible = false
        }
    }
    val barAlpha by animateFloatAsState(
        targetValue = if (visible || dragging) 1f else 0f,
        animationSpec = tween(220),
        label = "scrollbar alpha",
    )
    val thumbW by animateDpAsState(
        targetValue = if (dragging) 7.dp else 4.dp,
        animationSpec = tween(140),
        label = "scrollbar width",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (dragging) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.45f),
        animationSpec = tween(140),
        label = "scrollbar color",
    )

    val layoutInfo = listState.layoutInfo
    val totalItems = layoutInfo.totalItemsCount
    val visibleItems = layoutInfo.visibleItemsInfo
    val scrollFraction = if (dragging) {
        dragFraction
    } else {
        val first = visibleItems.firstOrNull()
        if (first == null || totalItems <= 1) 0f else {
            val firstFrac = if (first.size > 0) (-first.offset.toFloat() / first.size.toFloat()).coerceIn(0f, 1f) else 0f
            val exactFirst = first.index + firstFrac
            val maxFirst = (totalItems - visibleItems.size).coerceAtLeast(1)
            (exactFirst / maxFirst.toFloat()).coerceIn(0f, 1f)
        }
    }

    val thumbHeightPx = with(density) { 48.dp.toPx() }
    val usablePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbTopPx = (scrollFraction * usablePx).coerceIn(0f, usablePx)

    val isAlpha = effectiveSort == Sort.ALBUM || effectiveSort == Sort.ARTIST
    val activeFlatIdx = (dragFraction * flatItems.lastIndex.coerceAtLeast(0)).roundToInt().coerceIn(0, flatItems.lastIndex.coerceAtLeast(0))
    val currentLetter = if (dragging && isAlpha && flatItems.isNotEmpty()) {
        letterForFlatItem(flatItems[activeFlatIdx], byTags, effectiveSort)
    } else null

    LaunchedEffect(currentLetter, dragging) {
        if (dragging && currentLetter != null && currentLetter != lastLetter) {
            lastLetter = currentLetter
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else if (!dragging) {
            lastLetter = null
        }
    }

    fun jumpAt(yPx: Float) {
        val frac = ((yPx - thumbHeightPx / 2f) / usablePx).coerceIn(0f, 1f)
        dragFraction = frac
        val target = when {
            frac <= 0.001f -> 0
            frac >= 0.999f -> (totalItems - 1).coerceAtLeast(0)
            else -> 1 + (frac * flatItems.lastIndex.coerceAtLeast(0)).roundToInt().coerceIn(0, flatItems.lastIndex.coerceAtLeast(0))
        }
        onJump(target)
    }

    Box(
        modifier
            .fillMaxHeight()
            .padding(top = topPad, bottom = bottomPad),
    ) {
        if (dragging && isAlpha && currentLetter != null) {
            val bubbleSizePx = with(density) { 52.dp.roundToPx() }
            val bubbleY = ((thumbTopPx + thumbHeightPx / 2f) - bubbleSizePx / 2f)
                .roundToInt()
                .coerceIn(0, (trackHeightPx.roundToInt() - bubbleSizePx).coerceAtLeast(0))
            Surface(
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 26.dp, bottomEnd = 6.dp),
                color = colors.primary,
                contentColor = colors.onPrimary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 26.dp)
                    .offset { IntOffset(0, bubbleY) }
                    .size(52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        currentLetter,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = LocalAppFonts.current.display,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .width(28.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat() }
                .pointerInput(flatItems.size, totalItems) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dragging = true
                        jumpAt(down.position.y)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                jumpAt(change.position.y)
                            }
                        } finally {
                            dragging = false
                        }
                    }
                },
        ) {
            if (barAlpha > 0.005f) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 3.dp)
                        .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                        .width(thumbW)
                        .height(48.dp)
                        .graphicsLayer { alpha = barAlpha }
                        .background(thumbColor, CircleShape),
                )
            }
        }
    }
}
