package com.vidal.ttmldownloader

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/**
 * Cores do app. No Android 12 ou mais novo, usa as cores do papel de parede (Material You);
 * nos mais antigos, uma paleta própria em roxo. Tem versão clara e escura.
 */
class Palette(ctx: Context) {
    val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val dynamic = Build.VERSION.SDK_INT >= 31

    private fun pick(light: Int, dark: Int) = if (this.dark) dark else light
    private val sys = { id: Int -> ctx.getColor(id) }

    /** Tweak "Pure black": no modo escuro, fundo preto puro (telas AMOLED). */
    private val black = dark && ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean("black", false)

    // Fundo do tema claro um tom mais escuro que os cartões (brancos), para os blocos se destacarem
    val bg = if (black) 0xFF000000.toInt()
        else if (dynamic) sys(pick(android.R.color.system_neutral2_100, android.R.color.system_neutral1_900)) else pick(0xFFE6E4EF.toInt(), 0xFF121218.toInt())
    // Com o preto puro, os cartões ficam um pouco mais claros que o fundo para continuarem visíveis
    val surface = if (black) (if (dynamic) sys(android.R.color.system_neutral1_900) else 0xFF17161D.toInt())
        else if (dynamic) pick(0xFFFFFFFF.toInt(), sys(android.R.color.system_neutral1_800)) else pick(0xFFFFFFFF.toInt(), 0xFF1D1C25.toInt())
    val surfaceVariant = if (dynamic) sys(pick(android.R.color.system_neutral2_50, android.R.color.system_neutral2_700)) else pick(0xFFEEECF6.toInt(), 0xFF2B2A35.toInt())
    val onSurface = if (dynamic) sys(pick(android.R.color.system_neutral1_900, android.R.color.system_neutral1_50)) else pick(0xFF1B1A22.toInt(), 0xFFE6E4EF.toInt())
    val onSurfaceVariant = if (dynamic) sys(pick(android.R.color.system_neutral2_600, android.R.color.system_neutral2_200)) else pick(0xFF5F5D6C.toInt(), 0xFFAAA8B8.toInt())
    val outline = if (dynamic) sys(pick(android.R.color.system_neutral2_200, android.R.color.system_neutral2_600)) else pick(0xFFDAD8E4.toInt(), 0xFF3B3A47.toInt())
    val primary = if (dynamic) sys(pick(android.R.color.system_accent1_600, android.R.color.system_accent1_200)) else pick(0xFF5B47DB.toInt(), 0xFFC5BCFF.toInt())
    val onPrimary = if (dynamic) sys(pick(android.R.color.system_accent1_0, android.R.color.system_accent1_800)) else pick(0xFFFFFFFF.toInt(), 0xFF2A1E84.toInt())
    val primaryContainer = if (dynamic) sys(pick(android.R.color.system_accent1_100, android.R.color.system_accent1_700)) else pick(0xFFE5DFFF.toInt(), 0xFF3E31A6.toInt())
    /** Fundo do chip escolhido: um tom acima do primaryContainer, para destacar dos chips brancos. */
    val chipSelected = if (dynamic) sys(pick(android.R.color.system_accent1_200, android.R.color.system_accent1_600)) else pick(0xFFCFC6FF.toInt(), 0xFF4F42BD.toInt())
    val onPrimaryContainer = if (dynamic) sys(pick(android.R.color.system_accent1_900, android.R.color.system_accent1_100)) else pick(0xFF1C1263.toInt(), 0xFFE5DFFF.toInt())

    // Cores dos status: fixas, para "deu certo", "aviso" e "erro" sempre quererem dizer a mesma coisa.
    val success = pick(0xFF1B7F4E.toInt(), 0xFF7BD9A6.toInt())
    val successContainer = pick(0xFFD9F3E4.toInt(), 0xFF133B2A.toInt())
    val info = pick(0xFF0A6F8C.toInt(), 0xFF84D4EA.toInt())
    val infoContainer = pick(0xFFD5EFF7.toInt(), 0xFF0F3542.toInt())
    val warning = pick(0xFF9A5B00.toInt(), 0xFFF4C077.toInt())
    val warningContainer = pick(0xFFFBEBD3.toInt(), 0xFF3F2C0C.toInt())
    val error = pick(0xFFBA1A1A.toInt(), 0xFFFFB4AB.toInt())
    val errorContainer = pick(0xFFFFDAD6.toInt(), 0xFF5C1716.toInt())
    /** Instrumental (rosa). */
    val pink = pick(0xFFA3376E.toInt(), 0xFFFFB0D3.toInt())
    val pinkContainer = pick(0xFFFFD9E8.toInt(), 0xFF5A1D3D.toInt())
}

