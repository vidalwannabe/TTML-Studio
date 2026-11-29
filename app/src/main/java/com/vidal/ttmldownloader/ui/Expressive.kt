package com.vidal.ttmldownloader.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.Interpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Movimento do M3 Expressive, sem bibliotecas: molas imitadas por uma curva de animação.
 *
 * [Spring] calcula a posição de uma mola amortecida ao longo da duração dada. A rigidez sai da
 * duração (a mola se acomoda bem no fim dela), então as durações já combinadas no app continuam
 * as mesmas; o [damping] decide quanto ela passa do ponto antes de parar (1 = não passa).
 */
object Motion {

    class Spring(private val damping: Float, durationMs: Long) : Interpolator {
        private val seconds = durationMs / 1000.0
        // Envoltória e^(−ζωt) chega a 0,1% no fim da duração
        private val w0 = if (damping < 1f) ln(1000.0) / (damping * seconds) else 9.2 / seconds
        private val wd = if (damping < 1f) w0 * sqrt(1.0 - damping * damping) else 0.0

        override fun getInterpolation(x: Float): Float {
            if (x >= 1f) return 1f
            if (x <= 0f) return 0f
            val t = x * seconds
            val v = if (damping < 1f) {
                1 - exp(-damping * w0 * t) * (cos(wd * t) + (damping * w0 / wd) * sin(wd * t))
            } else {
                1 - exp(-w0 * t) * (1 + w0 * t)
            }
            return v.toFloat()
        }
    }

    /** Mola de posição (grupos, cartão flutuante, deslizes): passa um pouco do ponto. */
    fun spatial(durationMs: Long) = Spring(0.8f, durationMs)

    /** Mola rápida e mais elástica (botões, seletores, pulos de escala). */
    fun bouncy(durationMs: Long) = Spring(0.6f, durationMs)

    /** Curva de efeito (cores, transparência): sem passar do ponto. */
    fun effects(durationMs: Long) = Spring(1f, durationMs)
}

/**
 * Fontes do M3 Expressive. Com a Roboto Flex embutida (assets/fonts/RobotoFlex.ttf), os títulos
 * ficam largos e grossos (eixos "wdth" e "wght"); sem ela, as fontes do sistema mais próximas.
 */
object Fonts {
    private const val FILE = "fonts/RobotoFlex.ttf"
    @Volatile private var hasFlex: Boolean? = null
    private val cache = HashMap<String, Typeface>()

    private fun flex(ctx: Context): Boolean = hasFlex ?: try {
        ctx.assets.open(FILE).close(); true
    } catch (_: Exception) { false }.also { hasFlex = it }

    @Synchronized
    private fun variable(ctx: Context, weight: Int, width: Int, fallback: Typeface): Typeface {
        if (!flex(ctx)) return fallback
        val key = "$weight/$width"
        cache[key]?.let { return it }
        val tf = try {
            Typeface.Builder(ctx.assets, FILE)
                .setFontVariationSettings("'wght' $weight, 'wdth' $width")
                .build()
        } catch (_: Exception) { null } ?: fallback
        cache[key] = tf
        return tf
    }

    /** Títulos grandes ("Songs", "Settings", título da música): largos e bem grossos. */
    fun display(ctx: Context): Typeface = variable(ctx, 800, 125, Typeface.create("sans-serif-black", Typeface.NORMAL))

    /** Títulos menores (barra fina, nome do app). */
    fun title(ctx: Context): Typeface = variable(ctx, 700, 115, Typeface.create("sans-serif", Typeface.BOLD))

    /** Números em destaque (resumo, porcentagem, ajuste de tempo). */
    fun numbers(ctx: Context): Typeface = variable(ctx, 750, 100, Typeface.create("sans-serif", Typeface.BOLD))
}

/** Span que troca a fonte (o TypefaceSpan com Typeface só existe no Android 9+). */
class FaceSpan(private val face: Typeface) : android.text.style.MetricAffectingSpan() {
    override fun updateDrawState(tp: android.text.TextPaint) { tp.typeface = face }
    override fun updateMeasureState(tp: android.text.TextPaint) { tp.typeface = face }
}

/**
 * Indicador de carregamento do M3 Expressive: uma forma de "sol" (borda ondulada) que gira e se
 * transforma em outras formas parecidas (biscoito, flor, pentágono suave). Anda sozinho enquanto
 * está na tela: cada desenho pede o próximo, e fora da tela (view escondida ou fora da janela)
 * nada é desenhado e ele para, sem animação presa na memória.
 */
