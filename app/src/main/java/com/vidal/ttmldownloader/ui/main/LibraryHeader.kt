package com.vidal.ttmldownloader.ui.main

import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.ui.Tone
import com.vidal.ttmldownloader.ui.Ui

/** Topo da tela inicial (logo, Rescan, Settings, busca, ordem e resumo da biblioteca) e o rodapé com a mensagem de lista vazia. Usa o estado da [MainActivity]. */
internal class LibraryHeader(private val a: MainActivity) {

    /** Cabeçalho fixo da tela inicial (fica no topo; a lista rola por baixo dele). */
    lateinit var pinned: LinearLayout
    /** Linha do nome do app: sobe e some ao rolar. */
    private lateinit var appRow: LinearLayout
    /** Rescan e Settings da linha do nome do app e os da linha do "Songs" (aparecem ao rolar). */
    private lateinit var topGroup: View
    private lateinit var songsGroup: View
    var songsRescan: ImageView? = null

    /** Começo da lista (rola com ela): o cartão do Now playing. */
    fun buildListTop(): View = with(a) {
        ui.vertical().apply {
            setPadding(0, ui.dp(4), 0, 0)
            // Now playing: o que outro app está tocando (com a opção ligada e o acesso a notificações)
            addView(npCard.build(), ui.lp())
        }
    }

