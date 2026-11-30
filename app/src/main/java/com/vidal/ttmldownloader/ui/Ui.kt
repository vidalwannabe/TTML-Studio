package com.vidal.ttmldownloader.ui

import android.content.Context
import android.content.res.ColorStateList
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
import android.widget.TextView
import com.vidal.ttmldownloader.R

/** Um par de cores: fundo e frente (texto ou ícone). */
data class Tone(val container: Int, val content: Int)

/** Peças da tela, feitas em código (o app não usa bibliotecas além do Android). */
class Ui(val ctx: Context, val p: Palette) {

    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    /** Tipografia "emphasized" do M3 Expressive ([Fonts]): títulos grandes, títulos menores e números. */
    val display: Typeface by lazy { Fonts.display(ctx) }
    val titleFace: Typeface by lazy { Fonts.title(ctx) }
    val numbers: Typeface by lazy { Fonts.numbers(ctx) }

    companion object {
        /** Cantos dos grupos (M3 Expressive): grandes nas pontas, pequenos entre os itens. */
        const val BIG = 24
        const val SMALL = 6
        /** Espaço entre os itens de um grupo e entre grupos (dp). */
        const val GROUP_GAP = 3
        const val GROUPS_GAP = 10
        /** Marca dos grupos de [toggleCard]. */
        const val GROUP = "group"
    }

    fun dp(v: Number): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun alpha(color: Int, a: Float): Int = (color and 0x00FFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24)

