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
 * Chave liga/desliga desenhada pelo app, no estilo Material 3: trilho de 52 × 32 dp, cheio quando
 * ligada e com contorno quando desligada; bolinha de 16 dp desligada e de 24 dp com um visto
 * ligada. A bolinha desliza com uma mola e cresce no caminho; a cor do trilho, a da bolinha e o
 * visto trocam no meio do trajeto (antes, tudo trocava no começo e só a bolinha andava). Sem a
 * mancha cinza de toque do Android.
 */
class ToggleSwitch(ctx: Context, private val p: Palette, private val check: Drawable?) : View(ctx), Checkable {

    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private var checked = false
    /** Onde a bolinha está: 0 = desligada, 1 = ligada. */
    private var t = 0f
    private var anim: ValueAnimator? = null
    var onCheckedChange: ((Boolean) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { toggle() }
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
            duration = 350
            interpolator = Motion.spatial(350)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
        onCheckedChange?.invoke(checked)
    }

    private fun mix(a: Int, b: Int, f: Float): Int {
        val k = f.coerceIn(0f, 1f)
        fun ch(s: Int) = ((a shr s and 0xFF) + ((b shr s and 0xFF) - (a shr s and 0xFF)) * k).toInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }

    /** Troca das cores no meio do trajeto: começa em 40% e termina em 60% do caminho. */
    private fun mid(x: Float) = ((x - 0.4f) / 0.2f).coerceIn(0f, 1f)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val tw = dp(52f); val th = dp(32f)
        val left = (w - tw) / 2; val top = (h - th) / 2
        val c = mid(t)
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
        // Bolinha: anda de 16 dp (centro, desligada) a 36 dp (ligada) e cresce de 16 para 24 dp
        val size = dp(16f) + dp(8f) * t
        val cx = left + dp(16f) + dp(20f) * t
        val cy = top + th / 2
        paint.style = Paint.Style.FILL
        paint.color = mix(p.outlineStrong, p.onPrimary, c)
        canvas.drawCircle(cx, cy, size / 2, paint)
        // Visto: aparece junto com a troca de cor
        val icon = check ?: return
        if (c > 0f) {
            val s = dp(14f) * (0.6f + 0.4f * c)
            icon.setBounds((cx - s / 2).toInt(), (cy - s / 2).toInt(), (cx + s / 2).toInt(), (cy + s / 2).toInt())
            icon.setTint(p.primary)
            icon.alpha = (255 * c).toInt()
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
