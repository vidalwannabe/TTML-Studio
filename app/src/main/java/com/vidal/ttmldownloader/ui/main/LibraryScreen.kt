@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.main

import com.vidal.ttmldownloader.download.canCopy
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.scan.TagIndex
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.preview.LyricsPreviewActivity
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.plural
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- tela Compose

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun MainActivity.Screen() {
    val surfaces = LocalAppSurfaces.current
    val colors = MaterialTheme.colorScheme
    val jobState by Job.state.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val scanState by ScanJob.state.collectAsStateWithLifecycle()
    val infoState by InfoJob.state.collectAsStateWithLifecycle()
    val nowPlaying by NowPlaying.state.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    SideEffect {
        listStateRef = listState
        focusManagerRef = focusManager
    }

    BackHandler(enabled = selectedKeys.isNotEmpty()) { clearSelection() }
    BackHandler(enabled = reportCat != null) { reportCat = null }
    BackHandler(enabled = lyricsPickTarget != null) { lyricsPickTarget = null }

    LaunchedEffect(Unit) {
        var initialized = false
        snapshotFlow { Triple(query, quickSearchCollapseChildren, quickSearchToken) }
            .collectLatest { (q, collapseChildren, _) ->
                if (!initialized) {
                    initialized = true
                    return@collectLatest
                }
                var snapTracks = allTracks
                var snapFilters = filterList
                var result = withContext(Dispatchers.Default) {
                    if (!library.updateQuery(q, collapseChildren)) return@withContext null
                    library.buildTreeAndCounts(snapTracks, snapFilters)
                } ?: return@collectLatest
                if (allTracks !== snapTracks || filterList !== snapFilters) {
                    snapTracks = allTracks
                    snapFilters = filterList
                    result = withContext(Dispatchers.Default) {
                        library.buildTreeAndCounts(snapTracks, snapFilters)
                    }
                }
                tree = result.first
                filterCounts = result.second
                searching = library.query.isNotEmpty()
                listResetTick++
                listState.scrollToItem(0)
            }
    }

    LaunchedEffect(scanState.done?.id) {
        val done = scanState.done ?: return@LaunchedEffect
        if (done.id > handledScanDoneId) {
            handledScanDoneId = done.id
            onScanDone(done.result, done.full)
        }
    }

    LaunchedEffect(infoState.tick) {
        if (infoState.tick == 0L) return@LaunchedEffect
        val now = SystemClock.uptimeMillis()
        if (infoState.reading && now - lastInfoRender < 1000) return@LaunchedEffect
        lastInfoRender = now
        if (library.effectiveSort == Sort.MISSING) library.invalidate()
        if (library.slowFilter || library.effectiveSort == Sort.MISSING) rebuildList() else renderTick++
        val tracksSnap = allTracks
        val filtersSnap = filterList
        val built = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            library.counts(tracksSnap, filtersSnap)
        }
        if (allTracks === tracksSnap && filterList === filtersSnap) {
            filterCounts = built
        } else {
            recountChips()
        }
    }

    LaunchedEffect(jobState.trackTick) {
        if (jobState.trackTick == 0L) return@LaunchedEffect
        if (library.effectiveSort == Sort.MISSING) library.invalidate()
        if (library.narrowed || library.effectiveSort == Sort.MISSING) rebuildList() else renderTick++
        if (jobState.running) scheduleChipRecount() else recountChips()
    }

    var headerHeightPx by remember { mutableIntStateOf(0) }
    var dockHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(pinTopRequest, tree.size, nowPlaying?.key, headerHeightPx) {
        if (SystemClock.uptimeMillis() < pinTopUntil) listState.scrollToItem(0)
    }

    val scanning = scanState.running || deleting || settling
    val lyricsDone = remember(allTracks, renderTick) { allTracks.all { it.lyricsRead } }
    val density = LocalDensity.current
    val view = LocalView.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dockGap = with(density) { dockHeightPx.toDp() }
    val scrollTopBottom by animateDpAsState(
        targetValue = if (dockHeightPx > 0) dockGap + 8.dp else navBottom + 16.dp,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
        label = "scroll top bottom",
    )
    val showScrollToTop by remember {
        derivedStateOf {
            listState.canScrollBackward &&
                (listState.firstVisibleItemIndex > 1 || (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > 120))
        }
    }

    val collapse = TopAppBarDefaults.enterAlwaysScrollBehavior(canScroll = {
        listState.canScrollForward || listState.canScrollBackward
    })
    LaunchedEffect(listState.canScrollBackward, listState.canScrollForward, listResetTick) {
        if (!listState.canScrollBackward) collapse.state.heightOffset = 0f
    }
    Box(Modifier.fillMaxSize().background(surfaces.screen).nestedScroll(collapse.nestedScrollConnection)) {
        TrackList(
            listState = listState,
            topPaddingPx = headerHeightPx,
            bottomPaddingPx = dockHeightPx,
            hasFolders = folders.isNotEmpty(),
            scanning = scanning,
            allTracks = allTracks,
            tree = tree,
            library = library,
            selectedKeys = selectedKeys,
            filtered = library.narrowed,
            byTags = byTags,
            autoScroll = autoScroll,
            effectiveSort = library.effectiveSort,
            canSelect = !jobState.running,
            renderTick = renderTick,
            listResetTick = listResetTick,
            nowPlaying = if (npEnabled) nowPlaying else null,
            covers = covers,
            onToggleOpen = { key -> toggleGroupOpen(key) },
            onToggleSong = { toggleSongSelection(it) },
            onToggleGroup = { toggleGroupSelection(it) },
            onOpenLyrics = { t, follow -> openPreview(t, follow) },
            onQuickSearch = { text, collapseChildren -> applyQuickSearch(text, collapseChildren) },
            onPickFolders = { pickFolders() },
            onBindScrollUp = { scrollUpRef = it },
        )

        PinnedLibraryHeader(
            collapse = collapse.state,
            hasFolders = folders.isNotEmpty(),
            scanning = scanning,
            scanFound = scanState.found,
            query = { query },
            searching = searching,
            sort = library.effectiveSort,
            ascending = sortAsc,
            byTags = byTags,
            filters = filterList,
            filterCounts = filterCounts,
            selectedFilter = activeFilter,
            multi = multiFilters,
            lyricsDone = lyricsDone,
            infoPercent = infoState.percent,
            fadeCountsTrigger = fadeCountsTrigger,
            nf = nf,
            onRescan = { rescan(full = true) },
            onOpenSettings = { openSettings() },
            onQueryChange = {
                listStateGen++
                quickSearchCollapseChildren = false
                query = it
            },
            onSearchBoundsChanged = { searchBounds = it },
            onSearchFocusChanged = { searchFocused = it },
            onPickSort = { s, asc ->
                val nextSort = if (s == library.effectiveSort && asc != sortAsc) currentSort else s
                if (library.setSort(nextSort, asc)) {
                    listStateGen++
                    currentSort = nextSort
                    sortAsc = asc
                    prefs.edit().putString("sort", nextSort.key).putBoolean("sortAsc", asc).apply()
                    rebuildList()
                    listResetTick++
                }
            },
            onToggleFilter = { toggleFilter(it) },
            onMeasuredHeight = { headerHeightPx = it },
            modifier = Modifier.zIndex(2f),
        )

        // Faixa opaca atrás da barra de status (a linha do nome do app passa por baixo dela)
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(surfaces.screen).zIndex(3f))

        val reportOpen = !jobState.running && jobState.finished && lyricsPickTarget == null && folders.isNotEmpty()
        LaunchedEffect(reportOpen) {
            if (reportOpen) {
                focusManager.clearFocus(force = true)
                (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(window.decorView.windowToken, 0)
                clearSelection()
            }
        }

        val showTopBtn = showScrollToTop && !reportOpen && folders.isNotEmpty() && reportCat == null && lyricsPickTarget == null
        val topBtnT by animateFloatAsState(
            targetValue = if (showTopBtn) 1f else 0f,
            animationSpec = if (showTopBtn) spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) else tween(120),
            label = "scroll top visibility",
        )
        if (topBtnT > 0.002f || showTopBtn) {
            val t = topBtnT.coerceIn(0f, 1f)
            val s = 0.8f + 0.2f * t
            val shadowT = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                Surface(
                    onClick = {
                        if (!showTopBtn) return@Surface
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        collapse.state.heightOffset = 0f
                        scrollUpRef?.invoke()
                    },
                    shape = CircleShape,
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(2.5f)
                        .padding(bottom = scrollTopBottom)
                        .size(44.dp)
                        .graphicsLayer {
                            scaleX = s
                            scaleY = s
                            alpha = t
                            shadowElevation = (6.dp * shadowT).toPx()
                            shape = CircleShape
                            clip = false
                        }
                        .semantics { contentDescription = "Scroll to top" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_arrow_up), contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = reportOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize().zIndex(3.5f),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            )
        }

        val selectedCensoredCount = remember(allTracks, selectedKeys, renderTick) {
            if (selectedKeys.isEmpty()) 0
            else allTracks.count { it.key in selectedKeys && it.fileCensored }
        }
        DownloadDock(
            hasFolders = folders.isNotEmpty(),
            selectedCount = selectedKeys.size,
            selectedCensoredCount = selectedCensoredCount,
            jobState = jobState,
            reportCat = reportCat,
            lyricsPick = lyricsPickTarget?.first,
            byTags = byTags,
            covers = covers,
            nf = nf,
            showCopy = canCopy(copyContent && !scanning,
                selectedKeys.size.takeIf { it > 0 } ?: tree.singleOrNull()?.row?.shown?.size ?: 0),
            onStartDownload = { startDownload(copy = false) },
            onStartCopyContent = { startDownload(copy = true) },
            onFixCensored = { startFixCensored() },
            onStopDownload = { stopDownload() },
            onTogglePause = {
                if (Job.paused) Job.resume() else Job.pause()
                Job.onNotify?.invoke()
            },
            onDeleteLyrics = { confirmDeleteLyrics() },
            onSelectReportCat = { reportCat = it },
            onCloseReport = {
                reportCat = null
                Job.finished = false
                Job.notifyProgress()
            },
            onCloseLyricsPick = { lyricsPickTarget = null },
            onPickLyricsFile = { track, id, name ->
                val follow = lyricsPickTarget?.second == true
                lyricsPickTarget = null
                startActivity(LyricsPreviewActivity.intent(this@Screen, track, follow = follow, lyricsId = id, lyricsName = name))
            },
            onOpenPreview = { openPreview(it) },
            onClearSelection = { clearSelection() },
            onSelectAll = { selectAllVisible() },
            onInvertSelection = { invertSelection() },
            onHeightChanged = { dockHeightPx = it },
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(4f),
        )
    }

    // Diálogos
    releaseNotesDialog?.let { (ver, notes) ->
        fun closeReleaseNotes() {
            releaseNotesDialog = null
            prefs.edit().putLong("lastVersion", versionCode()).apply()
        }
        AlertDialog(
            onDismissRequest = { closeReleaseNotes() },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(getString(R.string.app_name), style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium))
                        Text("Version $ver", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp), color = colors.onSurfaceVariant)
                    }
                }
            },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text("What's new", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = colors.primary)
                    Spacer(Modifier.height(6.dp))
                    for (n in notes) {
                        Text(
                            "•  $n",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { closeReleaseNotes() }, shapes = ButtonDefaults.shapes()) { Text("OK") }
            },
        )
    }

    if (askGroupingDialog) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text("How should songs be grouped?") },
            text = {
                Text(
                    "Organize with MediaStore: songs are grouped by the artist and album tags of each file, read from Android's music index. The app asks for access to your music.\n\n" +
                        "By folders: each folder is one group. The app doesn't use MediaStore or ask for more access.\n\n" +
                        "You can change this anytime in Settings › Library.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        askGroupingDialog = false
                        val then = afterGroupingThen ?: { rescan() }
                        if (TagIndex.granted(this@Screen)) {
                            afterGroupingThen = null
                            applyGrouping(true, then)
                        } else {
                            awaitingTagsPerm = true
                            tagsPermission.launch(TagIndex.permission())
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text("Organize with MediaStore") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        askGroupingDialog = false
                        val then = afterGroupingThen ?: { rescan() }
                        afterGroupingThen = null
                        applyGrouping(false, then)
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text("By folders") }
            },
        )
    }

    deleteDialog?.let { d ->
        AlertDialog(
            onDismissRequest = { deleteDialog = null },
            title = {
                Text(
                    if (d.selecting) "Delete ${nf.plural(d.ttmlCount + d.lrcCount, "lyric", "lyrics")}?"
                    else if (d.shownOnly) "Delete the lyrics shown?"
                    else "Delete all lyrics?",
                )
            },
            text = {
                Text(
                    "This deletes ${nf.plural(d.ttmlCount, "TTML file", "TTML files")} and ${nf.plural(d.lrcCount, "LRC file", "LRC files")} " +
                        (if (d.selecting) "of the selected lyrics. " else if (d.shownOnly) "of the ${nf.plural(d.targets.size, "song", "songs")} shown. " else "from your music folders. ") +
                        "Your music files stay. This can't be undone.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val list = d.targets
                        deleteDialog = null
                        deleteLyrics(list)
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialog = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            },
        )
    }

    destinationPicker.Dialog()
    hasLyricsDialog?.let { single ->
        ExistingLyricsDialog(single) { hasLyricsDialog = null; lyricsPickTarget = null }
    }
    if (sourcesOffDialog) {
        AlertDialog(
            onDismissRequest = { sourcesOffDialog = false },
            title = { Text("No lyrics sources") },
            text = { Text("All lyrics sources are off, so nothing can be downloaded. Turn on at least one of them in Settings.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        sourcesOffDialog = false
                        openSettings()
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text("Settings") }
            },
            dismissButton = {
                TextButton(onClick = { sourcesOffDialog = false }, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            },
        )
    }
}