    fun rounded(color: Int, radiusDp: Number, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    /** Cantos de um item num grupo (M3 Expressive): grandes nas pontas do grupo, pequenos entre os itens. */
    fun segmentRadii(index: Int, count: Int, bigDp: Number = 24, smallDp: Number = 6): FloatArray {
        val big = dp(bigDp).toFloat(); val small = dp(smallDp).toFloat()
        val top = if (index == 0) big else small
        val bottom = if (index == count - 1) big else small
        return floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
    }

    /**
     * Pinta [views] como um grupo do M3 Expressive: cada uma com o fundo de [colorOf] e cantos
     * grandes ([bigDp]) só nas pontas do grupo, pequenos ([smallDp]) entre elas. Uma só fica com
     * os quatro cantos grandes.
     */
    fun segment(views: List<View>, bigDp: Number = BIG, smallDp: Number = SMALL, colorOf: (View) -> Int) {
        val n = views.size
        views.forEachIndexed { i, v ->
            val r = if (n == 1) FloatArray(8) { dp(bigDp).toFloat() } else segmentRadii(i, n, bigDp, smallDp)
            v.background = touchableShape(colorOf(v), r)
        }
    }

    /** Como [segmentRadii], mas lado a lado (botões em grupo): pontas da esquerda e da direita. */
    fun segmentRadiiH(index: Int, count: Int, bigDp: Number = 50, smallDp: Number = 8): FloatArray {
        val big = dp(bigDp).toFloat(); val small = dp(smallDp).toFloat()
        val l = if (index == 0) big else small
        val r = if (index == count - 1) big else small
        return floatArrayOf(l, l, r, r, r, r, l, l)
    }

    /**
     * Botões em grupo (button group do M3 Expressive): [views] lado a lado, com [gapDp] entre eles,
     * cantos grandes nas pontas do grupo e pequenos entre os botões. Cada botão guarda o formato
     * (tag R.id.shape_radii): as trocas de cor de [toneTo] e [setTone] o mantêm. Cada um também
     * "aperta" ao ser tocado ([squish]).
     */
    fun buttonGroup(views: List<View>, gapDp: Int = 2, bigDp: Number = 50, smallDp: Number = 8): LinearLayout = horizontal().apply {
        views.forEachIndexed { i, v ->
            v.setTag(R.id.shape_radii, segmentRadiiH(i, views.size, bigDp, smallDp))
            (v.getTag(R.id.tone_now) as? Tone)?.let { t -> v.background = touchableShape(t.container, v.getTag(R.id.shape_radii) as FloatArray, t.content) }
            squish(v)
            val lp = (v.layoutParams as? LinearLayout.LayoutParams) ?: lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (i > 0) lp.leftMargin = dp(gapDp)
            addView(v, lp)
        }
    }

    /** Guarda os cantos de [radii] em [v]: as próximas trocas de cor ([toneTo]) usam esse formato. */
    fun shape(v: View, radii: FloatArray) { v.setTag(R.id.shape_radii, radii) }

    /**
     * O botão encolhe um pouco enquanto está sendo tocado e volta com uma mola (M3 Expressive).
     * Não atrapalha o toque: o clique continua com o botão.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    fun squish(v: View) {
        v.setOnTouchListener { view, e ->
            // Só botões: uma view que não é tocável não recebe o fim do toque e ficaria encolhida
            if (!view.isClickable) return@setOnTouchListener false
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> if (view.isEnabled) view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(120).setInterpolator(Motion.effects(120)).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(350).setInterpolator(Motion.bouncy(350)).start()
            }
            false
        }
    }

    /**
     * Texto com os números em destaque (tipografia "emphasized"): os números ficam na fonte
     * [numbers], [scale] vezes maiores e na cor [color] (sem cor, a do texto).
     */
    fun emphNumbers(s: String, scale: Float = 1.2f, color: Int? = null): CharSequence {
        val sb = android.text.SpannableStringBuilder(s)
        var i = 0
        while (i < s.length) {
            if (!s[i].isDigit()) { i++; continue }
            var j = i
            while (j < s.length && (s[j].isDigit() || ((s[j] == ',' || s[j] == '.') && j + 1 < s.length && s[j + 1].isDigit()))) j++
            sb.setSpan(FaceSpan(numbers), i, j, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(android.text.style.RelativeSizeSpan(scale), i, j, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (color != null) sb.setSpan(android.text.style.ForegroundColorSpan(color), i, j, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = j
        }
        return sb
    }

    /** Fundo com toque e os cantos de [radii] (8 valores, como em GradientDrawable.cornerRadii). */
    fun touchableShape(color: Int, radii: FloatArray, rippleOn: Int = p.onSurface): Drawable =
        RippleDrawable(ColorStateList.valueOf(alpha(rippleOn, 0.14f)),
            GradientDrawable().apply { setColor(color); cornerRadii = radii },
            GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadii = radii })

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
        background = rounded(p.surface, BIG)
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

    /**
     * Etiqueta de uma letra: o formato em negrito e, depois de um "·", a sincronia sem negrito e um
     * pouco mais clara ("TTML · Word synced"). Usada no cartão Now playing e na tela de letra.
     */
    fun lyricPill(format: String, sync: String?, tone: Tone): LinearLayout = horizontal().apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(tone.container, 50)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        addView(text(format, 12.5f, tone.content, medium))
        if (sync != null) {
            addView(text("·", 12.5f, alpha(tone.content, 0.6f), medium), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(5); rightMargin = dp(5) })
            addView(text(sync, 12.5f, alpha(tone.content, 0.85f)))
        }
        contentDescription = if (sync != null) "$format, $sync" else format
    }

    /** Botão grande, cheio, em formato de pílula. */
    fun primaryButton(label: String, res: Int): LinearLayout = button(label, res, Tone(p.primary, p.onPrimary), 56, 17f)

    /** Botão de cor suave (ações secundárias). */
    fun tonalButton(label: String, res: Int): LinearLayout = button(label, res, Tone(p.secondaryContainer, p.onSecondaryContainer), 48, 15f)

    fun button(label: String, res: Int?, tone: Tone, heightDp: Int, sp: Float): LinearLayout = horizontal().apply {
        gravity = Gravity.CENTER
        isClickable = true; isFocusable = true
        minimumHeight = dp(heightDp)
        setPadding(dp(22), 0, dp(22), 0)
        setTone(this, tone)
        if (res != null) { addView(icon(res, tone.content, 20).apply { tag = "icon" }); addView(hgap(10)) }
        addView(text(label, sp, tone.content, medium).apply { tag = "label"; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
    }

    /** Troca as cores (e, se quiser, o texto e o ícone) de um botão feito por [button], com animação ([toneTo]). */
    fun setTone(b: LinearLayout, tone: Tone, label: String? = null, res: Int? = null) {
        val labelView = b.findViewWithTag<TextView>("label")
        val iconView = b.findViewWithTag<ImageView>("icon")
        // Rótulo novo (Download → Download 3 lyrics → Stop): entra com fade curto
        if (label != null && labelView != null) { if (labelView.text.toString() != label) setTextFade(labelView, label) }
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
        // Botão em grupo: mantém os cantos próprios dele
        val radii = v.getTag(R.id.shape_radii) as? FloatArray
        fun fill(color: Int) = if (radii != null) GradientDrawable().apply { setColor(color); cornerRadii = radii } else rounded(color, radiusDp)
        if (prev == null || prev == tone || !v.isLaidOut || !v.isShown) {
            v.background = if (radii != null) touchableShape(tone.container, radii, tone.content) else touchable(tone.container, radiusDp, tone.content)
            content(tone.content)
            return
        }
        val bg = fill(prev.container)
        v.background = RippleDrawable(ColorStateList.valueOf(alpha(tone.content, 0.14f)), bg, fill(0xFFFFFFFF.toInt()))
        val argb = android.animation.ArgbEvaluator()
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = quick
            interpolator = Motion.effects(quick)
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
            v.animate().alpha(1f).translationY(0f).setDuration(quick).setInterpolator(Motion.effects(quick)).withEndAction(null).start()
        } else {
            v.animate().alpha(0f).translationY(-dp(slideDp).toFloat()).setDuration(quick * 3 / 4).setInterpolator(Motion.effects(quick * 3 / 4))
                .withEndAction { v.visibility = View.GONE; v.alpha = 1f; v.translationY = 0f }.start()
        }
    }

    /**
     * Barra presa no topo (seleção, barra fina da rolagem): entra deslizando de cima, sempre opaca,
     * em 260 ms com a mola espacial; o conteúdo dela aparece com fade (160 ms, depois de 60 ms). Sai
     * subindo em 200 ms, com o conteúdo sumindo nos primeiros 100 ms. Antes, as barras apareciam com
     * fade e a lista ficava visível através delas por alguns instantes.
     */
    fun slideBar(bar: ViewGroup, show: Boolean) {
        val showing = bar.getTag(R.id.fade_target) as? Boolean ?: (bar.visibility == View.VISIBLE)
        if (showing == show) return
        bar.setTag(R.id.fade_target, show)
        bar.animate().cancel()
        val kids = (0 until bar.childCount).map { bar.getChildAt(it) }
        if (!bar.isAttachedToWindow || (bar.parent as? View)?.isLaidOut != true) {
            bar.visibility = if (show) View.VISIBLE else View.GONE; bar.translationY = 0f; bar.alpha = 1f
            kids.forEach { it.animate().cancel(); it.alpha = 1f }; return
        }
        if (show) {
            val wasHidden = bar.visibility != View.VISIBLE
            bar.visibility = View.VISIBLE
            bar.alpha = 1f
            if (wasHidden) {
                bar.measure(View.MeasureSpec.makeMeasureSpec((bar.parent as View).width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                bar.translationY = -(if (bar.height > 0) bar.height else bar.measuredHeight).toFloat()
                kids.forEach { it.alpha = 0f }
            }
            kids.forEach { it.animate().cancel(); it.animate().alpha(1f).setStartDelay(60).setDuration(160).start() }
            bar.animate().translationY(0f).setDuration(260).setInterpolator(Motion.spatial(260)).withEndAction(null).start()
        } else {
            kids.forEach { it.animate().cancel(); it.animate().alpha(0f).setStartDelay(0).setDuration(100).start() }
            bar.animate().translationY(-bar.height.toFloat()).setDuration(200).setInterpolator(Motion.effects(200))
                .withEndAction { bar.visibility = View.GONE; bar.translationY = 0f; kids.forEach { it.alpha = 1f } }.start()
        }
    }

    /**
     * Mostra ou esconde um bloco empurrando o que está embaixo: a altura vai de 0 à altura dele (ou
     * volta) em 320 ms com a mola espacial, e a lista ou a página abaixo acompanha a cada passo.
     * A opacidade entra depois de 60 ms, em 200 ms; ao sair, some em 160 ms. Se a tela ainda não
     * está montada (abrindo ou voltando ao app), espera ela ficar pronta e então anima, em vez de
     * trocar de uma vez. Use só esta função para mudar a visibilidade de [v].
     */
    fun expand(v: View, show: Boolean, tries: Int = 0) {
        val wanted = v.getTag(R.id.fade_target) as? Boolean ?: (v.visibility == View.VISIBLE)
        if (wanted == show && tries == 0) return
        v.setTag(R.id.fade_target, show)
        (v.getTag(R.id.bg_anim) as? android.animation.Animator)?.cancel()
        v.animate().cancel()
        val parent = v.parent as? View
        // Pronta = montada e com a janela em foco (depois da transição de abrir ou voltar ao app)
        val ready = v.isAttachedToWindow && parent != null && parent.isLaidOut && parent.width > 0 && v.hasWindowFocus()
        if (!ready) {
            if (v.isAttachedToWindow && parent != null && tries < 25) {
                v.postDelayed({ if (v.getTag(R.id.fade_target) == show) expand(v, show, tries + 1) }, 120)
                return
            }
            v.visibility = if (show) View.VISIBLE else View.GONE; v.alpha = 1f
            v.layoutParams = v.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }; return
        }
        parent!!
        val lp = v.layoutParams
        v.measure(View.MeasureSpec.makeMeasureSpec(parent.width - parent.paddingLeft - parent.paddingRight, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val from = if (v.visibility == View.VISIBLE) v.height else 0
        val to = if (show) v.measuredHeight else 0
        // A altura começa já na de partida (sem isso, o primeiro quadro mostrava o bloco inteiro)
        lp.height = from; v.layoutParams = lp
        if (show) { v.visibility = View.VISIBLE; if (from == 0) v.alpha = 0f }
        v.animate().alpha(if (show) 1f else 0f).setStartDelay(if (show) 60 else 0).setDuration(if (show) 200 else 160).start()
        // A lista (ListView) que tem este bloco no cabeçalho precisa medir de novo a cada passo
        var list: View? = parent
        while (list != null && list !is android.widget.AbsListView) list = list.parent as? View
        val anim = android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = 320
            interpolator = Motion.spatial(320)
            addUpdateListener { lp.height = maxOf(0, it.animatedValue as Int); v.layoutParams = lp; list?.requestLayout() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled) return
                    if (!show) v.visibility = View.GONE
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; v.layoutParams = lp
                }
            })
            start()
        }
        v.setTag(R.id.bg_anim, anim)
    }

    /**
     * Troca o conteúdo de [box] (cartão do download, lista do relatório) sem sair dele:
     * 1. o conteúdo antigo some com fade em 90 ms, com a altura parada;
     * 2. o novo entra (fade de 180 ms, logo em seguida) enquanto a altura vai da antiga para a nova
     *    em 300 ms com a mola espacial; sem conteúdo novo, a altura vai a zero e o [box] some.
     * Tudo acontece dentro do [box] (e do cartão, que corta pelos cantos): nada fica desenhado por
     * cima da tela. Antes, a transição automática do Android deixava o conteúdo que saía
     * flutuando sobre a lista enquanto o fundo do cartão já tinha encolhido.
     */
    fun swapIn(box: ViewGroup, content: View?, onPlace: (() -> Unit)? = null) {
        val token = Any()
        box.setTag(R.id.fade_target, token)
        (box.getTag(R.id.bg_anim) as? android.animation.Animator)?.cancel()
        val lp = box.layoutParams
        fun place() {
            for (i in 0 until box.childCount) box.getChildAt(i).animate().cancel()
            box.removeAllViews()
            if (content != null) { (content.parent as? ViewGroup)?.removeView(content); content.alpha = 1f; box.addView(content) }
            onPlace?.invoke()
        }
        val parent = box.parent as? View
        val ready = box.isAttachedToWindow && parent != null && parent.isLaidOut && parent.width > 0
        if (!ready) {
            place(); box.visibility = if (content == null) View.GONE else View.VISIBLE
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; box.layoutParams = lp; return
        }
        val fromH = if (box.visibility == View.VISIBLE) box.height else 0
        lp.height = fromH; box.layoutParams = lp
        val grow = Runnable {
            if (box.getTag(R.id.fade_target) !== token) return@Runnable
            val from = if (box.visibility == View.VISIBLE) box.height else 0
            place()
            box.visibility = View.VISIBLE
            val w = if (box.width > 0) box.width else parent!!.width - parent.paddingLeft - parent.paddingRight
            box.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val to = if (content == null) 0 else box.measuredHeight
            // Sem espera: o antigo já sumiu nos 90 ms antes (com a espera, o cartão ficava um instante vazio)
            content?.let { c -> c.alpha = 0f; c.animate().alpha(1f).setStartDelay(0).setDuration(180).start() }
            val anim = android.animation.ValueAnimator.ofInt(from, to).apply {
                duration = 300
                interpolator = Motion.spatial(300)
                addUpdateListener { lp.height = maxOf(0, it.animatedValue as Int); box.layoutParams = lp }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (cancelled) return
                        if (content == null) box.visibility = View.GONE
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; box.layoutParams = lp
                    }
                })
                start()
            }
            box.setTag(R.id.bg_anim, anim)
        }
        if (content == null && fromH > 0) {
            // Só sumir: o conteúdo some com fade (120 ms) enquanto a altura já vai a zero (300 ms),
            // sem o cartão ficar um instante vazio e parado
            for (i in 0 until box.childCount) box.getChildAt(i).animate().alpha(0f).setStartDelay(0).setDuration(120).start()
            val anim = android.animation.ValueAnimator.ofInt(fromH, 0).apply {
                duration = 300
                interpolator = Motion.spatial(300)
                addUpdateListener { lp.height = maxOf(0, it.animatedValue as Int); box.layoutParams = lp }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (cancelled) return
                        place(); box.visibility = View.GONE
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; box.layoutParams = lp
                    }
                })
                start()
            }
            box.setTag(R.id.bg_anim, anim)
        } else if (fromH == 0 || box.childCount == 0) grow.run()
        else {
            for (i in 0 until box.childCount) box.getChildAt(i).animate().alpha(0f).setStartDelay(0).setDuration(90).start()
            box.postDelayed(grow, 90)
        }
    }

    /** Troca o texto de [tv] com um fade curto (o novo entra em 160 ms); sem a tela pronta, troca na hora. */
    fun setTextFade(tv: TextView, text: CharSequence) {
        if (tv.text.toString() == text.toString()) return
        tv.text = text
        if (!tv.isLaidOut || !tv.isShown) return
        tv.animate().cancel()
        tv.alpha = 0f
        tv.animate().alpha(1f).setDuration(160).start()
    }

    /** Pequeno "pulo" de escala, para chamar atenção para uma troca (chip escolhido, ícone que mudou). */
    fun pulse(v: View) {
        v.animate().cancel()
        v.scaleX = 0.88f; v.scaleY = 0.88f
        v.animate().scaleX(1f).scaleY(1f).setDuration(350).setInterpolator(Motion.bouncy(350)).start()
    }

    /** Botão só de texto, na cor principal. */
    fun textButton(label: String): TextView = text(label, 15f, p.primary, medium).apply {
        isClickable = true; isFocusable = true
        background = touchable(0x00000000, 50, p.primary)
        setPadding(dp(14), dp(8), dp(14), dp(8))
    }

    /** Linha com título, explicação e uma chave liga/desliga. Toque em qualquer lugar da linha. */
    fun switchRow(title: String, subtitle: CharSequence, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        // Chave desenhada pelo app ([ToggleSwitch]): troca de cor e visto no meio do trajeto, sem mancha de toque
        val sw = ToggleSwitch(ctx, p, ctx.getDrawable(R.drawable.ic_check)?.mutate()).apply {
            isChecked = checked
            onCheckedChange = onChange
        }
        return horizontal().apply {
            isClickable = true
            // Sem destaque de toque (fundo cinza): a chave já mostra a mudança
            setPadding(dp(20), dp(14), dp(16), dp(14))
            setOnClickListener { sw.toggle() }
            addView(vertical().apply {
                addView(text(title, 15.5f, p.onSurface, medium))
                addView(text(subtitle, 13.5f, p.onSurfaceVariant))
            }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(hgap(12))
            addView(sw)
        }
    }

    /**
     * Linha com título, explicação e um botão seletor (tonal) que mostra a opção escolhida. Tocar na
     * linha ou no botão abre o menu com as [options]; a escolhida tem o visto.
     */
    fun choiceRow(title: String, subtitle: CharSequence, options: List<String>, selected: Int, onChange: (Int) -> Unit): LinearLayout {
        var current = selected.coerceIn(0, options.lastIndex)
        val label = text(options[current], 14f, p.onSecondaryContainer, medium).apply { maxLines = 1 }
        val button = horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = touchable(p.secondaryContainer, 50, p.onSecondaryContainer)
            setPadding(dp(14), 0, dp(8), 0)
            minimumHeight = dp(40)
            isClickable = true; isFocusable = true
            addView(label)
            addView(icon(R.drawable.ic_arrow_down, p.onSecondaryContainer, 20), LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(4) })
            contentDescription = "$title: ${options[current]}"
        }
        squish(button)
        val open = { _: View ->
            showChoiceMenu(button, options, current) { i ->
                if (i != current) {
                    current = i
                    setTextFade(label, options[current])
                    button.contentDescription = "$title: ${options[current]}"
                    onChange(current)
                }
            }
        }
        button.setOnClickListener(open)
        return horizontal().apply {
            isClickable = true
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(14), dp(16), dp(14))
            setOnClickListener(open)
            addView(vertical().apply {
                addView(text(title, 15.5f, p.onSurface, medium))
                // Sem subtítulo, só o título (sem uma linha em branco embaixo)
                if (subtitle.isNotEmpty()) addView(text(subtitle, 13.5f, p.onSurfaceVariant))
            }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(hgap(12))
            addView(button)
        }
    }

    /**
     * Menu de [choiceRow]: cartão de cantos arredondados (como os outros cartões do app) preso ao
     * [anchor], com a escolhida em destaque e o visto. Abre com a mola espacial (cresce de 92% a
     * partir do canto do botão, com fade); ao escolher, some com fade curto.
     */
    private fun showChoiceMenu(anchor: View, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        lateinit var window: android.widget.PopupWindow
        val box = vertical().apply {
            background = rounded(p.surfaceVariant, 20)
            elevation = dp(8).toFloat()
            setPadding(dp(6), dp(6), dp(6), dp(6))
            clipToOutline = true
        }
        options.forEachIndexed { i, o ->
            val on = i == selected
            box.addView(horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(14), 0, dp(16), 0)
                background = touchable(if (on) p.secondaryContainer else p.surfaceVariant, 14, p.onSurface)
                isClickable = true; isFocusable = true
                addView(icon(R.drawable.ic_check, p.onSecondaryContainer, 20).apply { visibility = if (on) View.VISIBLE else View.INVISIBLE },
                    LinearLayout.LayoutParams(dp(20), dp(20)))
                addView(hgap(12))
                addView(text(o, 15f, if (on) p.onSecondaryContainer else p.onSurface, if (on) medium else null))
                contentDescription = o + if (on) ", selected" else ""
                setOnClickListener { onPick(i); box.animate().alpha(0f).setDuration(120).withEndAction { window.dismiss() }.start() }
            }, lp().apply { if (i > 0) topMargin = dp(2) })
        }
        box.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val w = maxOf(box.measuredWidth, anchor.width)
        // Uma moldura com folga para a sombra do cartão não ser cortada
        val frame = android.widget.FrameLayout(ctx).apply {
            setPadding(dp(8), dp(8), dp(8), dp(12))
            clipToPadding = false
            addView(box, android.widget.FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        window = android.widget.PopupWindow(frame, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
            isOutsideTouchable = true
            animationStyle = 0 // a animação é a do app, abaixo
        }
        // Alinhado pela direita do botão, logo abaixo dele (ou acima, se não couber)
        frame.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val loc = IntArray(2); anchor.getLocationInWindow(loc)
        val screenH = anchor.rootView.height
        val below = loc[1] + anchor.height + frame.measuredHeight - dp(8) <= screenH
        val x = loc[0] + anchor.width - frame.measuredWidth + dp(8)
        val y = if (below) loc[1] + anchor.height - dp(4) else loc[1] - frame.measuredHeight + dp(4)
        window.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
        box.pivotX = w.toFloat(); box.pivotY = if (below) 0f else box.measuredHeight.toFloat()
        box.alpha = 0f; box.scaleX = 0.92f; box.scaleY = 0.92f
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(Motion.spatial(300)).start()
    }

    /** Deixa uma linha de [switchRow] cinza e sem resposta ao toque (ou volta ao normal). */
    fun setRowEnabled(row: LinearLayout, enabled: Boolean) {
        val target = if (enabled) 1f else 0.38f
        if (row.isLaidOut) row.animate().alpha(target).setDuration(quick).start() else row.alpha = target
        row.isEnabled = enabled
        row.isClickable = enabled
        for (i in 0 until row.childCount) (row.getChildAt(i) as? ToggleSwitch)?.isEnabled = enabled
    }

    /**
     * Cartão de linhas tocáveis (toggles): a mesma margem de 8 dp nos quatro lados. Use
     * [addRow] para pôr as linhas, com um pequeno espaço entre elas.
     */
    fun toggleCard(): LinearLayout = vertical().apply {
        layoutParams = lp().apply { bottomMargin = dp(12) }
        tag = GROUP
    }

    /**
     * Põe [row] no grupo de [toggleCard]: cada linha é um cartão próprio, com 3 dp entre eles e
     * cantos grandes só nas pontas do grupo (listas do M3 Expressive). Um grupo de uma linha só
     * fica com os cantos de um cartão normal.
     */
    fun addRow(card: LinearLayout, row: View) {
        card.addView(row, lp().apply { if (card.childCount > 0) topMargin = dp(GROUP_GAP) })
        // Sem o destaque cinza de toque: a chave já mostra a mudança
        val rows = (0 until card.childCount).map { card.getChildAt(it) }
        rows.forEachIndexed { i, v ->
            val r = if (rows.size == 1) FloatArray(8) { dp(BIG).toFloat() } else segmentRadii(i, rows.size, BIG, SMALL)
            v.background = GradientDrawable().apply { setColor(p.surface); cornerRadii = r }
        }
    }

    /** Linha só com o título e a chave liga/desliga (sem explicação). */
    fun switchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout =
        switchRow(title, "", checked, onChange).apply {
            // tira a linha de explicação vazia
            ((getChildAt(0) as LinearLayout).getChildAt(1)).visibility = View.GONE
            setPadding(dp(20), dp(16), dp(16), dp(16))
        }

    /** Título de seção (como "Sources" e "Tweaks" na tela Settings). */
    fun sectionHeader(s: String): TextView = text(s, 14.5f, p.primary, bold).apply {
        setPadding(dp(6), dp(14), dp(6), dp(8))
        letterSpacing = 0.01f
    }

    /** Botão redondo só com ícone (voltar, fechar, engrenagem). */
    fun iconButton(res: Int, color: Int, description: String, fill: Int = 0x00000000, sizeDp: Int = 48, radiusDp: Number = 50): ImageView = ImageView(ctx).apply {
        setImageDrawable(ctx.getDrawable(res)!!.mutate().apply { setTint(color) })
        val pad = dp((sizeDp - 24) / 2)
        setPadding(pad, pad, pad, pad)
        background = touchable(fill, radiusDp)
        contentDescription = description
        isClickable = true; isFocusable = true
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** Barra de cima das telas secundárias: botão (voltar ou fechar) e título. */
    fun topBar(res: Int, description: String, title: String, large: Boolean = false, onClick: () -> Unit): LinearLayout = horizontal().apply {
        setPadding(dp(12), dp(14), dp(16), dp(6))
        // Voltar num círculo tonal (M3 Expressive)
        addView(iconButton(res, p.onSecondaryContainer, description, p.secondaryContainer).apply { setOnClickListener { onClick() } })
        addView(hgap(12))
        // Título grande na tipografia "emphasized" (largo e grosso)
        addView(if (large) text(title, 30f, p.onSurface, this@Ui.display).apply { letterSpacing = -0.01f } else text(title, 22f, p.onSurface, medium))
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
