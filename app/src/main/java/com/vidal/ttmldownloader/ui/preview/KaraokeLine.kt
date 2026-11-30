package com.vidal.ttmldownloader.ui.preview

import android.content.Context
import android.graphics.Canvas
import android.text.Layout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.widget.TextView
import kotlin.math.ceil

/**
 * Linha da letra na tela de letra. Com [fills] (a animação das letras word synced), a linha é
 * desenhada duas vezes: inteira na cor do texto e, por cima, na cor [fillColor], recortada nos
 * trechos já cantados. Cada trecho é um par (começo, fim) em caracteres, e o fim pode cair no meio
 * de uma letra. Os trechos podem estar em parágrafos diferentes (vocal principal e de fundo) e
 * respeitam o alinhamento de cada um. O texto não é refeito a cada passo, então as letras não mudam
 * de posição nem parecem crescer.
 */
internal class KaraokeLine(ctx: Context) : TextView(ctx) {

    /** Trechos preenchidos: começo e fim (em caracteres, com fração) de cada um; nulo = sem preenchimento. */
    var fills: FloatArray? = null
        set(v) { if (!(field contentEquals v)) { field = v; invalidate() } }

    var fillColor = 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: return
        val f = fills ?: return
        val n = text.length
        if (n == 0 || f.isEmpty()) return
        val paint = this.paint
        val old = paint.color
        paint.color = fillColor
        canvas.save()
        canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
        var k = 0
        while (k + 1 < f.size) {
            val s = f[k].coerceIn(0f, n.toFloat()); val e = f[k + 1].coerceIn(0f, n.toFloat())
            k += 2
            if (e <= s) continue
            val si = s.toInt()
            val ei = ceil(e.toDouble()).toInt().coerceAtMost(n)
            val l0 = l.getLineForOffset(si)
            val l1 = l.getLineForOffset(maxOf(si, ei - 1))
            for (line in l0..l1) {
                val top = l.getLineTop(line).toFloat()
                val bottom = l.getLineBottom(line).toFloat()
                val left = if (line == l0) x(l, line, s) else l.getLineLeft(line)
                val right = if (line == l1) x(l, line, e) else l.getLineRight(line)
                if (right <= left) continue
                canvas.save()
                canvas.clipRect(left, top, right, bottom)
                l.draw(canvas)
                canvas.restore()
            }
        }
        canvas.restore()
        paint.color = old
    }

    /** Posição horizontal de [pos] (com fração) na linha [line]: entre esta letra e a próxima. */
    private fun x(l: Layout, line: Int, pos: Float): Float {
        val i = pos.toInt()
        val frac = pos - i
        val end = l.getLineEnd(line)
        if (i >= end) return l.getLineRight(line)
        val x0 = l.getPrimaryHorizontal(i)
        val x1 = if (i + 1 < end) l.getPrimaryHorizontal(i + 1) else l.getLineRight(line)
        return x0 + (maxOf(x1, x0) - x0) * frac
    }

    /** Vocal de fundo: mais fraco, nas duas camadas (a cor do texto e a de destaque). */
    class Dim : CharacterStyle() {
        override fun updateDrawState(tp: TextPaint) { tp.alpha = (tp.alpha * 0.6f).toInt() }
    }
}
