package com.vidal.ttmldownloader.ui.preview

import android.content.Context
import android.graphics.Canvas
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.widget.TextView

/**
 * Linha da letra na tela de letra. Com [fillTo] (a animação das letras word synced), a linha é
 * desenhada duas vezes: inteira na cor do texto e, por cima, na cor [fillColor] recortada até o
 * ponto do canto, que pode cair no meio de uma letra. O texto não é refeito a cada passo, então
 * as letras não mudam de posição nem parecem crescer.
 */
internal class KaraokeLine(ctx: Context) : TextView(ctx) {

    /** Até onde vai a cor de destaque, em caracteres (com fração); negativo = sem preenchimento. */
    var fillTo = -1f
        set(v) { if (field != v) { field = v; invalidate() } }

    var fillColor = 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: return
        val n = text.length
        if (fillTo <= 0f || n == 0) return
        val pos = fillTo.coerceAtMost(n.toFloat())
        val i = pos.toInt()
        val frac = pos - i
        val last = l.getLineForOffset(i)
        val paint = this.paint
        val old = paint.color
        paint.color = fillColor
        canvas.save()
        canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
        for (line in 0..last) {
            val top = l.getLineTop(line).toFloat()
            val bottom = l.getLineBottom(line).toFloat()
            val left = l.getLineLeft(line)
            val right = if (line < last) l.getLineRight(line) else {
                // Ponto do canto: entre o começo desta letra e o da próxima (ou o fim da linha)
                val x0 = l.getPrimaryHorizontal(i)
                val x1 = if (i + 1 <= n && l.getLineForOffset(minOf(i + 1, n)) == line && i + 1 <= l.getLineEnd(line)) l.getPrimaryHorizontal(i + 1) else l.getLineRight(line)
                x0 + (maxOf(x1, x0) - x0) * frac
            }
            if (right <= left) continue
            canvas.save()
            canvas.clipRect(left, top, right, bottom)
            l.draw(canvas)
            canvas.restore()
        }
        canvas.restore()
        paint.color = old
    }

    /** Vocal de fundo: mais fraco, nas duas camadas (a cor do texto e a de destaque). */
    class Dim : CharacterStyle() {
        override fun updateDrawState(tp: TextPaint) { tp.alpha = (tp.alpha * 0.6f).toInt() }
    }
}