    /**
     * Cabeçalho fixo: nome do app (com Rescan e Settings), "Songs", o resumo, a busca e os chips.
     * Fica no topo enquanto a lista rola por baixo. Ao rolar ([onScrolled]), a linha do nome do app
     * sobe e some junto com o dedo e o Rescan e o Settings descem para a linha do "Songs".
     */
    fun buildHeader(): View = with(a) {
        ui.vertical().also { pinned = it }.apply {
            setBackgroundColor(p.bg)
            clipChildren = false // a faixa de chips passa da margem até as bordas da tela
            // Sem isto, o cabeçalho cortava a faixa de chips na margem de 16 dp (e não na borda da tela)
            clipToPadding = false
            setPadding(ui.dp(16), 0, ui.dp(16), 0)
            // Topo: logo, nome, uma frase e o grupo Rescan + Settings
            appRow = ui.horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                // O grupo Rescan + Settings desce para a linha do "Songs" ao rolar: nada corta o caminho
                clipChildren = false; clipToPadding = false
                setPadding(ui.dp(4), ui.dp(14), 0, ui.dp(14))
                addView(ImageView(context).apply {
                    setImageDrawable(getDrawable(R.drawable.ic_logo))
                    layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
                    contentDescription = getString(R.string.app_name)
                })
                addView(ui.hgap(12))
                // Título e frase numa linha só, para caber ao lado dos botões
                addView(ui.vertical().apply {
                    addView(ui.text(getString(R.string.app_name), 20f, p.onSurface, ui.bold).apply {
                        // Encolhe o título (de 20 até 15 sp) para caber numa linha em telas estreitas
                        maxLines = 1
                        setAutoSizeTextTypeUniformWithConfiguration(15, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    }, ui.lp(h = ui.dp(28)))
                    addView(ui.text("Synced lyrics for your music", 13f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                // Rescan e Settings em grupo (button group do M3 Expressive): cantos grandes nas
                // pontas, pequenos no meio; cada um na sua cor (secondary e tertiary)
                rescanButton = rescanIcon(48)
                settingsButton = settingsIcon(48)
                topGroup = ui.buttonGroup(listOf(rescanButton, settingsButton))
                addView(topGroup)
            }
            addView(appRow)

            // Biblioteca: título, resumo e filtros (somem quando não há pasta escolhida)
            libraryHeader = ui.vertical()
            addView(libraryHeader)
            libraryHeader.addView(ui.horizontal().apply {
                // Sem folga à direita, como a linha do nome do app: o grupo Rescan + Settings desce
                // reto, sem ir para o lado
                setPadding(ui.dp(4), ui.dp(4), 0, 0)
                gravity = Gravity.CENTER_VERTICAL
                // "Songs" grande, na tipografia "emphasized"
                addView(ui.text("Songs", 34f, p.onSurface, ui.display).apply { letterSpacing = -0.01f }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                // Rescan e Settings que aparecem nesta linha quando a do nome do app sai ao rolar
                // Mesmo tamanho dos de cima (48 dp): o grupo desce sem mudar de tamanho. As margens
                // negativas mantêm a altura da linha do "Songs"
                songsRescan = rescanIcon(48)
                songsGroup = ui.buttonGroup(listOf(songsRescan!!, settingsIcon(48))).apply { alpha = 0f; visibility = View.INVISIBLE }
                addView(ui.hgap(8))
                addView(songsGroup, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = -ui.dp(2); bottomMargin = -ui.dp(2) })
            })
            // Resumo à esquerda e, durante o scan, a contagem de músicas subindo à direita
            // Altura fixa: a de uma linha com os números grandes do resumo ("4,410 songs…"). Durante o
            // scan a linha só tinha texto menor, e no fim ela crescia e empurrava o cabeçalho
            librarySummary = ui.text("", 13.5f, p.onSurfaceVariant).apply {
                // Medida antes de entrar na linha: o TextView precisa de layoutParams para trocar o texto
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                text = ui.emphNumbers("0", 1.25f)
                measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                minHeight = measuredHeight
                text = ""
                gravity = Gravity.CENTER_VERTICAL
            }
            scanCount = ui.text("", 13.5f, p.primary, ui.bold).apply {
                fontFeatureSettings = "tnum"   // números de largura fixa, para o texto não tremer ao subir
                visibility = View.GONE
            }
            libraryHeader.addView(ui.horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(4), ui.dp(2), ui.dp(4), 0)
                addView(librarySummary, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(scanCount, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.dp(12) })
            })
            // Busca por música, artista ou álbum e, à direita, o botão de ordenar
            val searchRow = ui.horizontal()
            libraryHeader.addView(searchRow, ui.lp().apply { topMargin = ui.dp(12) })
            searchRow.addView(ui.horizontal().apply {
                background = ui.rounded(p.surfaceVariant, 50)
                setPadding(ui.dp(16), 0, ui.dp(6), 0)
                addView(ui.icon(R.drawable.ic_search, p.onSurfaceVariant, 20))
                val box = EditText(context).also { searchBox = it }.apply {
                    hint = "Search songs, artists or albums"
                    setHintTextColor(ui.alpha(p.onSurfaceVariant, 0.7f))
                    setTextColor(p.onSurface)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
                    background = null
                    setSingleLine(true)
                    inputType = InputType.TYPE_CLASS_TEXT
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(4), ui.dp(12))
                    imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                }
                val clear = ui.iconButton(R.drawable.ic_close, p.onSurfaceVariant, "Clear search", 0x00000000, 40).apply {
                    visibility = View.GONE
                    setOnClickListener { box.setText("") }
                }
                box.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) {
                        ui.fade(clear, !s.isNullOrEmpty())
                        adapter.query = s?.toString() ?: ""
                        renderLibrary()
                    }
                })
                addView(box, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(clear)
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            sortButton = ui.iconButton(R.drawable.ic_sort, p.onSecondaryContainer, "", p.secondaryContainer, 48, radiusDp = 16).apply {
                setOnClickListener { showSortMenu(it) }
            }
            searchRow.addView(ui.hgap(8))
            searchRow.addView(sortButton)
            updateSortButton()
            // Chips numa faixa que rola para o lado. A faixa vai de uma borda à outra da tela (passa por
            // cima da margem da lista): um chip cortado na borda mostra que há mais.
            chips = ui.horizontal().apply { setPadding(ui.dp(18), ui.dp(12), ui.dp(16), ui.dp(12)) }
            libraryHeader.clipChildren = false
            libraryHeader.addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(chips)
            }, ui.lp().apply { leftMargin = -ui.dp(16); rightMargin = -ui.dp(16) })
            chips2 = ui.horizontal().apply { setPadding(ui.dp(18), 0, ui.dp(16), ui.dp(12)) }
            chips2Row = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                visibility = View.GONE
                addView(chips2)
            }
            libraryHeader.addView(chips2Row, ui.lp().apply { leftMargin = -ui.dp(16); rightMargin = -ui.dp(16) })
        }
    }

    fun buildFooter(): View = with(a) {
        ui.vertical().apply {
            empty = ui.vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(ui.dp(24), ui.dp(28), ui.dp(24), ui.dp(12))
                emptyBadge = ui.badge(R.drawable.ic_folder, Tone(p.primaryContainer, p.onPrimaryContainer), 72, 34)
                emptyTitle = ui.text("", 17f, p.onSurface, ui.medium).apply { gravity = Gravity.CENTER }
                emptyText = ui.text("", 14f, p.onSurfaceVariant).apply { gravity = Gravity.CENTER }
                // Sem pastas: botão que abre o seletor de pastas
                emptyAdd = ui.tonalButton("Add folders", R.drawable.ic_add).apply {
                    visibility = View.GONE
                    setOnClickListener { pickFolders() }
                }
                addView(emptyBadge)
                addView(emptyTitle, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(16) })
                addView(emptyText, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(4) })
                addView(emptyAdd, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(18) })
            }
            addView(empty)
        }
    }

    fun updateSortButton(): Unit = with(a) {
        sortButton.contentDescription = "Sort: ${adapter.effectiveSort.label}, " + if (adapter.ascending) "ascending" else "descending"
    }

    fun saveSort(): Unit = with(a) {
        prefs.edit().putString("sort", adapter.sort.key).putBoolean("sortAsc", adapter.ascending).apply()
        updateSortButton()
    }

    /**
     * Lista de ordenação: no topo, crescente/decrescente (muda na hora e a lista continua aberta);
     * embaixo, as opções (escolher uma aplica e fecha). Cada opção começa na direção natural dela
     * (A→Z, mais recente primeiro, mais letras faltando primeiro, mais músicas primeiro).
     */
    fun showSortMenu(anchor: View): Unit = with(a) {
        val box = ui.vertical().apply {
            setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(8))
        }
        // O fundo arredondado fica na janela do menu: o Android desenha a sombra pelo contorno
        // dele (com o fundo transparente de antes, a elevação não aparecia)
        val popup = android.widget.PopupWindow(box, ui.dp(264), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ui.rounded(p.surface, Ui.BIG))
            elevation = ui.dp(10).toFloat()
        }
        // Crescente / decrescente, como dois botões lado a lado
        // Crescente / decrescente: botão segmentado do M3. O fundo do escolhido (secondary container)
        // é uma peça só, por trás dos dois, que desliza para o lado escolhido ao trocar
        val toggle = android.widget.FrameLayout(a).apply {
            background = ui.rounded(p.surfaceVariant, 50)
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            // O trilho corta o que passar dele (o fundo nunca aparece por cima da borda)
            clipToOutline = true
        }
        val indicator = View(a).apply { background = ui.rounded(p.secondaryContainer, 50) }
        val options = ui.horizontal()
        toggle.addView(indicator, android.widget.FrameLayout.LayoutParams(0, 0))
        toggle.addView(options, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val parts = ArrayList<Triple<Boolean, ImageView, android.widget.TextView>>()
        /** Pinta os dois lados e põe o fundo no escolhido ([animate]: deslizando). */
        fun paint(animate: Boolean) {
            for ((asc, icon, label) in parts) {
                val on = adapter.ascending == asc
                val fg = if (on) p.onSecondaryContainer else p.onSurfaceVariant
                (icon.parent as View).contentDescription = label.text.toString() + if (on) ", selected" else ""
                // Deslizando, texto e ícone mudam de cor aos poucos, junto com o fundo
                (label.getTag(R.id.bg_anim) as? android.animation.Animator)?.cancel()
                val from = label.currentTextColor
                if (!animate || from == fg) { icon.drawable?.setTint(fg); label.setTextColor(fg); continue }
                val argb = android.animation.ArgbEvaluator()
                label.setTag(R.id.bg_anim, android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 250
                    addUpdateListener {
                        val c = argb.evaluate(it.animatedFraction, from, fg) as Int
                        icon.drawable?.setTint(c); label.setTextColor(c)
                    }
                    start()
                })
            }
            val half = options.width / 2
            if (half == 0) return
            val x = if (adapter.ascending) 0f else half.toFloat()
            indicator.animate().cancel()
            // Desliza com a mola espacial (M3 Expressive): a elástica passava da borda do trilho
            if (animate) indicator.animate().translationX(x).setDuration(450)
                .setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(450)).start()
            else indicator.translationX = x
        }
        for ((asc, label, icon) in listOf(Triple(true, "Ascending", R.drawable.ic_arrow_up), Triple(false, "Descending", R.drawable.ic_arrow_down))) {
            val iconView = ui.icon(icon, p.onSurfaceVariant, 18)
            val labelView = ui.text(label, 13.5f, p.onSurfaceVariant, ui.medium)
            parts += Triple(asc, iconView, labelView)
            options.addView(ui.horizontal().apply {
                gravity = Gravity.CENTER
                // Sem efeito de toque (era uma segunda pill escura por cima do fundo que desliza): o
                // próprio fundo mostra o toque
                isClickable = true; isFocusable = true
                setPadding(ui.dp(8), ui.dp(8), ui.dp(10), ui.dp(8))
                addView(iconView); addView(ui.hgap(6)); addView(labelView)
                setOnClickListener {
                    if (adapter.ascending != asc) {
                        it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                        adapter.ascending = asc; saveSort(); paint(animate = true)
                    }
                }
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        // O fundo ganha o tamanho de um lado quando o menu é medido
        options.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or_, ob ->
            if (r - l == or_ - ol && b - t == ob - ot) return@addOnLayoutChangeListener
            indicator.layoutParams = android.widget.FrameLayout.LayoutParams((r - l) / 2, b - t)
            v.post { paint(animate = false) }
        }
        paint(animate = false)
        box.addView(toggle, ui.lp().apply { leftMargin = ui.dp(4); rightMargin = ui.dp(4); bottomMargin = ui.dp(6) })
        for (s in Sort.values()) {
            // Com a lista por artista, ordenar por artista não muda nada: a opção não aparece
            if (s == Sort.ARTIST && adapter.byTags) continue
            val on = adapter.effectiveSort == s
            box.addView(ui.horizontal().apply {
                isClickable = true
                background = ui.touchable(if (on) p.secondaryContainer else p.surface, 16)
                setPadding(ui.dp(14), ui.dp(12), ui.dp(12), ui.dp(12))
                addView(ui.text(s.label, 15f, if (on) p.onSecondaryContainer else p.onSurface, ui.medium), ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (on) addView(ui.icon(R.drawable.ic_check, p.onSecondaryContainer, 20))
                contentDescription = s.label + if (on) ", selected" else ""
                setOnClickListener {
                    if (adapter.effectiveSort != s) { adapter.setSort(s, s.natural); saveSort() }
                    popup.dismiss()
                }
            }, ui.lp().apply { topMargin = ui.dp(2) })
        }
        popup.showAsDropDown(anchor, anchor.width - ui.dp(264), ui.dp(6))
        labSortPopup = popup; labSortOptions = options
    }

    /** Menu de ordenação aberto e os dois lados do crescente/decrescente (laboratório de movimento). */
    internal var labSortPopup: android.widget.PopupWindow? = null
    internal var labSortOptions: LinearLayout? = null

    /** Contagem à direita do resumo: aparece só durante o scan, depois da primeira leitura. */
    fun showScanCount(): Unit = with(a) {
        // Troca do resumo em andamento (ela mostra ou tira o contador no fim) ou fim do scan esperando
        // tags e capas (o contador fica como está até a troca do resumo)
        if (summarySwapping || settling) return
        val found = ScanJob.found
        val show = ScanJob.running && found >= 0
        ui.fade(scanCount, show)
        // Números grandes, como os do resumo
        if (show) scanCount.text = ui.emphNumbers(plural(found, "song", "songs"), 1.25f)
    }

    /** Resumo da biblioteca, filtros e mensagem de lista vazia. */
    fun renderLibrary(): Unit = with(a) {
        npCard.render()
        val n = tracks.size
        val kind = if (scanning) 0 else if (n == 0) 1 else 2
        // Começo ou fim da procura com o resumo na tela: troca em duas etapas (veja abaixo)
        val swap = kind != summaryKind && summaryKind != -1 && librarySummary.isShown && !summarySwapping
        if (!swap) showScanCount()
        val summary = when {
            scanning -> "Looking for songs in your folders…"
            n == 0 -> "No songs yet."
            // Números em destaque (tipografia "emphasized"), na cor principal
            else -> ui.emphNumbers(plural(n, "song", "songs") + "  ·  " +
                nf.format(tracks.count { it.ttmlId != null }) + " with TTML  ·  " +
                nf.format(tracks.count { it.lrcId != null }) + " with LRC", 1.25f, p.onSurface)
        }
        // De "procurando" para os números (ou para "nenhuma música"): o texto troca com fade; os
        // números mudando durante o download trocam direto (piscaria a cada música)
        latestSummary = summary
        when {
            // Começo ou fim da procura: o texto de agora (no fim, com o contador) some com fade; depois o
            // contador sai da linha, o texto novo entra com fade e, no começo, o contador aparece.
            // Trocando tudo junto, o texto longo dos números dividia a linha com o contador e quebrava
            // em duas linhas por um quadro, e o cabeçalho pulava
            swap -> {
                summaryKind = kind; summarySwapping = true
                librarySummary.animate().cancel()
                librarySummary.animate().alpha(0f).setDuration(120).withEndAction(null).start()
                if (kind != 0 && scanCount.visibility == View.VISIBLE) {
                    scanCount.setTag(R.id.fade_target, false)
                    scanCount.animate().cancel()
                    scanCount.animate().alpha(0f).setDuration(120).withEndAction(null).start()
                }
                // Pelo post (e não pelo fim da animação, que pode não vir com a tela parada), para a troca sempre terminar
                librarySummary.postDelayed({
                    summarySwapping = false
                    if (scanCount.getTag(R.id.fade_target) == false) { scanCount.animate().cancel(); scanCount.visibility = View.GONE; scanCount.alpha = 1f }
                    librarySummary.text = latestSummary
                    librarySummary.animate().cancel()
                    librarySummary.animate().alpha(1f).setDuration(200).withEndAction(null).start()
                    this@LibraryHeader.showScanCount()
                }, 120)
            }
            // Troca em andamento: ela põe o texto mais novo no fim
            summarySwapping -> summaryKind = kind
            kind != summaryKind -> { summaryKind = kind; ui.setTextFade(librarySummary, summary) }
            else -> librarySummary.text = summary
        }
        chipBar.renderChips()
        val noFolders = folders.isEmpty()
        val showEmpty = adapter.count == 0
        ui.fade(empty, showEmpty || noFolders)
        empty.setPadding(ui.dp(24), ui.dp(if (noFolders) 72 else 28), ui.dp(24), ui.dp(12))
        emptyAdd.visibility = if (noFolders) View.VISIBLE else View.GONE
        if (showEmpty || noFolders) {
            val (icon, title, text) = when {
                noFolders -> Triple(R.drawable.ic_folder, "No music folders yet", "Choose where your music is to see your songs here. You can change your folders anytime in Settings.")
                scanning -> Triple(R.drawable.ic_search, "Looking for songs…", "This can take a minute for big libraries.")
                n == 0 -> Triple(R.drawable.ic_music, "No songs found", "The app looks for .flac, .mp3, .m4a, .opus and .ogg files in the chosen folders and in every folder inside.")
                else -> Triple(R.drawable.ic_check, "Nothing here", "Pick another filter to see the other songs.")
            }
            emptyBadge.setImageDrawable(getDrawable(icon)!!.mutate().apply { setTint(p.onPrimaryContainer) })
            emptyTitle.text = title
            emptyText.text = text
        }
        dockCard.renderDock() // o filtro Censored mostra o botão "Fix censored words"
    }

    /** Rescan cinza e sem efeito durante a procura de músicas. */
    fun updateRescanButton(): Unit = with(a) {
        if (!rescanButtonReady) return
        // Procurando: o botão fica mais claro (sem toque), mas o ícone continua forte o bastante
        // para mostrar que está girando
        val tone = if (scanning) Tone(ui.alpha(p.secondaryContainer, 0.5f), ui.alpha(p.onSecondaryContainer, 0.7f)) else Tone(p.secondaryContainer, p.onSecondaryContainer)
        // O Rescan do topo e o da barra fina andam juntos
        for (b in listOfNotNull(rescanButton, songsRescan)) {
            b.isEnabled = !scanning
            ui.toneTo(b, tone, 50) { fg -> b.drawable?.setTint(fg) }
        }
        spin(scanning)
    }

    private var spinAnim: android.animation.ValueAnimator? = null
    private var summaryKind = -1
    private var summarySwapping = false
    private var latestSummary: CharSequence = ""
    private var spinLevel = 0f

    /**
     * Ícone do Rescan girando enquanto a procura roda: uma volta por segundo, em velocidade
     * constante, no ícone só (o fundo do botão não gira). Ao terminar, completa a volta em que está
     * e assenta com uma mola (até 500 ms), em vez de parar no meio ou voltar.
     */
    private fun spin(on: Boolean) {
        val icons = listOfNotNull(a.rescanButton, songsRescan).mapNotNull { it.drawable as? android.graphics.drawable.RotateDrawable }
        if (icons.isEmpty()) return
        fun set(turns: Float) { spinLevel = turns; val lv = ((turns % 1f) * 10000).toInt(); icons.forEach { it.level = lv } }
        val running = spinAnim?.let { it.isRunning && it.repeatCount == android.animation.ValueAnimator.INFINITE } == true
        if (on == running) return
        spinAnim?.cancel()
        val from = spinLevel % 1f
        spinAnim = if (on) android.animation.ValueAnimator.ofFloat(from, from + 1f).apply {
            duration = 1000
            interpolator = android.view.animation.LinearInterpolator()
            repeatCount = android.animation.ValueAnimator.INFINITE
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        } else if (from == 0f) null else android.animation.ValueAnimator.ofFloat(from, 1f).apply {
            duration = (250 + 250 * (1f - from)).toLong()
            interpolator = com.vidal.ttmldownloader.ui.Motion.spatial(duration)
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        }
    }

    /**
     * Toque no Rescan: o ícone dá uma volta inteira já no toque (600 ms, mola), mesmo que a procura
     * comece um instante depois; se ela começar, o giro continua dali sem emenda.
     */
    private fun kick() {
        if (a.scanning) return
        val icons = listOfNotNull(a.rescanButton, songsRescan).mapNotNull { it.drawable as? android.graphics.drawable.RotateDrawable }
        spinAnim?.cancel()
        val from = spinLevel % 1f
        spinAnim = android.animation.ValueAnimator.ofFloat(from, 1f).apply {
            duration = 600
            interpolator = com.vidal.ttmldownloader.ui.Motion.spatial(600)
            addUpdateListener { val t = it.animatedValue as Float; spinLevel = t; icons.forEach { d -> d.level = ((t % 1f) * 10000).toInt() } }
            start()
        }
    }

    /** Botão Rescan (relê tudo do zero), na cor secondary. */
    private fun rescanIcon(size: Int): ImageView = with(a) {
        ui.iconButton(R.drawable.ic_refresh, p.onSecondaryContainer, "Rescan all folders", p.secondaryContainer, size).apply {
            setTag(R.id.tone_now, Tone(p.secondaryContainer, p.onSecondaryContainer))
            layoutParams = LinearLayout.LayoutParams(ui.dp(size + 4), ui.dp(size))
            // Ícone que pode girar sem girar o fundo (o botão tem cantos de grupo, não é um círculo)
            setImageDrawable(android.graphics.drawable.RotateDrawable().apply {
                drawable = getDrawable(R.drawable.ic_refresh)!!.mutate()
                fromDegrees = 0f; toDegrees = 360f
                isPivotXRelative = true; pivotX = 0.5f; isPivotYRelative = true; pivotY = 0.5f
                setTint(p.onSecondaryContainer)
            })
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); kick(); rescan(full = true) }
        }
    }

    /** Botão Settings, no terceiro tom (tertiary). */
    private fun settingsIcon(size: Int): ImageView = with(a) {
        ui.iconButton(R.drawable.ic_settings, p.onTertiaryContainer, "Settings", p.tertiaryContainer, size).apply {
            setTag(R.id.tone_now, Tone(p.tertiaryContainer, p.onTertiaryContainer))
            layoutParams = LinearLayout.LayoutParams(ui.dp(size + 4), ui.dp(size))
            // Engrenagem parada: sem giro no toque (o giro deixava a de cima a 90° e a da linha do
            // "Songs" a 0°, e a troca entre as duas ao rolar parecia outro giro)
            setOnClickListener { openSettings() }
        }
    }

    // ---------------------------------------------------------------- cabeçalho fixo

    /** Quanto a lista rolou desde o topo (em px; muito, se a primeira linha já saiu da tela). */
    private fun scrolledPx(): Int = with(a) {
        if (list.childCount == 0) return 0
        return if (list.firstVisiblePosition == 0) list.paddingTop - list.getChildAt(0).top else Int.MAX_VALUE
    }

    /**
     * A lista rolou: a linha do nome do app sobe junto com o dedo (o cabeçalho anda para cima a
     * altura dela) e o logo e o nome ficam transparentes. O grupo Rescan + Settings não some: desce,
     * na mesma medida, até o lugar dele na linha do "Songs", sem mudar de tamanho. No fim do
     * caminho, o grupo da linha do "Songs" (no mesmo lugar e do mesmo tamanho) passa a ser o
     * mostrado e o que recebe os toques. Voltando ao topo, tudo volta.
     */
    fun onScrolled(): Unit = with(a) {
        if (!this@LibraryHeader::pinned.isInitialized || appRow.height == 0) return
        val h = appRow.height
        val f = (scrolledPx().coerceAtMost(h).coerceAtLeast(0) / h.toFloat())
        val moves = libraryHeader.visibility == View.VISIBLE && songsGroup.width > 0 && topGroup.width > 0
        val arrived = moves && f >= 1f
        if (pinned.translationY == -f * h && lastF == f && lastArrived == arrived) return
        lastF = f; lastArrived = arrived
        pinned.translationY = -f * h
        for (i in 0 until appRow.childCount) appRow.getChildAt(i).let { if (it !== topGroup) it.alpha = 1f - f }
        if (moves) {
            // Caminho do grupo de cima até o lugar do de baixo, em coordenadas do cabeçalho
            val dx = offsetIn(songsGroup, pinned, true) - offsetIn(topGroup, pinned, true)
            val dy = offsetIn(songsGroup, pinned, false) - offsetIn(topGroup, pinned, false)
            topGroup.translationX = dx * f; topGroup.translationY = dy * f
            topGroup.alpha = if (arrived) 0f else 1f
            songsGroup.alpha = if (arrived) 1f else 0f
            // Visível (mesmo transparente) para receber os toques depois da metade do caminho
            songsGroup.visibility = if (f > 0.5f) View.VISIBLE else View.INVISIBLE
        } else {
            topGroup.translationX = 0f; topGroup.translationY = 0f
            topGroup.alpha = 1f - f
            songsGroup.alpha = 0f; songsGroup.visibility = View.INVISIBLE
        }
        topGroup.isEnabled = f < 0.5f
        (songsGroup as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) g.getChildAt(i).isClickable = f > 0.5f }
        (topGroup as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) g.getChildAt(i).isClickable = f <= 0.5f }
    }

    private var lastF = -1f
    private var lastArrived = false

    /** Posição de [v] dentro de [root] pelo layout (sem os deslocamentos de animação). */
    private fun offsetIn(v: View, root: View, x: Boolean): Float {
        var o = 0f; var c: View = v
        while (c !== root) { o += if (x) c.left - (if (c !== v) c.scrollX else 0) else c.top - (if (c !== v) c.scrollY else 0); c = c.parent as? View ?: break }
        return o
    }

    /**
     * Sem pastas, o Rescan some e o Settings fica sozinho: ganha os cantos grandes dos dois lados
     * (com o Rescan, os do lado de dentro do grupo são pequenos).
     */
    fun updateTopGroup(): Unit = with(a) {
        val alone = rescanButton.visibility != View.VISIBLE
        val r = if (alone) ui.segmentRadiiH(0, 1) else ui.segmentRadiiH(1, 2)
        ui.shape(settingsButton, r)
        settingsButton.background = ui.touchableShape(p.tertiaryContainer, r, p.onTertiaryContainer)
        (settingsButton.layoutParams as? LinearLayout.LayoutParams)?.leftMargin = if (alone) 0 else ui.dp(2)
        settingsButton.requestLayout()
        // O caminho do grupo ao rolar muda com o tamanho dele: refaz depois do novo layout
        pinned.post { lastF = -1f; onScrolled() }
    }

}
