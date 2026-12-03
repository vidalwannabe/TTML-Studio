package com.vidal.ttmldownloader.ui.main

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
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
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import kotlinx.coroutines.delay

private const val CURTAIN_LIMIT = 40

private sealed class FlatItem {
    abstract val stableKey: String
    abstract val contentType: String

    class GroupBlock(val node: Library.GroupNode, val inlineChildren: Boolean) : FlatItem() {
        override val stableKey get() = node.row.stableKey
        override val contentType get() = "group_block"
    }

    class FlatGroup(val row: Library.Row.Group, val segIdx: Int, val segCount: Int, val topGap: Dp) : FlatItem() {
        override val stableKey get() = row.stableKey
        override val contentType get() = "flat_group"
    }

    class MegaSong(val track: Track, val depth: Int, val segIdx: Int, val segCount: Int) : FlatItem() {
        override val stableKey get() = "s:${track.key}"
        override val contentType get() = "song"
    }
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
    topAnchorPx: Int,
    bottomPaddingPx: Int,
    hasFolders: Boolean,
    scanning: Boolean,
    allTracks: List<Track>,
    tree: List<Library.GroupNode>,
    library: Library,
    selectedKeys: Set<String>,
    filtered: Boolean,
    searching: Boolean,
    byTags: Boolean,
    canSelect: Boolean,
    renderTick: Long,
    nowPlaying: NowPlayingTrack?,
    covers: CoverLoader,
    onNowPlayingHeightChanged: (Int) -> Unit,
    onToggleOpen: (String) -> Unit,
    onToggleSong: (Track) -> Unit,
    onToggleGroup: (List<Track>) -> Unit,
    onOpenLyrics: (Track, Boolean) -> Unit,
    onPickFolders: () -> Unit,
) {
    val density = LocalDensity.current
    val motion = MaterialTheme.motionScheme
    val topDp = with(density) { topPaddingPx.toDp() }
    val topAnchorDp = with(density) { topAnchorPx.toDp() }
    val bottomDp = with(density) { bottomPaddingPx.toDp() }
    val selecting = selectedKeys.isNotEmpty()
    // Mola média (~250 ms), perto dos 220 a 350 ms da 4.0; a média-baixa levava o dobro
    val placeSpec = spring<androidx.compose.ui.unit.IntOffset>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
    val npState = rememberNowPlayingCardState(nowPlaying, allTracks, renderTick)
    LaunchedEffect(npState.visible) {
        if (!npState.visible) onNowPlayingHeightChanged(0)
    }

    val flatItems = remember(tree, searching) {
        val out = ArrayList<FlatItem>(tree.size)
        if (searching) {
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
                out += FlatItem.FlatGroup(node.row, segIdx, segCount, topGap)
                if (node.row.open) {
                    if (node.row.artist) {
                        val albums = node.children
                        for ((ai, album) in albums.withIndex()) {
                            val prevA = albums.getOrNull(ai - 1)
                            val nextA = albums.getOrNull(ai + 1)
                            val cPrev = prevA != null && !prevA.row.open && !album.row.open
                            val cNext = nextA != null && !album.row.open && !nextA.row.open
                            val (aSegIdx, aSegCount) = segmentPair(cPrev, cNext)
                            val aGap = if (!cPrev) 10.dp else 3.dp
                            out += FlatItem.FlatGroup(album.row, aSegIdx, aSegCount, aGap)
                            if (album.row.open) {
                                val songs = album.songs
                                for ((si, t) in songs.withIndex()) {
                                    out += FlatItem.MegaSong(t, depth = album.row.depth + 1, segIdx = si, segCount = songs.size)
                                }
                            }
                        }
                    } else {
                        val count = node.songs.size
                        for ((i, t) in node.songs.withIndex()) {
                            out += FlatItem.MegaSong(t, depth = node.row.depth + 1, segIdx = i, segCount = count)
                        }
                    }
                }
            }
        } else {
            for (node in tree) {
                val inline = node.row.artist || node.songs.size <= CURTAIN_LIMIT
                out += FlatItem.GroupBlock(node, inline)
                if (!inline && node.row.open) {
                    val count = node.songs.size
                    for ((i, t) in node.songs.withIndex()) {
                        out += FlatItem.MegaSong(t, depth = node.row.depth + 1, segIdx = i, segCount = count)
                    }
                }
            }
        }
        out
    }

    fun blockSegment(index: Int, curr: Library.GroupNode): Pair<Int, Int> {
        val prev = (flatItems.getOrNull(index - 1) as? FlatItem.GroupBlock)?.node
        val next = (flatItems.getOrNull(index + 1) as? FlatItem.GroupBlock)?.node
        val connectPrev = prev != null && !prev.row.open && !curr.row.open
        val connectNext = next != null && !curr.row.open && !next.row.open
        return segmentPair(connectPrev, connectNext)
    }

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
        item(key = "top_anchor") {
            Spacer(Modifier.fillMaxWidth().height(topAnchorDp))
        }

        item(key = "now_playing") {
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
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { onNowPlayingHeightChanged(it.height) },
                    ) {
                        NowPlayingCard(
                            np = np,
                            track = track,
                            tracks = allTracks,
                            byTags = byTags,
                            renderTick = renderTick,
                            covers = covers,
                            onDismiss = { npState.dismiss(it) },
                            onOpenLyrics = { t -> onOpenLyrics(t, true) },
                        )
                    }
                }
            }
        }

        itemsIndexed(flatItems, key = { _, it -> it.stableKey }, contentType = { _, it -> it.contentType }) { index, item ->
            val rowModifier = if (searching) Modifier else Modifier.animateItem(
                fadeInSpec = null,
                placementSpec = placeSpec,
                fadeOutSpec = null,
            )
            when (item) {
                is FlatItem.FlatGroup -> {
                    GroupRow(
                        row = item.row,
                        segIdx = item.segIdx,
                        segCount = item.segCount,
                        topGap = item.topGap,
                        library = library,
                        selectedKeys = selectedKeys,
                        selecting = selecting,
                        filtered = filtered,
                        byTags = byTags,
                        canSelect = canSelect,
                        renderTick = renderTick,
                        covers = covers,
                        onToggleOpen = { onToggleOpen(item.row.key) },
                        onToggleGroup = { onToggleGroup(item.row.tracks) },
                        modifier = rowModifier,
                    )
                }
                is FlatItem.GroupBlock -> {
                    val node = item.node
                    val (segIdx, segCount) = blockSegment(index, node)
                    val topGap = when {
                        index == 0 -> 0.dp
                        segIdx == 0 -> 10.dp
                        else -> 3.dp
                    }
                    Column(rowModifier.fillMaxWidth()) {
                        GroupRow(
                            row = node.row,
                            segIdx = segIdx,
                            segCount = segCount,
                            topGap = topGap,
                            library = library,
                            selectedKeys = selectedKeys,
                            selecting = selecting,
                            filtered = filtered,
                            byTags = byTags,
                            canSelect = canSelect,
                            renderTick = renderTick,
                            covers = covers,
                            onToggleOpen = { onToggleOpen(node.row.key) },
                            onToggleGroup = { onToggleGroup(node.row.tracks) },
                        )
                        if (item.inlineChildren) {
                            AnimatedVisibility(
                                visible = node.row.open,
                                enter = expandVertically(tween(260, easing = FastOutSlowInEasing), expandFrom = Alignment.Top, clip = true) + fadeIn(tween(180)),
                                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top, clip = true) + fadeOut(tween(150)),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    if (node.row.artist) {
                                        val albums = node.children
                                        for ((ai, album) in albums.withIndex()) {
                                            key(album.row.key) {
                                                val prevA = albums.getOrNull(ai - 1)
                                                val nextA = albums.getOrNull(ai + 1)
                                                val connectPrev = prevA != null && !prevA.row.open && !album.row.open
                                                val connectNext = nextA != null && !album.row.open && !nextA.row.open
                                                val (aSegIdx, aSegCount) = segmentPair(connectPrev, connectNext)
                                                val aGap = if (!connectPrev) 10.dp else 3.dp
                                                GroupRow(
                                                    row = album.row,
                                                    segIdx = aSegIdx,
                                                    segCount = aSegCount,
                                                    topGap = aGap,
                                                    library = library,
                                                    selectedKeys = selectedKeys,
                                                    selecting = selecting,
                                                    filtered = filtered,
                                                    byTags = byTags,
                                                    canSelect = canSelect,
                                                    renderTick = renderTick,
                                                    covers = covers,
                                                    onToggleOpen = { onToggleOpen(album.row.key) },
                                                    onToggleGroup = { onToggleGroup(album.row.tracks) },
                                                )
                                                AnimatedVisibility(
                                                    visible = album.row.open,
                                                    enter = expandVertically(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.Top, clip = true) + fadeIn(tween(170)),
                                                    exit = shrinkVertically(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top, clip = true) + fadeOut(tween(140)),
                                                ) {
                                                    Column(Modifier.fillMaxWidth()) {
                                                        val songs = album.songs
                                                        for ((si, track) in songs.withIndex()) {
                                                            key(track.key) {
                                                                SongRow(
                                                                    track = track,
                                                                    depth = album.row.depth + 1,
                                                                    segIdx = si,
                                                                    segCount = songs.size,
                                                                    topGap = if (si == 0) 10.dp else 3.dp,
                                                                    isSelected = track.key in selectedKeys,
                                                                    selecting = selecting,
                                                                    canSelect = canSelect,
                                                                    renderTick = renderTick,
                                                                    onToggleSong = { onToggleSong(track) },
                                                                    onOpenLyrics = { onOpenLyrics(track, false) },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        val songs = node.songs
                                        for ((si, track) in songs.withIndex()) {
                                            key(track.key) {
                                                SongRow(
                                                    track = track,
                                                    depth = node.row.depth + 1,
                                                    segIdx = si,
                                                    segCount = songs.size,
                                                    topGap = if (si == 0) 10.dp else 3.dp,
                                                    isSelected = track.key in selectedKeys,
                                                    selecting = selecting,
                                                    canSelect = canSelect,
                                                    renderTick = renderTick,
                                                    onToggleSong = { onToggleSong(track) },
                                                    onOpenLyrics = { onOpenLyrics(track, false) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                is FlatItem.MegaSong -> {
                    SongRow(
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
                        modifier = rowModifier,
                    )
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
                        placementSpec = placeSpec,
                        fadeOutSpec = tween(140),
                    ),
                )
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroupRow(
    row: Library.Row.Group,
    segIdx: Int,
    segCount: Int,
    topGap: Dp,
    library: Library,
    selectedKeys: Set<String>,
    selecting: Boolean,
    filtered: Boolean,
    byTags: Boolean,
    canSelect: Boolean,
    renderTick: Long,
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

    val angle by animateFloatAsState(
        targetValue = if (row.open) 90f else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
        label = "group chevron",
    )
    val desc = "$title, $sub, " + (if (row.open) "expanded" else "collapsed") +
        (if (allSel) ", selected" else if (selCount > 0) ", $selCount selected" else "") + ". Long press to select"

    val selFg = remember(colors.primaryContainer, colors.onPrimaryContainer) { contrastOn(colors.primaryContainer, colors.onPrimaryContainer) }
    val baseBg = if (row.depth > 0) surfaces.cardChild else surfaces.card
    val cardBg by animateColorAsState(if (allSel) colors.primaryContainer else baseBg, motion.fastEffectsSpec(), label = "group card bg")
    val titleColor by animateColorAsState(if (allSel) selFg else colors.onSurface, motion.fastEffectsSpec(), label = "group title fg")
    val subColor by animateColorAsState(if (allSel) selFg.copy(alpha = 0.78f) else colors.onSurfaceVariant, motion.fastEffectsSpec(), label = "group sub fg")
    val matchColor by animateColorAsState(if (allSel) selFg else colors.primary, motion.fastEffectsSpec(), label = "group match fg")
    val chevronBg by animateColorAsState(if (allSel) selFg.copy(alpha = 0.14f) else surfaces.screen, motion.fastEffectsSpec(), label = "group chevron bg")
    val chevronFg by animateColorAsState(if (allSel) selFg else colors.onSurfaceVariant, motion.fastEffectsSpec(), label = "group chevron fg")

    val gap by animateDpAsState(topGap, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "group top gap")
    Box(modifier.fillMaxWidth().padding(start = (10 * row.depth).dp, top = gap.coerceAtLeast(0.dp))) {
        SegmentedListItem(
            onClick = { if (selecting) onToggleGroup() else onToggleOpen() },
            onLongClick = if (canSelect) {
                {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onToggleGroup()
                }
            } else null,
            shapes = animatedGroupShapes(segIdx, segCount, big = 24.dp, small = 6.dp),
            colors = groupItemColors(cardBg),
            contentPadding = PaddingValues(start = 10.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { TrackCover(first, byTags, covers, size = 52.dp, corner = 12.dp) },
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
                            sig.startsWith("sel") -> StatusPill("${sig.removePrefix("sel")} selected", colors.primaryContainer, selFg)
                            sig == "dl" -> StatusPill("Downloading", colors.primaryContainer, selFg)
                            sig.startsWith("err") -> StatusPill("${sig.removePrefix("err")} errors", colors.errorContainer, colors.error)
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
            modifier = Modifier.height(72.dp).semantics { contentDescription = desc },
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
    val instrumental = !t.hasLyrics && (t.instrumental || t.state == State.INSTRUMENTAL)
    val desc = "${t.shownTitle}, $statusDesc" + (if (isSelected) ", selected" else "") + ". Tap to open lyrics. Long press to select"

    val selFg = remember(colors.primaryContainer, colors.onPrimaryContainer) { contrastOn(colors.primaryContainer, colors.onPrimaryContainer) }
    val baseBg = if (depth > 0) surfaces.cardChild else surfaces.card
    val cardBg by animateColorAsState(if (isSelected) colors.primaryContainer else baseBg, motion.fastEffectsSpec(), label = "song card bg")
    val titleColor by animateColorAsState(if (isSelected) selFg else colors.onSurface, motion.fastEffectsSpec(), label = "song title fg")
    val targetStatusFg = when {
        isSelected && t.state == State.PENDING -> selFg.copy(alpha = 0.8f)
        isSelected -> contrastOn(colors.primaryContainer, badgeFg)
        t.state == State.PENDING -> colors.onSurfaceVariant
        else -> badgeFg
    }
    val statusColor by animateColorAsState(targetStatusFg, motion.fastEffectsSpec(), label = "song status fg")
    val formattedTitle = remember(t.key, t.shownTitle, t.media?.number) { songTitle(t) }

    val gap by animateDpAsState(topGap, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "song top gap")
    Box(modifier.fillMaxWidth().padding(start = (10 * depth).dp, top = gap.coerceAtLeast(0.dp))) {
        SegmentedListItem(
            onClick = { if (selecting) onToggleSong() else onOpenLyrics() },
            onLongClick = if (canSelect) {
                {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onToggleSong()
                }
            } else null,
            shapes = animatedGroupShapes(segIdx, segCount, big = 18.dp, small = 6.dp),
            colors = groupItemColors(cardBg),
            contentPadding = PaddingValues(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
            leadingContent = {
                val bg by animateColorAsState(if (isSelected) colors.primary else badgeBg, motion.fastEffectsSpec(), label = "song badge bg")
                val fg by animateColorAsState(if (isSelected) colors.onPrimary else badgeFg, motion.fastEffectsSpec(), label = "song badge fg")
                val badgeState = if (isSelected) "sel" else t.state.name
                Box(
                    Modifier
                        .size(34.dp)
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
                            st == "sel" -> Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                            st == State.WORKING.name -> LoadingIndicator(modifier = Modifier.size(20.dp), color = fg)
                            else -> Icon(painterResource(iconRes), contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            },
            supportingContent = if (t.status.isNotEmpty() || t.hasLyrics || instrumental) {
                {
                    Column {
                        if (t.status.isNotEmpty()) {
                            AnimatedContent(
                                targetState = t.status,
                                transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                                label = "song status",
                            ) { st ->
                                Text(
                                    st,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                    color = statusColor,
                                    maxLines = 3,
                                )
                            }
                        }
                        if (t.hasLyrics || instrumental) {
                            FlowRow(
                                modifier = Modifier.padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (t.ttmlId != null) {
                                    SongLyricPill(formatLabel(t.ttmlName, "TTML"), "TTML", t.ttmlFacts)
                                }
                                if (t.lrcId != null) {
                                    SongLyricPill(formatLabel(t.lrcName, "LRC"), "LRC", t.lrcFacts)
                                }
                                if (instrumental) {
                                    StatusPill("Instrumental", tones.pinkContainer, tones.pink)
                                }
                                if (t.byApp) {
                                    StatusPill(
                                        "by app",
                                        colors.primary.copy(alpha = 0.12f),
                                        contrastOn(cardBg, colors.primary),
                                        modifier = Modifier.semantics { contentDescription = "Downloaded by TTML Downloader" },
                                    )
                                }
                            }
                        }
                    }
                }
            } else null,
            modifier = Modifier.semantics { contentDescription = desc },
        ) {
            Text(
                formattedTitle,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                color = titleColor,
                maxLines = 2,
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
    val cornerSpec = spring<Dp>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
    val topTarget = if (segCount <= 1 || segIdx == 0) big else small
    val bottomTarget = if (segCount <= 1 || segIdx == segCount - 1) big else small
    val top by animateDpAsState(topTarget, cornerSpec, label = "group top corner")
    val bottom by animateDpAsState(bottomTarget, cornerSpec, label = "group bottom corner")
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
private fun SongLyricPill(format: String, kind: String, facts: Track.Facts?) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val (targetBg, targetFg) = syncColors(facts, colors.onSurfaceVariant, surfaces.inset)
    val bg by animateColorAsState(targetBg, motion.fastEffectsSpec(), label = "lyric pill bg")
    val fg by animateColorAsState(targetFg, motion.fastEffectsSpec(), label = "lyric pill fg")
    val sync = syncLabel(facts, kind)
    val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp)

    Surface(shape = CircleShape, color = bg) {
        Row(
            Modifier
                .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                .padding(horizontal = 8.dp, vertical = 4.dp),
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
    val (lyricBg, lyricFg) = if (t.unknownFormat) surfaces.inset to colors.onSurfaceVariant else syncColors(
        t.lyricSync?.let { Track.Facts(it, false) },
        colors.onSurfaceVariant,
        surfaces.inset,
    )
    return when (t.state) {
        State.PENDING -> when {
            t.ttmlId != null -> SongLook(R.drawable.ic_check, lyricBg, lyricFg, "has TTML")
            t.lrcId != null -> SongLook(R.drawable.ic_lyrics, lyricBg, lyricFg, "has LRC")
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
internal fun TrackCover(t: Track, byTags: Boolean, covers: CoverLoader, size: Dp, corner: Dp) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val key = t.albumKey
    val coverId = t.coverId
    val cached = remember(key, coverId) { covers.cached(key, coverId) }
    val bitmap by produceState<Bitmap?>(initialValue = cached, key, coverId, t.docId, byTags) {
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = null
        var active = true
        covers.loadBitmap(key, t.tree, coverId, t.docId, mediaId = t.media?.id?.takeIf { byTags }) {
            if (active) value = it
        }
        awaitDispose { active = false }
    }
    // Capa sempre em quadrado com cantos arredondados
    Box(
        Modifier.size(size).clip(RoundedCornerShape(corner)).background(surfaces.inset),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (cached != null && bmp != null) {
            Image(
                bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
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
