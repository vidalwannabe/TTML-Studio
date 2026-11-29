package com.vidal.ttmldownloader

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.DocumentsContract
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat

class MainActivity : Activity(), Job.Listener, ScanJob.Listener {

    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val tracks get() = Job.tracks
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(java.util.Locale.US)

    private lateinit var ui: Ui
    private val p get() = ui.p
    private lateinit var adapter: TrackAdapter
    private lateinit var list: ListView
    /** Faixa de baixo com o cartão flutuante ([dock]): o espaço que muda ([panel]) e os botões. */
    private lateinit var fabBox: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var panel: LinearLayout
    /** O que o [panel] mostra agora. */
    private var panelMode = Panel.NONE
    private enum class Panel { NONE, PROGRESS, REPORT, FIX, CONVERT, CONVERT_REPORT }
    private lateinit var deleteButton: ImageView
    /** Pausar / continuar, no lugar da lixeira durante o download. */
    private lateinit var pauseButton: ImageView
    /** Botões Download e lixeira do cartão flutuante (somem com a lista de uma categoria aberta). */
    private lateinit var buttonsRow: LinearLayout
    /** Categoria do relatório com a lista aberta (o texto da pill tocada); null = lista fechada. */
    private var reportCat: String? = null
    private lateinit var covers: CoverLoader
    /** Preto puro (Tweaks) quando a tela foi criada: mudou em Settings, a tela é recriada. */
    private var blackAtCreate = false
    private lateinit var selBar: LinearLayout
    private lateinit var selText: TextView
    private lateinit var root: android.widget.FrameLayout
    /** Destaque da primeira abertura em volta do botão de Settings; nulo quando não aparece. */
    private var spotlight: Spotlight? = null

    // Partes da tela que mudam
    private lateinit var libraryHeader: LinearLayout
    private lateinit var rescanButton: ImageView
    private lateinit var settingsButton: ImageView
    private lateinit var sortButton: ImageView
    private lateinit var download: LinearLayout
    // Progresso (dentro do cartão flutuante)
    private lateinit var progressView: LinearLayout
    private lateinit var progressTitle: TextView
    private lateinit var progressPercent: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var progressDetail: TextView
    private lateinit var librarySummary: TextView
    private lateinit var scanCount: TextView
    private lateinit var scanSpinner: ProgressBar
    private lateinit var chips: LinearLayout
    private lateinit var empty: LinearLayout
    private lateinit var emptyBadge: ImageView
    private lateinit var emptyTitle: TextView
    private lateinit var emptyText: TextView
    private lateinit var emptyAdd: LinearLayout

