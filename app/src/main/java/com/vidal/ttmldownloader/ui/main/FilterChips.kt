package com.vidal.ttmldownloader.ui.main

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Filter

/**
 * Faixa de chips de filtro da tela inicial: um chip por filtro, com a contagem, e os lentos com o
 * avanço da leitura. Usa o estado da [MainActivity].
 *
 * Cada chip é criado uma vez e reaproveitado (antes, todos eram refeitos a cada toque e trocavam de
 * uma vez). Ao tocar:
 * - o fundo passa de transparente com contorno para o secondary container (o contorno some) em
 *   200 ms, e o texto muda de cor junto;
 * - o visto aparece com fade e o chip alarga para caber nele, empurrando os vizinhos (300 ms, mola);
 * - um chip que desce para a fileira de baixo some da faixa de cima com fade enquanto os outros
 *   deslizam para fechar o espaço; a fileira de baixo cresce empurrando a lista
 *   ([com.vidal.ttmldownloader.ui.Ui.expand]) e o chip entra nela com fade.
 * Chips que aparecem ou somem com a contagem (os que escondem quando vazios) entram e saem com fade.
 */
internal class FilterChips(private val a: MainActivity) {

    /** Filtros da lista: os fixos e, com mais de uma pasta, um por pasta. */
    fun filters(): List<Filter> = with(a) {
        return Filter.FIXED + if (folders.size > 1) folders.map { Filter.folder(it) } else emptyList()
    }

    /** Um chip montado: a view e as partes que mudam. */
    private inner class Chip {
        val view: LinearLayout = a.ui.horizontal()
        val check: ImageView = a.ui.icon(R.drawable.ic_check, a.p.onSecondaryContainer, 16)
        val checkGap: View = a.ui.hgap(6)
        val label: TextView = a.ui.text("", 13.5f, a.p.onSurfaceVariant, a.ui.medium)
        var loadingBox: LinearLayout? = null
        var pct: TextView? = null
        var sel: Boolean? = null
        val fill = android.graphics.drawable.GradientDrawable().apply { cornerRadius = a.ui.dp(12).toFloat() }
        var anim: android.animation.ValueAnimator? = null

        init {
            view.isClickable = true
            view.gravity = android.view.Gravity.CENTER_VERTICAL
            view.background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(a.ui.alpha(a.p.onSurface, 0.14f)), fill,
                android.graphics.drawable.GradientDrawable().apply { cornerRadius = a.ui.dp(12).toFloat(); setColor(-1) })
            view.addView(check); view.addView(checkGap); view.addView(label)
        }

        /** Cores do chip: [k] = 0 desligado (transparente com contorno), 1 ligado (secondary container). */
        fun paint(k: Float) {
            val argb = android.animation.ArgbEvaluator()
            fill.setColor(argb.evaluate(k, 0x00FFFFFF and a.p.secondaryContainer, a.p.secondaryContainer) as Int)
            fill.setStroke(a.ui.dp(1), argb.evaluate(k, a.p.outlineStrong, 0x00FFFFFF and a.p.outlineStrong) as Int)
            val fg = argb.evaluate(k, a.p.onSurfaceVariant, a.p.onSecondaryContainer) as Int
            label.setTextColor(fg); check.drawable?.setTint(fg)
            pct?.setTextColor(a.ui.alpha(fg, 0.75f))
        }

        fun setSelected(on: Boolean, animate: Boolean) {
            if (sel == on) return
            val was = sel
            sel = on
            check.visibility = if (on) View.VISIBLE else View.GONE
            checkGap.visibility = check.visibility
            view.setPadding(a.ui.dp(if (on) 10 else 14), a.ui.dp(7), a.ui.dp(14), a.ui.dp(7))
            anim?.cancel()
            if (!animate || was == null || !view.isLaidOut) { paint(if (on) 1f else 0f); return }
            anim = android.animation.ValueAnimator.ofFloat(if (on) 0f else 1f, if (on) 1f else 0f).apply {
                duration = 200
                interpolator = com.vidal.ttmldownloader.ui.Motion.effects(200)
                addUpdateListener { paint(it.animatedValue as Float) }
                start()
            }
        }

