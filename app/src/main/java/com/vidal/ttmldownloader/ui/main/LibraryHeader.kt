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

    /** O cabeçalho da lista (para saber quanto ele rolou). */
    lateinit var headerView: View

    fun buildHeader(): View = with(a) {
        ui.vertical().also { headerView = it }.apply {
            clipChildren = false // a faixa de chips passa da margem da lista até as bordas da tela
            // Topo: logo, nome, uma frase e a engrenagem (Settings)
            addView(ui.horizontal().apply {
                setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(20))
                addView(ImageView(context).apply {
                    setImageDrawable(getDrawable(R.drawable.ic_logo))
                    layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
                    contentDescription = getString(R.string.app_name)
                })
                addView(ui.hgap(12))
                // Título e frase numa linha só, para caber ao lado do botão de Settings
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
                addView(ui.buttonGroup(listOf(rescanButton, settingsButton)))
            })

            // Now playing: o que outro app está tocando (com a opção ligada e o acesso a notificações)
            addView(npCard.build(), ui.lp().apply { bottomMargin = ui.dp(14) })
            // Biblioteca: título, resumo e filtros (somem quando não há pasta escolhida)
            libraryHeader = ui.vertical()
            addView(libraryHeader)
            libraryHeader.addView(ui.horizontal().apply {
                setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0)
                // "Songs" grande, na tipografia "emphasized"; encolhe ao rolar ([onScrolled])
                songsTitle = ui.text("Songs", 34f, p.onSurface, ui.display).apply {
                    letterSpacing = -0.01f
                    pivotX = 0f
                }
                addView(songsTitle, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                // Indicador de carregamento do M3 Expressive (forma de "sol") durante o scan
                scanSpinner = ImageView(context).apply {
                    setImageDrawable(com.vidal.ttmldownloader.ui.LoadingDrawable(p.primary))
                    visibility = View.GONE
                    contentDescription = "Looking for songs"
                }
                addView(scanSpinner, LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)))
            })
            // Resumo à esquerda e, durante o scan, a contagem de músicas subindo à direita
            librarySummary = ui.text("", 13.5f, p.onSurfaceVariant)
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
                icon.drawable?.setTint(fg); label.setTextColor(fg)
                (icon.parent as View).contentDescription = label.text.toString() + if (on) ", selected" else ""
            }
            val half = options.width / 2
            if (half == 0) return
            val x = if (adapter.ascending) 0f else half.toFloat()
            indicator.animate().cancel()
            // Desliza com uma mola elástica (M3 Expressive)
            if (animate) indicator.animate().translationX(x).setDuration(400)
                .setInterpolator(com.vidal.ttmldownloader.ui.Motion.bouncy(400)).start()
            else indicator.translationX = x
        }
        for ((asc, label, icon) in listOf(Triple(true, "Ascending", R.drawable.ic_arrow_up), Triple(false, "Descending", R.drawable.ic_arrow_down))) {
            val iconView = ui.icon(icon, p.onSurfaceVariant, 18)
            val labelView = ui.text(label, 13.5f, p.onSurfaceVariant, ui.medium)
            parts += Triple(asc, iconView, labelView)
            options.addView(ui.horizontal().apply {
                gravity = Gravity.CENTER
                isClickable = true
                background = ui.touchable(0x00000000, 50, p.onSurface)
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
                    if (adapter.effectiveSort != s) { adapter.sort = s; adapter.ascending = s.natural; saveSort() }
                    popup.dismiss()
                }
            }, ui.lp().apply { topMargin = ui.dp(2) })
        }
        popup.showAsDropDown(anchor, anchor.width - ui.dp(264), ui.dp(6))
    }

    /** Contagem à direita do resumo: aparece só durante o scan, depois da primeira leitura. */
    fun showScanCount(): Unit = with(a) {
        val found = ScanJob.found
        val show = ScanJob.running && found >= 0
        ui.fade(scanCount, show)
        if (show) scanCount.text = plural(found, "song", "songs")
    }

    /** Resumo da biblioteca, filtros e mensagem de lista vazia. */
    fun renderLibrary(): Unit = with(a) {
        npCard.render()
        val n = tracks.size
        ui.fade(scanSpinner, scanning)
        showScanCount()
        librarySummary.text = when {
            scanning -> "Looking for songs in your folders…"
            n == 0 -> "No songs yet."
            // Números em destaque (tipografia "emphasized"), na cor principal
            else -> ui.emphNumbers(plural(n, "song", "songs") + "  ·  " +
                nf.format(tracks.count { it.ttmlId != null }) + " with TTML  ·  " +
                nf.format(tracks.count { it.lrcId != null }) + " with LRC", 1.25f, p.onSurface)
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
        val tone = if (scanning) Tone(ui.alpha(p.secondaryContainer, 0.5f), ui.alpha(p.onSecondaryContainer, 0.38f)) else Tone(p.secondaryContainer, p.onSecondaryContainer)
        // O Rescan do topo e o da barra fina andam juntos
        for (b in listOfNotNull(rescanButton, compactRescan)) {
            b.isEnabled = !scanning
            ui.toneTo(b, tone, 50) { fg -> b.drawable?.setTint(fg) }
        }
    }

    /** Botão Rescan (relê tudo do zero), na cor secondary. */
    private fun rescanIcon(size: Int): ImageView = with(a) {
        ui.iconButton(R.drawable.ic_refresh, p.onSecondaryContainer, "Rescan all folders", p.secondaryContainer, size).apply {
            setTag(R.id.tone_now, Tone(p.secondaryContainer, p.onSecondaryContainer))
            layoutParams = LinearLayout.LayoutParams(ui.dp(size + 4), ui.dp(size))
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); rescan(full = true) }
        }
    }

    /** Botão Settings, no terceiro tom (tertiary). */
    private fun settingsIcon(size: Int): ImageView = with(a) {
        ui.iconButton(R.drawable.ic_settings, p.onTertiaryContainer, "Settings", p.tertiaryContainer, size).apply {
            setTag(R.id.tone_now, Tone(p.tertiaryContainer, p.onTertiaryContainer))
            layoutParams = LinearLayout.LayoutParams(ui.dp(size + 4), ui.dp(size))
            setOnClickListener { openSettings() }
        }
    }

    // ---------------------------------------------------------------- barra flexível

    /**
     * Barra fina do topo (app bar flexível do M3 Expressive): aparece quando o "Songs" grande sai
     * da tela ao rolar, com o título pequeno, a busca e os botões Rescan e Settings em grupo.
     */
    fun buildCompactBar(): LinearLayout = with(a) {
        ui.horizontal().apply {
            setBackgroundColor(p.bg)
            elevation = ui.dp(3).toFloat()
            visibility = View.GONE
            setPadding(ui.dp(20), ui.dp(8), ui.dp(12), ui.dp(8))
            addView(ui.text("Songs", 22f, p.onSurface, ui.titleFace), ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // Busca: volta ao topo e abre o teclado no campo de busca
            addView(ui.iconButton(R.drawable.ic_search, p.onSurfaceVariant, "Search songs", p.surfaceVariant, 44).apply {
                setOnClickListener { focusSearch() }
            })
            addView(ui.hgap(8))
            compactRescan = rescanIcon(44)
            addView(ui.buttonGroup(listOf(compactRescan!!, settingsIcon(44))))
        }
    }

    /** Volta ao topo da lista e põe o cursor na busca, com o teclado aberto. */
    fun focusSearch(): Unit = with(a) {
        list.setSelection(0)
        searchBox.requestFocus()
        searchBox.post {
            (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(searchBox, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /** Distância de [v] até o topo de [ancestor], somando as views do meio. */
    private fun topIn(v: View, ancestor: View): Int {
        var y = 0; var c: View? = v
        while (c != null && c !== ancestor) { y += c.top; c = c.parent as? View }
        return y
    }

    /**
     * A lista rolou: o "Songs" grande encolhe e some aos poucos e, quando ele sai da tela, a barra
     * fina aparece no topo.
     */
    fun onScrolled(): Unit = with(a) {
        if (!this@LibraryHeader::headerView.isInitialized || !compactReady) return
        if (songsTitle.height == 0) return // antes do primeiro layout
        val first = list.firstVisiblePosition
        val head = headerView
        val scrolled = if (first == 0 && head.parent === list) list.paddingTop - head.top else Int.MAX_VALUE
        val titleTop = topIn(songsTitle, head)
        val f = if (scrolled == Int.MAX_VALUE) 1f else ((scrolled - titleTop + songsTitle.height / 2f) / songsTitle.height).coerceIn(0f, 1f)
        songsTitle.alpha = 1f - f
        songsTitle.scaleX = 1f - 0.2f * f; songsTitle.scaleY = songsTitle.scaleX
        ui.fade(compactBar, f >= 1f && folders.isNotEmpty() && !adapter.selecting, slideDp = 8)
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
    }

    /** Rescan da barra fina (pintado junto com o do topo). */
    var compactRescan: ImageView? = null

    lateinit var songsTitle: android.widget.TextView
}
