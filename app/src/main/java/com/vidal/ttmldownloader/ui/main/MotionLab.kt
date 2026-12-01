package com.vidal.ttmldownloader.ui.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack

/**
 * Laboratório de movimento: põe a tela inicial em cada estado que anima, sem tocar na tela, para
 * gravar e conferir as animações quadro a quadro (tools/motion-check/run.sh). Só o adb aciona: o
 * receptor exige a permissão DUMP, que nenhum app comum tem.
 *
 *   adb shell am broadcast -a <pacote>.MOTION_LAB --es do <cena> [--es arg <valor>]
 *
 * Cenas: np_show, np_next, np_lyrics, np_download, np_hide (cartão Now playing com música de
 * exemplo); progress, report, report_cat <nome>, idle, dl_start, dl_finish (cartão do download, sem baixar nada);
 * select <n>, clear (seleção); chip <chave>; sort; sort_menu, sort_toggle, sort_close (menu de
 * ordenação); expand <n> (abre ou fecha o grupo n da tela);
 * scroll <dp>, top (rolagem); reset (volta tudo ao normal).
 */
internal object MotionLab {
    /** Com o nome do pacote: o app da branch, instalado ao lado, não recebe as cenas do outro. */
    fun action(c: Context) = "${c.packageName}.MOTION_LAB"

    fun receiver(a: MainActivity) = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { run(a, i.getStringExtra("do") ?: return, i.getStringExtra("arg")) }
    }

    private fun demoTrack(title: String) = NowPlayingTrack(title, "Example Artist", "Example Album", 215_000L, "lab", "Example Player", null, null, null, null)

    fun run(a: MainActivity, cmd: String, arg: String?): Unit = with(a) {
        when (cmd) {
            "np_show" -> { npCard.demoMatch = null; npCard.demo = demoTrack("Example Song"); npCard.render() }
            "np_next" -> { npCard.demo = demoTrack("Another Example Song"); npCard.render() }
            "np_lyrics" -> { npCard.demoMatch = tracks.firstOrNull { it.hasLyrics }; npCard.demo = demoTrack("Song With Lyrics"); npCard.render() }
            "np_download" -> { npCard.demoMatch = tracks.firstOrNull { !it.hasLyrics }; npCard.demo = demoTrack("Song Without Lyrics"); npCard.render() }
            "np_hide" -> { npCard.demo = null; npCard.demoMatch = null; npCard.render() }
            "progress" -> dock(a, true, Panel.PROGRESS)
            // Começo e fim do download na ordem real ([MainActivity.startJob] e [MainActivity.onProgress])
            "dl_start" -> {
                dockCard.hold = true
                adapter.clearSelection()
                labRunning = true; dockCard.labPanel = Panel.PROGRESS
                dock.post { dockCard.hold = false; dockCard.renderDock(); dockCard.setDownloadButton(); dockCard.updateDockButtons() }
            }
            "dl_finish" -> {
                labRunning = false; dockCard.labPanel = Panel.REPORT
                dockCard.renderDock(force = true); dockCard.setDownloadButton(); dockCard.updateDockButtons()
            }
            "report" -> dock(a, false, Panel.REPORT)
            "idle" -> dock(a, null, null)
            "report_cat" -> report.showReportCat(arg?.takeIf { it.isNotEmpty() && it != "none" })
            "select" -> adapter.labToggleSong(arg?.toIntOrNull() ?: 0)
            "clear" -> adapter.clearSelection()
            "chip" -> arg?.let { chipBar.labClick(it) }
            "sort" -> { adapter.setSort(adapter.sort, !adapter.ascending); header.saveSort() }
            "sort_menu" -> header.showSortMenu(sortButton)
            // Toca no lado não escolhido do crescente/decrescente do menu aberto
            "sort_toggle" -> header.labSortOptions?.getChildAt(if (adapter.ascending) 1 else 0)?.performClick()
            "sort_close" -> { header.labSortPopup?.dismiss(); header.labSortPopup = null; header.labSortOptions = null }
            "expand" -> {
                val n = arg?.toIntOrNull() ?: 0
                (0 until list.childCount).map { list.getChildAt(it) }
                    .filter { (it.getTag(com.vidal.ttmldownloader.R.id.anim_row) as? String)?.startsWith("g:") == true }
                    .getOrNull(n)?.let { (it as? android.view.ViewGroup)?.getChildAt(0)?.performClick() }
            }
            "scroll" -> list.smoothScrollBy(ui.dp(arg?.toIntOrNull() ?: 400), 400)
            "top" -> list.smoothScrollToPosition(0)
            "reset" -> reset(a)
            else -> {}
        }
    }

    private fun dock(a: MainActivity, running: Boolean?, panel: Panel?): Unit = with(a) {
        labRunning = running
        dockCard.labPanel = panel
        dockCard.updateDockButtons(); dockCard.setDownloadButton(); dockCard.renderDock()
    }

    fun reset(a: MainActivity): Unit = with(a) {
        npCard.demo = null; npCard.demoMatch = null
        labRunning = null; dockCard.labPanel = null
        npCard.render()
        dockCard.updateDockButtons(); dockCard.setDownloadButton(); dockCard.renderDock()
    }
}
