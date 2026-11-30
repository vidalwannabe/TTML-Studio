package com.vidal.ttmldownloader.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Checkable

/**
 * Chave liga/desliga desenhada pelo app, no estilo Material 3 Expressive. Medidas (dp):
 * trilho 52 × 32 (cantos de 16), contorno de 2 quando desligada; bolinha de 16 desligada, 24
 * ligada e 28 enquanto o dedo está nela; centro da bolinha a 16 da borda esquerda (desligada) ou
 * 16 da direita (ligada); visto de 16 dentro da bolinha ligada.
 *
 * Movimento, do toque ao fim:
 * 1. Dedo encosta (na chave ou em qualquer lugar da linha): a bolinha cresce para 28 em 150 ms
 *    (mola de efeito, sem passar do ponto).
 * 2. Dedo solta: a bolinha desliza para o outro lado em ~300 ms (mola espacial, passa de leve do
 *    ponto e volta) e, no caminho, vai do tamanho de pressionada para o tamanho do novo estado.
 * 3. Cores: trilho, contorno e bolinha trocam de cor entre 35% e 65% do caminho (curva suave), ou
 *    seja, no meio do trajeto, não no começo.
 * 4. Visto: aparece entre 50% e 85% do caminho, crescendo de 40% para 100% do tamanho; ao desligar,
 *    some no caminho inverso.
 * 5. Toque curto: uma vibração leve no momento da troca.
 * Sem a mancha cinza de toque do Android.
 */
class ToggleSwitch(ctx: Context, private val p: Palette, private val check: Drawable?) : View(ctx), Checkable {

    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private var checked = false
    /** Onde a bolinha está: 0 = desligada, 1 = ligada (pode passar um pouco de 0 e 1 na mola). */
    private var t = 0f
    /** Quanto o dedo está apertando: 0 = solta, 1 = apertada (bolinha de 28 dp). */
    private var press = 0f
    private var anim: ValueAnimator? = null
    private var pressAnim: ValueAnimator? = null
    private var pressedNow = false
    var onCheckedChange: ((Boolean) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        // O toque é da linha inteira ([Ui.switchRow] chama [toggle]): a chave só mostra o aperto
        // da linha (a bolinha cresce com o dedo em qualquer lugar dela)
        isClickable = false
        isFocusable = false
        isDuplicateParentStateEnabled = true
        background = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(dp(52f).toInt(), widthMeasureSpec), resolveSize(dp(32f).toInt(), heightMeasureSpec))
    }

    override fun isChecked() = checked

    /** Muda sem animação nem aviso (montagem da tela, ou a chave voltando depois de uma permissão negada). */
    override fun setChecked(c: Boolean) {
        if (checked == c && anim == null) return
        anim?.cancel(); anim = null
        checked = c
        t = if (c) 1f else 0f
        invalidate()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
    }

    override fun toggle() {
        if (!isEnabled) return
        checked = !checked
        performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        anim?.cancel()
        val target = if (checked) 1f else 0f
        if (!isLaidOut) { t = target; invalidate() } else anim = ValueAnimator.ofFloat(t, target).apply {
            duration = 300
            interpolator = Motion.spatial(300)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
        onCheckedChange?.invoke(checked)
    }

    /** Dedo encostou ou soltou (na chave ou na linha dela): a bolinha cresce ou volta. */
    override fun drawableStateChanged() {
        super.drawableStateChanged()
        val now = drawableState.contains(android.R.attr.state_pressed) && isEnabled
        if (now == pressedNow) return
        pressedNow = now
        pressAnim?.cancel()
        val ms = if (now) 150L else 250L
        pressAnim = ValueAnimator.ofFloat(press, if (now) 1f else 0f).apply {
            duration = ms
            interpolator = if (now) Motion.effects(ms) else Motion.spatial(ms)
            addUpdateListener { press = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun mix(a: Int, b: Int, f: Float): Int {
        val k = f.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 0xFF) + (((b shr s) and 0xFF) - ((a shr s) and 0xFF)) * k).toInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }

    /** Curva suave entre [from] e [to] (0 antes, 1 depois). */
    private fun smooth(x: Float, from: Float, to: Float): Float {
        val k = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return k * k * (3 - 2 * k)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val tw = dp(52f); val th = dp(32f)
        val left = (w - tw) / 2; val top = (h - th) / 2
        val c = smooth(t, 0.35f, 0.65f)
        // Trilho: contorno forte desligado, cheio na cor principal ligado
        rect.set(left, top, left + tw, top + th)
        paint.style = Paint.Style.FILL
        paint.color = mix(p.surfaceVariant, p.primary, c)
        canvas.drawRoundRect(rect, th / 2, th / 2, paint)
        if (c < 1f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2f)
            paint.color = mix(p.outlineStrong, p.primary, c)
            rect.inset(dp(1f), dp(1f))
            canvas.drawRoundRect(rect, th / 2 - dp(1f), th / 2 - dp(1f), paint)
        }
        // Bolinha: tamanho do estado (16 → 24) e, apertada, 28; o centro anda de 16 a 36 dp
        val base = dp(16f) + dp(8f) * smooth(t, 0f, 1f)
        val size = base + (dp(28f) - base) * press
        val cx = left + dp(16f) + dp(20f) * t
        val cy = top + th / 2
        paint.style = Paint.Style.FILL
        // Desligada e apertada, a bolinha clareia um pouco (o "pressed" do M3)
        val offColor = mix(p.outlineStrong, p.onSurfaceVariant, press * 0.6f)
        paint.color = mix(offColor, p.onPrimary, c)
        canvas.drawCircle(cx, cy, size / 2, paint)
        // Visto: aparece depois da troca de cor, crescendo
        val icon = check ?: return
        val k = smooth(t, 0.5f, 0.85f)
        if (k > 0f) {
            val s = dp(16f) * (0.4f + 0.6f * k)
            icon.setBounds((cx - s / 2).toInt(), (cy - s / 2).toInt(), (cx + s / 2).toInt(), (cy + s / 2).toInt())
            icon.setTint(p.primary)
            icon.alpha = (255 * k).toInt()
            icon.draw(canvas)
        }
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = checked
    }
}
