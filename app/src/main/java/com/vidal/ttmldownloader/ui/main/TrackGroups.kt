package com.vidal.ttmldownloader.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.Track
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

internal const val CURTAIN_MAX_CHILDREN = 24

internal val PLACE_SPEC = spring<androidx.compose.ui.unit.IntOffset>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
internal val GROUP_GAP_SPEC = spring<Dp>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
internal val CORNER_SPEC = spring<Dp>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
internal val CHEVRON_SPEC = spring<Float>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
private val CURTAIN_OPEN_SPEC = spring<Float>(Spring.DampingRatioNoBouncy, stiffness = 1000f, visibilityThreshold = 0.002f)
private val CURTAIN_CLOSE_SPEC = spring<Float>(Spring.DampingRatioNoBouncy, stiffness = 1250f, visibilityThreshold = 0.002f)

internal sealed class FlatItem {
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

internal class ActiveCurtain(
    val key: String,
    val opening: Boolean,
    val closingChildren: List<FlatItem>,
    val token: Long,
    val sessionId: Long,
)

internal fun findGroupNode(tree: List<Library.GroupNode>, key: String): Library.GroupNode? {
    for (n in tree) {
        if (n.row.key == key) return n
        for (c in n.children) if (c.row.key == key) return c
    }
    return null
}

internal fun hasClosedPrevSibling(tree: List<Library.GroupNode>, key: String): Boolean {
    for ((i, n) in tree.withIndex()) {
        if (n.row.key == key) return i > 0 && !tree[i - 1].row.open
        for ((j, c) in n.children.withIndex()) {
            if (c.row.key == key) return j > 0 && !n.children[j - 1].row.open
        }
    }
    return false
}

internal fun buildNodeChildren(node: Library.GroupNode, maxItems: Int): List<FlatItem> {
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


@Composable
internal fun RenderFlatRow(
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
internal fun CurtainSlot(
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

internal fun segmentPair(connectPrev: Boolean, connectNext: Boolean): Pair<Int, Int> = when {
    !connectPrev && !connectNext -> 0 to 1
    !connectPrev -> 0 to 3
    connectNext -> 1 to 3
    else -> 2 to 3
}

internal class DelayedPressInteractionSource(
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
