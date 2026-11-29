package com.vidal.ttmldownloader.ui.main

import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.DownloadService
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.ui.Tone

/** Relatório da rodada no cartão flutuante (pills, lista de cada categoria) e o botão "Fix censored words". Usa o estado da [MainActivity]. */
internal class RoundReport(private val a: MainActivity) {

    /** Categoria do relatório com a lista aberta (o texto da pill tocada); null = lista fechada. */
    var reportCat: String? = null

    /**
     * Com a lista de uma categoria aberta, o cartão perde o espaço de baixo: a lista vai até a
     * borda (o fim dela tem o mesmo espaço das laterais, por dentro da rolagem).
     */
    fun applyReportOpen(): Unit = with(a) {
        val open = reportCat != null
        dock.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), if (open) 0 else ui.dp(12))
        // Sem os botões embaixo (relatório na tela), o painel não precisa do espaço até eles
        val report = dockCard.panelMode == Panel.REPORT || dockCard.dockMode() == Panel.REPORT
        panel.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), if (open || report) 0 else ui.dp(12))
    }

    /** Abre a lista da categoria [cat] do relatório (ou fecha, com null), com animação. */
    fun showReportCat(cat: String?): Unit = with(a) {
        dockCard.animateDock()
        reportCat = cat
        applyReportOpen()
        fillReportPills()
        reportListBox?.let { box ->
            box.removeAllViews()
            if (cat != null) box.addView(categoryList(categoryTracks(cat)))
            box.visibility = if (cat != null) View.VISIBLE else View.GONE
        }
    }

    /** Pills e espaço da lista do relatório aberto (mudam sem refazer o cartão, em [showReportCat]). */
    var reportPills: LinearLayout? = null

    var reportListBox: android.widget.FrameLayout? = null

    /** Relatório da rodada que terminou, com um X para fechar. */
    fun reportView(): View = with(a) {
        ui.vertical().apply {
            val c = Job.counts
            val (icon, tone) = when {
                c.errors > 0 -> R.drawable.ic_error to Tone(p.errorContainer, p.error)
                else -> R.drawable.ic_check to Tone(p.successContainer, p.success)
            }
            val title = when {
                stop -> "Stopped"
                Job.fixing -> "Censored words fixed"
                else -> "Download finished"
            }
            addView(ui.horizontal().apply {
                addView(ui.badge(icon, tone, 32, 18))
                addView(ui.hgap(10))
                addView(ui.vertical().apply {
                    addView(ui.text(title, 16f, p.onSurface, ui.medium))
                    addView(ui.text("${nf.format(Job.done)} of ${plural(Job.total, "song", "songs")} checked", 12.5f, p.onSurfaceVariant))
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                // X: fecha a lista aberta; sem lista, fecha o relatório
                addView(ui.iconButton(R.drawable.ic_close, p.onSurfaceVariant, "Close the summary", 0x00000000, 40).apply {
                    setOnClickListener {
                        if (reportCat != null) showReportCat(null)
                        else { Job.finished = false; dockCard.renderDock(force = true) }
                    }
                })
            })
            val pills = ui.horizontal()
            reportPills = pills
            fillReportPills()
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(pills)
            }, ui.lp().apply { topMargin = ui.dp(10) })
            val box = android.widget.FrameLayout(context)
            reportListBox = box
            reportCat?.let { cat -> box.addView(categoryList(categoryTracks(cat))) }
            box.visibility = if (reportCat != null) View.VISIBLE else View.GONE
            addView(box, ui.lp().apply { topMargin = ui.dp(10) })
        }
    }

    /** Pills do relatório (a da lista aberta fica com as cores invertidas). Cada pill abre ou fecha a lista. */
    fun fillReportPills(): Unit = with(a) {
        val pills = reportPills ?: return
        pills.removeAllViews()
        val c = Job.counts
        fun add(n: Int, label: String, t: Tone, always: Boolean = false) {
            if (n == 0 && !always) return
            if (pills.childCount > 0) pills.addView(ui.hgap(6))
            val on = reportCat == label
            pills.addView(ui.pill("$label  ${nf.format(n)}", if (on) Tone(t.content, t.container) else t).apply {
                isClickable = n > 0
                contentDescription = "$label, ${nf.format(n)}" + if (on) ", list open" else ""
                setOnClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    showReportCat(if (reportCat == label) null else label)
                }
            })
        }
        val okTone = Tone(p.successContainer, p.success)
        val neutral = Tone(p.surfaceVariant, p.onSurfaceVariant)
        if (Job.fixing) {
            add(c.fixed, "fully fixed", okTone, always = true)
            add(c.uncensored, "words fixed", okTone)
            add(c.notFixed, "couldn't fix", Tone(p.warningContainer, p.warning))
        } else {
            add(c.ttml, "TTML", okTone, always = true)
            add(c.lrcSynced + c.lrcPlain, "LRC", Tone(p.infoContainer, p.info), always = true)
            add(c.none, "missing", Tone(p.warningContainer, p.warning))
            add(c.instrumental, "instrumental", Tone(p.pinkContainer, p.pink))
            add(c.hasLrc + c.keptLrc, "kept LRC", neutral)
            add(c.uncensored, "words fixed", okTone)
            add(Job.skippedHasLyrics, "skipped, had lyrics", neutral)
        }
        add(c.errors, "errors", Tone(p.errorContainer, p.error))
    }

    /** Músicas de uma categoria do relatório (pelo texto da pill). */
    fun categoryTracks(cat: String): List<Track> = with(a) {
        val round = Job.roundTracks
        return when (cat) {
            "TTML", "fully fixed" -> round.filter { it.state == State.TTML }
            "LRC" -> round.filter { it.state == State.LRC }
            "missing" -> round.filter { it.state == State.NONE }
            "instrumental" -> round.filter { it.state == State.INSTRUMENTAL }
            "kept LRC" -> round.filter { it.state == State.HAS_LRC }
            "words fixed" -> round.filter { it in Job.uncensoredTracks }
            "couldn't fix" -> round.filter { it.state == State.NOT_FIXED }
            "skipped, had lyrics" -> Job.skippedTracks
            "errors" -> round.filter { it.state == State.ERROR }
            else -> emptyList()
        }
    }

    /**
     * Lista das músicas de uma categoria (capa pequena do álbum e nome), que rola quando é grande
     * (até metade da tela). Tocar numa música com letra abre a prévia.
     */
    fun categoryList(items: List<Track>): View = with(a) {
        val box = ui.vertical()
        if (items.isEmpty()) box.addView(ui.text("No songs here.", 13.5f, p.onSurfaceVariant).apply { setPadding(ui.dp(4), ui.dp(6), 0, ui.dp(6)) })
        for (t in items) {
            box.addView(ui.horizontal().apply {
                isClickable = true
                background = ui.touchable(p.surfaceVariant, 16)
                setPadding(ui.dp(8), ui.dp(6), ui.dp(12), ui.dp(6))
                val cover = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    outlineProvider = object : android.view.ViewOutlineProvider() {
                        override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.dp(8).toFloat())
                    }
                    clipToOutline = true
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                covers.load(t.albumKey, t.tree, t.coverId, t.docId, cover, mediaId = if (Track.useTags) t.media?.id else null, placeholder = {
                    cover.setImageDrawable(getDrawable(R.drawable.ic_music)!!.mutate().apply { setTint(p.onSurfaceVariant) })
                    cover.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
                }) { bmp -> cover.setPadding(0, 0, 0, 0); cover.setImageBitmap(bmp) }
                addView(cover, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
                addView(ui.hgap(10))
                addView(ui.vertical().apply {
                    addView(ui.text(t.shownTitle, 14f, p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addView(ui.text(t.folder, 12f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                setOnClickListener { if (t.hasLyrics) openPreview(t) }
            }, ui.lp().apply { bottomMargin = ui.dp(4) })
        }
        val rowH = ui.dp(52)
        // O fim da lista para com o mesmo espaço das laterais do cartão (12 + 6 dp); ao rolar, as
        // músicas passam por esse espaço até a borda de baixo do cartão
        val endGap = ui.dp(18)
        val h = minOf(maxOf(1, items.size) * rowH, resources.displayMetrics.heightPixels / 2) + endGap
        return android.widget.ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            setPadding(0, 0, 0, endGap)
            addView(box)
        }.also { it.layoutParams = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h) }
    }

    /** Botão "Fix censored words" (com o filtro Censored ligado). */
    fun fixView(): View = with(a) {
        ui.horizontal().apply {
            isClickable = true
            background = ui.touchable(p.primaryContainer, 20, p.onPrimaryContainer)
            setPadding(ui.dp(14), ui.dp(10), ui.dp(12), ui.dp(10))
            addView(ui.icon(R.drawable.ic_lyrics, p.onPrimaryContainer, 22))
            addView(ui.hgap(12))
            addView(ui.vertical().apply {
                addView(ui.text("Fix censored words", 15f, p.onPrimaryContainer, ui.medium))
                addView(ui.text("TTML lyrics only", 12.5f, ui.alpha(p.onPrimaryContainer, 0.75f)))
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.icon(R.drawable.ic_chevron_right, p.onPrimaryContainer, 20))
            contentDescription = "Fix censored words, TTML lyrics only"
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); confirmFix() }
        }
    }

    /**
     * Troca os asteriscos das letras TTML do filtro Censored (ou só das selecionadas), sem baixar a
     * letra de novo: busca no LRCLIB e usa o [Uncensor]. Roda no [DownloadService], como o download.
     */
    fun confirmFix(): Unit = with(a) {
        if (running) return
        if (scanning) { toast("Wait for the song search to finish."); return }
        val sel = adapter.selecting
        val base = if (sel) adapter.selectedTracks() else adapter.visibleTracks()
        val todo = base.filter { it.ttmlId != null && Filter.CENSORED.test(it) }
        if (todo.isEmpty()) { toast(if (sel) "None of the selected songs has censored TTML lyrics." else "No censored TTML lyrics here."); return }
        ui.dialog()
            .setTitle("Fix censored words?")
            .setMessage("The app looks for ${plural(todo.size, "song", "songs")} on LRCLIB and replaces the censored words in the TTML lyrics. The timing doesn't change. Lyrics that LRCLIB can't fix stay as they are.")
            .setPositiveButton("Fix") { _, _ -> startJob(todo, fix = true) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