    /** Apagando letras (a tela fica ocupada como numa procura). */
    private var deleting = false
    /** Procurando músicas ([ScanJob], fora da tela) ou apagando letras. */
    private val scanning get() = ScanJob.running || deleting
    /** Geração da leitura em segundo plano ([TrackInfoReader]); mudar o número cancela a leitura em andamento. */
    @Volatile private var infoGen = 0
    /** Leitura em andamento (para mostrar o avanço nos chips); nulo quando não há leitura. */
    @Volatile private var infoReader: TrackInfoReader? = null
    private var wasRunning = false
    private var wasConverting = false
    private val running get() = Job.running
    private val stop get() = Job.stop

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))

        blackAtCreate = prefs.getBoolean("black", false)
        covers = CoverLoader(this, ui.dp(52))
        adapter = TrackAdapter(ui, tracks, covers) { openPreview(it) }
        adapter.canSelect = { !running && !Job.converting }
        // Instalação nova: Date modified, mais recente primeiro (quem já escolheu fica com a sua)
        adapter.sort = Sort.of(prefs.getString("sort", null) ?: Sort.MODIFIED.key)
        adapter.ascending = prefs.getBoolean("sortAsc", adapter.sort.natural)
        adapter.byArtist = prefs.getBoolean("byArtist", false)
        adapter.onSelectionChanged = { renderSelection() }
        // Álbum aberto: as músicas dele vão para a frente da leitura da sincronia
        adapter.onAlbumOpened = { infoReader?.prioritize(it) }
        list = ListView(this).apply {
            setBackgroundColor(p.bg)
            divider = ColorDrawable(0)
            dividerHeight = ui.dp(8)
            selector = ColorDrawable(0)
            clipToPadding = false
            clipChildren = false
            // Espaço embaixo para o botão fixo não cobrir a última música
            setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(100))
            isVerticalScrollBarEnabled = false
        }
        // O botão de download fica fixo embaixo (criado antes do cabeçalho, que o usa)
        download = ui.primaryButton("Download lyrics", R.drawable.ic_download).apply {
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                if (running) stopDownload() else startDownload()
            }
        }
        list.addHeaderView(buildHeader(), null, false)
        list.addFooterView(buildFooter(), null, false)
        list.adapter = adapter
        // Apagar todas as letras: botão pequeno, só o ícone, à direita do Download
        deleteButton = ui.iconButton(R.drawable.ic_delete, p.error, "Delete all lyrics", p.errorContainer, 56).apply {
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); confirmDeleteLyrics() }
        }
        // Durante o download: pausar (laranja) e, pausado, continuar (verde)
        pauseButton = ui.iconButton(R.drawable.ic_pause, p.warning, "Pause", p.warningContainer, 56).apply {
            visibility = View.GONE
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                if (Job.paused) Job.resume() else Job.pause()
                updateDockButtons(); renderDock(); Job.onNotify?.invoke()
            }
        }
        buildDock()
        // Barra de seleção, fixa no topo: quantas músicas, "Select all" e um X para limpar
        selText = ui.text("", 16f, p.onPrimaryContainer, ui.medium)
        selBar = ui.horizontal().apply {
            setBackgroundColor(p.primaryContainer)
            setPadding(ui.dp(8), ui.dp(6), ui.dp(12), ui.dp(6))
            elevation = ui.dp(4).toFloat()
            visibility = View.GONE
            addView(ui.iconButton(R.drawable.ic_close, p.onPrimaryContainer, "Clear selection", 0x00000000, 44).apply {
                setOnClickListener { adapter.clearSelection() }
            })
            addView(ui.hgap(6))
            addView(selText, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.textButton("Select all").apply { setTextColor(p.onPrimaryContainer); setOnClickListener { adapter.selectAllVisible() } })
        }
        root = android.widget.FrameLayout(this).apply {
            setBackgroundColor(p.bg)
            addView(list, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(fabBox, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            addView(selBar, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
        setContentView(root)
        // Barras do sistema transparentes: a lista passa por trás da barra de status (o espaço dela
        // fica no começo da lista) e da barra de navegação; o cartão flutuante fica acima desta
        ui.edgeToEdge(this)
        ui.onInsets(root) { b ->
            root.setPadding(b.left, 0, b.right, 0)
            list.setPadding(list.paddingLeft, b.top, list.paddingRight, list.paddingBottom)
            selBar.setPadding(ui.dp(8), ui.dp(6) + b.top, ui.dp(12), ui.dp(6))
            fabBox.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12) + b.bottom)
        }
        renderLayout()
        // Ao abrir: mostra a lista guardada, sem procurar de novo (a procura completa é o botão Rescan)
        if (!running) {
            if (tracks.isEmpty()) openFromCache()
            else { adapter.refresh(); renderLibrary(); readInfo() } // o app continuava aberto na memória: mantém a lista
        }
        maybeSpotlight()
        maybeReleaseNotes()
        maybeCheckUpdate()
    }

    // ---------------------------------------------------------------- notas da versão e atualização

    private fun versionName() = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    @Suppress("DEPRECATION")
    private fun versionCode(): Long = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    } catch (_: Exception) { 0L }

    /**
     * Primeira abertura depois de atualizar: as notas da versão. Numa instalação nova, não aparece
     * (sem a preferência "lastVersion" e sem nada de uma versão antiga, como pastas ou o destaque
     * da primeira abertura já visto, é instalação nova).
     */
    private fun maybeReleaseNotes() {
        val code = versionCode()
        val upgrade = if (prefs.contains("lastVersion")) prefs.getLong("lastVersion", 0) < code
            else prefs.contains(MusicFolder.KEY) || prefs.contains("welcomed") || prefs.contains("sort")
        prefs.edit().putLong("lastVersion", code).apply()
        if (!upgrade) return
        val version = versionName()
        val notes = ReleaseNotes.of(version) ?: return
        // Topo: ícone do app à esquerda; nome e versão à direita
        val head = ui.horizontal().apply {
            setPadding(ui.dp(24), ui.dp(22), ui.dp(24), ui.dp(4))
            addView(ImageView(context).apply { setImageDrawable(getDrawable(R.drawable.ic_logo)) }, LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)))
            addView(ui.hgap(14))
            addView(ui.vertical().apply {
                addView(ui.text(getString(R.string.app_name), 18f, p.onSurface, ui.medium))
                addView(ui.text("Version $version", 13.5f, p.onSurfaceVariant))
            })
        }
        val body = ui.vertical().apply {
            setPadding(ui.dp(24), ui.dp(12), ui.dp(24), 0)
            addView(ui.text("What's new", 14f, p.primary, ui.medium).apply { setPadding(0, 0, 0, ui.dp(6)) })
            for (n in notes) addView(ui.text("•  $n", 14f, p.onSurfaceVariant).apply { setPadding(0, ui.dp(3), 0, ui.dp(3)) })
        }
        ui.dialog()
            .setCustomTitle(head)
            .setView(android.widget.ScrollView(this).apply { addView(body) })
            .setPositiveButton("OK", null)
            .show()
    }

    /**
     * Atualização automática (Settings): uma vez por abertura do app, procura uma versão nova nos
     * releases do GitHub. Sem internet ou sem release, não faz nada e não avisa.
     */
    private fun maybeCheckUpdate() {
        if (!prefs.getBoolean("autoUpdate", false) || Updater.checked) return
        Updater.checked = true
        val current = versionName()
        Thread {
            val r = Updater.check(current) ?: return@Thread
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                ui.dialog()
                    .setTitle("Update available")
                    .setMessage("Version ${r.version} is available (you have $current). Download and install it now?")
                    .setPositiveButton("Update") { _, _ -> downloadUpdate(r) }
                    .setNegativeButton("Later", null)
                    .show()
            }
        }.start()
    }

    private fun downloadUpdate(r: Updater.Release) {
        toast("Downloading version ${r.version}…")
        val app = applicationContext
        Thread {
            val file = try { Updater.download(app, r) { } } catch (_: Exception) { null }
            runOnUiThread {
                if (file == null) { toast("Couldn't download the update."); return@runOnUiThread }
                if (!isDestroyed) Updater.install(this, file)
            }
        }.start()
    }

    /**
     * Abertura do app: monta a lista com o que está guardado ([Scanner] com useCacheOnly) e aplica a
     * sincronia guardada ([TrackInfoReader.applyCached]) antes de mostrar, sem abrir arquivos. Só
     * procura nas pastas quando ainda não existe lista guardada (ou ela não cobre todas as pastas).
     */
    private fun openFromCache() {
        if (MusicFolder.load(prefs).isEmpty()) return
        ScanJob.request(this, cacheOnly = true)
        updateRescanButton(); renderLibrary()
    }

    /** Atualiza a barra de seleção e os textos dos botões (baixar/apagar só o selecionado). */
    private fun renderSelection() {
        val n = adapter.selected.size
        selBar.visibility = if (n > 0) View.VISIBLE else View.GONE
        selText.text = plural(n, "lyric selected", "lyrics selected")
        deleteButton.contentDescription = if (n > 0) "Delete the selected lyrics" else "Delete all lyrics"
        setDownloadButton()
    }

    /** Voltar com músicas selecionadas: limpa a seleção em vez de sair. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (adapter.selecting) adapter.clearSelection() else super.onBackPressed()
    }

    /**
     * Primeira abertura depois de instalar: escurece a tela com um recorte em volta do botão de
     * Settings e o texto "Setup first". Tocar no botão abre Settings e o destaque não volta mais
     * (preferência "welcomed"; quem já tinha visto o antigo aviso "Welcome" ou já tem pastas não vê).
     */
    private fun maybeSpotlight() {
        if (prefs.getBoolean("welcomed", false) || MusicFolder.load(prefs).isNotEmpty()) return
        val s = Spotlight(this, settingsButton, "Setup first") { openSettings() }
        spotlight = s
        root.addView(s, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        s.start()
    }

    private fun openSettings() {
        spotlight?.let { s ->
            prefs.edit().putBoolean("welcomed", true).apply()
            root.removeView(s)
            spotlight = null
        }
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    /** Abre a prévia da letra (com a música tocando) em estilo karaokê. */
    private fun openPreview(t: Track) {
        val lyricsId = t.ttmlId ?: t.lrcId ?: return
        startActivity(Intent(this, LyricsPreviewActivity::class.java)
            .putExtra("tree", t.tree.toString())
            .putExtra("audio", t.docId)
            .putExtra("lyrics", lyricsId)
            .putExtra("lyricsName", if (t.ttmlId != null) t.base + ".ttml" else t.base + ".lrc")
            .putExtra("dir", t.dirId)
            .putExtra("title", t.title)
            .putExtra("album", t.folder))
    }

    // ---------------------------------------------------------------- tela

    private fun buildHeader(): View = ui.vertical().apply {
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
            // Rescan (relê tudo do zero) ao lado do botão de Settings, no mesmo estilo
            rescanButton = ui.iconButton(R.drawable.ic_refresh, p.onSurfaceVariant, "Rescan all folders", p.surface, 40).apply {
                setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); rescan(full = true) }
            }
            addView(rescanButton)
            addView(ui.hgap(8))
            settingsButton = ui.iconButton(R.drawable.ic_settings, p.onSurfaceVariant, "Settings", p.surface, 40).apply {
                setOnClickListener { openSettings() }
            }
            addView(settingsButton)
        })

        // Biblioteca: título, resumo e filtros (somem quando não há pasta escolhida)
        libraryHeader = ui.vertical()
        addView(libraryHeader)
        libraryHeader.addView(ui.horizontal().apply {
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0)
            addView(ui.text("Songs", 21f, p.onSurface, ui.bold), ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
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
            background = ui.rounded(p.surface, 50)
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
                    clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                    adapter.query = s?.toString() ?: ""
                    renderLibrary()
                }
            })
            addView(box, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(clear)
        }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sortButton = ui.iconButton(R.drawable.ic_sort, p.onSurfaceVariant, "", p.surface, 48).apply {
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

    private fun buildFooter(): View = ui.vertical().apply {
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

    /**
     * Partes da tela que dependem de haver pastas. Sem pasta (elas ficam em Settings), somem o
     * botão de download, o Rescan, o progresso e a lista de músicas, e aparece um aviso para
     * adicionar pastas.
     */
    private fun renderLayout() {
        val none = MusicFolder.load(prefs).isEmpty()
        fabBox.visibility = if (none) View.GONE else View.VISIBLE
        updateDockButtons()
        libraryHeader.visibility = if (none) View.GONE else View.VISIBLE
        rescanButton.visibility = if (none) View.GONE else View.VISIBLE
        renderDock()
        updateRescanButton()
        if (::empty.isInitialized) renderLibrary()
    }

    /** Pergunta antes de apagar todos os .ttml e .lrc das pastas escolhidas. Não dá para desfazer. */
    private fun confirmDeleteLyrics() {
        if (running) { toast("Wait until the download finishes, or tap Stop."); return }
        if (Job.converting) { toast("Wait for the TTML conversion to finish."); return }
        if (scanning) { toast("Wait for the song search to finish."); return }
        val sel = adapter.selecting
        val target = if (sel) adapter.selectedTracks() else tracks.toList()
        val ttml = target.count { it.ttmlId != null }
        val lrc = target.count { it.lrcId != null }
        if (ttml + lrc == 0) { toast(if (sel) "The selected songs have no lyrics." else "There are no lyrics in these folders."); return }
        ui.dialog()
            .setTitle(if (sel) "Delete ${plural(target.size, "lyric", "lyrics")}?" else "Delete all lyrics?")
            .setMessage(
                "This deletes ${plural(ttml, "TTML file", "TTML files")} and ${plural(lrc, "LRC file", "LRC files")} " +
                    (if (sel) "of the selected lyrics. " else "from your music folders. ") + "Your music files stay. This can't be undone.",
            )
            .setPositiveButton("Delete") { _, _ -> deleteLyrics(target) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteLyrics(list: List<Track>) {
        adapter.clearSelection()
        deleting = true; updateRescanButton(); renderLibrary()
        Thread {
            var deleted = 0; var failed = 0
            for (t in list) for (id in listOfNotNull(t.ttmlId, t.lrcId)) {
                try {
                    if (DocumentsContract.deleteDocument(contentResolver, DocumentsContract.buildDocumentUriUsingTree(t.tree, id))) deleted++ else failed++
                } catch (_: Exception) { failed++ }
            }
            runOnUiThread {
                deleting = false; updateRescanButton()
                toast("Deleted ${plural(deleted, "lyrics file", "lyrics files")}" + if (failed > 0) ", $failed failed." else ".")
                rescan()
            }
        }.start()
    }

    /** Filtros da lista: os fixos e, com mais de uma pasta, um por pasta. */
    private fun filters(): List<Filter> {
        val folders = MusicFolder.load(prefs)
        return Filter.FIXED + if (folders.size > 1) folders.map { Filter.folder(it) } else emptyList()
    }

    /** Filtros da lista, com a contagem de cada um. Os lentos mostram um indicador até a leitura terminar. */
    private fun renderChips() {
        chips.removeAllViews()
        val all = filters()
        // O filtro escolhido sumiu (pasta removida): volta para All
        if (all.none { it.key == adapter.filter.key }) adapter.filter = Filter.ALL
        val lyricsDone = tracks.all { it.lyricsRead }
        for (f in all) {
            val sel = adapter.filter.key == f.key
            val loading = !scanning && f.slow && !lyricsDone
            val n = adapter.count(f)
            if (f.hideEmpty && n == 0 && !loading && !sel) continue
            // Desligado: fundo branco (como a busca). Ligado: um tom de destaque mais forte.
            val tone = if (sel) Tone(p.chipSelected, p.onPrimaryContainer) else Tone(p.surface, p.onSurfaceVariant)
            chips.addView(ui.horizontal().apply {
                isClickable = true
                background = ui.touchable(tone.container, 50, tone.content)
                setPadding(ui.dp(if (sel) 10 else 14), ui.dp(7), ui.dp(14), ui.dp(7))
                if (sel) { addView(ui.icon(R.drawable.ic_check, tone.content, 16)); addView(ui.hgap(6)) }
                if (loading) {
                    // Ainda lendo os arquivos: o que achou até agora, quanto da leitura já foi e um indicador
                    val pct = infoPercent()
                    addView(ui.text("${f.label}  ${nf.format(n)}", 13.5f, tone.content, ui.medium))
                    addView(ui.hgap(8))
                    addView(ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
                        indeterminateTintList = ColorStateList.valueOf(tone.content)
                    }, LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)))
                    if (pct != null) { addView(ui.hgap(6)); addView(ui.text("$pct%", 12.5f, ui.alpha(tone.content, 0.75f), ui.medium)) }
                    contentDescription = "${f.label}, ${nf.format(n)} so far, checking files" + (pct?.let { ", $it percent" } ?: "")
                } else {
                    addView(ui.text("${f.label}  ${nf.format(n)}", 13.5f, tone.content, ui.medium))
                }
                contentDescription = (contentDescription ?: f.label).toString() + if (sel) ", selected" else ""
                setOnClickListener {
                    if (!sel) it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    adapter.filter = f; renderLibrary()
                }
            }, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(8) })
        }
    }

    /** Quanto da leitura em segundo plano já foi (0 a 99), ou nulo sem leitura. */
    private fun infoPercent(): Int? {
        val r = infoReader ?: return null
        if (r.total == 0) return null
        return minOf(99, r.done.get() * 100 / r.total)
    }

    // ---------------------------------------------------------------- ordem

    private fun updateSortButton() {
        sortButton.contentDescription = "Sort: ${adapter.effectiveSort.label}, " + if (adapter.ascending) "ascending" else "descending"
    }

    private fun saveSort() {
        prefs.edit().putString("sort", adapter.sort.key).putBoolean("sortAsc", adapter.ascending).apply()
        updateSortButton()
    }

    /**
     * Lista de ordenação: no topo, crescente/decrescente (muda na hora e a lista continua aberta);
     * embaixo, as opções (escolher uma aplica e fecha). Cada opção começa na direção natural dela
     * (A→Z, mais recente primeiro, mais letras faltando primeiro, mais músicas primeiro).
     */
    private fun showSortMenu(anchor: View) {
        val box = ui.vertical().apply {
            background = ui.rounded(p.surface, 24)
            elevation = ui.dp(8).toFloat()
            setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(8))
        }
        val popup = android.widget.PopupWindow(box, ui.dp(264), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(0))
            elevation = ui.dp(8).toFloat()
        }
        // Crescente / decrescente, como dois botões lado a lado
        val toggle = ui.horizontal().apply {
            background = ui.rounded(p.surfaceVariant, 50)
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
        }
        fun renderToggle() {
            toggle.removeAllViews()
            for ((asc, label, icon) in listOf(Triple(true, "Ascending", R.drawable.ic_arrow_up), Triple(false, "Descending", R.drawable.ic_arrow_down))) {
                val on = adapter.ascending == asc
                val tone = if (on) Tone(p.primary, p.onPrimary) else Tone(0x00000000, p.onSurfaceVariant)
                toggle.addView(ui.horizontal().apply {
                    gravity = Gravity.CENTER
                    isClickable = true
                    background = ui.touchable(tone.container, 50, tone.content)
                    setPadding(ui.dp(8), ui.dp(8), ui.dp(10), ui.dp(8))
                    addView(ui.icon(icon, tone.content, 18)); addView(ui.hgap(6))
                    addView(ui.text(label, 13.5f, tone.content, ui.medium))
                    contentDescription = label + if (on) ", selected" else ""
                    setOnClickListener {
                        if (adapter.ascending != asc) {
                            it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                            adapter.ascending = asc; saveSort(); renderToggle()
                        }
                    }
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        renderToggle()
        box.addView(toggle, ui.lp().apply { leftMargin = ui.dp(4); rightMargin = ui.dp(4); bottomMargin = ui.dp(6) })
        for (s in Sort.values()) {
            // Com a lista por artista, ordenar por artista não muda nada: a opção não aparece
            if (s == Sort.ARTIST && adapter.byArtist) continue
            val on = adapter.effectiveSort == s
            box.addView(ui.horizontal().apply {
                isClickable = true
                background = ui.touchable(if (on) p.primaryContainer else p.surface, 16)
                setPadding(ui.dp(14), ui.dp(12), ui.dp(12), ui.dp(12))
                addView(ui.text(s.label, 15f, if (on) p.onPrimaryContainer else p.onSurface, ui.medium), ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (on) addView(ui.icon(R.drawable.ic_check, p.onPrimaryContainer, 20))
                contentDescription = s.label + if (on) ", selected" else ""
                setOnClickListener {
                    if (adapter.effectiveSort != s) { adapter.sort = s; adapter.ascending = s.natural; saveSort() }
                    popup.dismiss()
                }
            }, ui.lp().apply { topMargin = ui.dp(2) })
        }
        popup.showAsDropDown(anchor, anchor.width - ui.dp(264), ui.dp(6))
    }

    private fun plural(n: Int, one: String, many: String) = nf.format(n) + " " + if (n == 1) one else many

    /** Contagem à direita do resumo: aparece só durante o scan, depois da primeira leitura. */
    private fun showScanCount() {
        val found = ScanJob.found
        val show = ScanJob.running && found >= 0
        scanCount.visibility = if (show) View.VISIBLE else View.GONE
        if (show) scanCount.text = plural(found, "song", "songs")
    }

    /** Resumo da biblioteca, filtros e mensagem de lista vazia. */
    private fun renderLibrary() {
        val n = tracks.size
        scanSpinner.visibility = if (scanning) View.VISIBLE else View.GONE
        showScanCount()
        librarySummary.text = when {
            scanning -> "Looking for songs in your folders…"
            n == 0 -> "No songs yet."
            else -> plural(n, "song", "songs") + "  ·  " +
                nf.format(tracks.count { it.ttmlId != null }) + " with TTML  ·  " +
                nf.format(tracks.count { it.lrcId != null }) + " with LRC"
        }
        renderChips()
        val noFolders = MusicFolder.load(prefs).isEmpty()
        val showEmpty = adapter.count == 0
        empty.visibility = if (showEmpty || noFolders) View.VISIBLE else View.GONE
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
        renderDock() // o filtro Censored mostra o botão "Fix censored words"
    }

    /** Lixeira fora do download; pausar/continuar durante ele, nas cores das pills (laranja e verde). */
    private fun updateDockButtons() {
        deleteButton.visibility = if (running) View.GONE else View.VISIBLE
        pauseButton.visibility = if (running) View.VISIBLE else View.GONE
        val paused = Job.paused
        val tone = if (paused) Tone(p.successContainer, p.success) else Tone(p.warningContainer, p.warning)
        pauseButton.setImageDrawable(getDrawable(if (paused) R.drawable.ic_play else R.drawable.ic_pause)!!.mutate().apply { setTint(tone.content) })
        pauseButton.background = ui.touchable(tone.container, 50, tone.content)
        pauseButton.contentDescription = if (paused) "Resume" else "Pause"
    }

    private fun setDownloadButton() {
        when {
            running && stop -> ui.setTone(download, Tone(p.surfaceVariant, p.onSurfaceVariant), "Stopping after this song…", R.drawable.ic_hourglass)
            running -> ui.setTone(download, Tone(p.errorContainer, p.error), "Stop", R.drawable.ic_stop)
            adapter.selecting -> ui.setTone(download, Tone(p.primary, p.onPrimary), "Download " + plural(adapter.selected.size, "lyric", "lyrics"), R.drawable.ic_download)
            else -> ui.setTone(download, Tone(p.primary, p.onPrimary), "Download lyrics", R.drawable.ic_download)
        }
    }

    // ---------------------------------------------------------------- cartão flutuante

    /**
     * Cartão flutuante preso embaixo da tela: em cima, um espaço que muda conforme a situação
     * ([renderDock]); embaixo, os botões Download e apagar. [animateDock] anima o cartão mudando de
     * tamanho e o conteúdo entrando e saindo.
     */
    private fun buildDock() {
        progressTitle = ui.text("", 16f, p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        progressPercent = ui.text("", 14f, p.primary, ui.medium).apply { fontFeatureSettings = "tnum" }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            // Barra grossa e arredondada nas pontas
            progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                ui.rounded(p.surfaceVariant, 50),
                android.graphics.drawable.ClipDrawable(ui.rounded(p.primary, 50), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL),
            )).apply { setId(0, android.R.id.background); setId(1, android.R.id.progress) }
        }
        progressDetail = ui.text("", 13f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        progressView = ui.vertical().apply {
            addView(ui.horizontal().apply {
                addView(progressTitle, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(progressPercent)
            })
            addView(progressBar, ui.lp(h = ui.dp(6)).apply { topMargin = ui.dp(10); bottomMargin = ui.dp(8) })
            addView(progressDetail)
        }
        panel = ui.vertical().apply {
            setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(12))
            visibility = View.GONE
        }
        dock = ui.vertical().apply {
            background = ui.rounded(p.surface, 28)
            // Sombra um pouco maior, para o cartão se destacar da página nos dois temas
            elevation = ui.dp(12).toFloat()
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            // A lista de uma categoria do relatório vai até a borda de baixo, cortada pelos cantos
            clipToOutline = true
            addView(panel)
            buttonsRow = ui.horizontal()
            addView(buttonsRow.apply {
                addView(download, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.hgap(10))
                addView(deleteButton)
                addView(pauseButton)
            })
        }
        fabBox = ui.vertical().apply {
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            clipToPadding = false
            addView(dock)
            // A lista ganha espaço embaixo do tamanho do cartão, para ele não cobrir a última música
            addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if (bottom - top != oldBottom - oldTop) {
                    val h = v.height + ui.dp(4)
                    list.post { list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, h) }
                }
            }
        }
    }

    /** O que o espaço de cima do cartão flutuante mostra agora. */
    private fun dockMode(): Panel {
        val idle = !scanning && MusicFolder.load(prefs).isNotEmpty()
        return when {
            running || Job.converting -> Panel.PROGRESS
            Job.finished -> Panel.REPORT
            Job.convertResult != null -> Panel.CONVERT_REPORT
            adapter.filter.key == Filter.CENSORED.key && idle -> Panel.FIX
            adapter.filter.key == Filter.TTML.key && idle -> Panel.CONVERT
            else -> Panel.NONE
        }
    }

    /** Atualiza o cartão flutuante: progresso, relatório da rodada ou o botão "Fix censored words". */
    private fun renderDock(force: Boolean = false) {
        if (!::panel.isInitialized) return
        val mode = dockMode()
        if (mode != panelMode || force) animateDock()
        if (mode != Panel.REPORT) reportCat = null
        buttonsRow.visibility = if (reportCat != null) View.GONE else View.VISIBLE
        applyReportOpen()
        if (mode != panelMode || force) {
            panelMode = mode
            panel.removeAllViews()
            when (mode) {
                Panel.PROGRESS -> { (progressView.parent as? ViewGroup)?.removeView(progressView); panel.addView(progressView) }
                Panel.REPORT -> panel.addView(reportView())
                Panel.FIX -> panel.addView(fixView())
                Panel.CONVERT -> panel.addView(convertView())
                Panel.CONVERT_REPORT -> panel.addView(convertReportView())
                Panel.NONE -> {}
            }
            panel.visibility = if (mode == Panel.NONE) View.GONE else View.VISIBLE
        }
        if (mode == Panel.PROGRESS) updateProgress()
    }

    /**
     * Começa uma animação suave (250 ms) para a próxima mudança do cartão flutuante: ele cresce ou
     * encolhe e o que entra ou sai aparece ou some em fade. A lista de músicas da tela fica de fora.
     */
    private fun animateDock() {
        if (!::root.isInitialized || !root.isLaidOut) return
        val t = android.transition.TransitionSet().apply {
            ordering = android.transition.TransitionSet.ORDERING_TOGETHER
            addTransition(android.transition.ChangeBounds())
            addTransition(android.transition.Fade())
            duration = 250
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            excludeTarget(list, true)
            excludeChildren(list, true)
        }
        android.transition.TransitionManager.beginDelayedTransition(root, t)
    }

    /**
     * Com a lista de uma categoria aberta, o cartão perde o espaço de baixo: a lista vai até a
     * borda (o fim dela tem o mesmo espaço das laterais, por dentro da rolagem).
     */
    private fun applyReportOpen() {
        val open = reportCat != null
        dock.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), if (open) 0 else ui.dp(12))
        panel.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), if (open) 0 else ui.dp(12))
    }

    /** Abre a lista da categoria [cat] do relatório (ou fecha, com null), com animação. */
    private fun showReportCat(cat: String?) {
        animateDock()
        reportCat = cat
        buttonsRow.visibility = if (cat != null) View.GONE else View.VISIBLE
        applyReportOpen()
        fillReportPills()
        reportListBox?.let { box ->
            box.removeAllViews()
            if (cat != null) box.addView(categoryList(categoryTracks(cat)))
            box.visibility = if (cat != null) View.VISIBLE else View.GONE
        }
    }

    /** Progresso do download (ou do Fix) em andamento ([Job]). */
    private fun updateProgress() {
        if (Job.converting && !running) {
            val done = Job.convertDone; val total = Job.convertTotal
            progressBar.max = maxOf(total, 1); progressBar.progress = done
            progressPercent.text = if (total == 0) "" else "${done * 100 / total}%"
            progressTitle.text = "Converting TTML…"
            progressDetail.text = "${nf.format(done)} of ${nf.format(total)}  ·  " + if (Job.convertToApple) "to Apple Music format" else "to standard TTML"
            return
        }
        val done = Job.done; val total = Job.total; val current = Job.current
        progressBar.max = maxOf(total, 1)
        progressBar.progress = done
        progressPercent.text = if (total == 0) "" else "${done * 100 / total}%"
        progressTitle.text = when {
            stop -> "Stopping after this song…"
            Job.paused -> "Paused"
            Job.fixing -> "Fixing censored words…"
            else -> "Downloading lyrics…"
        }
        progressDetail.text = "${nf.format(done)} of ${nf.format(total)}" + (current?.let { "  ·  ${it.title}" } ?: "")
    }

    /** Pills e espaço da lista do relatório aberto (mudam sem refazer o cartão, em [showReportCat]). */
    private var reportPills: LinearLayout? = null
    private var reportListBox: android.widget.FrameLayout? = null

    /** Relatório da rodada que terminou, com um X para fechar. */
    private fun reportView(): View = ui.vertical().apply {
        val c = Job.counts
        val (icon, tone) = when {
            c.errors > 0 -> R.drawable.ic_error to Tone(p.errorContainer, p.error)
            else -> R.drawable.ic_check to Tone(p.successContainer, p.success)
        }
        val title = when {
            stop -> "Stopped"
            Job.fixing -> "Censored words fixed"
            else -> "Download finished"
        }
        addView(ui.horizontal().apply {
            addView(ui.badge(icon, tone, 32, 18))
            addView(ui.hgap(10))
            addView(ui.vertical().apply {
                addView(ui.text(title, 16f, p.onSurface, ui.medium))
                addView(ui.text("${nf.format(Job.done)} of ${plural(Job.total, "song", "songs")} checked", 12.5f, p.onSurfaceVariant))
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // X: fecha a lista aberta; sem lista, fecha o relatório
            addView(ui.iconButton(R.drawable.ic_close, p.onSurfaceVariant, "Close the summary", 0x00000000, 40).apply {
                setOnClickListener {
                    if (reportCat != null) showReportCat(null)
                    else { Job.finished = false; renderDock(force = true) }
                }
            })
        })
        val pills = ui.horizontal()
        reportPills = pills
        fillReportPills()
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(pills)
        }, ui.lp().apply { topMargin = ui.dp(10) })
        val box = android.widget.FrameLayout(context)
        reportListBox = box
        reportCat?.let { cat -> box.addView(categoryList(categoryTracks(cat))) }
        box.visibility = if (reportCat != null) View.VISIBLE else View.GONE
        addView(box, ui.lp().apply { topMargin = ui.dp(10) })
    }

    /** Pills do relatório (a da lista aberta fica com as cores invertidas). Cada pill abre ou fecha a lista. */
    private fun fillReportPills() {
        val pills = reportPills ?: return
        pills.removeAllViews()
        val c = Job.counts
        fun add(n: Int, label: String, t: Tone, always: Boolean = false) {
            if (n == 0 && !always) return
            if (pills.childCount > 0) pills.addView(ui.hgap(6))
            val on = reportCat == label
            pills.addView(ui.pill("$label  ${nf.format(n)}", if (on) Tone(t.content, t.container) else t).apply {
                isClickable = n > 0
                contentDescription = "$label, ${nf.format(n)}" + if (on) ", list open" else ""
                setOnClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    showReportCat(if (reportCat == label) null else label)
                }
            })
        }
        val okTone = Tone(p.successContainer, p.success)
        val neutral = Tone(p.surfaceVariant, p.onSurfaceVariant)
        if (Job.fixing) {
            add(c.fixed, "fixed", okTone, always = true)
            add(c.uncensored, "words fixed", okTone)
            add(c.notFixed, "couldn't fix", Tone(p.warningContainer, p.warning))
        } else {
            add(c.ttml, "TTML", okTone, always = true)
            add(c.lrcSynced + c.lrcPlain, "LRC", Tone(p.infoContainer, p.info), always = true)
            add(c.none, "missing", Tone(p.warningContainer, p.warning))
            add(c.hasLrc + c.keptLrc, "kept LRC", neutral)
            add(c.uncensored, "words fixed", okTone)
            add(Job.skippedHasLyrics, "skipped, had lyrics", neutral)
        }
        add(c.errors, "errors", Tone(p.errorContainer, p.error))
    }

    /** Músicas de uma categoria do relatório (pelo texto da pill). */
    private fun categoryTracks(cat: String): List<Track> {
        val round = Job.roundTracks
        return when (cat) {
            "TTML", "fixed" -> round.filter { it.state == State.TTML }
            "LRC" -> round.filter { it.state == State.LRC }
            "missing" -> round.filter { it.state == State.NONE || it.state == State.INSTRUMENTAL }
            "kept LRC" -> round.filter { it.state == State.HAS_LRC }
            "words fixed" -> round.filter { it in Job.uncensoredTracks }
            "couldn't fix" -> round.filter { it.state == State.NOT_FIXED }
            "skipped, had lyrics" -> Job.skippedTracks
            "errors" -> round.filter { it.state == State.ERROR }
            else -> emptyList()
        }
    }

    /**
     * Lista das músicas de uma categoria (capa pequena do álbum e nome), que rola quando é grande
     * (até metade da tela). Tocar numa música com letra abre a prévia.
     */
    private fun categoryList(items: List<Track>): View {
        val box = ui.vertical()
        if (items.isEmpty()) box.addView(ui.text("No songs here.", 13.5f, p.onSurfaceVariant).apply { setPadding(ui.dp(4), ui.dp(6), 0, ui.dp(6)) })
        for (t in items) {
            box.addView(ui.horizontal().apply {
                isClickable = true
                background = ui.touchable(p.surfaceVariant, 16)
                setPadding(ui.dp(8), ui.dp(6), ui.dp(12), ui.dp(6))
                val cover = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    outlineProvider = object : android.view.ViewOutlineProvider() {
                        override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.dp(8).toFloat())
                    }
                    clipToOutline = true
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                covers.load(t.albumKey, t.tree, t.coverId, t.docId, cover, placeholder = {
                    cover.setImageDrawable(getDrawable(R.drawable.ic_music)!!.mutate().apply { setTint(p.onSurfaceVariant) })
                    cover.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
                }) { bmp -> cover.setPadding(0, 0, 0, 0); cover.setImageBitmap(bmp) }
                addView(cover, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
                addView(ui.hgap(10))
                addView(ui.vertical().apply {
                    addView(ui.text(t.title, 14f, p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addView(ui.text(t.folder, 12f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                setOnClickListener { if (t.hasLyrics) openPreview(t) }
            }, ui.lp().apply { bottomMargin = ui.dp(4) })
        }
        val rowH = ui.dp(52)
        // O fim da lista para com o mesmo espaço das laterais do cartão (12 + 6 dp); ao rolar, as
        // músicas passam por esse espaço até a borda de baixo do cartão
        val endGap = ui.dp(18)
        val h = minOf(maxOf(1, items.size) * rowH, resources.displayMetrics.heightPixels / 2) + endGap
        return android.widget.ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            setPadding(0, 0, 0, endGap)
            addView(box)
        }.also { it.layoutParams = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h) }
    }

    /** Botão "Fix censored words" (com o filtro Censored ligado). */
    private fun fixView(): View = ui.horizontal().apply {
        isClickable = true
        background = ui.touchable(p.primaryContainer, 20, p.onPrimaryContainer)
        setPadding(ui.dp(14), ui.dp(10), ui.dp(12), ui.dp(10))
        addView(ui.icon(R.drawable.ic_lyrics, p.onPrimaryContainer, 22))
        addView(ui.hgap(12))
        addView(ui.vertical().apply {
            addView(ui.text("Fix censored words", 15f, p.onPrimaryContainer, ui.medium))
            addView(ui.text("TTML lyrics only", 12.5f, ui.alpha(p.onPrimaryContainer, 0.75f)))
        }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(ui.icon(R.drawable.ic_chevron_right, p.onPrimaryContainer, 20))
        contentDescription = "Fix censored words, TTML lyrics only"
        setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); confirmFix() }
    }

    /** Botão "Convert TTML format" (com o filtro TTML ligado), no mesmo estilo do Fix. */
    private fun convertView(): View = ui.horizontal().apply {
        isClickable = true
        background = ui.touchable(p.primaryContainer, 20, p.onPrimaryContainer)
        setPadding(ui.dp(14), ui.dp(10), ui.dp(12), ui.dp(10))
        addView(ui.icon(R.drawable.ic_refresh, p.onPrimaryContainer, 22))
        addView(ui.hgap(12))
        addView(ui.vertical().apply {
            addView(ui.text("Convert TTML format", 15f, p.onPrimaryContainer, ui.medium))
            addView(ui.text("To Apple Music or standard TTML", 12.5f, ui.alpha(p.onPrimaryContainer, 0.75f)))
        }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(ui.icon(R.drawable.ic_chevron_right, p.onPrimaryContainer, 20))
        contentDescription = "Convert TTML format, to Apple Music or standard TTML"
        setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); confirmConvert() }
    }

    /** Resumo da última conversão, com um X para fechar. */
    private fun convertReportView(): View = ui.vertical().apply {
        val r = Job.convertResult ?: return@apply
        val (icon, tone) = if (r.errors > 0) R.drawable.ic_error to Tone(p.errorContainer, p.error)
            else R.drawable.ic_check to Tone(p.successContainer, p.success)
        addView(ui.horizontal().apply {
            addView(ui.badge(icon, tone, 32, 18))
            addView(ui.hgap(10))
            addView(ui.vertical().apply {
                addView(ui.text("TTML converted", 16f, p.onSurface, ui.medium))
                addView(ui.text(if (Job.convertToApple) "To Apple Music format" else "To standard TTML", 12.5f, p.onSurfaceVariant))
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.iconButton(R.drawable.ic_close, p.onSurfaceVariant, "Close the summary", 0x00000000, 40).apply {
                setOnClickListener { Job.convertResult = null; renderDock() }
            })
        })
        val pills = ui.horizontal()
        fun add(n: Int, label: String, t: Tone, always: Boolean = false) {
            if (n == 0 && !always) return
            if (pills.childCount > 0) pills.addView(ui.hgap(6))
            pills.addView(ui.pill("$label  ${nf.format(n)}", t))
        }
        add(r.converted, "converted", Tone(p.successContainer, p.success), always = true)
        add(r.same, "already in that format", Tone(p.surfaceVariant, p.onSurfaceVariant))
        add(r.errors, "errors", Tone(p.errorContainer, p.error))
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(pills)
        }, ui.lp().apply { topMargin = ui.dp(10) })
    }

    /** Pergunta o destino e converte as letras TTML do filtro (ou só das selecionadas). */
    private fun confirmConvert() {
        if (running || Job.converting) return
        if (scanning) { toast("Wait for the song search to finish."); return }
        val sel = adapter.selecting
        val base = if (sel) adapter.selectedTracks() else tracks.toList()
        val todo = base.filter { it.ttmlId != null }
        if (todo.isEmpty()) { toast(if (sel) "None of the selected songs has TTML lyrics." else "No TTML lyrics here."); return }
        ui.dialog()
            .setTitle("Convert ${plural(todo.size, "TTML file", "TTML files")}?")
            .setItems(arrayOf("To Apple Music format", "To standard TTML")) { _, which -> startConvert(todo, which == 0) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * Converte em segundo plano com o [TtmlConverter]. O estado fica no [Job] (a conversão continua
     * com a tela fechada) e a tela é avisada pelo [Job.listener], como no download.
     */
    private fun startConvert(list: List<Track>, toApple: Boolean) {
        if (running || Job.converting) return
        Job.converting = true
        Job.convertDone = 0; Job.convertTotal = list.size; Job.convertToApple = toApple
        Job.convertResult = null; Job.finished = false
        adapter.clearSelection()
        infoGen++ // para a leitura em segundo plano enquanto os arquivos são regravados
        renderDock()
        val app = applicationContext
        Thread {
            val r = try {
                TtmlConverter.run(app, list, toApple) { n -> Job.convertDone = n; Job.main.post { Job.listener?.onProgress() } }
            } catch (_: Exception) { TtmlConverter.Result(0, 0, list.size) }
            Job.main.post {
                Job.converting = false
                Job.convertResult = r
                Job.listener?.onTrackChanged()
                Job.listener?.onProgress()
            }
        }.start()
    }

    /**
     * Troca os asteriscos das letras TTML do filtro Censored (ou só das selecionadas), sem baixar a
     * letra de novo: busca no LRCLIB e usa o [Uncensor]. Roda no [DownloadService], como o download.
     */
    private fun confirmFix() {
        if (running) return
        if (scanning) { toast("Wait for the song search to finish."); return }
        if (Job.converting) { toast("Wait for the TTML conversion to finish."); return }
        val sel = adapter.selecting
        val base = if (sel) adapter.selectedTracks() else tracks.toList()
        val todo = base.filter { it.ttmlId != null && Filter.CENSORED.test(it) }
        if (todo.isEmpty()) { toast(if (sel) "None of the selected songs has censored TTML lyrics." else "No censored TTML lyrics here."); return }
        ui.dialog()
            .setTitle("Fix censored words?")
            .setMessage("The app looks for ${plural(todo.size, "song", "songs")} on LRCLIB and replaces the censored words in the TTML lyrics. The timing doesn't change. Lyrics that LRCLIB can't fix stay as they are.")
            .setPositiveButton("Fix") { _, _ -> startJob(todo, fix = true) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------------------------------------------------------- pastas e músicas

    private fun pickFolders() {
        if (running) { toast("Wait until it finishes, or tap Stop."); return }
        startActivityForResult(Intent(this, FolderPickerActivity::class.java), 2)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK) {
            Job.needsRescan = false
            renderLayout()
            rescan()
        }
    }

    /**
     * Procura músicas nas pastas escolhidas. Lê de novo só as pastas que mudaram (veja [Scanner]).
     * Roda sozinha só depois de adicionar ou remover pastas, de apagar letras e na primeira
     * abertura sem lista guardada. Com [full] (botão Rescan), ignora tudo o que foi guardado e lê
     * todas as pastas e arquivos de novo.
     */
    private fun rescan(full: Boolean = false) {
        if (deleting) return
        if (running) { toast("Wait until the download finishes, or tap Stop."); return }
        if (Job.converting) { toast("Wait for the TTML conversion to finish."); return }
        infoGen++ // a leitura em segundo plano recomeça depois, com a lista nova
        ScanJob.request(this, full = full) // durante outra procura, só agenda mais uma
        updateRescanButton(); renderLibrary()
    }

    override fun onScanProgress() { if (ScanJob.running) showScanCount() }

    /** A procura terminou ([ScanJob] já pôs as músicas em [Job.tracks]). */
    override fun onScanDone(r: Scanner.Result, full: Boolean) {
        adapter.refresh()
        renderLayout()
        updateRescanButton()
        r.errors.firstOrNull()?.let { toast("Can't open $it") }
        if (ScanJob.running) return // outra procura agendada já começou
        readInfo(ignoreCache = full)
        // Pastas mudaram em Settings durante a procura: procura de novo
        if (Job.needsRescan) { Job.needsRescan = false; rescan() }
    }

    /** Rescan cinza e sem efeito durante a procura de músicas. */
    private fun updateRescanButton() {
        if (!::rescanButton.isInitialized) return
        val b = rescanButton
        b.isEnabled = !scanning
        b.drawable?.setTint(if (scanning) ui.alpha(p.onSurfaceVariant, 0.38f) else p.onSurfaceVariant)
        b.background = ui.touchable(if (scanning) ui.alpha(p.surface, 0.6f) else p.surface, 50)
    }

    /**
     * Lê, em segundo plano, as tags e as letras que os filtros Line-synced, Censored e No ISRC usam.
     * Não roda durante o download nem durante a procura de músicas.
     */
    private fun readInfo(ignoreCache: Boolean = false) {
        if (running || scanning || Job.converting) return
        val gen = ++infoGen
        val list = tracks.toList()
        if (list.all { it.lyricsRead }) { renderChips(); return }
        renderChips()
        val reader = TrackInfoReader(this, ignoreCache)
        infoReader = reader
        Thread {
            reader.run(list, cancelled = { gen != infoGen || isDestroyed }) {
                runOnUiThread { if (gen == infoGen) infoUpdated() }
            }
            runOnUiThread { if (infoReader === reader) infoReader = null; if (gen == infoGen) infoUpdated() }
        }.start()
    }

    /** Novas informações lidas: atualiza os chips e, com um filtro lento escolhido, a lista. */
    private fun infoUpdated() {
        // Filtro lento: a lista muda; senão, só as etiquetas de sincronia das músicas visíveis
        if (adapter.filter.slow) adapter.refresh() else adapter.notifyDataSetChanged()
        renderChips()
        if (adapter.count == 0) renderLibrary()
    }

    // ---------------------------------------------------------------- download

    /**
     * Antes de começar, confere as fontes. Com o lrc.red e o LRCLIB desligados, nada pode ser
     * baixado.
     */
    private fun startDownload() {
        val lrcredOn = prefs.getBoolean("lrcred", true)
        val lrclibOn = prefs.getBoolean("lrclib", true)
        if (!lrcredOn && !lrclibOn) {
            ui.dialog()
                .setTitle("No lyrics sources")
                .setMessage("lrc.red and LRCLIB are both off, so nothing can be downloaded. Turn on at least one of them in Settings.")
                .setPositiveButton("Settings") { _, _ -> openSettings() }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        beginDownload()
    }

    /** Começa o download no [DownloadService], que continua mesmo com o app em segundo plano. */
    private fun beginDownload() {
        if (scanning) { toast("Wait for the song search to finish."); return }
        if (Job.converting) { toast("Wait for the TTML conversion to finish."); return }
        if (tracks.isEmpty()) { toast(if (MusicFolder.load(prefs).isEmpty()) "Add a music folder first." else "No songs in these folders."); return }
        // Com músicas selecionadas, só elas; sem seleção, todas. As que já têm letra (.ttml ou .lrc)
        // ficam de fora, a menos que "Download and replace" esteja ligado (aí a letra é trocada).
        val replace = prefs.getBoolean("force", false)
        val sel = adapter.selecting
        val base = if (sel) adapter.selectedTracks() else tracks.toList()
        val todo = if (replace) base else base.filter { !it.hasLyrics }
        if (todo.isEmpty()) {
            toast(
                (if (sel) "The selected songs already have lyrics." else "All songs already have lyrics.") +
                    " To replace them, turn on “Download and replace” in Settings.",
            )
            return
        }
        Job.skippedHasLyrics = base.size - todo.size
        Job.skippedTracks = if (replace) emptyList() else base.filter { it.hasLyrics }
        startJob(todo, fix = false)
    }

    /** Começa o download (ou o Fix) das músicas [todo] no [DownloadService]. */
    private fun startJob(todo: List<Track>, fix: Boolean) {
        // Android 13 ou mais novo: pede para mostrar a notificação de progresso (roda mesmo sem ela).
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        }
        Job.only = todo.map { adapter.keyOf(it) }.toSet()
        Job.fixing = fix
        Job.convertResult = null
        if (fix) { Job.skippedHasLyrics = 0; Job.skippedTracks = emptyList() }
        Job.roundTracks = todo
        Job.uncensoredTracks.clear()
        reportCat = null
        adapter.clearSelection()
        infoGen++ // para a leitura em segundo plano; ela recomeça quando o download terminar
        startForegroundService(Intent(this, DownloadService::class.java))
        Job.running = true // a tela já mostra "Stop" antes de o serviço começar
        Job.paused = false
        Job.finished = false; Job.done = 0; Job.total = todo.size; Job.counts = Counts()
        setDownloadButton()
        updateDockButtons()
        renderDock()
    }

    private fun stopDownload() {
        startService(Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_STOP))
        Job.stop = true
        setDownloadButton()
    }

    override fun onTrackChanged() {
        adapter.refresh()
        renderChips()
        if (!running) renderLibrary()
    }

    override fun onProgress() {
        // Download terminou: lê as letras novas para os filtros lentos
        if ((wasRunning && !running) || (wasConverting && !Job.converting)) readInfo()
        wasRunning = running
        wasConverting = Job.converting
        // Terminou agora: monta o relatório com os números finais
        renderDock(force = !running && !Job.converting)
        setDownloadButton()
        updateDockButtons()
    }

    override fun onStart() {
        super.onStart()
        // Preto puro mudou em Settings: recria a tela com as cores novas (a procura e o download
        // continuam fora da tela)
        if (prefs.getBoolean("black", false) != blackAtCreate) { recreate(); return }
        Job.listener = this
        ScanJob.listener = this
        if (adapter.byArtist != prefs.getBoolean("byArtist", false)) { adapter.byArtist = prefs.getBoolean("byArtist", false); updateSortButton() }
        // Voltou da tela de permissão de instalar apps: abre a instalação da atualização
        Updater.pending?.let { f -> if (packageManager.canRequestPackageInstalls()) Updater.install(this, f) }
        // Ao voltar para o app, mostra o que aconteceu enquanto ele estava fechado.
        adapter.refresh()
        renderLayout()
        setDownloadButton()
        // Pastas mudaram em Settings ou letras foram apagadas na prévia: relê as pastas
        if (Job.needsRescan && !running && !scanning) { Job.needsRescan = false; rescan() }
        // O download terminou com o app fechado: lê as letras novas para os filtros lentos
        else if ((wasRunning && !running) || (wasConverting && !Job.converting)) { wasRunning = false; wasConverting = false; readInfo() }
        // A procura terminou com a tela fechada (ou esta tela é nova): lê o que faltar
        else if (!scanning && !running && infoReader == null) readInfo()
        updateRescanButton()
    }

    override fun onStop() {
        super.onStop()
        if (Job.listener === this) Job.listener = null
        if (ScanJob.listener === this) ScanJob.listener = null
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