class LoadingDrawable(color: Int, private val fill: Float = 1f) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    private val path = Path()
    private val start = SystemClock.uptimeMillis()

    /** Lóbulos e quanto eles saem do círculo (fração do raio). */
    private val shapes = arrayOf(8 to 0.12f, 4 to 0.18f, 10 to 0.07f, 5 to 0.13f, 6 to 0.10f)
    private val morph = Motion.bouncy(STEP_MS)

    fun setColor(c: Int) { paint.color = c; invalidateSelf() }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val t = SystemClock.uptimeMillis() - start
        val i = (t / STEP_MS).toInt()
        val f = morph.getInterpolation((t % STEP_MS) / STEP_MS.toFloat())
        val (k1, a1) = shapes[i % shapes.size]
        val (k2, a2) = shapes[(i + 1) % shapes.size]
        // Gira devagar o tempo todo e dá um giro extra a cada troca de forma
        val rot = Math.toRadians((t * 360.0 / 5000.0) + (i + f) * 72.0)
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val outer = min(b.width(), b.height()) / 2f * fill
        path.rewind()
        val n = 96
        for (s in 0..n) {
            val th = 2 * PI * s / n
            val r1 = 1 + a1 * cos(k1 * th)
            val r2 = 1 + a2 * cos(k2 * th)
            val r = (r1 + (r2 - r1) * f) / (1 + maxOf(a1, a2))
            val x = cx + (outer * r * cos(th + rot)).toFloat()
            val y = cy + (outer * r * sin(th + rot)).toFloat()
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
        if (isVisible) invalidateSelf()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object { private const val STEP_MS = 650L }
}

/**
 * Barra de progresso ondulada do M3 Expressive: a parte feita é uma onda que anda; a parte que
 * falta é uma linha reta, separada por um espaço, com um ponto no fim. Pausado ([waving] falso),
 * a onda se achata.
 */
class WavyProgress(ctx: Context) : View(ctx) {
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    private val stroke = dp(4f)
    private val active = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wave = Path()
    private val start = SystemClock.uptimeMillis()

    /** Progresso mostrado agora (0 a 1), que anda até o pedido com uma mola. */
    private var shown = 0f
    private var amp = 1f
    private var progressAnim: ValueAnimator? = null
    private var ampAnim: ValueAnimator? = null

    var waving = true
        set(v) {
            if (field == v) return
            field = v
            ampAnim?.cancel()
            ampAnim = ValueAnimator.ofFloat(amp, if (v) 1f else 0f).apply {
                duration = 350; interpolator = Motion.effects(350)
                addUpdateListener { amp = it.animatedValue as Float; invalidate() }
                start()
            }
        }

    fun setColors(activeColor: Int, trackColor: Int) {
        active.color = activeColor; dot.color = activeColor; track.color = trackColor; invalidate()
    }

    /** Muda o progresso (0 a 1), com animação se [animate]. */
    fun setProgress(f: Float, animate: Boolean) {
        val target = f.coerceIn(0f, 1f)
        progressAnim?.cancel()
        if (!animate || !isLaidOut) { shown = target; invalidate(); return }
        progressAnim = ValueAnimator.ofFloat(shown, target).apply {
            duration = 500; interpolator = Motion.spatial(500)
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(dp(12f).toInt(), heightMeasureSpec))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        progressAnim?.cancel(); ampAnim?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val cy = height / 2f
        val left = stroke / 2; val right = w - stroke / 2
        val gap = dp(4f) + stroke
        val x = left + (right - left) * shown
        val a = dp(3f) * amp
        val length = dp(40f)
        val t = SystemClock.uptimeMillis() - start
        val phase = (t % 1000L) / 1000f * length
        // Onda da parte feita
        if (shown > 0f) {
            wave.rewind()
            var px = left
            wave.moveTo(px, cy + a * sin(2 * PI * (px + phase) / length).toFloat())
            while (px < x) {
                px = minOf(x, px + dp(1.5f))
                wave.lineTo(px, cy + a * sin(2 * PI * (px + phase) / length).toFloat())
            }
            canvas.drawPath(wave, active)
        }
        // Linha da parte que falta e o ponto no fim
        val from = if (shown > 0f) x + gap else left
        if (from < right) canvas.drawLine(from, cy, right, cy, track)
        if (shown < 1f) canvas.drawCircle(right, cy, stroke / 2, dot)
        if (a > 0.01f && isShown) postInvalidateOnAnimation()
    }
}

