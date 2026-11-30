package com.vidal.ttmldownloader.ui.preview

import android.content.Context
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Capa e textos lado a lado no topo da tela de letra. A capa (quadrado de cantos arredondados) fica
 * à esquerda, com o tamanho fixo [coverSize], alinhada em cima com o título; os textos podem
 * passar da altura dela.
 *
 * Regra do título ([title]): até [MAX_LINES] linhas no tamanho cheio ([MAX_SP]); se não couber,
 * diminui de 1 em 1 sp até [MIN_SP]; se ainda não couber, termina em "…" (a tela mostra o título
 * inteiro ao segurar).
 */
internal class TitleBlock(
    ctx: Context,
    private val cover: View,
    private val text: View,
    private val title: TextView,
    private val gap: Int,
    private val coverSize: Int,
) : ViewGroup(ctx) {

    init {
        addView(cover)
        addView(text)
        title.maxLines = MAX_LINES
        // Sem o espaço extra da fonte em cima: o topo das letras fica na altura do topo da capa
        title.includeFontPadding = false
        title.ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun sp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v.toFloat(), resources.displayMetrics)

    /** Maior tamanho (de [MAX_SP] a [MIN_SP]) em que o título cabe em [MAX_LINES] linhas na largura [width]. */
    private fun fitTitle(width: Int) {
        val avail = width - title.paddingLeft - title.paddingRight
        if (avail <= 0) return
        val s = title.text ?: return
        val paint = TextPaint(title.paint)
        var px = sp(MIN_SP)
        for (size in MAX_SP downTo MIN_SP) {
            paint.textSize = sp(size)
            val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, avail)
                .setLineSpacing(title.lineSpacingExtra, title.lineSpacingMultiplier)
                .setIncludePad(title.includeFontPadding)
                .build()
            if (layout.lineCount <= MAX_LINES) { px = sp(size); break }
        }
        if (kotlin.math.abs(title.textSize - px) > 0.5f) title.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val side = coverSize
        val w = maxOf(0, width - gap - side)
        fitTitle(w)
        text.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        cover.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY))
        setMeasuredDimension(width, maxOf(side, text.measuredHeight))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val side = cover.measuredWidth
        cover.layout(0, 0, side, side)
        val x = side + gap
        text.layout(x, 0, x + text.measuredWidth, text.measuredHeight)
    }

    companion object {
        const val MAX_LINES = 2
        const val MAX_SP = 26
        const val MIN_SP = 20
    }
}