/** Um par de cores: fundo e frente (texto ou ícone). */
data class Tone(val container: Int, val content: Int)

/** Peças da tela, feitas em código (o app não usa bibliotecas além do Android). */
class Ui(val ctx: Context, val p: Palette) {

    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    companion object {
        /** Raio do destaque de toque das linhas nos cartões de toggles: 28 (cartão) − 8 (margem). */
        const val ROW_RADIUS = 20
    }

    fun dp(v: Number): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun alpha(color: Int, a: Float): Int = (color and 0x00FFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24)

    fun rounded(color: Int, radiusDp: Number, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    /** Fundo arredondado que mostra o "toque" (ripple) na cor do texto. */
    fun touchable(color: Int, radiusDp: Number, rippleOn: Int = p.onSurface, stroke: Int? = null): Drawable =
        RippleDrawable(ColorStateList.valueOf(alpha(rippleOn, 0.14f)), rounded(color, radiusDp, stroke), rounded(0xFFFFFFFF.toInt(), radiusDp))

    fun text(s: CharSequence, sp: Float = 15f, color: Int = p.onSurface, face: Typeface? = null): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (face != null) typeface = face
        setLineSpacing(0f, 1.12f)
    }

    fun icon(res: Int, color: Int, sizeDp: Int = 24): ImageView = ImageView(ctx).apply {
        setImageDrawable(ctx.getDrawable(res)!!.mutate().apply { setTint(color) })
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** Círculo colorido com um ícone no meio (usado na lista e nos cartões). */
    fun badge(res: Int, tone: Tone, sizeDp: Int = 40, iconDp: Int = 20): ImageView = ImageView(ctx).apply {
        setImageDrawable(ctx.getDrawable(res)!!.mutate().apply { setTint(tone.content) })
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(tone.container) }
        val pad = (dp(sizeDp) - dp(iconDp)) / 2
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun vertical(): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    fun horizontal(): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight)

