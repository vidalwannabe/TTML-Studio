package com.vidal.ttmldownloader.ui.main

import android.content.res.ColorStateList
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.ui.Tone

/** Faixa de chips de filtro da tela inicial: um chip por filtro, com a contagem, e os lentos com o avanço da leitura. Usa o estado da [MainActivity]. */
internal class FilterChips(private val a: MainActivity) {

    /** Filtros da lista: os fixos e, com mais de uma pasta, um por pasta. */
    fun filters(): List<Filter> = with(a) {
        return Filter.FIXED + if (folders.size > 1) folders.map { Filter.folder(it) } else emptyList()
    }

    /** Filtros da lista, com a contagem de cada um. Os lentos mostram um indicador até a leitura terminar. */
    fun renderChips(): Unit = with(a) {
        val all = filters()
        // O filtro escolhido sumiu (pasta removida): volta para All
        if (all.none { it.key == adapter.filter.key }) adapter.filter = Filter.ALL
        val lyricsDone = tracks.all { it.lyricsRead }
        val counts = adapter.counts(all)
        val pct = infoPercent()
        // Os chips são refeitos só quando algo neles muda (a leitura em segundo plano pede isto
        // várias vezes por segundo, e refazer as views a cada vez pesava na rolagem)
        // (as contagens ficam fora: durante a leitura elas mudam a cada vez e são trocadas no lugar;
        // antes, entravam aqui e os chips eram refeitos várias vezes por segundo)
        val sig = all.indices.joinToString("|") { i ->
            val f = all[i]; "${f.key},${adapter.filter.key == f.key},${!scanning && f.slow && !lyricsDone},${counts[i] > 0}"
        }
        if (sig == chipsSig && chips.childCount > 0) {
            for (tv in chipPct) tv.text = pct?.let { "$it%" } ?: ""
            for ((i, tv) in chipCount) tv.text = "${all[i].label}  ${nf.format(counts[i])}"
            return
        }
        chipsSig = sig
        chipPct.clear()
        chipCount.clear()
        chips.removeAllViews()
        for ((i, f) in all.withIndex()) {
            val sel = adapter.filter.key == f.key
            val loading = !scanning && f.slow && !lyricsDone
            val n = counts[i]
            if (f.hideEmpty && n == 0 && !loading && !sel) continue
            // Desligado: fundo branco (como a busca). Ligado: um tom de destaque mais forte.
            // Chips do M3: o escolhido no secondary container; os outros só com contorno
            val tone = if (sel) Tone(p.secondaryContainer, p.onSecondaryContainer) else Tone(0x00000000, p.onSurfaceVariant)
            chips.addView(ui.horizontal().apply {
                isClickable = true
                background = ui.touchable(tone.container, 12, tone.content, stroke = if (sel) null else p.outlineStrong)
                setPadding(ui.dp(if (sel) 10 else 14), ui.dp(7), ui.dp(14), ui.dp(7))
                if (sel) { addView(ui.icon(R.drawable.ic_check, tone.content, 16)); addView(ui.hgap(6)) }
                if (loading) {
                    // Ainda lendo os arquivos: o que achou até agora, quanto da leitura já foi e um indicador
                    addView(ui.text("${f.label}  ${nf.format(n)}", 13.5f, tone.content, ui.medium).also { chipCount += i to it })
                    addView(ui.hgap(8))
                    addView(ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
                        indeterminateTintList = ColorStateList.valueOf(tone.content)
                    }, LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)))
                    addView(ui.hgap(6))
                    addView(ui.text(pct?.let { "$it%" } ?: "", 12.5f, ui.alpha(tone.content, 0.75f), ui.medium).also { chipPct += it })
                    contentDescription = "${f.label}, ${nf.format(n)} so far, checking files" + (pct?.let { ", $it percent" } ?: "")
                } else {
                    addView(ui.text("${f.label}  ${nf.format(n)}", 13.5f, tone.content, ui.medium).also { chipCount += i to it })
                }
                contentDescription = (contentDescription ?: f.label).toString() + if (sel) ", selected" else ""
                setOnClickListener {
                    if (!sel) it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    adapter.filter = f; header.renderLibrary()
                }
            }, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(8) })
        }
    }

    /** O que os chips mostram agora ([renderChips] só refaz as views quando isto muda). */
    var chipsSig = ""

    /** Textos da porcentagem da leitura nos chips lentos (atualizados no lugar). */
    val chipPct = mutableListOf<TextView>()

    /** Texto de cada chip com o número (índice do filtro), trocado no lugar quando só ele muda. */
    val chipCount = mutableListOf<Pair<Int, TextView>>()

    /** Quanto da leitura em segundo plano já foi (0 a 99), ou nulo sem leitura. */
    fun infoPercent(): Int? = with(a) { InfoJob.percent() }

    var chipsPending = false

    /** Atualiza os chips no máximo a cada 300 ms (refazer os chips a cada mudança de status pesava). */
    fun scheduleChips(): Unit = with(a) {
        if (chipsPending) return
        chipsPending = true
        list.postDelayed({ chipsPending = false; if (!isDestroyed) renderChips() }, 300)
    }
}
