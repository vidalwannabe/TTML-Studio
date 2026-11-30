package com.vidal.ttmldownloader.ui.main

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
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

    /**
     * Filtros da lista, com a contagem de cada um. Os lentos mostram um indicador até a leitura
     * terminar. All, With lyrics e Missing ficam na faixa de cima, um por vez; os outros podem ser
     * escolhidos juntos e, escolhidos, descem para uma fileira logo abaixo (na ordem em que foram
     * escolhidos). Tocar num chip escolhido desmarca; sem nenhum, o All volta.
     */
    fun renderChips(): Unit = with(a) {
        val all = filters()
        // O filtro escolhido sumiu (pasta removida): volta para All
        if (all.none { it.key == adapter.filter.key }) adapter.filter = Filter.ALL
        if (adapter.multi.any { m -> all.none { it.key == m.key } }) adapter.multi = adapter.multi.filter { m -> all.any { it.key == m.key } }
        val lyricsDone = tracks.all { it.lyricsRead }
        val counts = adapter.counts(all)
        val pct = infoPercent()
        val chosen = adapter.multi.map { it.key }
        fun selected(f: Filter) = if (f.exclusive) adapter.multi.isEmpty() && adapter.filter.key == f.key else f.key in chosen
        // Os chips são refeitos só quando algo neles muda (a leitura em segundo plano pede isto
        // várias vezes por segundo, e refazer as views a cada vez pesava na rolagem). As contagens
        // ficam fora: durante a leitura elas mudam a cada vez e são trocadas no lugar
        val sig = all.indices.joinToString("|") { i ->
            val f = all[i]; "${f.key},${selected(f)},${!scanning && f.slow && !lyricsDone},${counts[i] > 0}"
        } + "#" + chosen.joinToString(",")
        if (sig == chipsSig && chips.childCount > 0) {
            for (tv in chipPct) tv.text = pct?.let { "$it%" } ?: ""
            for ((i, tv) in chipCount) tv.text = "${all[i].label}  ${nf.format(counts[i])}"
            return
        }
        // Chip que desce para a fileira de baixo (ou volta para cima): a mudança anima
        if (chipsSig.isNotEmpty() && chipsSig.substringAfter('#') != sig.substringAfter('#') && libraryHeader.isLaidOut) {
            android.transition.TransitionManager.beginDelayedTransition(libraryHeader,
                android.transition.AutoTransition().setDuration(250).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(250)))
        }
        chipsSig = sig
        chipPct.clear()
        chipCount.clear()
        chips.removeAllViews()
        chips2.removeAllViews()
        for ((i, f) in all.withIndex()) {
            if (f.key in chosen) continue
            val loading = !scanning && f.slow && !lyricsDone
            if (f.hideEmpty && counts[i] == 0 && !loading && !selected(f)) continue
            chips.addView(chip(i, f, counts[i], selected(f), loading, pct), ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(8) })
        }
        for (key in chosen) {
            val i = all.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: continue
            val f = all[i]
            chips2.addView(chip(i, f, counts[i], true, !scanning && f.slow && !lyricsDone, pct), ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(8) })
        }
        chips2Row.visibility = if (chips2.childCount > 0) View.VISIBLE else View.GONE
    }

    /** Um chip: contorno quando desligado; ligado, no secondary container com um visto. */
    private fun chip(i: Int, f: Filter, n: Int, sel: Boolean, loading: Boolean, pct: Int?): View = with(a) {
        val tone = if (sel) Tone(p.secondaryContainer, p.onSecondaryContainer) else Tone(0x00000000, p.onSurfaceVariant)
        ui.horizontal().apply {
            isClickable = true
            background = ui.touchable(tone.container, 12, tone.content, stroke = if (sel) null else p.outlineStrong)
            setPadding(ui.dp(if (sel) 10 else 14), ui.dp(7), ui.dp(14), ui.dp(7))
            if (sel) { addView(ui.icon(R.drawable.ic_check, tone.content, 16)); addView(ui.hgap(6)) }
            if (loading) {
                // Ainda lendo os arquivos: o que achou até agora, quanto da leitura já foi e um indicador
                addView(ui.text("${f.label}  ${nf.format(n)}", 13.5f, tone.content, ui.medium).also { chipCount += i to it })
                addView(ui.hgap(8))
                // Indicador de carregamento do M3 Expressive (forma de "sol")
                addView(android.widget.ImageView(context).apply {
                    setImageDrawable(com.vidal.ttmldownloader.ui.LoadingDrawable(tone.content))
                }, LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)))
                addView(ui.hgap(6))
                addView(ui.text(pct?.let { "$it%" } ?: "", 12.5f, ui.alpha(tone.content, 0.75f), ui.medium).also { chipPct += it })
                contentDescription = "${f.label}, ${nf.format(n)} so far, checking files" + (pct?.let { ", $it percent" } ?: "")
            } else {
                addView(ui.text("${f.label}  ${nf.format(n)}", 13.5f, tone.content, ui.medium).also { chipCount += i to it })
            }
            contentDescription = (contentDescription ?: f.label).toString() + if (sel) ", selected" else ""
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                when {
                    // All, With lyrics, Missing: um por vez; tocar no escolhido volta para All
                    f.exclusive -> { adapter.filter = if (sel) Filter.ALL else f; adapter.multi = emptyList() }
                    // Escolhido: desmarca (sem nenhum, All)
                    sel -> { adapter.multi = adapter.multi.filter { m -> m.key != f.key }; adapter.filter = Filter.ALL }
                    else -> { adapter.multi = adapter.multi + f; adapter.filter = Filter.ALL }
                }
                header.renderLibrary()
            }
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