    fun space(dpH: Int): View = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(dpH)) }

    fun hgap(dpW: Int): View = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(dpW), 1) }

    // ---------------------------------------------------------------- popups

    /**
     * Popup no estilo do app: cantos arredondados (28 dp, como os cartões), fundo surface e textos
     * e botões na paleta do app, nos temas claro e escuro. Use no lugar de AlertDialog.Builder:
     * o [android.app.AlertDialog.Builder.show] dele já aplica o estilo.
     */
    fun dialog(): android.app.AlertDialog.Builder = AppDialog(this)

    private class AppDialog(private val ui: Ui) : android.app.AlertDialog.Builder(
        ui.ctx,
        if (ui.p.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert,
    ) {
        override fun show(): android.app.AlertDialog {
            val d = create()
            ui.styleDialog(d)
            d.show()
            ui.styleDialogContent(d)
            return d
        }
    }

    /** Fundo arredondado na cor dos cartões (antes de mostrar). */
    fun styleDialog(d: android.app.Dialog) {
        d.window?.setWindowAnimations(R.style.DialogAnim)
        d.window?.setBackgroundDrawable(android.graphics.drawable.InsetDrawable(rounded(p.surface, 28), dp(16), dp(24), dp(16), dp(24)))
    }

    /** Cores do título, da mensagem e dos botões (depois de mostrar, quando eles existem). */
    fun styleDialogContent(d: android.app.AlertDialog) {
        val titleId = ctx.resources.getIdentifier("alertTitle", "id", "android")
        if (titleId != 0) d.findViewById<TextView>(titleId)?.apply { setTextColor(p.onSurface); typeface = medium }
        d.findViewById<TextView>(android.R.id.message)?.setTextColor(p.onSurfaceVariant)
        for (which in intArrayOf(android.content.DialogInterface.BUTTON_POSITIVE, android.content.DialogInterface.BUTTON_NEGATIVE, android.content.DialogInterface.BUTTON_NEUTRAL)) {
            d.getButton(which)?.apply { setTextColor(p.primary); isAllCaps = false; typeface = medium }
        }
    }

    // ---------------------------------------------------------------- barras do sistema

    /** Espaço ocupado pelas barras do sistema (e pelo teclado, embaixo), em pixels. */
    class Bars(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /**
     * Barra de status e barra de navegação transparentes, com a tela desenhada de borda a borda
     * (a tela usa [onInsets] para não ficar embaixo delas). Ícones escuros no tema claro e claros
     * no escuro. Sem o contraste forçado da barra de navegação (Android 10+), que a deixaria
     * translúcida na navegação por 3 botões. Chame depois do setContentView.
     */
    fun edgeToEdge(a: android.app.Activity) {
        val w = a.window
        w.statusBarColor = 0
        w.navigationBarColor = 0
        if (Build.VERSION.SDK_INT >= 29) {
            w.isNavigationBarContrastEnforced = false
            w.isStatusBarContrastEnforced = false
        }
        val light = !p.dark
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            w.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            legacyFlags(w.decorView, light)
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyFlags(decor: View, light: Boolean) {
        var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (light) f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        decor.systemUiVisibility = f
    }

    @Suppress("DEPRECATION")
    private fun legacyBars(ins: WindowInsets) =
        Bars(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)

    /**
     * Chama [apply] com o espaço das barras do sistema (status, navegação, recorte da câmera) e,
     * embaixo, do teclado aberto, sempre que ele mudar.
     */
    fun onInsets(v: View, apply: (Bars) -> Unit) {
        v.setOnApplyWindowInsetsListener { _, ins ->
            val b = if (Build.VERSION.SDK_INT >= 30) {
                val s = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = ins.getInsets(WindowInsets.Type.ime())
                Bars(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            } else legacyBars(ins)
            apply(b)
            ins
        }
        v.requestApplyInsets()
    }

    /** Cartão: fundo claro, cantos bem arredondados, espaço interno generoso. */
    fun card(): LinearLayout = vertical().apply {
        background = rounded(p.surface, 28)
        setPadding(dp(20), dp(18), dp(20), dp(18))
        layoutParams = lp().apply { bottomMargin = dp(12) }
    }

    /** Título de cartão com ícone à esquerda e, opcionalmente, algo à direita. */
    fun cardTitle(res: Int, title: String, trailing: View? = null): LinearLayout = horizontal().apply {
        addView(badge(res, Tone(p.primaryContainer, p.onPrimaryContainer), 36, 18))
        addView(hgap(12))
        addView(text(title, 17f, p.onSurface, medium), lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) addView(trailing)
    }

    /** Etiqueta pequena e arredondada (contagens e estados). */
    fun pill(s: String, tone: Tone): TextView = text(s, 12.5f, tone.content, medium).apply {
        background = rounded(tone.container, 50)
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }

    /** Botão grande, cheio, em formato de pílula. */
    fun primaryButton(label: String, res: Int): LinearLayout = button(label, res, Tone(p.primary, p.onPrimary), 56, 17f)

    /** Botão de cor suave (ações secundárias). */
    fun tonalButton(label: String, res: Int): LinearLayout = button(label, res, Tone(p.primaryContainer, p.onPrimaryContainer), 48, 15f)

    fun button(label: String, res: Int?, tone: Tone, heightDp: Int, sp: Float): LinearLayout = horizontal().apply {
        gravity = Gravity.CENTER
        isClickable = true; isFocusable = true
        minimumHeight = dp(heightDp)
        setPadding(dp(22), 0, dp(22), 0)
        setTone(this, tone)
        if (res != null) { addView(icon(res, tone.content, 20).apply { tag = "icon" }); addView(hgap(10)) }
        addView(text(label, sp, tone.content, medium).apply { tag = "label" })
    }

    /** Troca as cores (e, se quiser, o texto e o ícone) de um botão feito por [button], com animação ([toneTo]). */
    fun setTone(b: LinearLayout, tone: Tone, label: String? = null, res: Int? = null) {
        val labelView = b.findViewWithTag<TextView>("label")
        val iconView = b.findViewWithTag<ImageView>("icon")
        if (label != null) labelView?.text = label
        if (res != null) iconView?.setImageDrawable(ctx.getDrawable(res)!!.mutate())
        toneTo(b, tone, 50) { fg -> labelView?.setTextColor(fg); iconView?.drawable?.setTint(fg) }
    }

    /** Duração das animações curtas de troca de estado (cores, aparecer e sumir). */
    val quick = 200L

    /**
     * Pinta [v] (fundo arredondado com toque) com [tone]. Se ele já estava pintado e está na tela,
     * a troca de cor é animada em [quick] ms; [content] recebe a cor da frente (texto ou ícone) a
     * cada passo. Na primeira vez, troca na hora.
     */
    fun toneTo(v: View, tone: Tone, radiusDp: Number, content: (Int) -> Unit) {
        val prev = v.getTag(R.id.tone_now) as? Tone
        v.setTag(R.id.tone_now, tone)
        (v.getTag(R.id.tone_anim) as? android.animation.Animator)?.cancel()
        if (prev == null || prev == tone || !v.isLaidOut || !v.isShown) {
            v.background = touchable(tone.container, radiusDp, tone.content)
            content(tone.content)
            return
        }
        val bg = rounded(prev.container, radiusDp)
        v.background = RippleDrawable(ColorStateList.valueOf(alpha(tone.content, 0.14f)), bg, rounded(0xFFFFFFFF.toInt(), radiusDp))
        val argb = android.animation.ArgbEvaluator()
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = quick
            addUpdateListener {
                val f = it.animatedValue as Float
                bg.setColor(argb.evaluate(f, prev.container, tone.container) as Int)
                content(argb.evaluate(f, prev.content, tone.content) as Int)
            }
            start()
        }
        v.setTag(R.id.tone_anim, anim)
    }

    /**
     * Mostra ou esconde [v] com fade (e, se quiser, um deslize de [slideDp] na vertical). Use só
     * esta função para mudar a visibilidade de [v] (ela guarda o estado pedido por último).
     */
    fun fade(v: View, show: Boolean, slideDp: Int = 0) {
        val target = v.getTag(R.id.fade_target) as? Boolean ?: (v.visibility == View.VISIBLE)
        if (target == show) return
        v.setTag(R.id.fade_target, show)
        v.animate().cancel()
        if (!v.isLaidOut && !v.isShown) { v.visibility = if (show) View.VISIBLE else View.GONE; v.alpha = 1f; v.translationY = 0f; return }
        if (show) {
            if (v.visibility != View.VISIBLE) { v.alpha = 0f; v.translationY = -dp(slideDp).toFloat(); v.visibility = View.VISIBLE }
            v.animate().alpha(1f).translationY(0f).setDuration(quick).withEndAction(null).start()
        } else {
            v.animate().alpha(0f).translationY(-dp(slideDp).toFloat()).setDuration(quick * 3 / 4)
                .withEndAction { v.visibility = View.GONE; v.alpha = 1f; v.translationY = 0f }.start()
        }
    }

    /** Pequeno "pulo" de escala, para chamar atenção para uma troca (chip escolhido, ícone que mudou). */
    fun pulse(v: View) {
        v.animate().cancel()
        v.scaleX = 0.88f; v.scaleY = 0.88f
        v.animate().scaleX(1f).scaleY(1f).setDuration(quick).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
    }

    /** Botão só de texto, na cor principal. */
    fun textButton(label: String): TextView = text(label, 15f, p.primary, medium).apply {
        isClickable = true; isFocusable = true
        background = touchable(0x00000000, 50, p.primary)
        setPadding(dp(14), dp(8), dp(14), dp(8))
    }

    /** Linha com título, explicação e uma chave liga/desliga. Toque em qualquer lugar da linha. */
    fun switchRow(title: String, subtitle: CharSequence, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val sw = Switch(ctx).apply {
            isChecked = checked
            // Chave desenhada aqui, no estilo Material 3: trilho cheio quando ligada,
            // contorno e bolinha menor quando desligada.
            val on = intArrayOf(android.R.attr.state_checked)
            trackDrawable = android.graphics.drawable.StateListDrawable().apply {
                addState(on, GradientDrawable().apply {
                    setColor(p.primary); cornerRadius = dp(16).toFloat(); setSize(dp(52), dp(32))
                })
                addState(intArrayOf(), GradientDrawable().apply {
                    setColor(p.surfaceVariant); setStroke(dp(2), p.onSurfaceVariant)
                    cornerRadius = dp(16).toFloat(); setSize(dp(52), dp(32))
                })
            }
            // Contorno fino só na bolinha (o trilho fica como está): a bolinha branca da chave
            // ligada não some sobre o cartão branco, nos dois estados e nos dois temas.
            // A bolinha fica numa área de 26 x 32 dp nos dois estados (2 x 26 = 52, a largura do
            // trilho) e sem "padding": com o InsetDrawable de antes, o Android descontava o inset
            // da largura da bolinha, a medida mudava com o estado e a chave saía cortada.
            fun knob(color: Int, size: Int) = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(color); setSize(dp(size), dp(size))
                    setStroke(maxOf(1, dp(1.5)), alpha(p.onSurfaceVariant, 0.45f))
                },
            )).apply { setLayerInset(0, dp((26 - size) / 2.0), dp((32 - size) / 2.0), dp((26 - size) / 2.0), dp((32 - size) / 2.0)) }
            thumbDrawable = android.graphics.drawable.StateListDrawable().apply {
                addState(on, knob(p.onPrimary, 24))
                addState(intArrayOf(), knob(p.onSurfaceVariant, 16))
            }
            thumbTintList = null
            trackTintList = null
            showText = false
            switchMinWidth = dp(52)
            // Vibração leve ao ligar e desligar
            setOnCheckedChangeListener { v, c -> v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); onChange(c) }
        }
        return horizontal().apply {
            isClickable = true
            // Destaque de toque arredondado, com os cantos paralelos aos do cartão: o cartão de
            // toggles ([toggleCard]) tem 8 dp de margem e raio 28, então a linha tem raio 20. O
            // espaço interno (16 dp dos lados) deixa o texto e a chave alinhados como antes.
            background = touchable(0x00000000, ROW_RADIUS)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { sw.toggle() }
            addView(vertical().apply {
                addView(text(title, 15.5f, p.onSurface, medium))
                addView(text(subtitle, 13.5f, p.onSurfaceVariant))
            }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(hgap(12))
            addView(sw)
        }
    }

    /** Deixa uma linha de [switchRow] cinza e sem resposta ao toque (ou volta ao normal). */
    fun setRowEnabled(row: LinearLayout, enabled: Boolean) {
        val target = if (enabled) 1f else 0.38f
        if (row.isLaidOut) row.animate().alpha(target).setDuration(quick).start() else row.alpha = target
        row.isEnabled = enabled
        row.isClickable = enabled
        for (i in 0 until row.childCount) (row.getChildAt(i) as? Switch)?.isEnabled = enabled
    }

    /**
     * Cartão de linhas tocáveis (toggles): a mesma margem de 8 dp nos quatro lados. Use
     * [addRow] para pôr as linhas, com um pequeno espaço entre elas.
     */
    fun toggleCard(): LinearLayout = card().apply { setPadding(dp(8), dp(8), dp(8), dp(8)) }

    /** Põe [row] no cartão de [toggleCard], com 4 dp de espaço depois da linha anterior. */
    fun addRow(card: LinearLayout, row: View) {
        card.addView(row, lp().apply { if (card.childCount > 0) topMargin = dp(4) })
    }

    /** Linha só com o título e a chave liga/desliga (sem explicação). */
    fun switchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout =
        switchRow(title, "", checked, onChange).apply {
            // tira a linha de explicação vazia
            ((getChildAt(0) as LinearLayout).getChildAt(1)).visibility = View.GONE
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

    /** Título de seção (como "Sources" e "Tweaks" na tela Settings). */
    fun sectionHeader(s: String): TextView = text(s, 14f, p.primary, medium).apply {
        setPadding(dp(6), dp(14), dp(6), dp(8))
        letterSpacing = 0.01f
    }

    /** Botão redondo só com ícone (voltar, fechar, engrenagem). */
    fun iconButton(res: Int, color: Int, description: String, fill: Int = 0x00000000, sizeDp: Int = 48): ImageView = ImageView(ctx).apply {
        setImageDrawable(ctx.getDrawable(res)!!.mutate().apply { setTint(color) })
        val pad = dp((sizeDp - 24) / 2)
        setPadding(pad, pad, pad, pad)
        background = touchable(fill, 50)
        contentDescription = description
        isClickable = true; isFocusable = true
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** Barra de cima das telas secundárias: botão (voltar ou fechar) e título. */
    fun topBar(res: Int, description: String, title: String, onClick: () -> Unit): LinearLayout = horizontal().apply {
        setPadding(dp(8), dp(14), dp(16), dp(6))
        addView(iconButton(res, p.onSurface, description).apply { setOnClickListener { onClick() } })
        addView(hgap(8))
        addView(text(title, 22f, p.onSurface, medium))
    }

    /** Caixinha de marcar arredondada, desenhada aqui para seguir as cores do app. */
    fun checkbox(checked: Boolean): ImageView = ImageView(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        setChecked(this, checked)
    }

    fun setChecked(box: ImageView, checked: Boolean) {
        if (checked) {
            box.setImageDrawable(ctx.getDrawable(R.drawable.ic_check)!!.mutate().apply { setTint(p.onPrimary) })
            box.background = rounded(p.primary, 7)
        } else {
            box.setImageDrawable(null)
            box.background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setStroke(dp(2), p.onSurfaceVariant) }
        }
        box.setPadding(dp(2), dp(2), dp(2), dp(2))
    }

    /** Campo de texto preenchido, sem a linha de baixo, com cantos arredondados. */
    fun field(hint: String, type: Int, value: String?): EditText = EditText(ctx).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or type
        setText(value ?: "")
        setSingleLine(true)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
        setTextColor(p.onSurface)
        setHintTextColor(p.onSurfaceVariant)
        background = rounded(p.surfaceVariant, 16)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = lp().apply { bottomMargin = dp(10) }
    }
}
