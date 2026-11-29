package com.vidal.ttmldownloader

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * Destaque da primeira abertura: cobre a tela com preto a 50% e deixa um recorte redondo em volta
 * de [target]. O recorte começa do tamanho da tela e se fecha até o botão; depois aparece [label]
 * ao lado dele. Só o toque dentro do recorte passa ([onTap]); o resto da tela fica bloqueado.
 */
class Spotlight(ctx: Context, private val target: View, private val label: String, private val onTap: () -> Unit) : View(ctx) {

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x80000000.toInt(); style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = dp(2f) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, resources.displayMetrics)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.RIGHT
    }
    private val path = Path()
    private val here = IntArray(2)
    private val there = IntArray(2)

    /** Raio do recorte agora; negativo antes de a animação começar (usa o tamanho da tela). */
    private var radius = -1f
    /** Opacidade do texto (0 a 1), que aparece quando o recorte termina de fechar. */
    private var textAlpha = 0f

    init {
        isClickable = true
        contentDescription = "$label. Tap Settings to start."
    }

    /** Centro e raio final do recorte, relativos a esta tela. */
    private fun hole(): Triple<Float, Float, Float> {
        getLocationInWindow(here)
        target.getLocationInWindow(there)
        val cx = there[0] - here[0] + target.width / 2f
        val cy = there[1] - here[1] + target.height / 2f
        return Triple(cx, cy, maxOf(target.width, target.height) / 2f + dp(8f))
    }

    fun start() {
        // Espera a tela ter tamanho para saber de onde o recorte começa
        post {
            val (_, _, end) = hole()
            val from = Math.hypot(width.toDouble(), height.toDouble()).toFloat()
            ValueAnimator.ofFloat(from, end).apply {
                duration = 900
                startDelay = 250
                interpolator = DecelerateInterpolator(2f)
                addUpdateListener { radius = it.animatedValue as Float; invalidate() }
                start()
            }
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 300
                startDelay = 1050
                addUpdateListener { textAlpha = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val (cx, cy, end) = hole()
        val r = if (radius < 0) Math.hypot(width.toDouble(), height.toDouble()).toFloat() else radius
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        path.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.drawPath(path, shade)
        if (textAlpha > 0f) {
            ring.alpha = (textAlpha * 0xCC).toInt()
            canvas.drawCircle(cx, cy, end, ring)
            textPaint.alpha = (textAlpha * 255).toInt()
            val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(label, cx - end - dp(12f), baseline, textPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val (cx, cy, end) = hole()
            val dx = e.x - cx; val dy = e.y - cy
            if (dx * dx + dy * dy <= end * end) { performClick(); onTap() }
        }
        return true // o resto da tela fica bloqueado
    }

    override fun performClick(): Boolean = super.performClick()
}