/**
 * Slider do M3 Expressive: trilho grosso (16 dp) de cantos arredondados, alça em forma de barra
 * com um espaço em volta, e um ponto no fim do trilho. Com [centered], a parte ativa vai do meio
 * até a alça (ajuste de tempo: o meio é "sem ajuste").
 */
class ExpressiveSlider(ctx: Context) : View(ctx) {
    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    var max = 100
        set(v) { field = maxOf(1, v); progress = progress; invalidate() }
    var progress = 0
        set(v) { field = v.coerceIn(0, max); invalidate() }
    var centered = false
    /** Passo das ações de acessibilidade (rolar para frente e para trás). */
    var step = 1

    var onChange: ((Int, Boolean) -> Unit)? = null
    var onStart: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private var pressed = 0f
    private var pressAnim: ValueAnimator? = null

    init {
        isClickable = true; isFocusable = true
    }

    fun setColors(activeColor: Int, trackColor: Int) {
        activePaint.color = activeColor; handlePaint.color = activeColor; trackPaint.color = trackColor; invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(dp(44f).toInt(), heightMeasureSpec))
    }

    private val pad get() = dp(8f)
    private fun fraction() = progress / max.toFloat()
    private fun handleX() = pad + (width - 2 * pad) * fraction()

    /** Retângulo de cantos diferentes nas duas pontas (grandes por fora, pequenos junto da alça). */
    private fun bar(canvas: Canvas, l: Float, r: Float, rl: Float, rr: Float, paint: Paint) {
        if (r - l < 1f) return
        val top = height / 2f - dp(8f); val bottom = height / 2f + dp(8f)
        rect.set(l, top, r, bottom)
        val a = minOf(rl, (r - l) / 2); val b = minOf(rr, (r - l) / 2)
        path.rewind()
        path.addRoundRect(rect, floatArrayOf(a, a, b, b, b, b, a, a), Path.Direction.CW)
        canvas.drawPath(path, paint)
    }

    override fun onDraw(canvas: Canvas) {
        val big = dp(8f); val small = dp(2f)
        val hx = handleX()
        val gap = dp(6f)
        val left = pad; val right = width - pad
        val handleW = dp(4f) - dp(2f) * pressed
        if (centered) {
            val mid = (left + right) / 2
            if (hx >= mid) {
                bar(canvas, left, mid - dp(1f), big, small, trackPaint)
                bar(canvas, mid + dp(1f), hx - gap, small, small, activePaint)
                bar(canvas, hx + gap, right, small, big, trackPaint)
            } else {
                bar(canvas, left, hx - gap, big, small, trackPaint)
                bar(canvas, hx + gap, mid - dp(1f), small, small, activePaint)
                bar(canvas, mid + dp(1f), right, small, big, trackPaint)
            }
        } else {
            bar(canvas, left, hx - gap, big, small, activePaint)
            bar(canvas, hx + gap, right, small, big, trackPaint)
            // Ponto no fim do trilho
            if (right - (hx + gap) > dp(12f)) canvas.drawCircle(right - dp(6f), height / 2f, dp(2f), handlePaint)
        }
        val ht = height / 2f - dp(22f); val hb = height / 2f + dp(22f)
        rect.set(hx - handleW / 2, ht, hx + handleW / 2, hb)
        canvas.drawRoundRect(rect, handleW / 2, handleW / 2, handlePaint)
    }

    private fun press(on: Boolean) {
        pressAnim?.cancel()
        pressAnim = ValueAnimator.ofFloat(pressed, if (on) 1f else 0f).apply {
            duration = 200; interpolator = Motion.bouncy(200)
            addUpdateListener { pressed = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun valueAt(x: Float): Int {
        val f = ((x - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        return Math.round(f * max)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                press(true); onStart?.invoke()
                set(valueAt(e.x))
            }
            MotionEvent.ACTION_MOVE -> set(valueAt(e.x))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                set(valueAt(e.x)); press(false); onStop?.invoke()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun set(v: Int) {
        if (v == progress) return
        progress = v
        onChange?.invoke(progress, true)
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); pressAnim?.cancel() }

    // Acessibilidade: lido como um slider, com rolar para frente e para trás
    override fun getAccessibilityClassName(): CharSequence = android.widget.SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, max.toFloat(), progress.toFloat())
        if (isEnabled) {
            if (progress > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            if (progress < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val by = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> step
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -step
            else -> return super.performAccessibilityAction(action, arguments)
        }
        onStart?.invoke(); set(progress + by); onStop?.invoke()
        return true
    }
}