        /** Mostra (ou tira) o indicador de leitura em andamento: o "sol" e a porcentagem. */
        fun setLoading(on: Boolean) {
            if (on == (loadingBox != null)) return
            if (on) {
                val fg = label.currentTextColor
                val p = a.ui.text("", 12.5f, a.ui.alpha(fg, 0.75f), a.ui.medium)
                loadingBox = a.ui.horizontal().apply {
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    addView(a.ui.hgap(8))
                    addView(ImageView(a).apply { setImageDrawable(com.vidal.ttmldownloader.ui.LoadingDrawable(fg)) }, LinearLayout.LayoutParams(a.ui.dp(16), a.ui.dp(16)))
                    addView(a.ui.hgap(6))
                    addView(p)
                }
                pct = p
                view.addView(loadingBox)
            } else {
                view.removeView(loadingBox)
                loadingBox = null; pct = null
            }
        }
    }

    private val made = HashMap<String, Chip>()

    /** Laboratório de movimento ([MotionLab]): toca no chip [key], como um dedo. */
    fun labClick(key: String) { made[key]?.view?.performClick() }
    /** Escolhidos e em leitura, da última vez (muda = os chips mudam de forma no lugar). */
    private var stateSig = ""

    /**
     * Filtros da lista, com a contagem de cada um. Os lentos mostram um indicador até a leitura
     * terminar. All, With lyrics e Missing ficam na faixa de cima, um por vez; os outros podem ser
     * escolhidos juntos e, escolhidos, descem para uma fileira logo abaixo (na ordem em que foram
     * escolhidos). Tocar num chip escolhido desmarca; sem nenhum, o All volta.
     */
    fun renderChips(): Unit = with(a) {
        // Fim do scan esperando tags e capas: os chips também esperam (mudam junto com a lista)
        if (settling) return
        val fadeText = fadeCounts; fadeCounts = false
        val all = filters()
        // O filtro escolhido sumiu (pasta removida): volta para All
        val keys = all.map { it.key }.toSet()
        if (adapter.filter.key !in keys || adapter.multi.any { it.key !in keys })
            adapter.setFilters(if (adapter.filter.key !in keys) Filter.ALL else adapter.filter, adapter.multi.filter { it.key in keys })
        val lyricsDone = tracks.all { it.lyricsRead }
        val counts = adapter.counts(all)
        val pct = infoPercent()
        val chosen = adapter.multi.map { it.key }
        fun selected(f: Filter) = if (f.exclusive) adapter.multi.isEmpty() && adapter.filter.key == f.key else f.key in chosen
        fun loading(f: Filter) = !scanning && f.slow && !lyricsDone

        // Quais chips em cada fileira, na ordem
        val top = all.withIndex().filter { (i, f) -> f.key !in chosen && !(f.hideEmpty && counts[i] == 0 && !loading(f) && !selected(f)) }
        val bottom = chosen.mapNotNull { k -> all.withIndex().firstOrNull { it.value.key == k } }
        val layoutSig = top.joinToString(",") { it.value.key } + "#" + bottom.joinToString(",") { it.value.key }
        val newState = all.joinToString(",") { "${selected(it)}${loading(it)}" }
        val structure = layoutSig != chipsSig
        val stateChanged = newState != stateSig
        val animate = libraryHeader.isLaidOut && chipsSig.isNotEmpty()
        // Chips que chegam, saem, mudam de fileira ou de forma: os que ficam deslizam e alargam no
        // lugar; os que chegam ou saem fazem fade. A troca de contagem durante a leitura não anima
        if (animate && (structure || stateChanged)) for (row in listOf(chips, chips2)) {
            android.transition.TransitionManager.beginDelayedTransition(row,
                android.transition.AutoTransition().setDuration(300).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(300))
                    .setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER))
        }
        chipsSig = layoutSig
        stateSig = newState
        chipPct.clear()
        chipCount.clear()
        fun bind(i: Int, f: Filter): View {
            val c = made.getOrPut(f.key) { Chip() }
            val sel = selected(f)
            val load = loading(f)
            c.setSelected(sel, animate)
            c.setLoading(load)
            val label = "${f.label}  ${nf.format(counts[i])}"
            if (fadeText) ui.setTextFade(c.label, label) else c.label.text = label
            chipCount += i to c.label
            c.pct?.let { it.text = pct?.let { p -> "$p%" } ?: ""; chipPct += it }
            c.view.contentDescription = (if (load) "${f.label}, ${nf.format(counts[i])} so far, checking files" + (pct?.let { ", $it percent" } ?: "") else f.label) +
                if (sel) ", selected" else ""
            c.view.setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                val on = selected(f)
                when {
                    // All, With lyrics, Missing: um por vez; tocar no escolhido volta para All
                    f.exclusive -> adapter.setFilters(if (on) Filter.ALL else f, emptyList())
                    // Escolhido: desmarca (sem nenhum, All)
                    on -> adapter.setFilters(Filter.ALL, adapter.multi.filter { m -> m.key != f.key })
                    else -> adapter.setFilters(Filter.ALL, adapter.multi + f)
                }
                header.renderLibrary()
            }
            return c.view
        }
        fun place(row: LinearLayout, items: List<IndexedValue<Filter>>) {
            val views = items.map { (i, f) -> bind(i, f) }
            val same = row.childCount == views.size && views.withIndex().all { (k, v) -> row.getChildAt(k) === v }
            if (same) return
            row.removeAllViews()
            for (v in views) {
                (v.parent as? ViewGroup)?.removeView(v)
                row.addView(v, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(8) })
            }
        }
        place(chips, top)
        place(chips2, bottom)
        ui.expand(chips2Row, bottom.isNotEmpty())
    }

    /** Próxima atualização (a do fim do scan): os números dos chips trocam com fade. */
    var fadeCounts = false

    /** O que os chips mostram agora (quais chips em cada fileira); muda = os chips mudam de lugar. */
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
