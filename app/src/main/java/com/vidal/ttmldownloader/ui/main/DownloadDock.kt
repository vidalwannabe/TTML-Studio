package com.vidal.ttmldownloader.ui.main

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.ui.Tone
import com.vidal.ttmldownloader.ui.Ui

internal enum class Panel { NONE, PROGRESS, REPORT, FIX }

/** Cartão flutuante preso embaixo da tela: progresso do download, botões Download, lixeira e pausa, e as animações dele. Usa o estado da [MainActivity]. */
internal class DownloadDock(private val a: MainActivity) {

    /** O que o [panel] mostra agora. */
    var panelMode = Panel.NONE

    /**
     * Lixeira fora do download; pausar/continuar durante ele, nas cores das pills (laranja e verde).
     *
     * A troca da lixeira com a pausa tinha a própria animação na fileira dos botões. No começo e no
     * fim do download (ou do Fix), o cartão inteiro também anima ([animateDock]) no mesmo quadro:
     * as duas animações mexiam nos mesmos botões e uma deixava a outra pela metade (botão
     * Download cortado em "Dow", a pausa no lugar da lixeira, as pills por cima dos botões).
     * Agora, com o cartão animando, a troca entra na animação dele.
     */
    fun updateDockButtons(): Unit = with(a) {
        // Fora do download: split button (Download + seta), seleção e lixeira. Durante ele: Stop e
        // Pause/Resume, com texto. As trocas entram na animação do cartão quando ele anima
        val swap = (deleteButton.visibility == View.VISIBLE) == running
        if (swap && buttonsRow.isLaidOut && !dockAnimating) android.transition.TransitionManager.beginDelayedTransition(buttonsRow,
            android.transition.AutoTransition().setDuration(300).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(300))
                .setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER))
        val idle = if (running) View.GONE else View.VISIBLE
        deleteButton.visibility = idle
        selectButton.visibility = idle
        menuButton.visibility = idle
        // Parando: só o botão de "Stopping…"
        pauseButton.visibility = if (running && !stop) View.VISIBLE else View.GONE
        // O botão de download tem os cantos de dentro pequenos quando há um parceiro ao lado
        val partner = menuButton.visibility == View.VISIBLE || pauseButton.visibility == View.VISIBLE
        val r = if (partner) ui.segmentRadiiH(0, 2) else ui.segmentRadiiH(0, 1)
        if (!(download.getTag(R.id.shape_radii) as? FloatArray).contentEquals(r)) {
            ui.shape(download, r)
            (download.getTag(R.id.tone_now) as? Tone)?.let { t -> download.background = ui.touchableShape(t.container, r, t.content) }
        }
        val paused = Job.paused
        val tone = if (paused) Tone(p.successContainer, p.success) else Tone(p.warningContainer, p.warning)
        val wasPaused = pauseButton.contentDescription == "Resume"
        ui.setTone(pauseButton, tone, if (paused) "Resume" else "Pause", if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        pauseButton.contentDescription = if (paused) "Resume" else "Pause"
        if (paused != wasPaused && !swap) ui.pulse(pauseButton)
        progressBar.waving = !paused
    }

    /** Ícone de seleção: cheio na cor principal com músicas selecionadas (tocar de novo limpa). */
    fun updateSelectButton(): Unit = with(a) {
        val on = adapter.selecting
        val tone = if (on) Tone(p.primary, p.onPrimary) else Tone(0x00000000, p.onPrimaryContainer)
        ui.toneTo(selectButton, tone, 50) { fg -> selectButton.drawable?.setTint(fg) }
        selectButton.contentDescription = if (on) "Clear selection" else "Select all songs shown"
    }

    /**
     * Menu da seta do split button: baixar todas as músicas (sem filtro nem seleção), baixar só a
     * seleção e corrigir palavras censuradas. Abre acima da toolbar, e a seta gira enquanto ele
     * está aberto.
     */
    fun showDownloadMenu(anchor: ImageView): Unit = with(a) {
        if (running) return
        val w = ui.dp(280)
        val box = ui.vertical().apply { setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8)) }
        val popup = android.widget.PopupWindow(box, w, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ui.rounded(p.surface, Ui.BIG))
            elevation = ui.dp(10).toFloat()
        }
        val n = adapter.selected.size
        val items = listOf(
            Triple(R.drawable.ic_download, "Download all", "Every song, without the filter, search or selection") to { startDownload(all = true) },
            Triple(R.drawable.ic_check, "Download the selection", if (n > 0) plural(n, "song selected", "songs selected") else "Select songs first") to { if (n > 0) startDownload() },
            Triple(R.drawable.ic_lyrics, "Fix censored words", "TTML lyrics only, from the songs shown") to { report.confirmFix() },
        )
        val rows = ArrayList<View>()
        for ((look, action) in items) {
            val (icon, title, sub) = look
            val enabled = !(title == "Download the selection" && n == 0)
            val row = ui.horizontal().apply {
                isClickable = enabled
                isEnabled = enabled
                setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
                addView(ui.icon(icon, if (enabled) p.onSurface else ui.alpha(p.onSurface, 0.38f), 22))
                addView(ui.hgap(14))
                addView(ui.vertical().apply {
                    addView(ui.text(title, 15f, if (enabled) p.onSurface else ui.alpha(p.onSurface, 0.38f), ui.medium))
                    addView(ui.text(sub, 12.5f, if (enabled) p.onSurfaceVariant else ui.alpha(p.onSurfaceVariant, 0.38f)))
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                contentDescription = "$title, $sub"
                setOnClickListener { popup.dismiss(); action() }
            }
            rows += row
            box.addView(row, ui.lp().apply { if (rows.size > 1) topMargin = ui.dp(Ui.GROUP_GAP) })
        }
        // Itens do menu como um grupo (cantos grandes nas pontas)
        ui.segment(rows, 18, 4) { p.surfaceVariant }
        // Seta virada enquanto o menu está aberto
        anchor.animate().rotation(180f).setDuration(300).setInterpolator(com.vidal.ttmldownloader.ui.Motion.bouncy(300)).start()
        popup.setOnDismissListener { anchor.animate().rotation(0f).setDuration(300).setInterpolator(com.vidal.ttmldownloader.ui.Motion.bouncy(300)).start() }
        box.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        popup.showAsDropDown(anchor, anchor.width - w, -(anchor.height + box.measuredHeight + ui.dp(12)))
    }

    fun setDownloadButton(): Unit = with(a) {
        when {
            running && stop -> ui.setTone(download, Tone(p.surfaceVariant, p.onSurfaceVariant), "Stopping after this song…", R.drawable.ic_hourglass)
            running -> ui.setTone(download, Tone(p.errorContainer, p.error), "Stop", R.drawable.ic_stop)
            adapter.selecting -> ui.setTone(download, Tone(p.primary, p.onPrimary), "Download " + plural(adapter.selected.size, "lyric", "lyrics"), R.drawable.ic_download)
            else -> ui.setTone(download, Tone(p.primary, p.onPrimary), "Download lyrics", R.drawable.ic_download)
        }
    }

    /**
     * Cartão flutuante preso embaixo da tela: em cima, um espaço que muda conforme a situação
     * ([renderDock]); embaixo, os botões Download e apagar. [animateDock] anima o cartão mudando de
     * tamanho e o conteúdo entrando e saindo.
     */
    fun buildDock(): Unit = with(a) {
        // Progresso: porcentagem grande (números "emphasized"), o que está fazendo e a barra ondulada
        progressTitle = ui.text("", 15.5f, p.onPrimaryContainer, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        progressPercent = ui.text("", 36f, p.onPrimaryContainer, ui.numbers).apply { fontFeatureSettings = "tnum"; includeFontPadding = false }
        progressBar = com.vidal.ttmldownloader.ui.WavyProgress(this).apply { setColors(p.primary, ui.alpha(p.onPrimaryContainer, 0.2f)) }
        progressDetail = ui.text("", 13f, ui.alpha(p.onPrimaryContainer, 0.8f)).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        progressView = ui.vertical().apply {
            addView(ui.horizontal().apply {
                addView(progressPercent)
                addView(ui.hgap(14))
                addView(ui.vertical().apply {
                    addView(progressTitle)
                    addView(progressDetail)
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(progressBar, ui.lp(h = ui.dp(12)).apply { topMargin = ui.dp(12) })
        }
        panel = ui.vertical().apply {
            setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(12))
            visibility = View.GONE
        }
        // Toolbar flutuante no primary container (no relatório e no Fix, no tom dos cartões)
        dockBg = ui.rounded(p.primaryContainer, 32)
        dock = ui.vertical().apply {
            background = dockBg
            // Sombra um pouco maior, para o cartão se destacar da página nos dois temas
            elevation = ui.dp(12).toFloat()
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            // A lista de uma categoria do relatório vai até a borda de baixo, cortada pelos cantos
            clipToOutline = true
            addView(panel)
            buttonsRow = ui.horizontal()
            // Split button: Download (ou Stop) unido à seta (ou ao Pause), 2 dp entre eles
            val split = ui.horizontal().apply {
                addView(download, ui.lp(0, ui.dp(56), 1f))
                addView(menuButton, LinearLayout.LayoutParams(ui.dp(48), ui.dp(56)).apply { leftMargin = ui.dp(2) })
                addView(pauseButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(56)).apply { leftMargin = ui.dp(2) })
            }
            ui.shape(menuButton, ui.segmentRadiiH(1, 2))
            menuButton.background = ui.touchableShape(p.primary, ui.segmentRadiiH(1, 2), p.onPrimary)
            ui.shape(pauseButton, ui.segmentRadiiH(1, 2))
            for (v in listOf(download, menuButton, pauseButton, selectButton, deleteButton)) ui.squish(v)
            addView(buttonsRow.apply {
                addView(split, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.hgap(6))
                addView(selectButton)
                addView(ui.hgap(4))
                addView(deleteButton)
            })
        }
        updateSelectButton()
        fabBox = ui.vertical().apply {
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            clipToPadding = false
            addView(dock)
            // A lista ganha espaço embaixo do tamanho do cartão, para ele não cobrir a última música
            addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if (bottom - top != oldBottom - oldTop) {
                    val h = v.height + ui.dp(4)
                    list.post { list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, h) }
                }
            }
        }
    }

    /** O que o espaço de cima do cartão flutuante mostra agora. */
    fun dockMode(): Panel = with(a) {
        val idle = !scanning && folders.isNotEmpty()
        return when {
            running -> Panel.PROGRESS
            Job.finished -> Panel.REPORT
            adapter.filter.key == Filter.CENSORED.key && idle -> Panel.FIX
            else -> Panel.NONE
        }
    }

    /** Atualiza o cartão flutuante: progresso, relatório da rodada ou o botão "Fix censored words". */
    fun renderDock(force: Boolean = false): Unit = with(a) {
        if (!panelReady) return
        val mode = dockMode()
        if (mode != panelMode || force) animateDock()
        if (mode != Panel.REPORT) report.reportCat = null
        buttonsRow.visibility = if (report.reportCat != null) View.GONE else View.VISIBLE
        report.applyReportOpen()
        if (mode != panelMode || force) {
            panelMode = mode
            panel.removeAllViews()
            when (mode) {
                Panel.PROGRESS -> { (progressView.parent as? ViewGroup)?.removeView(progressView); panel.addView(progressView) }
                Panel.REPORT -> panel.addView(report.reportView())
                Panel.FIX -> panel.addView(report.fixView())
                Panel.NONE -> {}
            }
            panel.visibility = if (mode == Panel.NONE) View.GONE else View.VISIBLE
        }
        if (mode == Panel.PROGRESS) updateProgress()
        paintDock(if (mode == Panel.REPORT || mode == Panel.FIX) p.surfaceLow else p.primaryContainer)
    }

    /** Fundo do cartão flutuante; a troca de cor anima com a curva de efeito. */
    lateinit var dockBg: android.graphics.drawable.GradientDrawable
    private var dockColor = 0
    private var dockColorAnim: android.animation.ValueAnimator? = null

    private fun paintDock(color: Int): Unit = with(a) {
        if (color == dockColor) return
        val from = if (dockColor == 0) color else dockColor
        dockColor = color
        dockColorAnim?.cancel()
        if (!dock.isLaidOut || from == color) { dockBg.setColor(color); return }
        dockColorAnim = android.animation.ValueAnimator.ofArgb(from, color).apply {
            duration = 300; interpolator = com.vidal.ttmldownloader.ui.Motion.effects(300)
            addUpdateListener { dockBg.setColor(it.animatedValue as Int) }
            start()
        }
    }

    /**
     * Começa uma animação com mola (400 ms) para a próxima mudança do cartão flutuante: ele cresce ou
     * encolhe e o que entra ou sai aparece ou some em fade. A lista de músicas da tela fica de fora.
     */

    /** O cartão começou uma animação neste quadro ([animateDock]); a troca dos botões entra nela. */
    var dockAnimating = false

    fun animateDock(): Unit = with(a) {
        if (!rootReady || !root.isLaidOut) return
        // Uma animação do cartão ou dos botões ainda rodando termina antes (senão as duas brigam)
        android.transition.TransitionManager.endTransitions(buttonsRow)
        android.transition.TransitionManager.endTransitions(root)
        dockAnimating = true
        root.post { dockAnimating = false }
        val t = android.transition.TransitionSet().apply {
            ordering = android.transition.TransitionSet.ORDERING_TOGETHER
            addTransition(android.transition.ChangeBounds())
            addTransition(android.transition.Fade())
            // Mola do M3 Expressive (passa um pouco do ponto e assenta)
            duration = 400
            interpolator = com.vidal.ttmldownloader.ui.Motion.spatial(400)
            excludeTarget(list, true)
            excludeChildren(list, true)
            // No fim (ou interrompida), refaz o layout do cartão: o ChangeBounds deixa os tamanhos
            // do meio da animação nos botões até o próximo layout (o "Dow" do botão cortado)
            addListener(object : android.transition.Transition.TransitionListener {
                override fun onTransitionEnd(tr: android.transition.Transition) { dock.requestLayout() }
                override fun onTransitionCancel(tr: android.transition.Transition) { dock.requestLayout() }
                override fun onTransitionStart(tr: android.transition.Transition) {}
                override fun onTransitionPause(tr: android.transition.Transition) {}
                override fun onTransitionResume(tr: android.transition.Transition) {}
            })
        }
        android.transition.TransitionManager.beginDelayedTransition(root, t)
    }

    /** Progresso do download (ou do Fix) em andamento ([Job]). */
    fun updateProgress(): Unit = with(a) {
        val done = Job.done; val total = Job.total; val current = Job.current
        progressBar.setProgress(if (total == 0) 0f else done / total.toFloat(), animate = true)
        progressBar.waving = !Job.paused
        progressPercent.text = if (total == 0) "" else "${done * 100 / total}%"
        progressTitle.text = when {
            stop -> "Stopping after this song…"
            Job.paused -> "Paused"
            Job.fixing -> "Fixing censored words…"
            else -> "Downloading lyrics…"
        }
        progressDetail.text = "${nf.format(done)} of ${nf.format(total)}" + (current?.let { "  ·  ${it.title}" } ?: "")
    }
}
