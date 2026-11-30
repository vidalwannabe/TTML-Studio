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
 * à esquerda, alinhada em cima com o título. O lado dela é a altura dos textos até a base da pill de
 * formato ([anchor]) como se o título tivesse 2 linhas: com título de 2 linhas, a base da capa fica
 * na altura da base da pill; com 1 linha, a capa tem o mesmo tamanho (a pill fica mais acima). Sem
 * pill, o lado é [coverSize].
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
    anchor: View? = null,
) : ViewGroup(ctx) {

    /** Pill de formato: a base da capa fica na altura da base dela. Trocada com a letra nova. */
    var anchor: View? = anchor
        set(v) { field = v; requestLayout() }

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

    /** Mede os textos ao lado de uma capa de lado [side]. */
    private fun measureText(width: Int, side: Int) {
        val w = maxOf(0, width - gap - side)
        fitTitle(w)
        text.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }

    /**
     * Lado da capa pelos textos já medidos: do topo até a base da [anchor] (somando as views da
     * coluna até a fileira dela, com as margens), mais uma linha de título quando ele tem só uma.
     */
    private fun sideFromText(width: Int): Int {
        val pill = anchor ?: return coverSize
        val col = text as? android.widget.LinearLayout ?: return coverSize
        val row = pill.parent as? View ?: return coverSize
        var y = col.paddingTop
        for (i in 0 until col.childCount) {
            val c = col.getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as? MarginLayoutParams
            if (c === row) { y += (lp?.topMargin ?: 0) + pill.measuredHeight; break }
            y += (lp?.topMargin ?: 0) + c.measuredHeight + (lp?.bottomMargin ?: 0)
        }
        val layout = title.layout
        if (layout != null && layout.lineCount == 1) y += layout.getLineBottom(0) - layout.getLineTop(0)
        // Nunca menor que 72 dp nem maior que 45% da largura (títulos longos com fonte pequena)
        val dp = resources.displayMetrics.density
        return y.coerceIn((72 * dp).toInt(), maxOf((72 * dp).toInt(), (width * 0.45f).toInt()))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // A largura dos textos depende da capa e a capa, da altura dos textos: duas passadas
        // (começando pelo lado da última medida) bastam para estabilizar
        var side = if (lastSide > 0) lastSide else coverSize
        for (pass in 0 until 3) {
            measureText(width, side)
            val next = sideFromText(width)
            if (kotlin.math.abs(next - side) <= 1) break
            side = next
            if (pass == 2) measureText(width, side)
        }
        lastSide = side
        cover.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY))
        setMeasuredDimension(width, maxOf(side, text.measuredHeight))
    }

    private var lastSide = 0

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
