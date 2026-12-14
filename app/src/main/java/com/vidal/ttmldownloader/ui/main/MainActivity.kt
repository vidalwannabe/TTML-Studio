package com.vidal.ttmldownloader.ui.main

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.preferences.downloadPreferences
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.scan.TagIndex
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.UpdateDialog
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.prepareWindow
import com.vidal.ttmldownloader.ui.theme.toast
import com.vidal.ttmldownloader.update.Updater
import com.vidal.ttmldownloader.util.CrashLog
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela inicial em Compose com os componentes do Material 3 Expressive: cabeçalho retrátil com
 * menu e Settings, busca, chips combináveis, lista agrupada com seleção e
 * capas quadradas arredondadas, cartão Now playing, barra flutuante de download e relatório por
 * categoria.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MainActivity : ComponentActivity() {

    internal val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    internal val nf: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)
    internal val handler = Handler(Looper.getMainLooper())
    private val deadZone = NavDeadZone(this)
    internal lateinit var covers: CoverLoader
    internal val library = Library()

    // Estado da tela observado pelo Compose
    private var appearance by mutableStateOf(Appearance("system", dynamic = false, black = false))
    internal var folders by mutableStateOf<List<MusicFolder>>(emptyList())
    internal var allTracks by mutableStateOf<List<Track>>(emptyList())
    internal var tree by mutableStateOf<List<Library.GroupNode>>(emptyList())
    internal var selectedKeys by mutableStateOf<Set<String>>(emptySet())
    internal var query by mutableStateOf("")
    internal var quickSearchCollapseChildren by mutableStateOf(false)
    internal var quickSearchToken by mutableLongStateOf(0L)
    internal var searching by mutableStateOf(false)
    internal var currentSort by mutableStateOf(Sort.ALBUM)
    internal var sortAsc by mutableStateOf(true)
    internal var byTags by mutableStateOf(false)
    internal var autoScroll by mutableStateOf(true)
    internal var copyContent by mutableStateOf(false)
    internal var activeFilter by mutableStateOf(Filter.ALL)
    internal var multiFilters by mutableStateOf<List<Filter>>(emptyList())
    internal var filterList by mutableStateOf(Filter.FIXED)
    internal var filterCounts by mutableStateOf(IntArray(Filter.FIXED.size))
    internal var reportCat by mutableStateOf<String?>(null)
    internal var lyricsPickTarget by mutableStateOf<Pair<Track, Boolean>?>(null)

    internal var deleting by mutableStateOf(false)
    internal var settling by mutableStateOf(false)
    internal var settleToken: Any? = null
    internal var fadeCountsTrigger by mutableIntStateOf(0)
    internal var renderTick by mutableLongStateOf(0L)
    internal var listResetTick by mutableLongStateOf(0L)
    internal var listStateGen = 0L
    internal var handledScanDoneId = 0L
    internal var lastInfoRender = 0L
    internal var chipsPending = false

    // Controle da lista no topo ao voltar e fechamento do teclado ao tocar fora da busca
    private var leftAtTop = false
    internal var pinTopUntil = 0L
    internal var pinTopRequest by mutableIntStateOf(0)
    internal var listStateRef: LazyListState? = null
    internal var scrollUpRef: (() -> Unit)? = null
    private var npStarted by mutableStateOf(false)
    internal var npEnabled by mutableStateOf(false)
    internal var focusManagerRef: FocusManager? = null
    internal var searchBounds = Rect.Zero
    internal var searchFocused = false

    // Diálogos
    internal var releaseNotesDialog by mutableStateOf<Pair<String, List<String>>?>(null)
    internal var askGroupingDialog by mutableStateOf(false)
    internal var awaitingTagsPerm = false
    internal var afterGroupingThen: (() -> Unit)? = null
    internal var deleteDialog by mutableStateOf<DeletePrompt?>(null)
    internal var sourcesOffDialog by mutableStateOf(false)
    /** Aviso de que as músicas do download já têm letra ("Download and replace" desligado): null = fechado; true = uma música. */
    internal var hasLyricsDialog by mutableStateOf<Boolean?>(null)

    internal class DeletePrompt(
        val targets: List<Track>,
        val selecting: Boolean,
        val shownOnly: Boolean,
        val ttmlCount: Int,
        val lrcCount: Int,
    )

    internal val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) {
            Job.needsRescan = false
            reloadFolders()
            askGroupingThen { rescan() }
        }
    }

    internal val tagsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        awaitingTagsPerm = false
        val then = afterGroupingThen ?: { rescan() }
        afterGroupingThen = null
        if (!ok) toast("Without access to your music, songs are grouped by folders.")
        applyGrouping(ok, then)
    }

    internal val notificationsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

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
        copyContent = prefs.downloadPreferences().copyContent

        handledScanDoneId = ScanJob.state.value.done?.id ?: 0L
        if (!Job.running) {
            if (Job.tracks.isEmpty()) {
                if (initialTags && folders.isNotEmpty()) TagIndex.prefetch(this)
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
        copyContent = prefs.downloadPreferences().copyContent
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

    internal val destinationPicker = DownloadDestinationPicker(this) { plan, _ ->
        when {
            Job.running || ScanJob.running || deleting || settling -> toast("Wait for the current operation to finish.")
            plan.todo.isEmpty() -> hasLyricsDialog = plan.request.tracks.size == 1
            else -> startJob(plan)
        }
    }

    companion object {
        /** Grupos do topo da lista cujas capas o fim do scan espera (mais que os que cabem na tela). */
        internal const val LEAD_ROWS = 16
    }
}
