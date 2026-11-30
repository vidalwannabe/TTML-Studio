package com.vidal.ttmldownloader.ui.main

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
     * A troca anima só dentro da fileira dos botões; o resto do cartão (conteúdo de cima, altura)
     * anima por conta própria ([Ui.swapIn], [Ui.expand]). Antes, uma transição na tela inteira
     * brigava com a da fileira e deixava botões cortados e conteúdo flutuando.
     */
    fun updateDockButtons(): Unit = with(a) {
        if (hold || deferWhileCollapsing()) return
        // Fora do download: Download, seleção e lixeira. Durante ele: Stop e
        // Pause/Resume, com texto. As trocas entram na animação do cartão quando ele anima
        val swap = (deleteButton.visibility == View.VISIBLE) == running
        // Troca dos botões (Download ⇄ Stop + Pause, a lixeira saindo ou voltando), só dentro da
        // fileira: os que ficam deslizam e mudam de largura, os que entram ou saem fazem fade (300 ms,
        // mola). Quando o botão de download cresce (volta a "Download lyrics"), ele já fica do
        // tamanho final e é revelado por um recorte que cresce: o texto nunca aparece cortado ("Do…").
        // Com o relatório na tela (fileira escondida), troca sem animar
        // A transição roda em [buttonsInner], que não muda de lugar quando o cartão cresce: com a
        // fileira como raiz, o ChangeBounds animava a própria fileira e travava o layout do cartão
        // inteiro (suppressLayout) por 300 ms, e o progresso entrava de uma vez no fim
        if (swap && buttonsRow.isLaidOut && buttonsRow.visibility == View.VISIBLE && buttonsRow.getTag(R.id.fade_target) != false) {
            android.transition.TransitionManager.endTransitions(buttonsInner)
            android.transition.TransitionManager.beginDelayedTransition(buttonsInner, android.transition.TransitionSet().apply {
                ordering = android.transition.TransitionSet.ORDERING_TOGETHER
                addTransition(android.transition.Fade(android.transition.Fade.OUT).setDuration(120))
                addTransition(android.transition.ChangeBounds().apply { resizeClip = !running }.setDuration(300).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(300)))
                addTransition(android.transition.Fade(android.transition.Fade.IN).setStartDelay(100).setDuration(200))
            })
        }
        val idle = if (running) View.GONE else View.VISIBLE
        deleteButton.visibility = idle
        // Parando: só o botão de "Stopping…"
        pauseButton.visibility = if (running && !stop) View.VISIBLE else View.GONE
        // O botão de download tem os cantos de dentro pequenos quando há um parceiro ao lado
        val partner = pauseButton.visibility == View.VISIBLE
        val r = if (partner) ui.segmentRadiiH(0, 2) else ui.segmentRadiiH(0, 1)
        if (!(download.getTag(R.id.shape_radii) as? FloatArray).contentEquals(r)) {
            ui.shape(download, r)
            // Com a cor trocando (Download → Stop), só os cantos do fundo que está animando mudam:
            // trocar o fundo inteiro aqui pulava direto para a cor final
            val ripple = download.background as? android.graphics.drawable.RippleDrawable
            val animating = (download.getTag(R.id.tone_anim) as? android.animation.Animator)?.isRunning == true
            val inner = ripple?.takeIf { it.numberOfLayers > 0 }?.getDrawable(0) as? android.graphics.drawable.GradientDrawable
            if (animating && inner != null) inner.cornerRadii = r
            else (download.getTag(R.id.tone_now) as? Tone)?.let { t -> download.background = ui.touchableShape(t.container, r, t.content) }
        }
        val paused = Job.paused
        val tone = if (paused) Tone(p.successContainer, p.success) else Tone(p.warningContainer, p.warning)
        val wasPaused = pauseButton.contentDescription == "Resume"
        ui.setTone(pauseButton, tone, if (paused) "Resume" else "Pause", if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        pauseButton.contentDescription = if (paused) "Resume" else "Pause"
        if (paused != wasPaused && !swap) ui.pulse(pauseButton)
        progressBar.waving = !paused
    }

    /**
     * Começo do download: o toque faz trabalho pesado (limpa a seleção e redesenha a lista, inicia o
     * serviço). Enquanto [hold], o cartão não muda; ele anima todo junto no quadro seguinte. Antes,
     * as animações começavam durante a trava e apareciam quase no fim (botão já vermelho, Pause
     * entrando de uma vez).
     */
    var hold = false

    private val deferred = Runnable { setDownloadButton(); updateDockButtons() }

    /**
     * Fim do download: a fileira dos botões recolhe para o relatório. Enquanto ela recolhe, continua
     * com Stop e Pause; a troca para Download e lixeira fica para quando ela sumir (antes, os botões
     * novos apareciam de uma vez dentro do cartão que sumia).
     */
    private fun deferWhileCollapsing(): Boolean = with(a) {
        // Recolhendo, ou o relatório chegando (antes de [renderDock] recolher a fileira)
        val collapsing = (buttonsRow.getTag(R.id.fade_target) == false || (panelReady && dockMode() == Panel.REPORT)) && buttonsRow.visibility == View.VISIBLE
        buttonsRow.removeCallbacks(deferred)
        if (collapsing) buttonsRow.postDelayed(deferred, 360)
        return collapsing
    }

    fun setDownloadButton(): Unit = with(a) {
        if (hold || deferWhileCollapsing()) return
        when {
            running && stop -> ui.setTone(download, Tone(p.surfaceVariant, p.onSurfaceVariant), "Stopping after this song…", R.drawable.ic_hourglass)
            running -> ui.setTone(download, Tone(p.errorContainer, p.error), "Stop", R.drawable.ic_stop)
            adapter.selecting -> ui.setTone(download, Tone(p.primary, p.onPrimary), "Download " + plural(adapter.selected.size, "lyric", "lyrics"), R.drawable.ic_download)
            else -> ui.setTone(download, Tone(p.primary, p.onPrimary), "Download lyrics", R.drawable.ic_download)
        }
    }

    /**
     * Cartão flutuante preso embaixo da tela: em cima, um espaço que muda conforme a situação
     * ([renderDock]); embaixo, os botões Download e apagar. O conteúdo troca dentro do cartão
     * ([Ui.swapIn]) e a fileira dos botões recolhe ou volta ([Ui.expand]).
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
            // Download (ou Stop) e, durante o download, o Pause unido a ele (2 dp entre os dois)
            val split = ui.horizontal().apply {
                addView(download, ui.lp(0, ui.dp(56), 1f))
                addView(pauseButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(56)).apply { leftMargin = ui.dp(2) })
            }
            ui.shape(pauseButton, ui.segmentRadiiH(1, 2))
            for (v in listOf(download, pauseButton, deleteButton)) ui.squish(v)
            buttonsInner = ui.horizontal().apply {
                addView(split, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                // Sem o botão de seleção: seleciona-se com o toque longo e o "Select all" da barra de cima
                addView(ui.hgap(6))
                addView(deleteButton)
            }
            addView(buttonsRow.apply { addView(buttonsInner, ui.lp()) })
        }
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

    /**
     * O cartão só aparece com músicas selecionadas, durante o download, com o relatório ou com o
     * botão "Fix censored words" (sem seleção não dá para baixar). Entra subindo de baixo com fade
     * e sai descendo; a lista ganha (ou perde) o espaço dele embaixo.
     */
    private var dockWanted: Boolean? = null

    fun updateVisibility(): Unit = with(a) {
        if (hold) return
        val want = folders.isNotEmpty() && (running || adapter.selecting || dockMode() != Panel.NONE)
        if (want == dockWanted) return
        val first = dockWanted == null
        dockWanted = want
        fabBox.animate().cancel()
        fun listRoom() = list.post {
            val h = if (dockWanted == true) fabBox.height + ui.dp(4) else fabBox.paddingBottom + ui.dp(4)
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, h)
        }
        if (first || !fabBox.isAttachedToWindow || !(fabBox.parent as View).isLaidOut) {
            fabBox.visibility = if (want) View.VISIBLE else View.GONE
            fabBox.translationY = 0f; fabBox.alpha = 1f
            fabBox.post { listRoom() }
            return
        }
        if (want) {
            fabBox.visibility = View.VISIBLE
            fabBox.alpha = 0f
            fabBox.translationY = ui.dp(96).toFloat()
            fabBox.animate().translationY(0f).alpha(1f).setStartDelay(0).setDuration(400)
                .setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(400)).withEndAction(null).start()
            fabBox.post { listRoom() }
        } else {
            fabBox.animate().translationY(ui.dp(96).toFloat()).alpha(0f).setStartDelay(0).setDuration(220)
                .setInterpolator(com.vidal.ttmldownloader.ui.Motion.effects(220))
                .withEndAction { if (dockWanted == false) { fabBox.visibility = View.GONE; fabBox.translationY = 0f; listRoom() } }.start()
        }
    }

    /** Cena de teste do laboratório de movimento ([MotionLab]): o painel a mostrar. */
    var labPanel: Panel? = null

    fun dockMode(): Panel = with(a) {
        labPanel?.let { return it }
        val idle = !scanning && folders.isNotEmpty()
        return when {
            running -> Panel.PROGRESS
            Job.finished -> Panel.REPORT
            adapter.activeKeys == setOf(Filter.CENSORED.key) && idle -> Panel.FIX
            else -> Panel.NONE
        }
    }

    /** Atualiza o cartão flutuante: progresso, relatório da rodada ou o botão "Fix censored words". */
    fun renderDock(force: Boolean = false): Unit = with(a) {
        if (!panelReady || hold) return
        val mode = dockMode()
        if (mode != Panel.REPORT) report.reportCat = null
        // Com o relatório na tela, os botões (Download e lixeira) recolhem até ele ser fechado: a
        // fileira encolhe e some com fade, e o cartão acompanha
        ui.expand(buttonsRow, mode != Panel.REPORT)
        if (mode != panelMode || force) {
            panelMode = mode
            val content = when (mode) {
                Panel.PROGRESS -> progressView
                Panel.REPORT -> report.reportView()
                Panel.FIX -> report.fixView()
                Panel.NONE -> null
            }
            // O conteúdo troca dentro do cartão, com a altura animada ([Ui.swapIn])
            ui.swapIn(panel, content) { report.applyReportOpen() }
        } else report.applyReportOpen()
        if (mode == Panel.PROGRESS) updateProgress()
        paintDock(if (mode == Panel.REPORT || mode == Panel.FIX) p.surfaceLow else p.primaryContainer)
        updateVisibility()
    }

    /** Botões dentro da fileira ([buttonsRow]): a raiz da transição da troca deles. */
    private lateinit var buttonsInner: LinearLayout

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

    /** Progresso do download (ou do Fix) em andamento ([Job]). */
    fun updateProgress(): Unit = with(a) {
        val done = Job.done; val total = Job.total; val current = Job.current
        progressBar.setProgress(if (total == 0) 0f else done / total.toFloat(), animate = true)
        progressBar.waving = !Job.paused
        progressPercent.text = if (total == 0) "" else "${done * 100 / total}%"
        // Downloading → Paused → Stopping: o título troca com fade
        ui.setTextFade(progressTitle, when {
            stop -> "Stopping after this song…"
            Job.paused -> "Paused"
            Job.fixing -> "Fixing censored words…"
            else -> "Downloading lyrics…"
        })
        progressDetail.text = "${nf.format(done)} of ${nf.format(total)}" + (current?.let { "  ·  ${it.shownTitle}" } ?: "")
    }
}
