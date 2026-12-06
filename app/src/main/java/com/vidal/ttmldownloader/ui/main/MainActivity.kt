package com.vidal.ttmldownloader.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.DownloadMode
import com.vidal.ttmldownloader.download.DownloadService
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Counts
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.net.Net
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.scan.Scanner
import com.vidal.ttmldownloader.scan.TagIndex
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.UpdateDialog
import com.vidal.ttmldownloader.ui.picker.FolderPickerActivity
import com.vidal.ttmldownloader.ui.preview.LyricsPreviewActivity
import com.vidal.ttmldownloader.ui.settings.SettingsActivity
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.prepareWindow
import com.vidal.ttmldownloader.update.ReleaseNotes
import com.vidal.ttmldownloader.update.Updater
import com.vidal.ttmldownloader.util.CrashLog
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/**
 * Tela inicial em Compose com os componentes do Material 3 Expressive: cabeçalho fixo com
 * Rescan e Settings em grupo, busca e ordenação, chips combináveis, lista agrupada com seleção e
 * capas quadradas arredondadas, cartão Now playing, barra flutuante de download e relatório por
 * categoria.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)
    private val handler = Handler(Looper.getMainLooper())
    private val deadZone = NavDeadZone(this)
    private lateinit var covers: CoverLoader
    private val library = Library()

    // Estado da tela observado pelo Compose
    private var appearance by mutableStateOf(Appearance("system", dynamic = false, black = false))
    private var folders by mutableStateOf<List<MusicFolder>>(emptyList())
    private var allTracks by mutableStateOf<List<Track>>(emptyList())
    private var tree by mutableStateOf<List<Library.GroupNode>>(emptyList())
    private var selectedKeys by mutableStateOf<Set<String>>(emptySet())
    private var query by mutableStateOf("")
    private var quickSearchCollapseChildren by mutableStateOf(false)
    private var quickSearchToken by mutableLongStateOf(0L)
    private var searching by mutableStateOf(false)
    private var currentSort by mutableStateOf(Sort.ALBUM)
    private var sortAsc by mutableStateOf(true)
    private var byTags by mutableStateOf(false)
    private var autoScroll by mutableStateOf(true)
    private var cleanDownload by mutableStateOf(false)
    private var activeFilter by mutableStateOf(Filter.ALL)
    private var multiFilters by mutableStateOf<List<Filter>>(emptyList())
    private var filterList by mutableStateOf(Filter.FIXED)
    private var filterCounts by mutableStateOf(IntArray(Filter.FIXED.size))
    private var reportCat by mutableStateOf<String?>(null)
    private var lyricsPickTarget by mutableStateOf<Pair<Track, Boolean>?>(null)

    private var deleting by mutableStateOf(false)
    private var settling by mutableStateOf(false)
    private var settleToken: Any? = null
    private var fadeCountsTrigger by mutableIntStateOf(0)
    private var renderTick by mutableLongStateOf(0L)
    private var listResetTick by mutableLongStateOf(0L)
    private var listStateGen = 0L
    private var handledScanDoneId = 0L
    private var lastInfoRender = 0L
    private var chipsPending = false

    // Controle da lista no topo ao voltar e fechamento do teclado ao tocar fora da busca
    private var leftAtTop = false
    private var pinTopUntil = 0L
    private var pinTopRequest by mutableIntStateOf(0)
    private var listStateRef: LazyListState? = null
    private var npStarted by mutableStateOf(false)
    private var npEnabled by mutableStateOf(false)
    private var focusManagerRef: FocusManager? = null
    private var searchBounds = Rect.Zero
    private var searchFocused = false

    // Diálogos
    private var releaseNotesDialog by mutableStateOf<Pair<String, List<String>>?>(null)
    private var askGroupingDialog by mutableStateOf(false)
    private var awaitingTagsPerm = false
    private var afterGroupingThen: (() -> Unit)? = null
    private var deleteDialog by mutableStateOf<DeletePrompt?>(null)
    private var sourcesOffDialog by mutableStateOf(false)

    private class DeletePrompt(
        val targets: List<Track>,
        val selecting: Boolean,
        val shownOnly: Boolean,
        val ttmlCount: Int,
        val lrcCount: Int,
    )

    private val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) {
            Job.needsRescan = false
            reloadFolders()
            askGroupingThen { rescan() }
        }
    }

    private val tagsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        awaitingTagsPerm = false
        val then = afterGroupingThen ?: { rescan() }
        afterGroupingThen = null
        if (!ok) toast("Without access to your music, songs are grouped by folders.")
        applyGrouping(ok, then)
    }

    private val notificationsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // O ícone pediu uma tela nova, mas o app já está aberto: fecha esta e volta para a existente
        if (!isTaskRoot && intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish()
            return
        }
        CrashLog.install(this)
        appearance = Appearance.load(this)
        prepareWindow(this, appearance)
        npEnabled = prefs.getBoolean(NowPlaying.PREF, false) && NowPlaying.isGranted(this)
        covers = CoverLoader(this, CoverLoader.listSize(this))
        reloadFolders()
        awaitingTagsPerm = savedInstanceState?.getBoolean("awaitingTagsPerm", false) == true
        val pendingGrouping = prefs.getBoolean("pendingGrouping", false)
        if (!prefs.contains("groupAsked") && folders.isNotEmpty() && !pendingGrouping && !Job.needsRescan) {
            prefs.edit().putBoolean("groupAsked", true).apply()
        } else if (pendingGrouping && !prefs.getBoolean("groupAsked", false) && folders.isNotEmpty() && !awaitingTagsPerm) {
            afterGroupingThen = { rescan() }
            askGroupingDialog = true
        }

        val initialSort = Sort.of(prefs.getString("sort", null) ?: Sort.MODIFIED.key)
        val initialAsc = prefs.getBoolean("sortAsc", initialSort.natural)
        val initialTags = prefs.getBoolean("byTags", false)
        library.setSort(initialSort, initialAsc)
        library.syncByTags(initialTags)
        currentSort = initialSort
        sortAsc = initialAsc
        byTags = initialTags
        autoScroll = prefs.getBoolean("autoScroll", true)
        cleanDownload = prefs.getBoolean("smartReplace", false)

        handledScanDoneId = ScanJob.state.value.done?.id ?: 0L
        if (!Job.running) {
            if (Job.tracks.isEmpty()) {
                openFromCache()
            } else {
                syncTracksFromJob()
                InfoJob.request(this)
                loadTags(refresh = false)
            }
        } else {
            syncTracksFromJob()
        }
        maybeReleaseNotes()

        setContent {
            AppTheme(appearance) { Screen(); UpdateDialog() }
        }
    }

    // ---------------------------------------------------------------- ciclo de vida e toques

    override fun onStart() {
        super.onStart()
        appearance = Appearance.load(this)
        reloadFolders()
        Updater.onScreenStart(this)
        if (leftAtTop) {
            pinTopUntil = SystemClock.uptimeMillis() + 1500
            pinTopRequest++
        }
        npEnabled = prefs.getBoolean(NowPlaying.PREF, false) && NowPlaying.isGranted(this)
        npStarted = NowPlaying.start(this)
        autoScroll = prefs.getBoolean("autoScroll", true)
        cleanDownload = prefs.getBoolean("smartReplace", false)
        val newTags = prefs.getBoolean("byTags", false)
        if (library.updateByTags(newTags)) {
            listStateGen++
            byTags = newTags
            loadTags(refresh = false)
        }
        Updater.pending?.let { f -> if (packageManager.canRequestPackageInstalls()) Updater.install(this, f) }
        if (!settling) syncTracksFromJob()
        val busyNow = Job.running || ScanJob.running || deleting || settling
        if (Job.needsRescan && !busyNow) {
            Job.needsRescan = false
            askGroupingThen { rescan() }
        } else if (!busyNow && InfoJob.reader == null) {
            InfoJob.request(this)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("awaitingTagsPerm", awaitingTagsPerm)
    }

    override fun onStop() {
        leftAtTop = listStateRef?.let { it.firstVisibleItemIndex == 0 && it.firstVisibleItemScrollOffset == 0 } == true
        super.onStop()
        if (npStarted) {
            npStarted = false
            NowPlaying.stop()
        }
        Updater.onScreenStop(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) renderTick++
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (deadZone.swallow(e)) return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            pinTopUntil = 0L
            if (searchFocused) {
                val loc = IntArray(2)
                window.decorView.getLocationOnScreen(loc)
                val wx = e.rawX - loc[0]
                val wy = e.rawY - loc[1]
                if (!searchBounds.contains(Offset(wx, wy))) {
                    focusManagerRef?.clearFocus(force = true)
                    (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                        .hideSoftInputFromWindow(window.decorView.windowToken, 0)
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    // ---------------------------------------------------------------- biblioteca e filtros

    private fun pruneSelection(tracks: List<Track>) {
        if (library.selected.isEmpty()) return
        val liveKeys = tracks.mapTo(HashSet(tracks.size)) { it.key }
        if (library.selected.retainAll(liveKeys)) selectedKeys = library.selected.toSet()
    }

    private fun reloadFolders() {
        folders = MusicFolder.load(prefs)
        val next = Filter.FIXED + if (folders.size > 1) folders.map { Filter.folder(it) } else emptyList()
        filterList = next
        val keys = next.map { it.key }.toSet()
        if (library.filter.key !in keys || library.multi.any { it.key !in keys }) {
            listStateGen++
            library.setFilters(
                if (library.filter.key !in keys) Filter.ALL else library.filter,
                library.multi.filter { it.key in keys },
            )
            activeFilter = library.filter
            multiFilters = library.multi
        }
        pruneSelection(allTracks)
        recountChips()
    }

    private fun syncTracksFromJob() {
        val snapshot = Job.tracksSnapshot()
        allTracks = snapshot
        pruneSelection(snapshot)
        rebuildList()
        listResetTick++
        recountChips()
    }

    private fun rebuildList() {
        tree = library.buildTree(allTracks)
        searching = library.query.isNotEmpty()
        renderTick++
    }

    private fun recountChips() {
        filterCounts = library.counts(allTracks, filterList)
    }

    private fun scheduleChipRecount() {
        if (chipsPending) return
        chipsPending = true
        handler.postDelayed({
            chipsPending = false
            if (!isDestroyed) recountChips()
        }, 300)
    }

    private fun openFromCache() {
        if (folders.isEmpty()) return
        ScanJob.request(this, cacheOnly = true)
    }

    private fun rescan(full: Boolean = false) {
        if (deleting) return
        if (Job.running) {
            toast("Wait until the download finishes, or tap Stop.")
            return
        }
        reportCat = null
        lyricsPickTarget = null
        if (Job.finished || Job.roundTracks.isNotEmpty() || Job.skippedTracks.isNotEmpty()) {
            Job.finished = false
            Job.roundTracks = emptyList()
            Job.skippedTracks = emptyList()
            Job.notifyProgress()
        }
        InfoJob.cancel()
        ScanJob.request(this, full = full)
    }

    private fun onScanDone(r: Scanner.Result, full: Boolean) {
        reportCat = null
        lyricsPickTarget = null
        if (!Job.running && (Job.finished || Job.roundTracks.isNotEmpty() || Job.skippedTracks.isNotEmpty())) {
            Job.finished = false
            Job.roundTracks = emptyList()
            Job.skippedTracks = emptyList()
            Job.notifyProgress()
        }
        library.invalidate()
        r.errors.firstOrNull()?.let { toast("Can't open $it") }
        val token = Any()
        settleToken = token
        settling = true
        loadTags(refresh = full) {
            if (settleToken === token) {
                val snapshot = Job.tracksSnapshot()
                val filtersSnap = filterList
                val expectedGen = listStateGen
                Thread {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LESS_FAVORABLE)
                    library.invalidate()
                    val lead = library.leadTracks(snapshot, LEAD_ROWS)
                    val (builtTree, builtCounts) = library.buildTreeAndCounts(snapshot, filtersSnap)
                    runOnUiThread {
                        if (isDestroyed || settleToken !== token) return@runOnUiThread
                        covers.preload(lead) {
                            if (settleToken === token) finishSettle(snapshot, builtTree, builtCounts, filtersSnap, expectedGen)
                        }
                    }
                }.start()
            }
        }
        handler.postDelayed({ if (settleToken === token) finishSettle() }, 5000)
    }

    private fun finishSettle(
        preTracks: List<Track>? = null,
        preTree: List<Library.GroupNode>? = null,
        preCounts: IntArray? = null,
        preFilters: List<Filter>? = null,
        expectedGen: Long = -1L,
    ) {
        settleToken = null
        settling = false
        if (isDestroyed) return
        if (preTracks != null && preTree != null && preCounts != null && preFilters === filterList && expectedGen == listStateGen) {
            allTracks = preTracks
            pruneSelection(preTracks)
            tree = preTree
            filterCounts = preCounts
            searching = library.query.isNotEmpty()
            renderTick++
            listResetTick++
        } else {
            library.invalidate()
            syncTracksFromJob()
        }
        fadeCountsTrigger++
        if (ScanJob.running) return
        if (Job.needsRescan) {
            Job.needsRescan = false
            rescan()
        }
    }

    private fun loadTags(refresh: Boolean, done: () -> Unit = {}) {
        val current = Job.tracksSnapshot()
        if (!library.byTags || current.isEmpty()) {
            done()
            return
        }
        TagIndex.loadAsync(this, current, refresh) { r ->
            if (isDestroyed) return@loadAsync
            if (!r.ok) {
                done()
                return@loadAsync
            }
            covers.forgetAll(r.reread.asSequence().filter { it.coverId == null }.map { it.albumKey }.distinct().map { it to null }.toList())
            if (!settling) {
                val snapshot = Job.tracksSnapshot()
                val filtersSnap = filterList
                val expectedGen = listStateGen
                Thread {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    library.invalidate()
                    val (builtTree, builtCounts) = library.buildTreeAndCounts(snapshot, filtersSnap)
                    runOnUiThread {
                        if (isDestroyed || settling) return@runOnUiThread
                        allTracks = snapshot
                        pruneSelection(snapshot)
                        if (expectedGen == listStateGen) {
                            tree = builtTree
                            filterCounts = if (filtersSnap === filterList) builtCounts else library.counts(snapshot, filterList)
                            searching = library.query.isNotEmpty()
                            renderTick++
                            listResetTick++
                        } else {
                            library.invalidate()
                            rebuildList()
                            listResetTick++
                            recountChips()
                        }
                    }
                }.start()
            }
            done()
        }
    }

    private fun askGroupingThen(then: () -> Unit) {
        if (prefs.getBoolean("groupAsked", false) || folders.isEmpty()) {
            then()
            return
        }
        prefs.edit().putBoolean("pendingGrouping", true).apply()
        afterGroupingThen = then
        askGroupingDialog = true
    }

    private fun applyGrouping(tags: Boolean, then: () -> Unit) {
        awaitingTagsPerm = false
        listStateGen++
        prefs.edit().putBoolean("byTags", tags).putBoolean("groupAsked", true).remove("pendingGrouping").apply()
        library.updateByTags(tags)
        byTags = tags
        rebuildList()
        listResetTick++
        then()
    }

    private fun toggleGroupOpen(key: String) {
        val (opened, nextTree) = library.toggleOpenInTree(tree, key)
        if (opened) {
            fun findShown(nodes: List<Library.GroupNode>): List<Track>? {
                for (n in nodes) {
                    if (n.row.key == key) return n.row.shown
                    findShown(n.children)?.let { return it }
                }
                return null
            }
            findShown(nextTree)?.let { InfoJob.reader?.prioritize(it) }
        }
        tree = nextTree
    }

    // ---------------------------------------------------------------- seleção, download e exclusão

    private fun clearSelection() {
        if (library.clearSelection()) selectedKeys = emptySet()
    }

    private fun toggleSongSelection(t: Track) {
        if (Job.running) return
        lyricsPickTarget = null
        library.toggleSong(t)
        selectedKeys = library.selected.toSet()
    }

    private fun toggleGroupSelection(groupTracks: List<Track>) {
        if (Job.running) return
        lyricsPickTarget = null
        library.toggleGroup(groupTracks)
        selectedKeys = library.selected.toSet()
    }

    private fun selectAllVisible() {
        lyricsPickTarget = null
        library.selectAllVisible(allTracks)
        selectedKeys = library.selected.toSet()
    }

    private fun invertSelection() {
        if (Job.running) return
        library.invertSelection(allTracks)
        selectedKeys = library.selected.toSet()
    }

    private fun toggleFilter(f: Filter) {
        val chosen = library.multi.map { it.key }
        val on = if (f.exclusive) library.multi.isEmpty() && library.filter.key == f.key else f.key in chosen
        val changed = when {
            f.exclusive -> library.setFilters(if (on) Filter.ALL else f, emptyList())
            on -> library.setFilters(Filter.ALL, library.multi.filter { it.key != f.key })
            else -> library.setFilters(Filter.ALL, library.multi + f)
        }
        if (changed) {
            listStateGen++
            activeFilter = library.filter
            multiFilters = library.multi
            rebuildList()
            listResetTick++
        }
    }

    private fun startDownload(clean: Boolean = false) {
        if (!prefs.getBoolean("lrcred", true) && !prefs.getBoolean("zarz", true) && !prefs.getBoolean("lrclib", true)) {
            sourcesOffDialog = true
            return
        }
        beginDownload(clean)
    }

    private fun beginDownload(clean: Boolean = false) {
        val scanningNow = ScanJob.running || deleting || settling
        if (scanningNow) {
            toast("Wait for the song search to finish.")
            return
        }
        if (allTracks.isEmpty()) {
            toast(if (folders.isEmpty()) "Add a music folder first." else "No songs in these folders.")
            return
        }
        val replace = clean || prefs.getBoolean("force", false)
        val sel = library.selecting
        val shownOnly = !sel && library.narrowed
        val base = if (sel) library.selectedTracks(allTracks) else library.visibleTracks(allTracks)
        if (base.isEmpty()) {
            toast("No songs here.")
            return
        }
        val todo = if (replace) base else base.filter { !it.hasLyrics }
        if (todo.isEmpty()) {
            toast(
                (if (sel) "The selected songs already have lyrics." else if (shownOnly) "All songs shown already have lyrics." else "All songs already have lyrics.") +
                    " To replace them, turn on “Download and replace” in Settings.",
            )
            return
        }
        Job.skippedHasLyrics = base.size - todo.size
        Job.skippedTracks = if (replace) emptyList() else base.filter { it.hasLyrics }
        val mode = when {
            clean -> DownloadMode.CLEAN
            replace -> DownloadMode.SMART_REPLACE
            else -> DownloadMode.SMART
        }
        startJob(todo, fix = false, mode = mode)
    }

    private fun startFixCensored() {
        val scanningNow = ScanJob.running || deleting || settling
        if (scanningNow) {
            toast("Wait for the song search to finish.")
            return
        }
        if (Job.running) {
            toast("Wait until the download finishes, or tap Stop.")
            return
        }
        val todo = library.selectedTracks(allTracks).filter { it.ttmlId != null && it.ttmlFacts?.censored == true }
        if (todo.isEmpty()) {
            toast("No selected TTML lyrics have censored words.")
            return
        }
        startJob(todo, fix = true, mode = DownloadMode.SMART)
    }

    private fun startJob(todo: List<Track>, fix: Boolean, mode: DownloadMode = DownloadMode.SMART) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Job.only = todo.map { it.key }.toSet()
        Job.fixing = fix
        Job.mode = mode
        Job.forceReplace = mode == DownloadMode.SMART_REPLACE || mode == DownloadMode.CLEAN
        Job.quiet = false
        if (fix) {
            Job.skippedHasLyrics = 0
            Job.skippedTracks = emptyList()
        }
        Job.roundTracks = todo
        Job.uncensoredTracks.clear()
        Job.uncensoredPairs.clear()
        reportCat = null
        lyricsPickTarget = null
        InfoJob.cancel()
        startForegroundService(Intent(this, DownloadService::class.java))
        Job.running = true
        Job.paused = false
        Net.blocked = false
        Job.finished = false
        Job.done = 0
        Job.total = todo.size
        Job.counts = Counts()
        // Publica running=true antes de limpar a seleção para o dock nunca passar 1 frame invisível
        Job.notifyProgress()
        clearSelection()
    }

    private fun stopDownload() {
        startService(Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_STOP))
        Job.stop = true
        Job.notifyProgress()
    }

    private fun confirmDeleteLyrics() {
        val scanningNow = ScanJob.running || deleting || settling
        if (Job.running) {
            toast("Wait until the download finishes, or tap Stop.")
            return
        }
        if (scanningNow) {
            toast("Wait for the song search to finish.")
            return
        }
        val sel = library.selecting
        val shownOnly = !sel && library.narrowed
        val target = if (sel) library.selectedTracks(allTracks) else library.visibleTracks(allTracks)
        val ttml = target.count { it.ttmlId != null }
        val lrc = target.count { it.lrcId != null }
        if (ttml + lrc == 0) {
            toast(if (sel) "The selected songs have no lyrics." else if (shownOnly) "The songs shown have no lyrics." else "There are no lyrics in these folders.")
            return
        }
        deleteDialog = DeletePrompt(target, sel, shownOnly, ttml, lrc)
    }

    private fun deleteLyrics(list: List<Track>) {
        clearSelection()
        deleting = true
        Thread {
            var deleted = 0
            var failed = 0
            for (t in list) for (id in listOfNotNull(t.ttmlId, t.lrcId)) {
                try {
                    if (DocumentsContract.deleteDocument(contentResolver, DocumentsContract.buildDocumentUriUsingTree(t.tree, id))) deleted++ else failed++
                } catch (_: Exception) {
                    failed++
                }
            }
            runOnUiThread {
                deleting = false
                if (isDestroyed) return@runOnUiThread
                toast("Deleted ${plural(deleted, "lyrics file", "lyrics files")}" + if (failed > 0) ", $failed failed." else ".")
                rescan()
            }
        }.start()
    }

    // ---------------------------------------------------------------- navegação e notas da versão

    private fun openSettings() {
        lyricsPickTarget = null
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun openPreview(t: Track, follow: Boolean = false) {
        val count = (if (t.hasEmbedded) 1 else 0) + (if (t.ttmlId != null) 1 else 0) + (if (t.lrcId != null) 1 else 0)
        if (count > 1) {
            lyricsPickTarget = t to follow
        } else {
            lyricsPickTarget = null
            startActivity(LyricsPreviewActivity.intent(this, t, follow = follow))
        }
    }

    private fun pickFolders() {
        if (Job.running) {
            toast("Wait until it finishes, or tap Stop.")
            return
        }
        lyricsPickTarget = null
        folderPicker.launch(Intent(this, FolderPickerActivity::class.java))
    }

    private fun applyQuickSearch(text: String, collapseChildren: Boolean = false) {
        val target = text.trim()
        if (target.isEmpty()) return
        if (searchFocused) focusManagerRef?.clearFocus()
        listStateGen++
        quickSearchCollapseChildren = collapseChildren
        if (collapseChildren) quickSearchToken++
        query = target
    }

    private fun versionName() = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    @Suppress("DEPRECATION")
    private fun versionCode(): Long = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    } catch (_: Exception) {
        0L
    }

    private fun maybeReleaseNotes() {
        val code = versionCode()
        val upgrade = if (prefs.contains("lastVersion")) prefs.getLong("lastVersion", 0) < code
        else prefs.contains(MusicFolder.KEY) || prefs.contains("welcomed") || prefs.contains("sort")
        if (!upgrade) {
            prefs.edit().putLong("lastVersion", code).apply()
            return
        }
        val version = versionName()
        val notes = ReleaseNotes.of(version)
        if (notes == null) {
            prefs.edit().putLong("lastVersion", code).apply()
            return
        }
        releaseNotesDialog = version to notes
    }

    private fun plural(n: Int, one: String, many: String) = nf.format(n) + " " + if (n == 1) one else many

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------------------------------------------------------------- tela Compose

    @Composable
    private fun Screen() {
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
        val scope = rememberCoroutineScope()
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

        Box(Modifier.fillMaxSize().background(surfaces.screen)) {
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
            )

            PinnedLibraryHeader(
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
                    (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                        .hideSoftInputFromWindow(window.decorView.windowToken, 0)
                    clearSelection()
                }
            }

            var scrollToTopJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
            AnimatedVisibility(
                visible = showScrollToTop && !reportOpen && folders.isNotEmpty() && reportCat == null && lyricsPickTarget == null,
                enter = fadeIn(tween(150)) + scaleIn(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), initialScale = 0.8f),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = scrollTopBottom)
                    .zIndex(2.5f),
            ) {
                Surface(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        scrollToTopJob?.cancel()
                        scrollToTopJob = scope.launch {
                            if (listState.firstVisibleItemIndex > 20) {
                                listState.scrollToItem(14)
                            }
                            listState.scroll {
                                var lastNanos = 0L
                                while (true) {
                                    val info = listState.layoutInfo
                                    val visible = info.visibleItemsInfo
                                    val item0 = visible.firstOrNull { it.index == 0 }
                                    val remaining = if (item0 != null) {
                                        item0.offset.toFloat()
                                    } else {
                                        val avg = if (visible.isNotEmpty()) visible.sumOf { it.size }.toFloat() / visible.size else 180f
                                        -(listState.firstVisibleItemIndex * avg + listState.firstVisibleItemScrollOffset)
                                    }
                                    if (item0 != null && remaining >= -1f) {
                                        if (remaining < 0f) scrollBy(remaining)
                                        break
                                    }
                                    val step = withFrameNanos { now ->
                                        val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(1f / 240f, 0.05f)
                                        lastNanos = now
                                        val decay = (1f - kotlin.math.exp(-10.5 * dt)).toFloat()
                                        val raw = remaining * decay
                                        if (item0 != null) raw.coerceAtMost(-1.5f).coerceAtLeast(remaining) else raw.coerceAtMost(-4f)
                                    }
                                    val consumed = scrollBy(step)
                                    if (kotlin.math.abs(consumed) < 0.1f) break
                                }
                            }
                        }
                    },
                    shape = CircleShape,
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(44.dp).semantics { contentDescription = "Scroll to top" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_arrow_up), contentDescription = null, modifier = Modifier.size(22.dp))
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
                else allTracks.count { it.key in selectedKeys && it.ttmlId != null && it.ttmlFacts?.censored == true }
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
                showClean = cleanDownload,
                onStartDownload = { startDownload(clean = false) },
                onStartCleanDownload = { startDownload(clean = true) },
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
                    startActivity(LyricsPreviewActivity.intent(this@MainActivity, track, follow = follow, lyricsId = id, lyricsName = name))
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
                            "You can change this anytime in Settings › Music folders.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            askGroupingDialog = false
                            val then = afterGroupingThen ?: { rescan() }
                            if (TagIndex.granted(this@MainActivity)) {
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
                        if (d.selecting) "Delete ${plural(d.ttmlCount + d.lrcCount, "lyric", "lyrics")}?"
                        else if (d.shownOnly) "Delete the lyrics shown?"
                        else "Delete all lyrics?",
                    )
                },
                text = {
                    Text(
                        "This deletes ${plural(d.ttmlCount, "TTML file", "TTML files")} and ${plural(d.lrcCount, "LRC file", "LRC files")} " +
                            (if (d.selecting) "of the selected lyrics. " else if (d.shownOnly) "of the ${plural(d.targets.size, "song", "songs")} shown. " else "from your music folders. ") +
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

    companion object {
        /** Grupos do topo da lista cujas capas o fim do scan espera (mais que os que cabem na tela). */
        private const val LEAD_ROWS = 16
    }
}
