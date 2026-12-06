package com.vidal.ttmldownloader.ui.main

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

private const val CURTAIN_MAX_CHILDREN = 24

private val PLACE_SPEC = spring<androidx.compose.ui.unit.IntOffset>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
private val GROUP_GAP_SPEC = spring<Dp>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
private val CORNER_SPEC = spring<Dp>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
private val CHEVRON_SPEC = spring<Float>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
private val CURTAIN_OPEN_SPEC = spring<Float>(Spring.DampingRatioNoBouncy, stiffness = 1000f, visibilityThreshold = 0.002f)
private val CURTAIN_CLOSE_SPEC = spring<Float>(Spring.DampingRatioNoBouncy, stiffness = 1250f, visibilityThreshold = 0.002f)

private sealed class FlatItem {
    abstract val stableKey: String
    abstract val contentType: String

    class Group(
        val row: Library.Row.Group,
        val segIdx: Int,
        val segCount: Int,
        val topGap: Dp,
    ) : FlatItem() {
        override val stableKey get() = row.stableKey
        override val contentType get() = "group"
    }

    class Song(
        val track: Track,
        val depth: Int,
        val segIdx: Int,
        val segCount: Int,
    ) : FlatItem() {
        override val stableKey get() = "s:${track.key}"
        override val contentType get() = "song"
    }

    class Curtain(
        val groupKey: String,
        val opening: Boolean,
        val children: List<FlatItem>,
        val token: Long,
        val sessionId: Long,
    ) : FlatItem() {
        override val stableKey get() = "curtain:$groupKey"
        override val contentType get() = "curtain"
    }
}

private class ActiveCurtain(
    val key: String,
    val opening: Boolean,
    val closingChildren: List<FlatItem>,
    val token: Long,
    val sessionId: Long,
)

private fun findGroupNode(tree: List<Library.GroupNode>, key: String): Library.GroupNode? {
    for (n in tree) {
        if (n.row.key == key) return n
        for (c in n.children) if (c.row.key == key) return c
    }
    return null
}

private fun hasClosedPrevSibling(tree: List<Library.GroupNode>, key: String): Boolean {
    for ((i, n) in tree.withIndex()) {
        if (n.row.key == key) return i > 0 && !tree[i - 1].row.open
        for ((j, c) in n.children.withIndex()) {
            if (c.row.key == key) return j > 0 && !n.children[j - 1].row.open
        }
    }
    return false
}

private fun buildNodeChildren(node: Library.GroupNode, maxItems: Int): List<FlatItem> {
    val out = ArrayList<FlatItem>(minOf(maxItems, 16))
    if (node.row.artist) {
        val albums = node.children
        for ((ai, album) in albums.withIndex()) {
            if (out.size >= maxItems) break
            val prevA = albums.getOrNull(ai - 1)
            val nextA = albums.getOrNull(ai + 1)
            val cPrev = prevA != null && !prevA.row.open && !album.row.open
            val cNext = nextA != null && !album.row.open && !nextA.row.open
            val (aSegIdx, aSegCount) = segmentPair(cPrev, cNext)
            val aGap = if (!cPrev) 10.dp else 3.dp
            out += FlatItem.Group(album.row, aSegIdx, aSegCount, aGap)
            if (album.row.open) {
                val songs = album.songs
                for ((si, t) in songs.withIndex()) {
                    if (out.size >= maxItems) break
                    out += FlatItem.Song(t, depth = album.row.depth + 1, segIdx = si, segCount = songs.size)
                }
            }
        }
    } else {
        val songs = node.songs
        for ((si, t) in songs.withIndex()) {
            if (out.size >= maxItems) break
            out += FlatItem.Song(t, depth = node.row.depth + 1, segIdx = si, segCount = songs.size)
        }
    }
    return out
}

