package com.vidal.ttmldownloader.ui.main

import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.ui.Tone
import com.vidal.ttmldownloader.ui.Ui

/** Topo da tela inicial (logo, Rescan, Settings, busca, ordem e resumo da biblioteca) e o rodapé com a mensagem de lista vazia. Usa o estado da [MainActivity]. */
internal class LibraryHeader(private val a: MainActivity) {

    fun buildHeader(): View = with(a) {
        ui.vertical().apply {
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
                // Rescan (relê tudo do zero) num círculo tonal e Settings num quadrado arredondado no
                // terceiro tom: formatos e cores diferentes, como no M3 Expressive
                rescanButton = ui.iconButton(R.drawable.ic_refresh, p.onSecondaryContainer, "Rescan all folders", p.secondaryContainer, 48).apply {
                    setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); rescan(full = true) }
                }
                addView(rescanButton)
                addView(ui.hgap(8))
                settingsButton = ui.iconButton(R.drawable.ic_settings, p.onTertiaryContainer, "Settings", p.tertiaryContainer, 48, radiusDp = 16).apply {
                    setOnClickListener { openSettings() }
                }
                addView(settingsButton)
            })

            // Biblioteca: título, resumo e filtros (somem quando não há pasta escolhida)
            libraryHeader = ui.vertical()
            addView(libraryHeader)
            libraryHeader.addView(ui.horizontal().apply {
                setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0)
                addView(ui.text("Songs", 26f, p.onSurface, ui.bold).apply { letterSpacing = -0.01f }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                scanSpinner = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
                    indeterminateTintList = ColorStateList.valueOf(p.primary)
                    visibility = View.GONE
                }
                addView(scanSpinner)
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
                val box = EditText(context).apply {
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
            if (animate) indicator.animate().translationX(x).setDuration(260)
                .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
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
            if (s == Sort.ARTIST && adapter.byArtist) continue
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
        val n = tracks.size
        ui.fade(scanSpinner, scanning)
        showScanCount()
        librarySummary.text = when {
            scanning -> "Looking for songs in your folders…"
            n == 0 -> "No songs yet."
            else -> plural(n, "song", "songs") + "  ·  " +
                nf.format(tracks.count { it.ttmlId != null }) + " with TTML  ·  " +
                nf.format(tracks.count { it.lrcId != null }) + " with LRC"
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
        val b = rescanButton
        b.isEnabled = !scanning
        val tone = if (scanning) Tone(ui.alpha(p.secondaryContainer, 0.5f), ui.alpha(p.onSecondaryContainer, 0.38f)) else Tone(p.secondaryContainer, p.onSecondaryContainer)
        ui.toneTo(b, tone, 50) { fg -> b.drawable?.setTint(fg) }
    }
}
