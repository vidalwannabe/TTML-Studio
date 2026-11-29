package com.vidal.ttmldownloader.ui.main

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.ui.Tone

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
        // Lixeira e pausa trocam de lugar com fade
        val swap = (deleteButton.visibility == View.VISIBLE) == running
        if (swap && buttonsRow.isLaidOut && !dockAnimating) android.transition.TransitionManager.beginDelayedTransition(buttonsRow,
            android.transition.AutoTransition().setDuration(ui.quick).setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER))
        deleteButton.visibility = if (running) View.GONE else View.VISIBLE
        pauseButton.visibility = if (running) View.VISIBLE else View.GONE
        val paused = Job.paused
        val tone = if (paused) Tone(p.successContainer, p.success) else Tone(p.warningContainer, p.warning)
        val wasPaused = pauseButton.contentDescription == "Resume"
        pauseButton.setImageDrawable(getDrawable(if (paused) R.drawable.ic_play else R.drawable.ic_pause)!!.mutate())
        ui.toneTo(pauseButton, tone, 20) { fg -> pauseButton.drawable?.setTint(fg) }
        pauseButton.contentDescription = if (paused) "Resume" else "Pause"
        if (paused != wasPaused && !swap) ui.pulse(pauseButton)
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
        progressTitle = ui.text("", 16f, p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        progressPercent = ui.text("", 14f, p.primary, ui.medium).apply { fontFeatureSettings = "tnum" }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            // Barra grossa e arredondada nas pontas
            progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                ui.rounded(p.surfaceVariant, 50),
                android.graphics.drawable.ClipDrawable(ui.rounded(p.primary, 50), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL),
            )).apply { setId(0, android.R.id.background); setId(1, android.R.id.progress) }
        }
        progressDetail = ui.text("", 13f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        progressView = ui.vertical().apply {
            addView(ui.horizontal().apply {
                addView(progressTitle, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(progressPercent)
            })
            addView(progressBar, ui.lp(h = ui.dp(6)).apply { topMargin = ui.dp(10); bottomMargin = ui.dp(8) })
            addView(progressDetail)
        }
        panel = ui.vertical().apply {
            setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(12))
            visibility = View.GONE
        }
        dock = ui.vertical().apply {
            background = ui.rounded(p.surfaceLow, 32)
            // Sombra um pouco maior, para o cartão se destacar da página nos dois temas
            elevation = ui.dp(12).toFloat()
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            // A lista de uma categoria do relatório vai até a borda de baixo, cortada pelos cantos
            clipToOutline = true
            addView(panel)
            buttonsRow = ui.horizontal()
            addView(buttonsRow.apply {
                addView(download, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.hgap(10))
                addView(deleteButton)
                addView(pauseButton)
            })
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
    }

    /**
     * Começa uma animação suave (250 ms) para a próxima mudança do cartão flutuante: ele cresce ou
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
            duration = 250
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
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
        progressBar.max = maxOf(total, 1)
        progressBar.setProgress(done, true)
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