/**
 * Lista agrupada da biblioteca (artista/álbum/música) em [LazyColumn] com chaves estáveis,
 * cortina animada para abertura e colapso sem saltos fora da busca, itens 100% planos durante a
 * busca, cartão Now playing no topo e destaque nos cartões selecionados.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TrackList(
    listState: LazyListState,
    topPaddingPx: Int,
    bottomPaddingPx: Int,
    hasFolders: Boolean,
    scanning: Boolean,
    allTracks: List<Track>,
    tree: List<Library.GroupNode>,
    library: Library,
    selectedKeys: Set<String>,
    filtered: Boolean,
    byTags: Boolean,
    autoScroll: Boolean,
    effectiveSort: Sort,
    canSelect: Boolean,
    renderTick: Long,
    listResetTick: Long,
    nowPlaying: NowPlayingTrack?,
    covers: CoverLoader,
    onToggleOpen: (String) -> Unit,
    onToggleSong: (Track) -> Unit,
    onToggleGroup: (List<Track>) -> Unit,
    onOpenLyrics: (Track, Boolean) -> Unit,
    onQuickSearch: (String, Boolean) -> Unit,
    onPickFolders: () -> Unit,
    onBindScrollUp: ((() -> Unit) -> Unit) = {},
) {
    val density = LocalDensity.current
    val motion = MaterialTheme.motionScheme
    val topDp = with(density) { topPaddingPx.toDp() }
    val bottomDp = with(density) { bottomPaddingPx.toDp() }
    val selecting = selectedKeys.isNotEmpty()
    val coverVersion by CoverLoader.version.collectAsState()
    val npState = rememberNowPlayingCardState(nowPlaying, allTracks, renderTick)

    var curtain by remember { mutableStateOf<ActiveCurtain?>(null) }
    var curtainSeq by remember { mutableLongStateOf(0L) }
    var autoScrolling by remember { mutableStateOf(false) }
    var scrollToGroupKey by remember { mutableStateOf<String?>(null) }
    var scrollToGroupToken by remember { mutableLongStateOf(0L) }
    var gapAnchorKey by remember { mutableStateOf<String?>(null) }
    var gapAnchorOpening by remember { mutableStateOf(false) }
    var gapAnchorToken by remember { mutableLongStateOf(0L) }
    var gapAnchorPx by remember { mutableFloatStateOf(0f) }
    val gapExtraMaxPx = with(density) { 7.dp.toPx() }
    LaunchedEffect(listResetTick) {
        curtain = null
        gapAnchorKey = null
        gapAnchorPx = 0f
    }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !autoScrolling && curtain != null) curtain = null
    }

    val flatItems = remember(tree, curtain) {
        val out = ArrayList<FlatItem>(tree.size)
        val c = curtain
        for ((index, node) in tree.withIndex()) {
            val prev = tree.getOrNull(index - 1)
            val next = tree.getOrNull(index + 1)
            val connectPrev = prev != null && !prev.row.open && !node.row.open
            val connectNext = next != null && !node.row.open && !next.row.open
            val (segIdx, segCount) = segmentPair(connectPrev, connectNext)
            val topGap = when {
                index == 0 -> 0.dp
                segIdx == 0 -> 10.dp
                else -> 3.dp
            }
            out += FlatItem.Group(node.row, segIdx, segCount, topGap)
            if (c != null && c.key == node.row.key) {
                if (c.opening && node.row.open) {
                    val children = buildNodeChildren(node, CURTAIN_MAX_CHILDREN)
                    if (children.isNotEmpty()) out += FlatItem.Curtain(node.row.key, true, children, c.token, c.sessionId)
                } else if (!c.opening && !node.row.open && c.closingChildren.isNotEmpty()) {
                    out += FlatItem.Curtain(node.row.key, false, c.closingChildren, c.token, c.sessionId)
                }
            } else if (node.row.open) {
                if (node.row.artist) {
                    val albums = node.children
                    for ((ai, album) in albums.withIndex()) {
                        val prevA = albums.getOrNull(ai - 1)
                        val nextA = albums.getOrNull(ai + 1)
                        val cPrev = prevA != null && !prevA.row.open && !album.row.open
                        val cNext = nextA != null && !album.row.open && !nextA.row.open
                        val (aSegIdx, aSegCount) = segmentPair(cPrev, cNext)
                        val aGap = if (!cPrev) 10.dp else 3.dp
                        out += FlatItem.Group(album.row, aSegIdx, aSegCount, aGap)
                        if (c != null && c.key == album.row.key) {
                            if (c.opening && album.row.open) {
                                val children = buildNodeChildren(album, CURTAIN_MAX_CHILDREN)
                                if (children.isNotEmpty()) out += FlatItem.Curtain(album.row.key, true, children, c.token, c.sessionId)
                            } else if (!c.opening && !album.row.open && c.closingChildren.isNotEmpty()) {
                                out += FlatItem.Curtain(album.row.key, false, c.closingChildren, c.token, c.sessionId)
                            }
                        } else if (album.row.open) {
                            val songs = album.songs
                            for ((si, t) in songs.withIndex()) {
                                out += FlatItem.Song(t, depth = album.row.depth + 1, segIdx = si, segCount = songs.size)
                            }
                        }
                    }
                } else {
                    val songs = node.songs
                    for ((i, t) in songs.withIndex()) {
                        out += FlatItem.Song(t, depth = node.row.depth + 1, segIdx = i, segCount = songs.size)
                    }
                }
            }
        }
        out
    }

    fun handleToggleOpen(key: String) {
        val node = findGroupNode(tree, key)
        if (node != null) {
            val opening = !node.row.open
            val closingChildren = if (opening) emptyList() else buildNodeChildren(node, CURTAIN_MAX_CHILDREN)
            curtain = if (opening || closingChildren.isNotEmpty()) {
                val nextToken = ++curtainSeq
                val sessionId = if (curtain?.key == key) curtain!!.sessionId else nextToken
                ActiveCurtain(key, opening, closingChildren, nextToken, sessionId)
            } else null
            if (opening) {
                val flatIdx = flatItems.indexOfFirst { it.stableKey == "g:$key" }
                val alreadyAtTop = if (flatIdx >= 0) {
                    val vis = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 1 + flatIdx }
                    val curGapPx = (flatItems[flatIdx] as? FlatItem.Group)?.topGap?.let { with(density) { it.toPx() } } ?: 0f
                    val full10Px = with(density) { 10.dp.toPx() }
                    val cardTopPx = vis?.let { it.offset + curGapPx }
                    cardTopPx != null && cardTopPx >= -4f && cardTopPx <= full10Px + 4f
                } else false
                scrollToGroupKey = if (autoScroll && !alreadyAtTop) key else null
                scrollToGroupToken++
                if (hasClosedPrevSibling(tree, key)) {
                    gapAnchorKey = key
                    gapAnchorOpening = true
                    gapAnchorPx = 0f
                    gapAnchorToken++
                } else {
                    gapAnchorKey = null
                }
            } else {
                // Cancela qualquer rolagem de abertura em curso imediatamente ao colapsar
                scrollToGroupKey = null
                scrollToGroupToken++
                if (hasClosedPrevSibling(tree, key)) {
                    gapAnchorKey = key
                    gapAnchorOpening = false
                    gapAnchorPx = gapExtraMaxPx
                    gapAnchorToken++
                } else {
                    gapAnchorKey = null
                }
            }
        }
        onToggleOpen(key)
    }

    LaunchedEffect(gapAnchorToken) {
        if (gapAnchorToken == 0L || gapAnchorKey == null) return@LaunchedEffect
        val start = if (gapAnchorOpening) 0f else gapExtraMaxPx
        val target = if (gapAnchorOpening) gapExtraMaxPx else 0f
        val anim = Animatable(start)
        var prev = start
        gapAnchorPx = start
        try {
            anim.animateTo(
                target,
                spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium, visibilityThreshold = 0.25f),
            ) {
                if (listState.isScrollInProgress) throw kotlinx.coroutines.CancellationException()
                gapAnchorPx = value
                val step = value - prev
                prev = value
                if (step != 0f) listState.dispatchRawDelta(step)
            }
        } finally {
            gapAnchorKey = null
            gapAnchorPx = 0f
        }
    }

    LaunchedEffect(scrollToGroupToken) {
        if (scrollToGroupToken == 0L) return@LaunchedEffect
        val key = scrollToGroupKey ?: return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        val flatIdx = flatItems.indexOfFirst { it.stableKey == "g:$key" }
        if (flatIdx < 0) return@LaunchedEffect
        val targetIndex = 1 + flatIdx
        val base3Px = with(density) { 3.dp.toPx() }
        val full10Px = with(density) { 10.dp.roundToPx() }
        fun currentTopGapPx(): Int = when {
            flatIdx == 0 -> 0
            gapAnchorKey == key -> (base3Px + gapAnchorPx).roundToInt()
            else -> full10Px
        }
        autoScrolling = true
        try {
            val initialVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
            if (initialVisible != null) {
                val omega = sqrt(Spring.StiffnessMediumLow)
                val startNanos = lastNanos
                var vel = 0f
                var stalledFrames = 0
                while (true) {
                    val nowNanos = withFrameNanos { it }
                    if (listState.isScrollInProgress) throw kotlinx.coroutines.CancellationException()
                    val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex } ?: break
                    val remaining = (visible.offset + currentTopGapPx()).toFloat()
                    val curtainOpening = curtain?.let { it.key == key && it.opening } == true
                    val gapAnimating = gapAnchorKey == key
                    if (abs(remaining) <= 1f && !gapAnimating) break
                    if (nowNanos - startNanos > 1_500_000_000L) break

                    val dt = ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(1f / 240f, 1f / 20f)
                    lastNanos = nowNanos

                    val yPrime0 = -vel
                    val c2 = yPrime0 + omega * remaining
                    val decay = exp(-omega * dt)
                    val nextRemaining = decay * (remaining + c2 * dt)
                    val nextYPrime = decay * (yPrime0 - omega * c2 * dt)
                    val step = remaining - nextRemaining

                    val consumed = if (abs(step) > 0.01f) listState.dispatchRawDelta(step) else 0f
                    val blocked = (remaining > 0f && !listState.canScrollForward) ||
                        (remaining < 0f && !listState.canScrollBackward)
                    val hitLimit = blocked || (abs(step) >= 0.5f && abs(consumed) < 0.1f)
                    if (hitLimit && abs(remaining) > 1f) {
                        vel = 0f
                        if (!curtainOpening && !gapAnimating) {
                            stalledFrames++
                            if (stalledFrames >= 3) break
                        } else {
                            stalledFrames = 0
                        }
                    } else {
                        stalledFrames = 0
                        val nextVel = if (abs(step - consumed) <= 0.5f) {
                            -nextYPrime
                        } else {
                            consumed / dt
                        }
                        val postRem = remaining - consumed
                        vel = when {
                            postRem > 0f -> nextVel.coerceIn(0f, omega * postRem)
                            postRem < 0f -> nextVel.coerceIn(omega * postRem, 0f)
                            else -> 0f
                        }
                    }
                }
            } else {
                listState.animateScrollToItem(targetIndex, full10Px)
            }
        } finally {
            autoScrolling = false
        }
    }

    val scope = rememberCoroutineScope()
    var scrollUpJob by remember { mutableStateOf<CoroutineJob?>(null) }

    fun stepScrollUp() {
        curtain = null
        scrollToGroupKey = null
        scrollToGroupToken++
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

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = topDp,
                end = 16.dp,
                bottom = maxOf(bottomDp + 4.dp, 100.dp),
            ),
        ) {
            item(key = "now_playing", contentType = "now_playing") {
                val showNp = npState.visible && npState.np != null && npState.track != null
                AnimatedVisibility(
                    visible = showNp,
                    enter = expandVertically(
                        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                        expandFrom = Alignment.Top,
                        clip = true,
                    ) + fadeIn(tween(200)),
                    exit = shrinkVertically(
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                        shrinkTowards = Alignment.Top,
                        clip = true,
                    ) + fadeOut(tween(150)),
                ) {
                    val np = npState.np
                    val track = npState.track
                    if (np != null && track != null) {
                        Box(Modifier.fillMaxWidth()) {
                            NowPlayingCard(
                                np = np,
                                track = track,
                                tracks = allTracks,
                                byTags = byTags,
                                renderTick = renderTick,
                                covers = covers,
                                onDismiss = { npState.dismiss(it) },
                                onOpenLyrics = { t -> onOpenLyrics(t, true) },
                                onQuickSearch = onQuickSearch,
                            )
                        }
                    }
                }
            }

            itemsIndexed(flatItems, key = { _, it -> it.stableKey }, contentType = { _, it -> it.contentType }) { _, item ->
                val overrideTopGapPx = if (item is FlatItem.Group && item.row.key == gapAnchorKey) {
                    with(density) { 3.dp.toPx() } + gapAnchorPx
                } else null
                when (item) {
                    is FlatItem.Group, is FlatItem.Song -> {
                        RenderFlatRow(
                            item = item,
                            library = library,
                            selectedKeys = selectedKeys,
                            selecting = selecting,
                            filtered = filtered,
                            byTags = byTags,
                            canSelect = canSelect,
                            renderTick = renderTick,
                            coverVersion = coverVersion,
                            covers = covers,
                            overrideTopGapPx = overrideTopGapPx,
                            onToggleOpen = ::handleToggleOpen,
                            onToggleSong = onToggleSong,
                            onToggleGroup = onToggleGroup,
                            onOpenLyrics = onOpenLyrics,
                            modifier = Modifier,
                        )
                    }
                    is FlatItem.Curtain -> {
                        CurtainSlot(
                            item = item,
                            onDone = { tok -> if (curtain?.token == tok) curtain = null },
                        ) { child ->
                            RenderFlatRow(
                                item = child,
                                library = library,
                                selectedKeys = selectedKeys,
                                selecting = selecting,
                                filtered = filtered,
                                byTags = byTags,
                                canSelect = canSelect,
                                renderTick = renderTick,
                                coverVersion = coverVersion,
                                covers = covers,
                                overrideTopGapPx = null,
                                onToggleOpen = ::handleToggleOpen,
                                onToggleSong = onToggleSong,
                                onToggleGroup = onToggleGroup,
                                onOpenLyrics = onOpenLyrics,
                                modifier = Modifier,
                            )
                        }
                    }
                }
            }

            if (!hasFolders || flatItems.isEmpty()) {
                item(key = "empty") {
                    EmptyLibraryFooter(
                        noFolders = !hasFolders,
                        scanning = scanning,
                        hasAnyTracks = allTracks.isNotEmpty(),
                        onPickFolders = onPickFolders,
                        modifier = Modifier.animateItem(
                            fadeInSpec = motion.defaultEffectsSpec(),
                            placementSpec = PLACE_SPEC,
                            fadeOutSpec = tween(140),
                        ),
                    )
                }
            }
        }

        if (flatItems.isNotEmpty() && (listState.canScrollForward || listState.canScrollBackward)) {
            FastScrollbar(
                listState = listState,
                flatItems = flatItems,
                byTags = byTags,
                effectiveSort = effectiveSort,
                topPad = topDp + 4.dp,
                bottomPad = maxOf(bottomDp + 8.dp, 20.dp),
                onJump = { idx ->
                    curtain = null
                    scope.launch { listState.scrollToItem(idx) }
                },
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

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
private fun FastScrollbar(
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

@Composable
private fun RenderFlatRow(
    item: FlatItem,
    library: Library,
    selectedKeys: Set<String>,
    selecting: Boolean,
    filtered: Boolean,
    byTags: Boolean,
    canSelect: Boolean,
    renderTick: Long,
    coverVersion: Long,
    covers: CoverLoader,
    overrideTopGapPx: Float?,
    onToggleOpen: (String) -> Unit,
    onToggleSong: (Track) -> Unit,
    onToggleGroup: (List<Track>) -> Unit,
    onOpenLyrics: (Track, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (item) {
        is FlatItem.Group -> GroupRow(
            row = item.row,
            segIdx = item.segIdx,
            segCount = item.segCount,
            topGap = item.topGap,
            overrideTopGapPx = overrideTopGapPx,
            library = library,
            selectedKeys = selectedKeys,
            selecting = selecting,
            filtered = filtered,
            byTags = byTags,
            canSelect = canSelect,
            renderTick = renderTick,
            coverVersion = coverVersion,
            covers = covers,
            onToggleOpen = { onToggleOpen(item.row.key) },
            onToggleGroup = { onToggleGroup(item.row.tracks) },
            modifier = modifier,
        )
        is FlatItem.Song -> SongRow(
            track = item.track,
            depth = item.depth,
            segIdx = item.segIdx,
            segCount = item.segCount,
            topGap = if (item.segIdx == 0) 10.dp else 3.dp,
            isSelected = item.track.key in selectedKeys,
            selecting = selecting,
            canSelect = canSelect,
            renderTick = renderTick,
            onToggleSong = { onToggleSong(item.track) },
            onOpenLyrics = { onOpenLyrics(item.track, false) },
            modifier = modifier,
        )
        is FlatItem.Curtain -> Unit
    }
}

@Composable
private fun CurtainSlot(
    item: FlatItem.Curtain,
    onDone: (Long) -> Unit,
    renderChild: @Composable (FlatItem) -> Unit,
) {
    val progress = remember(item.groupKey, item.sessionId) { Animatable(if (item.opening) 0f else 1f) }
    LaunchedEffect(item.groupKey, item.token) {
        val target = if (item.opening) 1f else 0f
        val spec = if (item.opening) CURTAIN_OPEN_SPEC else CURTAIN_CLOSE_SPEC
        progress.animateTo(target, spec)
        onDone(item.token)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                val h = (p.height * progress.value).roundToInt().coerceAtLeast(0)
                layout(p.width, h) { p.placeRelative(0, 0) }
            }
            .graphicsLayer { alpha = (progress.value * 1.35f).coerceIn(0f, 1f) },
    ) {
        Column(Modifier.fillMaxWidth()) {
            for (child in item.children) {
                key(child.stableKey) {
                    renderChild(child)
                }
            }
        }
    }
}

private fun segmentPair(connectPrev: Boolean, connectNext: Boolean): Pair<Int, Int> = when {
    !connectPrev && !connectNext -> 0 to 1
    !connectPrev -> 0 to 3
    connectNext -> 1 to 3
    else -> 2 to 3
}

private class DelayedPressInteractionSource(
    private val scope: CoroutineScope,
    var delayMs: Long,
) : MutableInteractionSource {
    private val _interactions = MutableSharedFlow<Interaction>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val interactions: Flow<Interaction> = _interactions
    private var pendingPress: PressInteraction.Press? = null
    private var pressJob: CoroutineJob? = null
    private val forwarded = HashSet<PressInteraction.Press>()

    override suspend fun emit(interaction: Interaction) {
        when (interaction) {
            is PressInteraction.Press -> {
                pressJob?.cancel()
                pendingPress = interaction
                if (delayMs <= 0L) {
                    pendingPress = null
                    forwarded += interaction
                    _interactions.emit(interaction)
                } else {
                    pressJob = scope.launch {
                        delay(delayMs)
                        if (pendingPress === interaction) {
                            pendingPress = null
                            forwarded += interaction
                            _interactions.emit(interaction)
                        }
                    }
                }
            }
            is PressInteraction.Release -> {
                if (pendingPress === interaction.press) {
                    pressJob?.cancel()
                    pendingPress = null
                } else if (forwarded.remove(interaction.press)) {
                    _interactions.emit(interaction)
                }
            }
            is PressInteraction.Cancel -> {
                if (pendingPress === interaction.press) {
                    pressJob?.cancel()
                    pendingPress = null
                } else if (forwarded.remove(interaction.press)) {
                    _interactions.emit(interaction)
                }
            }
            else -> _interactions.emit(interaction)
        }
    }

    override fun tryEmit(interaction: Interaction): Boolean {
        scope.launch { emit(interaction) }
        return true
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroupRow(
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
    val pillNow = when {
        allSel -> "all"
        selCount > 0 -> "sel$selCount"
        working -> "dl"
        errors > 0 -> "err$errors"
        else -> ""
    }
    // Entre uma música e a próxima do mesmo grupo, nenhuma fica "baixando" por um instante: a pill
    // "Downloading" espera um pouco antes de sair, para não piscar a cada troca de música
    var pillState by remember { mutableStateOf(pillNow) }
    LaunchedEffect(pillNow) {
        if (pillState == "dl" && pillNow == "") delay(600L)
        pillState = pillNow
    }
    var hadPill by remember { mutableStateOf(pillNow.isNotEmpty()) }
    if (pillNow.isNotEmpty()) hadPill = true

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
    val cardBg = if (selT == 0f) baseBg else if (selT == 1f) surfaces.selection else lerp(baseBg, surfaces.selection, selT)
    val titleColor = if (selT == 0f) colors.onSurface else if (selT == 1f) selFg else lerp(colors.onSurface, selFg, selT)
    val subTarget = selFg.copy(alpha = 0.78f)
    val subColor = if (selT == 0f) colors.onSurfaceVariant else if (selT == 1f) subTarget else lerp(colors.onSurfaceVariant, subTarget, selT)
    val matchColor = if (selT == 0f) colors.primary else if (selT == 1f) selFg else lerp(colors.primary, selFg, selT)
    val chevronBgTarget = selFg.copy(alpha = 0.14f)
    val chevronBg = if (selT == 0f) surfaces.screen else if (selT == 1f) chevronBgTarget else lerp(surfaces.screen, chevronBgTarget, selT)
    val chevronFg = if (selT == 0f) colors.onSurfaceVariant else if (selT == 1f) selFg else lerp(colors.onSurfaceVariant, selFg, selT)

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
                            contentKey = {
                                when {
                                    it.startsWith("sel") -> "sel"
                                    it.startsWith("err") -> "err"
                                    else -> it
                                }
                            },
                            label = "group pill",
                        ) { sig ->
                            when {
                                sig == "all" -> {
                                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = selFg, modifier = Modifier.size(22.dp))
                                }
                                sig.startsWith("sel") -> StatusPill("${sig.removePrefix("sel")} selected", surfaces.selection, selFg)
                                sig == "dl" -> StatusPill("Downloading", colors.primaryContainer, contrastOn(colors.primaryContainer, colors.onPrimaryContainer))
                                sig.startsWith("err") -> {
                                    val errN = sig.removePrefix("err").toIntOrNull()
                                    StatusPill(if (errN == 1) "1 error" else "${sig.removePrefix("err")} errors", colors.errorContainer, colors.error)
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SongRow(
    track: Track,
    depth: Int,
    segIdx: Int,
    segCount: Int,
    topGap: Dp,
    isSelected: Boolean,
    selecting: Boolean,
    canSelect: Boolean,
    renderTick: Long,
    onToggleSong: () -> Unit,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val tones = LocalAppTones.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current
    val t = track

    @Suppress("UNUSED_EXPRESSION")
    renderTick

    val (iconRes, badgeBg, badgeFg, statusDesc) = songLook(t)
    val instrumental = !t.hasLyrics && !t.hasEmbedded && (t.instrumental || t.state == State.INSTRUMENTAL)
    val desc = "${t.shownTitle}, $statusDesc" + (if (isSelected) ", selected" else "") + ". Tap to open lyrics. Long press to select"

    val selFg = remember(surfaces.selection, surfaces.onSelection) { contrastOn(surfaces.selection, surfaces.onSelection) }
    val baseBg = if (depth > 0) surfaces.cardChild else surfaces.card
    val selT by animateFloatAsState(if (isSelected) 1f else 0f, motion.fastEffectsSpec(), label = "song sel")
    val cardBg = if (selT == 0f) baseBg else if (selT == 1f) surfaces.selection else lerp(baseBg, surfaces.selection, selT)
    val titleColor = if (selT == 0f) colors.onSurface else if (selT == 1f) selFg else lerp(colors.onSurface, selFg, selT)
    val unSelStatusFg = if (t.state == State.PENDING) colors.onSurfaceVariant else badgeFg
    val selStatusFg = if (t.state == State.PENDING) selFg.copy(alpha = 0.8f) else contrastOn(surfaces.selection, badgeFg)
    val statusColor = if (selT == 0f) unSelStatusFg else if (selT == 1f) selStatusFg else lerp(unSelStatusFg, selStatusFg, selT)
    val formattedTitle = remember(t.key, t.shownTitle, t.media?.number) { songTitle(t) }

    Box(modifier.fillMaxWidth().padding(start = (10 * depth).dp, top = topGap.coerceAtLeast(0.dp))) {
        SegmentedListItem(
            onClick = { if (selecting) onToggleSong() else onOpenLyrics() },
            onLongClick = if (canSelect) {
                {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onToggleSong()
                }
            } else null,
            shapes = songGroupShapes(segIdx, segCount, big = 18.dp, small = 6.dp),
            colors = groupItemColors(cardBg),
            contentPadding = PaddingValues(start = 10.dp, top = 6.dp, end = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = {
                val bg = if (selT == 0f) badgeBg else if (selT == 1f) colors.primary else lerp(badgeBg, colors.primary, selT)
                val fg = if (selT == 0f) badgeFg else if (selT == 1f) colors.onPrimary else lerp(badgeFg, colors.onPrimary, selT)
                val badgeState = if (isSelected) "sel" else t.state.name
                Box(
                    Modifier
                        .size(30.dp)
                        .background(bg, CircleShape)
                        .semantics { contentDescription = statusDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = badgeState,
                        transitionSpec = { (scaleIn(motion.defaultSpatialSpec(), 0.6f) + fadeIn(motion.fastEffectsSpec())) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "song badge",
                    ) { st ->
                        when {
                            st == "sel" -> Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                            st == State.WORKING.name -> LoadingIndicator(modifier = Modifier.size(18.dp), color = fg)
                            else -> Icon(painterResource(iconRes), contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            },
            supportingContent = null,
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = desc },
        ) {
            Column {
                Text(
                    formattedTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (t.status.isNotEmpty()) {
                    AnimatedContent(
                        targetState = t.status,
                        transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "song status",
                    ) { st ->
                        Text(
                            st,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
                            color = statusColor,
                            maxLines = 3,
                        )
                    }
                }
                if (t.hasLyrics || t.hasEmbedded || instrumental) {
                    FlowRow(
                        modifier = Modifier.padding(top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (t.hasEmbedded) {
                            SongLyricPill("Embedded", "Embedded", t.embeddedFacts)
                        }
                        if (t.ttmlId != null) {
                            SongLyricPill(formatLabel(t.ttmlName, "TTML"), "TTML", t.ttmlFacts)
                        }
                        if (t.lrcId != null) {
                            SongLyricPill(formatLabel(t.lrcName, "LRC"), "LRC", t.lrcFacts)
                        }
                        if (instrumental) {
                            SongMiniPill("Instrumental", tones.pinkContainer, tones.pink)
                        }
                        if (t.byApp || t.voicesEdited) {
                            val markBg = colors.primary.copy(alpha = 0.12f)
                            val markFg = contrastOn(cardBg, colors.primary)
                            if (t.byApp) {
                                SongMiniPill(
                                    "by app",
                                    markBg,
                                    markFg,
                                    modifier = Modifier.semantics { contentDescription = "Downloaded by TTML Studio" },
                                )
                            }
                            if (t.voicesEdited) {
                                SongEditPill(markBg, markFg)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun contrastRatio(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    return (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)
}

private fun contrastOn(bg: Color, preferred: Color): Color {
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
    val rest = RoundedCornerShape(
        topStart = top.coerceAtLeast(0.dp),
        topEnd = top.coerceAtLeast(0.dp),
        bottomStart = bottom.coerceAtLeast(0.dp),
        bottomEnd = bottom.coerceAtLeast(0.dp),
    )
    val m3 = ListItemDefaults.segmentedShapes(segIdx, segCount)
    return ListItemShapes(
        shape = rest,
        selectedShape = rest,
        pressedShape = m3.pressedShape,
        focusedShape = m3.focusedShape,
        hoveredShape = m3.hoveredShape,
        draggedShape = m3.draggedShape,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun songGroupShapes(segIdx: Int, segCount: Int, big: Dp, small: Dp): ListItemShapes {
    val m3 = ListItemDefaults.segmentedShapes(segIdx, segCount)
    return remember(segIdx, segCount, big, small, m3) {
        val top = if (segCount <= 1 || segIdx == 0) big else small
        val bottom = if (segCount <= 1 || segIdx == segCount - 1) big else small
        val rest = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
        ListItemShapes(
            shape = rest,
            selectedShape = rest,
            pressedShape = m3.pressedShape,
            focusedShape = m3.focusedShape,
            hoveredShape = m3.hoveredShape,
            draggedShape = m3.draggedShape,
        )
    }
}

@Composable
private fun songPillHeight(): Dp = with(LocalDensity.current) { 16.sp.toDp() } + 4.dp

@Composable
private fun SongMiniPill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Surface(shape = CircleShape, color = container, modifier = modifier.height(songPillHeight())) {
        Box(Modifier.padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                color = content,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SongEditPill(container: Color, content: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = container,
        modifier = modifier.size(songPillHeight()).semantics { contentDescription = "Lyrics edited" },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_edit), contentDescription = null, tint = content, modifier = Modifier.size(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SongLyricPill(format: String, kind: String, facts: Track.Facts?) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val (targetBg, targetFg) = syncColors(facts, colors.onSurfaceVariant, surfaces.inset)
    val sync = syncLabel(facts, kind)
    val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp)
    val initiallyLoaded = remember { facts != null }

    if (initiallyLoaded && sync != null) {
        Surface(shape = CircleShape, color = targetBg, modifier = Modifier.height(songPillHeight())) {
            Row(
                Modifier.padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(format, style = pillText.copy(fontWeight = FontWeight.Bold), color = targetFg)
                Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = targetFg.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 3.dp))
                Text(sync, style = pillText.copy(fontWeight = FontWeight.Normal), color = targetFg.copy(alpha = 0.88f))
            }
        }
        return
    }

    val bg by animateColorAsState(targetBg, motion.fastEffectsSpec(), label = "lyric pill bg")
    val fg by animateColorAsState(targetFg, motion.fastEffectsSpec(), label = "lyric pill fg")

    Surface(shape = CircleShape, color = bg, modifier = Modifier.height(songPillHeight())) {
        Row(
            Modifier
                .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(format, style = pillText.copy(fontWeight = FontWeight.Bold), color = fg)
            Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = fg.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 3.dp))
            AnimatedContent(
                targetState = sync,
                transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                label = "lyric pill sync",
            ) { s ->
                if (s != null) {
                    Text(s, style = pillText.copy(fontWeight = FontWeight.Normal), color = fg.copy(alpha = 0.88f))
                } else {
                    val pulse = rememberInfiniteTransition(label = "facts pulse")
                    val alphaState = pulse.animateFloat(
                        initialValue = 0.35f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                        label = "facts alpha",
                    )
                    Box(Modifier.width(58.dp).height(8.dp).graphicsLayer { alpha = alphaState.value }.background(fg.copy(alpha = 0.3f), CircleShape))
                }
            }
        }
    }
}

private data class SongLook(val icon: Int, val bg: Color, val fg: Color, val label: String)

@Composable
private fun songLook(t: Track): SongLook {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val tones = LocalAppTones.current
    val effectiveSync = t.lyricSync ?: t.embeddedFacts?.sync
    val effectiveUnknown = if (t.hasLyrics) t.unknownFormat else t.embeddedFacts?.unknown == true
    val (lyricBg, lyricFg) = if (effectiveUnknown) surfaces.inset to colors.onSurfaceVariant else syncColors(
        effectiveSync?.let { Track.Facts(it, false) },
        colors.onSurfaceVariant,
        surfaces.inset,
    )
    return when (t.state) {
        State.PENDING -> when {
            t.ttmlId != null -> SongLook(R.drawable.ic_check, lyricBg, lyricFg, "has TTML")
            t.lrcId != null -> SongLook(R.drawable.ic_lyrics, lyricBg, lyricFg, "has LRC")
            t.hasEmbedded -> SongLook(R.drawable.ic_lyrics, lyricBg, lyricFg, "has embedded lyrics")
            t.instrumental -> SongLook(R.drawable.ic_music, tones.pinkContainer, tones.pink, "instrumental")
            else -> SongLook(R.drawable.ic_music, surfaces.inset, colors.onSurfaceVariant, "no lyrics")
        }
        State.WORKING -> SongLook(R.drawable.ic_hourglass, colors.primaryContainer, colors.onPrimaryContainer, "downloading")
        State.TTML -> SongLook(R.drawable.ic_check, lyricBg, lyricFg, "has TTML")
        State.LRC, State.HAS_LRC -> SongLook(R.drawable.ic_lyrics, lyricBg, lyricFg, "has lyrics")
        State.NONE -> SongLook(R.drawable.ic_remove, tones.warningContainer, tones.warning, "no lyrics found")
        State.NOT_FIXED -> SongLook(R.drawable.ic_lyrics, tones.warningContainer, tones.warning, "couldn't fix censored words")
        State.INSTRUMENTAL -> SongLook(R.drawable.ic_music, tones.pinkContainer, tones.pink, "instrumental")
        State.ERROR -> SongLook(R.drawable.ic_error, colors.errorContainer, colors.error, "error")
    }
}

private fun songTitle(t: Track): AnnotatedString {
    val s = t.shownTitle
    val dot = s.indexOf(" • ")
    if (dot <= 0 || t.media?.number == null) return AnnotatedString(s)
    return buildAnnotatedString {
        append(s.substring(0, dot + 1))
        withStyle(SpanStyle(fontSize = 0.6.em)) { append("•") }
        append(s.substring(dot + 2))
    }
}

@Composable
internal fun TrackCover(t: Track, byTags: Boolean, covers: CoverLoader, size: Dp, corner: Dp, coverVersion: Long = 0L) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val key = t.albumKey
    val coverId = t.coverId
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val cached = remember(key, coverId, coverVersion) { covers.cached(key, coverId) }
    if (cached != null) {
        val img = remember(cached) { cached.asImageBitmap() }
        Box(
            Modifier.size(size).clip(shape).background(surfaces.inset),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }
    val bitmap by produceState<Bitmap?>(initialValue = null, key, coverId, t.docId, byTags, coverVersion) {
        value = null
        var active = true
        covers.loadBitmap(key, t.tree, coverId, t.docId, mediaId = t.media?.id?.takeIf { byTags }) {
            if (active) value = it
        }
        awaitDispose { active = false }
    }
    // Capa sempre em quadrado com cantos arredondados
    Box(
        Modifier.size(size).clip(shape).background(surfaces.inset),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        val alpha by animateFloatAsState(if (bmp != null) 1f else 0f, tween(180), label = "cover fade")
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_music),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(if (size >= 48.dp) 24.dp else 20.dp),
            )
            if (bmp != null) {
                Image(
                    bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyLibraryFooter(
    noFolders: Boolean,
    scanning: Boolean,
    hasAnyTracks: Boolean,
    onPickFolders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (icon, title, text) = when {
        noFolders -> Triple(R.drawable.ic_folder, "No music folders yet", "Choose where your music is to see your songs here. You can change your folders anytime in Settings.")
        scanning -> Triple(R.drawable.ic_search, "Looking for songs…", "This can take a minute for big libraries.")
        !hasAnyTracks -> Triple(R.drawable.ic_music, "No songs found", "The app looks for .flac, .mp3, .m4a, .opus and .ogg files in the chosen folders and in every folder inside.")
        else -> Triple(R.drawable.ic_check, "Nothing here", "Pick another filter to see the other songs.")
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = 24.dp, top = if (noFolders) 72.dp else 28.dp, end = 24.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(72.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium),
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (noFolders) {
            Spacer(Modifier.height(18.dp))
            FilledTonalButton(
                onClick = onPickFolders,
                shapes = ButtonDefaults.shapes(shape = CircleShape),
                contentPadding = PaddingValues(horizontal = 22.dp),
                modifier = Modifier.height(48.dp),
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Add folders", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
            }
        }
    }
}
