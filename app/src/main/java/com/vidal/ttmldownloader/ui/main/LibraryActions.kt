package com.vidal.ttmldownloader.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.size
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.DownloadService
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.model.Library
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.preferences.downloadPreferences
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.scan.Scanner
import com.vidal.ttmldownloader.scan.TagIndex
import com.vidal.ttmldownloader.storage.removeLyricsFile
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.picker.FolderPickerActivity
import com.vidal.ttmldownloader.ui.preview.LyricsPreviewActivity
import com.vidal.ttmldownloader.ui.settings.SettingsActivity
import com.vidal.ttmldownloader.ui.theme.appVersionName
import com.vidal.ttmldownloader.ui.theme.plural
import com.vidal.ttmldownloader.ui.theme.toast
import com.vidal.ttmldownloader.update.ReleaseNotes

// ---------------------------------------------------------------- biblioteca e filtros

private fun MainActivity.pruneSelection(tracks: List<Track>) {
    if (library.selected.isEmpty()) return
    val liveKeys = tracks.mapTo(HashSet(tracks.size)) { it.key }
    if (library.selected.retainAll(liveKeys)) selectedKeys = library.selected.toSet()
}

internal fun MainActivity.reloadFolders() {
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

internal fun MainActivity.syncTracksFromJob() {
    val snapshot = Job.tracksSnapshot()
    allTracks = snapshot
    pruneSelection(snapshot)
    rebuildList()
    listResetTick++
    recountChips()
}

internal fun MainActivity.rebuildList() {
    tree = library.buildTree(allTracks)
    searching = library.query.isNotEmpty()
    renderTick++
}

internal fun MainActivity.recountChips() {
    filterCounts = library.counts(allTracks, filterList)
}

internal fun MainActivity.scheduleChipRecount() {
    if (chipsPending) return
    chipsPending = true
    handler.postDelayed({
        chipsPending = false
        if (!isDestroyed) recountChips()
    }, 300)
}

internal fun MainActivity.openFromCache() {
    if (folders.isEmpty()) return
    ScanJob.request(this, cacheOnly = true)
}

internal fun MainActivity.rescan(full: Boolean = false) {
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

internal fun MainActivity.onScanDone(r: Scanner.Result, full: Boolean) {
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
                val lead = library.leadTracks(snapshot, MainActivity.LEAD_ROWS)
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

private fun MainActivity.finishSettle(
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
    } else if (!Job.running && InfoJob.reader == null) {
        handler.postDelayed({ if (!isDestroyed && !Job.running && !ScanJob.running && InfoJob.reader == null) InfoJob.request(this) }, 350L)
    }
}

internal fun MainActivity.loadTags(refresh: Boolean, done: () -> Unit = {}) {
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

internal fun MainActivity.askGroupingThen(then: () -> Unit) {
    if (prefs.getBoolean("groupAsked", false) || folders.isEmpty()) {
        then()
        return
    }
    prefs.edit().putBoolean("pendingGrouping", true).apply()
    afterGroupingThen = then
    askGroupingDialog = true
}

internal fun MainActivity.applyGrouping(tags: Boolean, then: () -> Unit) {
    awaitingTagsPerm = false
    listStateGen++
    prefs.edit().putBoolean("byTags", tags).putBoolean("groupAsked", true).remove("pendingGrouping").apply()
    library.updateByTags(tags)
    byTags = tags
    rebuildList()
    listResetTick++
    then()
}

internal fun MainActivity.toggleGroupOpen(key: String) {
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

internal fun MainActivity.clearSelection() {
    if (library.clearSelection()) selectedKeys = emptySet()
}

internal fun MainActivity.toggleSongSelection(t: Track) {
    if (Job.running) return
    lyricsPickTarget = null
    library.toggleSong(t)
    selectedKeys = library.selected.toSet()
}

internal fun MainActivity.toggleGroupSelection(groupTracks: List<Track>) {
    if (Job.running) return
    lyricsPickTarget = null
    library.toggleGroup(groupTracks)
    selectedKeys = library.selected.toSet()
}

internal fun MainActivity.selectAllVisible() {
    lyricsPickTarget = null
    library.selectAllVisible(allTracks)
    selectedKeys = library.selected.toSet()
}

internal fun MainActivity.invertSelection() {
    if (Job.running) return
    library.invertSelection(allTracks)
    selectedKeys = library.selected.toSet()
}

internal fun MainActivity.toggleFilter(f: Filter) {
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


internal fun MainActivity.startDownload(copy: Boolean = false) {
    val options = prefs.downloadPreferences()
    if (options.sourcesOff) { sourcesOffDialog = true; return }
    if (ScanJob.running || deleting || settling || Job.running) {
        toast("Wait for the current operation to finish.")
        return
    }
    val songs = if (library.selecting) library.selectedTracks(allTracks) else library.visibleTracks(allTracks)
    if (songs.isEmpty()) { toast("No songs here."); return }
    if (copy && !canCopy(options.copyContent, songs.size)) return
    destinationPicker.choose(DownloadRequest(songs, options, if (copy) Destination.Clipboard else Destination.Album))
}

internal fun MainActivity.startFixCensored() {
    val scanningNow = ScanJob.running || deleting || settling
    if (scanningNow) {
        toast("Wait for the song search to finish.")
        return
    }
    if (Job.running) {
        toast("Wait until the download finishes, or tap Stop.")
        return
    }
    val todo = library.selectedTracks(allTracks).filter { it.fileCensored }
    if (todo.isEmpty()) {
        toast("No selected lyrics have censored words.")
        return
    }
    startJob(DownloadPlan(DownloadRequest(todo, prefs.downloadPreferences()), fixing = true))
}

internal fun MainActivity.startJob(plan: DownloadPlan) {
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
        notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    reportCat = null
    lyricsPickTarget = null
    Job.start(this, plan, preview = false)
    clearSelection()
}

internal fun MainActivity.stopDownload() {
    startService(Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_STOP))
    Job.stop = true
    Job.notifyProgress()
}

internal fun MainActivity.confirmDeleteLyrics() {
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
    deleteDialog = MainActivity.DeletePrompt(target, sel, shownOnly, ttml, lrc)
}

internal fun MainActivity.deleteLyrics(list: List<Track>) {
    clearSelection()
    deleting = true
    Thread {
        var deleted = 0
        var failed = 0
        for (t in list) for (id in listOfNotNull(t.ttmlId, t.lrcId)) {
            try {
                if (contentResolver.removeLyricsFile(DocumentsContract.buildDocumentUriUsingTree(t.tree, id))) deleted++ else failed++
            } catch (_: Exception) {
                failed++
            }
        }
        runOnUiThread {
            deleting = false
            if (isDestroyed) return@runOnUiThread
            toast("Deleted ${nf.plural(deleted, "lyrics file", "lyrics files")}" + if (failed > 0) ", $failed failed." else ".")
            rescan()
        }
    }.start()
}

// ---------------------------------------------------------------- navegação e notas da versão

internal fun MainActivity.openSettings() {
    lyricsPickTarget = null
    startActivity(Intent(this, SettingsActivity::class.java))
}

internal fun MainActivity.openPreview(t: Track, follow: Boolean = false) {
    val count = (if (t.hasEmbedded) 1 else 0) + (if (t.ttmlId != null) 1 else 0) + (if (t.lrcId != null) 1 else 0)
    if (count > 1) {
        lyricsPickTarget = t to follow
    } else {
        lyricsPickTarget = null
        startActivity(LyricsPreviewActivity.intent(this, t, follow = follow))
    }
}

internal fun MainActivity.pickFolders() {
    if (Job.running) {
        toast("Wait until it finishes, or tap Stop.")
        return
    }
    lyricsPickTarget = null
    folderPicker.launch(Intent(this, FolderPickerActivity::class.java))
}

internal fun MainActivity.applyQuickSearch(text: String, collapseChildren: Boolean = false) {
    val target = text.trim()
    if (target.isEmpty()) return
    if (searchFocused) focusManagerRef?.clearFocus()
    listStateGen++
    quickSearchCollapseChildren = collapseChildren
    if (collapseChildren) quickSearchToken++
    query = target
}

@Suppress("DEPRECATION")
internal fun MainActivity.versionCode(): Long = try {
    val info = packageManager.getPackageInfo(packageName, 0)
    if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
} catch (_: Exception) {
    0L
}

internal fun MainActivity.maybeReleaseNotes() {
    val code = versionCode()
    val upgrade = if (prefs.contains("lastVersion")) prefs.getLong("lastVersion", 0) < code
    else prefs.contains(MusicFolder.KEY) || prefs.contains("welcomed") || prefs.contains("sort")
    if (!upgrade) {
        prefs.edit().putLong("lastVersion", code).apply()
        return
    }
    val version = appVersionName()
    val notes = ReleaseNotes.of(version)
    if (notes == null) {
        prefs.edit().putLong("lastVersion", code).apply()
        return
    }
    releaseNotesDialog = version to notes
}
