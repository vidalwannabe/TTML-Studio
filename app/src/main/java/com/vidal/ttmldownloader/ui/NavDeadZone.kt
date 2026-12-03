package com.vidal.ttmldownloader.ui

import android.app.Activity
import android.os.Build
import android.util.TypedValue
import android.view.MotionEvent
import android.view.WindowInsets

/**
 * Zona morta na base da tela: um toque que começa na faixa da barra de navegação do Android (mais
 * uma folga de 8 dp) não chega ao app, do começo ao fim do gesto. Assim, o gesto de voltar para a
 * tela inicial ou trocar de app não toca na música, no grupo ou no botão que está embaixo dele.
 * O cartão de download fica 12 dp acima da barra, fora da zona.
 */
class NavDeadZone(private val a: Activity) {

    private var blocking = false

    /** Chamar no começo de `dispatchTouchEvent`: true = o toque é da zona morta e não deve seguir. */
    fun swallow(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val h = a.window.decorView.height
            val loc = IntArray(2)
            a.window.decorView.getLocationOnScreen(loc)
            val wy = e.rawY - loc[1]
            blocking = h > 0 && wy >= h - zone()
        }
        val b = blocking
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) blocking = false
        return b
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()

    /** Altura da zona: a barra de navegação (pelo menos 16 dp, como a barra de gestos) mais 8 dp. */
    @Suppress("DEPRECATION")
    private fun zone(): Int {
        val ins = a.window.decorView.rootWindowInsets
        val nav = when {
            ins == null -> 0
            Build.VERSION.SDK_INT >= 30 -> ins.getInsets(WindowInsets.Type.navigationBars()).bottom
            else -> ins.systemWindowInsetBottom
        }
        return maxOf(nav, dp(16)) + dp(8)
    }
}
