package com.vidal.ttmldownloader.ui.main

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.launch

@Composable
internal fun BindScrollUp(
    listState: LazyListState,
    flatItems: List<FlatItem>,
    onBindScrollUp: (() -> Unit) -> Unit,
    reset: () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var scrollUpJob by remember { mutableStateOf<CoroutineJob?>(null) }

    fun stepScrollUp() {
        reset()
        fun gapOf(idx: Int): Int = (flatItems.getOrNull(idx) as? FlatItem.Group)?.topGap?.let { with(density) { it.roundToPx() } } ?: 0
        fun findParentGroupIdx(fromIdx: Int, maxDepth: Int? = null): Int? {
            for (i in fromIdx downTo 0) {
                val it = flatItems[i]
                if (it is FlatItem.Group && (maxDepth == null || it.row.depth <= maxDepth)) return i
            }
            return null
        }
        val topItem = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            it.index >= 1 && (it.index - 1) in flatItems.indices && it.offset + it.size > 4
        }
        var targetFlatIdx: Int? = if (topItem == null || flatItems.isEmpty()) {
            null
        } else {
            val topFlatIdx = topItem.index - 1
            when (val topFlat = flatItems[topFlatIdx]) {
                is FlatItem.Song -> findParentGroupIdx(topFlatIdx - 1)
                is FlatItem.Group -> {
                    if (topFlat.row.depth > 0) {
                        if (topFlat.row.open && topItem.offset + gapOf(topFlatIdx) < -topItem.size / 2) topFlatIdx
                        else findParentGroupIdx(topFlatIdx - 1, maxDepth = 0)
                    } else null
                }
                is FlatItem.Curtain -> flatItems.indexOfFirst { it.stableKey == "g:${topFlat.groupKey}" }.takeIf { it >= 0 }
            }
        }
        targetFlatIdx?.let { resolved ->
            val vis = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 1 + resolved }
            val tGap = gapOf(resolved)
            if (vis != null && vis.offset + tGap >= -6) {
                val g = flatItems[resolved] as? FlatItem.Group
                targetFlatIdx = if (g != null && g.row.depth > 0) findParentGroupIdx(resolved - 1, maxDepth = 0) else null
            }
        }
        val targetIndex = targetFlatIdx?.let { 1 + it } ?: 0
        val targetOffsetPx = targetFlatIdx?.let { gapOf(it) } ?: 0
        scrollUpJob?.cancel()
        scrollUpJob = scope.launch {
            if (listState.firstVisibleItemIndex - targetIndex > 20) {
                listState.scrollToItem(targetIndex + 14)
            }
            listState.scroll {
                var lastNanos = 0L
                while (true) {
                    val info = listState.layoutInfo
                    val visible = info.visibleItemsInfo
                    val targetVis = visible.firstOrNull { it.index == targetIndex }
                    val remaining = if (targetVis != null) {
                        targetVis.offset.toFloat() + targetOffsetPx
                    } else {
                        val avg = if (visible.isNotEmpty()) visible.sumOf { it.size }.toFloat() / visible.size else 180f
                        val distItems = (listState.firstVisibleItemIndex - targetIndex).coerceAtLeast(0)
                        -(distItems * avg + listState.firstVisibleItemScrollOffset)
                    }
                    if (targetVis != null && remaining >= -1f) {
                        if (remaining < 0f) scrollBy(remaining)
                        break
                    }
                    val step = withFrameNanos { now ->
                        val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(1f / 240f, 0.05f)
                        lastNanos = now
                        val decay = (1f - exp(-10.5 * dt)).toFloat()
                        val raw = remaining * decay
                        if (targetVis != null) raw.coerceAtMost(-1.5f).coerceAtLeast(remaining) else raw.coerceAtMost(-4f)
                    }
                    val consumed = scrollBy(step)
                    if (abs(consumed) < 0.1f) break
                }
            }
        }
    }
    SideEffect { onBindScrollUp(::stepScrollUp) }
}
