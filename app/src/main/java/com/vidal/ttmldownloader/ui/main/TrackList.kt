package com.vidal.ttmldownloader.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.launch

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

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    BindScrollUp(listState, flatItems, onBindScrollUp) {
        curtain = null
        scrollToGroupKey = null
        scrollToGroupToken++
    }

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
