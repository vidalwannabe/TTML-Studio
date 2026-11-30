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
    /** O que mudou na lista: um grupo abrindo, um grupo fechando, ou o conteúdo (filtro, busca, ordem). */
    enum class Kind { OPEN, CLOSE, CONTENT }

    fun flip(change: () -> Unit) = flip(Kind.OPEN, change)

    fun flip(enterNew: Boolean, change: () -> Unit) = flip(if (enterNew) Kind.CONTENT else Kind.OPEN, change)

    /**
     * Com [enterNew] (a lista mudou de conteúdo: filtro, busca, ordem), as linhas que não estavam
     * na tela entram com fade e um deslize curto de baixo (12 dp), uma depois da outra (15 ms entre
     * elas, até 120 ms), enquanto as que continuam deslizam para o lugar novo.
     */
    fun flip(kind: Kind, change: () -> Unit) {
        val enterNew = kind == Kind.CONTENT
        val lv = listView
        if (lv == null || !lv.isLaidOut) { change(); flushPending(); return }
        // Antes da mudança: onde cada linha está (com o deslize em andamento) e uma "foto" dela,
        // para as que vão sair da tela (empurradas para baixo, tiradas pelo filtro ou fechando o grupo)
        class Before(val top: Int, val height: Int, val left: Int, val shot: android.graphics.Bitmap?)
        val before = HashMap<String, Before>()
        for (i in 0 until lv.childCount) {
            val c = lv.getChildAt(i)
            val k = c.getTag(R.id.anim_row) as? String ?: continue
            val shot = if (c.width > 0 && c.height > 0) try { snapshot(c) } catch (_: OutOfMemoryError) { null } else null
            before[k] = Before(c.top + c.translationY.toInt(), c.height, c.left, shot)
        }
        pendingIn.clear()
        pending = true
        change()
        lv.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                lv.viewTreeObserver.removeOnPreDrawListener(this)
                pending = false
                val ms = ANIM_MS
                val until = android.os.SystemClock.uptimeMillis() + ms
                val now = HashMap<String, View>()
                for (i in 0 until lv.childCount) { val c = lv.getChildAt(i); (c.getTag(R.id.anim_row) as? String)?.let { now[it] = c } }
                val ins = pendingIn.filter { it.parent === lv }
                pendingIn.clear()
                // Quanto o conteúdo abaixo andou: pelas linhas que continuam; sem nenhuma, pela altura
                // das linhas que entraram no grupo menos a das que saíram dele
                var maxDy = 0
                for ((k, c) in now) { val b = before[k] ?: continue; val dy = b.top - c.top; if (kotlin.math.abs(dy) > kotlin.math.abs(maxDy)) maxDy = dy }
                // Abrindo: o que estava abaixo desceu a altura das linhas que entraram (as que saíram da
                // tela foram empurradas, não tiradas). Fechando: o que vem de baixo sobe a altura das
                // linhas tiradas do grupo
                val inserted = ins.sumOf { it.height }
                val gone = before.filterKeys { it !in now }
                val removed = gone.values.filter { it.top < lv.height }.sumOf { it.height }
                val shift = when (kind) {
                    Kind.CONTENT -> 0
                    Kind.OPEN -> if (maxDy != 0) -maxDy else inserted
                    Kind.CLOSE -> if (maxDy != 0) -maxDy else -removed
                }
                // Linhas que continuam: deslizam da posição antiga para a nova
                for ((k, c) in now) {
                    val b = before[k] ?: continue
                    val dy = b.top - c.top
                    if (dy == 0) continue
                    c.animate().cancel(); c.alpha = 1f
                    c.translationY = dy.toFloat()
                    c.setTag(R.id.move_until, until)
                    c.animate().translationY(0f).setStartDelay(0).setDuration(ms).setInterpolator(EASE).start()
                }
                // Linhas novas dentro do grupo que abriu: fade e deslize curto, junto com o resto
                for (c in ins) enter(c, 0, ms)
                // Linhas que chegam de baixo (grupo fechando ou conteúdo subindo): sobem pela distância
                // que o conteúdo andou, em vez de aparecer de uma vez
                var n = 0
                val rise = 12 * lv.resources.displayMetrics.density
                for ((k, c) in now) {
                    if (k in before || c in ins) continue
                    c.animate().cancel()
                    if (enterNew) {
                        val delay = minOf(n * 15L, 120L); n++
                        c.alpha = 0f; c.translationY = rise
                        c.setTag(R.id.move_until, until + delay)
                        c.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(ms).setInterpolator(EASE).start()
                    } else if (shift < 0) {
                        c.alpha = 1f; c.translationY = -shift.toFloat()
                        c.setTag(R.id.move_until, until)
                        c.animate().translationY(0f).setStartDelay(0).setDuration(ms).setInterpolator(EASE).start()
                    }
                }
                // Linhas que saíram: a "foto" delas continua desenhada por cima da lista e desliza para
                // baixo com o resto (empurradas para fora da tela) ou some com fade no lugar (tiradas
                // pelo filtro ou pelo grupo que fechou)
                for ((_, b) in gone) {
                    val shot = b.shot ?: continue
                    if (b.top >= lv.height || b.top + b.height <= 0) { shot.recycle(); continue }
                    val d = android.graphics.drawable.BitmapDrawable(lv.resources, shot)
                    d.setBounds(b.left, b.top, b.left + shot.width, b.top + b.height)
                    lv.overlay.add(d)
                    val push = kind == Kind.OPEN && shift > 0
                    android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = if (push) ms else 150
                        interpolator = if (push) EASE else com.vidal.ttmldownloader.ui.Motion.effects(150)
                        addUpdateListener {
                            val f = it.animatedValue as Float
                            val y = if (push) (b.top + shift * f).toInt() else b.top
                            d.setBounds(b.left, y, b.left + shot.width, y + b.height)
                            d.alpha = if (push) 255 else (255 * (1f - f)).toInt()
                        }
                        addListener(object : android.animation.AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: android.animation.Animator) { lv.overlay.remove(d); shot.recycle() }
                        })
                        start()
                    }
                }
                for ((k, b) in before) if (k in now) b.shot?.recycle()
                return true
            }
        })
    }

    /**
     * Entrada da lista no primeiro desenho (abrindo o app com a lista guardada): as linhas da tela
     * sobem 16 dp com fade, uma depois da outra (25 ms entre elas, até 200 ms), em 350 ms.
     */
    fun entranceOnFirstDraw() {
        val lv = listView ?: return
        lv.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                lv.viewTreeObserver.removeOnPreDrawListener(this)
                val rise = 16 * lv.resources.displayMetrics.density
                var n = 0
                val now = android.os.SystemClock.uptimeMillis()
                for (i in 0 until lv.childCount) {
                    val c = lv.getChildAt(i)
                    if (c.getTag(R.id.anim_row) !is String) continue
                    val delay = minOf(n * 25L, 200L); n++
                    c.animate().cancel()
                    c.alpha = 0f; c.translationY = rise
                    c.setTag(R.id.move_until, now + 350 + delay)
                    c.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(350).setInterpolator(EASE).start()
                }
                return true
            }
        })
    }

    /**
     * "Foto" de uma linha. O desenho num Canvas de bitmap ignora o `clipToOutline` (as capas saíam
     * quadradas na foto): as views recortadas pelo contorno ficam de fora do desenho da linha e são
     * desenhadas depois, uma a uma, dentro do mesmo contorno arredondado.
     */
    private fun snapshot(row: View): android.graphics.Bitmap {
        val bmp = android.graphics.Bitmap.createBitmap(row.width, row.height, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        val clipped = ArrayList<View>()
        fun collect(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v !== row && v.clipToOutline && v.outlineProvider != null) { clipped += v; return }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
        }
        collect(row)
        val alphas = clipped.map { it.alpha }
        clipped.forEach { it.alpha = 0f }
        try { row.draw(cv) } finally { clipped.forEachIndexed { i, v -> v.alpha = alphas[i] } }
        val outline = android.graphics.Outline()
        val rect = android.graphics.Rect()
        for (v in clipped) {
            if (v.width <= 0 || v.height <= 0 || v.alpha <= 0f) continue
            // Posição da view dentro da linha (com os deslocamentos de cada nível)
            var x = 0f; var y = 0f; var p: View = v
            while (p !== row) {
                x += p.left + p.translationX - (if (p !== v) p.scrollX else 0)
                y += p.top + p.translationY - (if (p !== v) p.scrollY else 0)
                p = p.parent as? View ?: break
            }
            outline.setEmpty()
            v.outlineProvider.getOutline(v, outline)
            cv.save()
            cv.translate(x, y)
            if (outline.getRect(rect)) {
                val r = outline.radius
                cv.clipPath(android.graphics.Path().apply { addRoundRect(android.graphics.RectF(rect), r, r, android.graphics.Path.Direction.CW) })
            } else cv.clipRect(0, 0, v.width, v.height)
            if (v.alpha < 1f) cv.saveLayerAlpha(0f, 0f, v.width.toFloat(), v.height.toFloat(), (v.alpha * 255).toInt())
            v.draw(cv)
            cv.restore()
            if (v.alpha < 1f) cv.restore()
        }
        return bmp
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
