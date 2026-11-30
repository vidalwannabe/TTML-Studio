package com.vidal.ttmldownloader.ui.main

import android.view.View
import com.vidal.ttmldownloader.R

/**
 * Animações da lista ao abrir e fechar um grupo: as linhas que mudam de lugar deslizam da posição
 * antiga para a nova ([flip]) e as novas entram com fade ([enter]), todas com a mesma duração e a
 * mesma curva. Usa as tags R.id.anim_row (chave da linha) e R.id.move_until (fim do deslize).
 */
class RowAnimator {
    /** Lista da tela; sem ela (ou antes do primeiro layout), as mudanças acontecem sem animação. */
    var listView: android.widget.ListView? = null

    /**
     * Abre ou fecha um grupo com animação: guarda onde cada linha visível estava, aplica [change] e,
     * no próximo desenho, faz cada linha que mudou de lugar deslizar da posição antiga para a nova.
     * Assim as linhas abaixo do grupo descem (ou sobem) junto com as que entram ou saem, em vez de
     * pular de uma vez. Linhas que vêm de fora da tela acompanham o maior deslocamento.
     */
    fun flip(change: () -> Unit) {
        val lv = listView
        if (lv == null || !lv.isLaidOut) { change(); flushPending(); return }
        val before = HashMap<String, Int>()
        for (i in 0 until lv.childCount) {
            val c = lv.getChildAt(i)
            // Onde a linha aparece agora (com o deslize que ainda estiver em andamento): abrir ou
            // fechar de novo no meio de uma animação continua do ponto em que ela estava
            (c.getTag(R.id.anim_row) as? String)?.let { before[it] = c.top + c.translationY.toInt() }
        }
        pendingIn.clear()
        pending = true
        change()
        lv.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                lv.viewTreeObserver.removeOnPreDrawListener(this)
                pending = false
                val moved = ArrayList<Pair<View, Int>>()
                var maxDy = 0
                var firstMovedTop = Int.MAX_VALUE
                for (i in 0 until lv.childCount) {
                    val c = lv.getChildAt(i)
                    val old = before[c.getTag(R.id.anim_row) as? String ?: continue] ?: continue
                    val dy = old - c.top
                    if (dy == 0) continue
                    moved += c to dy
                    if (kotlin.math.abs(dy) > kotlin.math.abs(maxDy)) maxDy = dy
                    firstMovedTop = minOf(firstMovedTop, c.top)
                }
                // Fechando: linhas que estavam fora da tela, abaixo, sobem junto com as outras
                if (maxDy > 0) for (i in 0 until lv.childCount) {
                    val c = lv.getChildAt(i)
                    val k = c.getTag(R.id.anim_row) as? String ?: continue
                    if (k !in before && c.top > firstMovedTop) moved += c to maxDy
                }
                // Duração fixa, qualquer que seja o número de linhas
                val ms = ANIM_MS
                val until = android.os.SystemClock.uptimeMillis() + ms
                for ((c, dy) in moved) {
                    c.animate().cancel()
                    c.alpha = 1f
                    c.translationY = dy.toFloat()
                    c.setTag(R.id.move_until, until)
                    c.animate().translationY(0f).setStartDelay(0).setDuration(ms).setInterpolator(EASE).start()
                }
                // Linhas novas: todas ao mesmo tempo, junto com o deslize (com o cache, não há o que esperar)
                val ins = pendingIn.filter { it.parent === lv }
                pendingIn.clear()
                for (c in ins) enter(c, 0, ms)
                return true
            }
        })
    }

    /** Um flip vai rodar no próximo desenho (as linhas novas esperam por ele em [pendingIn]). */
    var pending = false
        private set
    val pendingIn = ArrayList<View>()

    /** Entrada de uma linha nova: fade e um deslize curto de cima, com a mesma curva do flip. */
    fun enter(v: View, delay: Long, ms: Long) {
        v.animate().cancel()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(maxOf(MIN_MS / 2, ms)).setInterpolator(EASE).start()
    }

    /** Começa na hora as entradas que esperavam um flip que não vai rodar. */
    private fun flushPending() {
        pending = false
        for (v in pendingIn) enter(v, 0, MIN_MS)
        pendingIn.clear()
    }

    companion object {
        /** Abrir e fechar grupos: duração (fixa) e duração mínima de uma entrada. */
        const val ANIM_MS = 300L
        const val MIN_MS = 150L
        /**
         * Curva única para as linhas que entram e as que deslizam (terminam juntas): mola do M3
         * Expressive, que passa um pouco do ponto e assenta nos mesmos 300 ms.
         */
        val EASE = com.vidal.ttmldownloader.ui.Motion.spatial(ANIM_MS)
    }
}
