package com.vidal.ttmldownloader.ui.main

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.DownloadService
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.info.InfoJob
import com.vidal.ttmldownloader.model.Counts
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.net.Net
import com.vidal.ttmldownloader.scan.ScanJob
import com.vidal.ttmldownloader.scan.Scanner
import com.vidal.ttmldownloader.ui.CoverLoader
import com.vidal.ttmldownloader.ui.Palette
import com.vidal.ttmldownloader.ui.Ui
import com.vidal.ttmldownloader.ui.picker.FolderPickerActivity
import com.vidal.ttmldownloader.ui.preview.LyricsPreviewActivity
import com.vidal.ttmldownloader.ui.settings.SettingsActivity
import com.vidal.ttmldownloader.update.ReleaseNotes
import com.vidal.ttmldownloader.update.Updater
import com.vidal.ttmldownloader.util.CrashLog
import java.text.NumberFormat

class MainActivity : Activity(), Job.Listener, ScanJob.Listener, InfoJob.Listener {

    internal val chipBar = FilterChips(this)
    internal val header = LibraryHeader(this)
    internal val dockCard = DownloadDock(this)
    internal val report = RoundReport(this)

    /** Se as views já foram criadas (os componentes não enxergam o lateinit da tela). */
    internal val panelReady get() = ::panel.isInitialized
    internal val rescanButtonReady get() = ::rescanButton.isInitialized
    internal val rootReady get() = ::root.isInitialized

    internal val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    /**
     * Pastas escolhidas, lidas das preferências uma vez e de novo só quando podem ter mudado
     * ([reloadFolders]: ao abrir, ao voltar de Settings e do seletor de pastas).
     */
    internal var folders: List<MusicFolder> = emptyList()
    internal fun reloadFolders() { folders = MusicFolder.load(prefs) }
    internal val tracks get() = Job.tracks
    internal val nf: NumberFormat = NumberFormat.getIntegerInstance(java.util.Locale.US)

    internal lateinit var ui: Ui
    internal val p get() = ui.p
    internal lateinit var adapter: TrackAdapter
    internal lateinit var list: ListView
    /** Faixa de baixo com o cartão flutuante ([dock]): o espaço que muda ([panel]) e os botões. */
    internal lateinit var fabBox: LinearLayout
    internal lateinit var dock: LinearLayout
    internal lateinit var panel: LinearLayout
    internal lateinit var deleteButton: ImageView
    /** Pausar / continuar (com texto), ao lado do Stop durante o download. */
    internal lateinit var pauseButton: LinearLayout
    /** Botão de selecionar as músicas mostradas. */
    /** Botões Download e lixeira do cartão flutuante (somem com a lista de uma categoria aberta). */
    internal lateinit var buttonsRow: LinearLayout
    internal lateinit var covers: CoverLoader
    /** Preto puro (Tweaks) quando a tela foi criada: mudou em Settings, a tela é recriada. */
    internal var blackAtCreate = false
    internal var themeAtCreate: String? = "system"
    internal var dynamicAtCreate = true
    internal lateinit var selBar: LinearLayout
    internal lateinit var selText: TextView
    internal lateinit var root: android.widget.FrameLayout

    // Partes da tela que mudam
    internal lateinit var libraryHeader: LinearLayout
    internal lateinit var rescanButton: ImageView
    internal lateinit var settingsButton: ImageView
    internal lateinit var sortButton: ImageView
    internal lateinit var download: LinearLayout
    // Progresso (dentro do cartão flutuante)
    internal lateinit var progressView: LinearLayout
    internal lateinit var progressTitle: TextView
    internal lateinit var progressPercent: TextView
    internal lateinit var progressBar: com.vidal.ttmldownloader.ui.WavyProgress
    internal lateinit var progressDetail: TextView
    internal lateinit var librarySummary: TextView
    internal lateinit var scanCount: TextView
    /** Campo de busca do cabeçalho fixo. */
    internal lateinit var searchBox: android.widget.EditText
    /** Faixa da cor do fundo atrás da barra de status (o cabeçalho fixo sobe por baixo dela). */
    private lateinit var statusScrim: View
    /** Cartão do Now playing no topo da lista. */
    internal val npCard = NowPlayingCard(this)
    internal lateinit var chips: LinearLayout
    /** Fileira dos chips escolhidos juntos, logo abaixo da faixa de chips (some sem nenhum). */
    internal lateinit var chips2: LinearLayout
    internal lateinit var chips2Row: View
    internal lateinit var empty: LinearLayout
    internal lateinit var emptyBadge: ImageView
    internal lateinit var emptyTitle: TextView
    internal lateinit var emptyText: TextView
    internal lateinit var emptyAdd: LinearLayout

    /** Apagando letras (a tela fica ocupada como numa procura). */
    internal var deleting = false
    /** Procurando músicas ([ScanJob], fora da tela) ou apagando letras. */
    internal val scanning get() = ScanJob.running || deleting || settling
    /** Fim do scan, esperando as tags e as capas das primeiras linhas ([onScanDone]): a tela continua em "Looking for songs…". */
    internal var settling = false
    private var settleToken: Any? = null
    internal var wasRunning = false
    internal val running get() = labRunning ?: Job.running
    /** Cena de teste do laboratório de movimento ([MotionLab]): finge um download rodando ou parado. */
    internal var labRunning: Boolean? = null
    private var labReceiver: android.content.BroadcastReceiver? = null
    internal val stop get() = Job.stop

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // O ícone pediu uma tela nova, mas o app já está aberto (aberto antes pelo botão "Abrir" do
        // instalador ou pelo adb, que não marcam a abertura como do ícone): fecha esta e volta para
        // a que já existe. Sem isso, cada toque no ícone empilhava outra tela principal, que começava
        // do zero (a lista pulava ao montar). Com finish() no onCreate, o Android pula onStart/onStop.
        if (!isTaskRoot && intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish()
            return
        }
        CrashLog.install(this)
        ui = Ui(this, Palette(this))
        reloadFolders()
        // Quem já tinha pastas (versão anterior) não vê a pergunta de agrupamento da instalação nova
        if (!prefs.contains("groupAsked") && folders.isNotEmpty()) prefs.edit().putBoolean("groupAsked", true).apply()

        blackAtCreate = prefs.getBoolean("black", false)
        themeAtCreate = prefs.getString(com.vidal.ttmldownloader.ui.Palette.THEME, "system")
        dynamicAtCreate = prefs.getBoolean("dynamic", false)
        covers = CoverLoader(this, ui.dp(52))
        adapter = TrackAdapter(ui, tracks, covers) { openPreview(it) }
        adapter.canSelect = { !running }
        // Instalação nova: Date modified, mais recente primeiro (quem já escolheu fica com a sua)
        adapter.sort = Sort.of(prefs.getString("sort", null) ?: Sort.MODIFIED.key)
        adapter.ascending = prefs.getBoolean("sortAsc", adapter.sort.natural)
        adapter.byTags = prefs.getBoolean("byTags", false)
        adapter.onSelectionChanged = { renderSelection() }
        // Álbum aberto: as músicas dele vão para a frente da leitura da sincronia
        adapter.onAlbumOpened = { InfoJob.reader?.prioritize(it) }
        list = ListView(this).apply {
            setBackgroundColor(p.bg)
            divider = ColorDrawable(0)
            // Sem divisória: o espaço entre as linhas vem dos grupos (TrackAdapter.segmentOf)
            dividerHeight = 0
            selector = ColorDrawable(0)
            clipToPadding = false
            clipChildren = false
            // Espaço embaixo para o botão fixo não cobrir a última música
            setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(100))
            isVerticalScrollBarEnabled = false
        }
        // Toolbar flutuante (M3 Expressive): o botão de download com texto; seleção e lixeira como
        // ícones. Criado antes do cabeçalho
        download = ui.primaryButton("Download lyrics", R.drawable.ic_download).apply {
            setPadding(ui.dp(18), 0, ui.dp(18), 0)
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                if (running) stopDownload() else startDownload()
            }
        }
        val pinnedHeader = header.buildHeader()
        list.addHeaderView(header.buildListTop(), null, false)
        list.addFooterView(header.buildFooter(), null, false)
        list.adapter = adapter
        adapter.listView = list
        // Apagar as letras: só o ícone, em vermelho
        deleteButton = ui.iconButton(R.drawable.ic_delete, p.error, "Delete all lyrics", p.errorContainer, 48).apply {
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); confirmDeleteLyrics() }
        }
        // Durante o download: pausar (laranja) e, pausado, continuar (verde), com texto
        pauseButton = ui.button("Pause", R.drawable.ic_pause, com.vidal.ttmldownloader.ui.Tone(p.warningContainer, p.warning), 56, 15f).apply {
            setPadding(ui.dp(16), 0, ui.dp(18), 0)
            visibility = View.GONE
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                if (Job.paused) Job.resume() else Job.pause()
                dockCard.updateDockButtons(); dockCard.renderDock(); Job.onNotify?.invoke()
            }
        }
        dockCard.buildDock()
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
            // Cabeçalho fixo por cima da lista (ela rola por baixo dele) e a faixa da barra de status
            addView(pinnedHeader, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
            statusScrim = View(this@MainActivity).apply { setBackgroundColor(p.bg) }
            addView(statusScrim, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
            addView(selBar, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
        setContentView(root)
        // Barras do sistema transparentes: a lista passa por trás da barra de status (o espaço dela
        // fica no começo da lista) e da barra de navegação; o cartão flutuante fica acima desta
        ui.edgeToEdge(this)
        ui.onInsets(root) { b ->
            root.setPadding(b.left, 0, b.right, 0)
            header.pinned.setPadding(ui.dp(16), b.top, ui.dp(16), 0)
            statusScrim.layoutParams = statusScrim.layoutParams.apply { height = b.top }
            selBar.setPadding(ui.dp(8), ui.dp(6) + b.top, ui.dp(12), ui.dp(6))
            fabBox.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12) + b.bottom)
        }
        // A lista começa logo abaixo do cabeçalho fixo e acompanha a altura dele (chips que abrem
        // uma segunda fileira empurram a lista junto)
        header.pinned.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val h = bottom - top
            if (list.paddingTop != h) { list.setPadding(list.paddingLeft, h, list.paddingRight, list.paddingBottom); header.onScrolled() }
        }
        // Rolando: a linha do nome do app sobe e some; Rescan e Settings vão para a linha do "Songs"
        list.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: android.widget.AbsListView?, state: Int) {}
            override fun onScroll(v: android.widget.AbsListView?, first: Int, visible: Int, total: Int) { header.onScrolled() }
        })
        renderLayout()
        // Ao abrir: mostra a lista guardada, sem procurar de novo (a procura completa é o botão Rescan)
        if (!running) {
            if (tracks.isEmpty()) openFromCache()
            else { adapter.refresh(); adapter.prewarm(); header.renderLibrary(); InfoJob.request(this); loadTags(refresh = false) } // o app continuava aberto na memória: mantém a lista
        }
        maybeReleaseNotes()
    }

    // ---------------------------------------------------------------- notas da versão e atualização

    internal fun versionName() = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    @Suppress("DEPRECATION")
    internal fun versionCode(): Long = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    } catch (_: Exception) { 0L }

    /**
     * Primeira abertura depois de atualizar: as notas da versão. Numa instalação nova, não aparece
     * (sem a preferência "lastVersion" e sem nada de uma versão antiga, como pastas ou o destaque
     * da primeira abertura já visto, é instalação nova).
     */
    internal fun maybeReleaseNotes() {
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
     * Abertura do app: monta a lista com o que está guardado ([Scanner] com useCacheOnly) e aplica a
     * sincronia guardada ([TrackInfoReader.applyCached]) antes de mostrar, sem abrir arquivos. Só
     * procura nas pastas quando ainda não existe lista guardada (ou ela não cobre todas as pastas).
     */
    internal fun openFromCache() {
        if (folders.isEmpty()) return
        ScanJob.request(this, cacheOnly = true)
        header.updateRescanButton(); header.renderLibrary()
    }

    /**
     * Mostra ou esconde a barra de seleção deslizando de cima, sempre opaca (antes, ela aparecia com
     * um fade e a lista ficava visível através dela por alguns instantes). Só o texto e os botões
     * dela aparecem com o fade.
     */
    private fun slideSelBar(show: Boolean) = ui.slideBar(selBar, show)

    /** Atualiza a barra de seleção e os textos dos botões (baixar/apagar só o selecionado). */
    internal fun renderSelection() {
        val n = adapter.selected.size
        slideSelBar(n > 0)
        selText.text = plural(n, "lyric selected", "lyrics selected")
        deleteButton.contentDescription = if (n > 0) "Delete the selected lyrics" else "Delete all lyrics"
        dockCard.setDownloadButton()
        // O cartão de download aparece com a primeira música selecionada e some sem nenhuma
        dockCard.updateVisibility()
    }

    /** Toques que começam na barra de navegação não chegam ao app ([com.vidal.ttmldownloader.ui.NavDeadZone]). */
    private val deadZone = com.vidal.ttmldownloader.ui.NavDeadZone(this)

    /**
     * Toque em qualquer lugar fora da busca: ela perde o foco e o teclado fecha. O toque continua
     * valendo para o que foi tocado.
     */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (deadZone.swallow(e)) return false
        // Um toque na tela solta a lista do topo (quem rola não pode ser puxado de volta)
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) pinTopUntil = 0L
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && ::searchBox.isInitialized && searchBox.hasFocus()) {
            val r = android.graphics.Rect()
            searchBox.getGlobalVisibleRect(r)
            if (!r.contains(e.rawX.toInt(), e.rawY.toInt())) {
                // O foco vai para a tela (sem isso, o Android devolvia o foco para a própria busca)
                root.isFocusableInTouchMode = true
                root.requestFocus()
                searchBox.clearFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(searchBox.windowToken, 0)
            }
        }
        return super.dispatchTouchEvent(e)
    }

    /** Voltar com músicas selecionadas: limpa a seleção em vez de sair. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (adapter.selecting) adapter.clearSelection() else super.onBackPressed()
    }

    internal fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    /**
     * Abre a tela de letra (com a música tocando) em estilo karaokê. Sem arquivo de letra, a tela
     * mostra a letra embutida no arquivo de música, se houver.
     */
    internal fun openPreview(t: Track) {
        startActivity(LyricsPreviewActivity.intent(this, t))
    }

    // ---------------------------------------------------------------- tela

    /**
     * Partes da tela que dependem de haver pastas. Sem pasta (elas ficam em Settings), somem o
     * botão de download, o Rescan, o progresso e a lista de músicas, e aparece um aviso para
     * adicionar pastas.
     */
    internal fun renderLayout() {
        val none = folders.isEmpty()
        dockCard.updateDockButtons()
        libraryHeader.visibility = if (none) View.GONE else View.VISIBLE
        rescanButton.visibility = if (none) View.GONE else View.VISIBLE
        header.updateTopGroup()
        dockCard.renderDock()
        header.updateRescanButton()
        if (::empty.isInitialized) header.renderLibrary()
    }

    /** Pergunta antes de apagar os .ttml e .lrc (das selecionadas ou das que aparecem na lista). Não dá para desfazer. */
    internal fun confirmDeleteLyrics() {
        if (running) { toast("Wait until the download finishes, or tap Stop."); return }
        if (scanning) { toast("Wait for the song search to finish."); return }
        // Como o download: as selecionadas; sem seleção, as que aparecem na lista (filtro e busca)
        val sel = adapter.selecting
        val shownOnly = !sel && adapter.narrowed
        val target = if (sel) adapter.selectedTracks() else adapter.visibleTracks()
        val ttml = target.count { it.ttmlId != null }
        val lrc = target.count { it.lrcId != null }
        if (ttml + lrc == 0) {
            toast(if (sel) "The selected songs have no lyrics." else if (shownOnly) "The songs shown have no lyrics." else "There are no lyrics in these folders.")
            return
        }
        ui.dialog()
            .setTitle(if (sel) "Delete ${plural(target.size, "lyric", "lyrics")}?" else if (shownOnly) "Delete the lyrics shown?" else "Delete all lyrics?")
            .setMessage(
                "This deletes ${plural(ttml, "TTML file", "TTML files")} and ${plural(lrc, "LRC file", "LRC files")} " +
                    (if (sel) "of the selected lyrics. " else if (shownOnly) "of the ${plural(target.size, "song", "songs")} shown. " else "from your music folders. ") +
                    "Your music files stay. This can't be undone.",
            )
            .setPositiveButton("Delete") { _, _ -> deleteLyrics(target) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    internal fun deleteLyrics(list: List<Track>) {
        adapter.clearSelection()
        deleting = true; header.updateRescanButton(); header.renderLibrary()
        Thread {
            var deleted = 0; var failed = 0
            for (t in list) for (id in listOfNotNull(t.ttmlId, t.lrcId)) {
                try {
                    if (DocumentsContract.deleteDocument(contentResolver, DocumentsContract.buildDocumentUriUsingTree(t.tree, id))) deleted++ else failed++
                } catch (_: Exception) { failed++ }
            }
            runOnUiThread {
                deleting = false; header.updateRescanButton()
                toast("Deleted ${plural(deleted, "lyrics file", "lyrics files")}" + if (failed > 0) ", $failed failed." else ".")
                rescan()
            }
        }.start()
    }

    // ---------------------------------------------------------------- ordem

    internal fun plural(n: Int, one: String, many: String) = nf.format(n) + " " + if (n == 1) one else many

    // ---------------------------------------------------------------- cartão flutuante

    // ---------------------------------------------------------------- pastas e músicas

    internal fun pickFolders() {
        if (running) { toast("Wait until it finishes, or tap Stop."); return }
        startActivityForResult(Intent(this, FolderPickerActivity::class.java), 2)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK) {
            Job.needsRescan = false
            reloadFolders()
            renderLayout()
            askGroupingThen { rescan() }
        }
    }

    /**
     * Procura músicas nas pastas escolhidas. Lê de novo só as pastas que mudaram (veja [Scanner]).
     * Roda sozinha só depois de adicionar ou remover pastas, de apagar letras e na primeira
     * abertura sem lista guardada. Com [full] (botão Rescan), ignora tudo o que foi guardado e lê
     * todas as pastas e arquivos de novo.
     */
    internal fun rescan(full: Boolean = false) {
        if (deleting) return
        if (running) { toast("Wait until the download finishes, or tap Stop."); return }
        InfoJob.cancel() // a leitura recomeça depois do scan, com a lista nova
        ScanJob.request(this, full = full) // durante outra procura, só agenda mais uma
        header.updateRescanButton(); header.renderLibrary()
    }

    override fun onScanProgress() { if (ScanJob.running) header.showScanCount() }

    /** A procura terminou ([ScanJob] já pôs as músicas em [Job.tracks]). */
    override fun onScanDone(r: Scanner.Result, full: Boolean) {
        adapter.invalidate()
        r.errors.firstOrNull()?.let { toast("Can't open $it") }
        // A tela continua em "Looking for songs…" (e a lista como estava) até as tags e as capas das
        // primeiras linhas chegarem; depois a lista aparece uma vez só, já com os nomes e as capas
        // certos. Antes, ela entrava agrupada pelas pastas e se refazia logo depois.
        val token = Any(); settleToken = token
        settling = true; adapter.holding = true
        // Agrupando por tags: lê as tags das músicas novas (no Rescan, pedindo ao Android que releia as que mudaram)
        loadTags(refresh = full) {
            // Os grupos são refeitos com as tags lidas antes de escolher as capas a esperar
            if (settleToken === token) { adapter.invalidate(); covers.preload(adapter.leadTracks(LEAD_ROWS)) { if (settleToken === token) settle() } }
        }
        // Nada segura a lista por mais de 5 s
        list.postDelayed({ if (settleToken === token) settle() }, 5000)
    }

    /** Tudo pronto depois do scan: a lista nova entra animada (as linhas que continuam deslizam, as novas sobem com fade). */
    private fun settle() {
        settleToken = null; settling = false; adapter.holding = false
        if (isDestroyed) return
        adapter.invalidate()
        adapter.refreshAnimated()
        adapter.prewarm()
        chipBar.fadeCounts = true
        renderLayout()
        header.updateRescanButton()
        if (ScanJob.running) return // outra procura agendada já começou
        // Pastas mudaram em Settings durante a procura: procura de novo
        if (Job.needsRescan) { Job.needsRescan = false; rescan() }
    }

    /**
     * "Group using tags": lê o artista e o álbum das tags pelo MediaStore ([TagIndex]) fora da
     * thread principal e regrupa a lista. Com [refresh] (Rescan), o Android relê antes as músicas
     * modificadas depois de indexadas.
     */
    internal fun loadTags(refresh: Boolean, done: () -> Unit = {}) {
        if (!adapter.byTags || tracks.isEmpty()) { done(); return }
        com.vidal.ttmldownloader.scan.TagIndex.loadAsync(this, tracks.toList(), refresh) { r ->
            if (isDestroyed) return@loadAsync
            if (!r.ok) { done(); return@loadAsync }
            // Músicas relidas pelo Android: as capas embutidas dos álbuns delas (sem imagem na
            // pasta) são lidas de novo, com a miniatura nova
            for (t in r.reread.filter { it.coverId == null }.distinctBy { it.albumKey }) covers.forget(t.albumKey, null)
            // No fim do scan, quem mostra a lista é o [settle], depois das capas
            if (!settling) { adapter.invalidate(); adapter.refreshAnimated(); header.renderLibrary() }
            done()
            // Com as tags, os álbuns ganham outras chaves (a pré-carga do scan usou as das pastas):
            // carrega de novo as capas de todos, por trás, para nenhuma aparecer depois ao rolar
            val all = tracks.toList()
            val app = applicationContext
            Thread { try { com.vidal.ttmldownloader.ui.CoverLoader.prefetch(app, all) } catch (_: Throwable) { } }.apply { priority = Thread.MIN_PRIORITY }.start()
        }
    }

    // ---------------------------------------------------------------- primeira pasta

    /**
     * Instalação nova: depois de adicionar a primeira pasta e antes do primeiro scan, pergunta
     * como agrupar a lista (pelas tags, com o MediaStore, ou pelas pastas). Depois roda [then].
     * Quem já usava o app (com pastas antes desta versão) não vê a pergunta.
     */
    internal fun askGroupingThen(then: () -> Unit) {
        if (prefs.getBoolean("groupAsked", false) || folders.isEmpty()) { then(); return }
        prefs.edit().putBoolean("groupAsked", true).apply()
        ui.dialog()
            .setTitle("How should songs be grouped?")
            .setMessage(
                "By tags: songs are grouped by the artist and album tags of each file. The app reads them from Android's music index (MediaStore) and asks for access to your music.\n\n" +
                    "By folders: each folder is one group. The app doesn't use MediaStore or ask for more access.\n\n" +
                    "You can change this anytime in Settings › Music folders.",
            )
            .setCancelable(false)
            .setPositiveButton("By tags") { _, _ ->
                if (com.vidal.ttmldownloader.scan.TagIndex.granted(this)) setGrouping(true, then)
                else { afterGroupingPermission = then; requestPermissions(arrayOf(com.vidal.ttmldownloader.scan.TagIndex.permission()), PERMISSION_TAGS) }
            }
            .setNegativeButton("By folders") { _, _ -> setGrouping(false, then) }
            .show()
    }

    /** O que roda depois da resposta ao pedido de acesso às músicas (o primeiro scan). */
    private var afterGroupingPermission: (() -> Unit)? = null

    private fun setGrouping(tags: Boolean, then: () -> Unit) {
        prefs.edit().putBoolean("byTags", tags).apply()
        adapter.byTags = tags
        header.updateSortButton()
        then()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PERMISSION_TAGS) return
        val then = afterGroupingPermission ?: {}
        afterGroupingPermission = null
        val ok = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        // Negado: fica o agrupamento por pastas
        if (!ok) toast("Without access to your music, songs are grouped by folders.")
        setGrouping(ok, then)
    }

    /** A leitura da sincronia ([InfoJob]) avançou ou terminou: atualiza os chips e, com um filtro lento escolhido, a lista. */
    override fun onInfoProgress() {
        // Durante a leitura, a lista e os chips são refeitos no máximo uma vez por segundo (com
        // bibliotecas grandes, cada vez percorre todas as músicas); no fim, sempre
        val now = android.os.SystemClock.uptimeMillis()
        val reading = InfoJob.reader != null
        if (reading && now - lastInfoRender < 1000) { for (tv in chipBar.chipPct) tv.text = chipBar.infoPercent()?.let { "$it%" } ?: ""; return }
        lastInfoRender = now
        // Filtro lento: a lista muda; senão, só as etiquetas de sincronia das músicas visíveis
        if (adapter.slowFilter) adapter.refresh() else adapter.notifyDataSetChanged()
        chipBar.renderChips()
        if (adapter.count == 0) header.renderLibrary()
    }

    internal var lastInfoRender = 0L

    // ---------------------------------------------------------------- download

    /**
     * Antes de começar, confere as fontes. Com o lrc.red e o LRCLIB desligados, nada pode ser
     * baixado.
     */
    internal fun startDownload() {
        if (sourcesOff()) return
        beginDownload()
    }

    /** lrc.red e LRCLIB desligados: avisa (com o atalho para Settings) e devolve true. */
    private fun sourcesOff(): Boolean {
        val lrcredOn = prefs.getBoolean("lrcred", true)
        val lrclibOn = prefs.getBoolean("lrclib", true)
        if (!lrcredOn && !lrclibOn) {
            ui.dialog()
                .setTitle("No lyrics sources")
                .setMessage("lrc.red and LRCLIB are both off, so nothing can be downloaded. Turn on at least one of them in Settings.")
                .setPositiveButton("Settings") { _, _ -> openSettings() }
                .setNegativeButton("Cancel", null)
                .show()
            return true
        }
        return false
    }


    /** Baixa só a letra de uma música (o botão do cartão do Now playing). */
    internal fun downloadOne(t: Track) {
        if (running) { toast("Wait until the download finishes, or tap Stop."); return }
        adapter.selected.clear()
        adapter.selected += adapter.keyOf(t)
        adapter.notifyDataSetChanged(); renderSelection()
        startDownload()
    }

    /** Começa o download no [DownloadService], que continua mesmo com o app em segundo plano. */
    internal fun beginDownload() {
        if (scanning) { toast("Wait for the song search to finish."); return }
        if (tracks.isEmpty()) { toast(if (folders.isEmpty()) "Add a music folder first." else "No songs in these folders."); return }
        // Com músicas selecionadas, só elas; sem seleção, as que aparecem na lista agora (com o
        // filtro e a busca de agora; sem filtro nem busca, todas). As que já têm letra (.ttml ou
        // .lrc) ficam de fora, a menos que "Download and replace" esteja ligado (aí a letra é trocada).
        val replace = prefs.getBoolean("force", false)
        val sel = adapter.selecting
        val shownOnly = !sel && adapter.narrowed
        val base = if (sel) adapter.selectedTracks() else adapter.visibleTracks()
        if (base.isEmpty()) { toast("No songs here."); return }
        val todo = if (replace) base else base.filter { !it.hasLyrics }
        if (todo.isEmpty()) {
            toast(
                (if (sel) "The selected songs already have lyrics." else if (shownOnly) "All songs shown already have lyrics." else "All songs already have lyrics.") +
                    " To replace them, turn on “Download and replace” in Settings.",
            )
            return
        }
        Job.skippedHasLyrics = base.size - todo.size
        Job.skippedTracks = if (replace) emptyList() else base.filter { it.hasLyrics }
        startJob(todo, fix = false)
    }

    /** Começa o download (ou o Fix) das músicas [todo] no [DownloadService]. */
    internal fun startJob(todo: List<Track>, fix: Boolean) {
        // Android 13 ou mais novo: pede para mostrar a notificação de progresso (roda mesmo sem ela).
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        }
        // O cartão só anima depois do trabalho pesado deste toque ([DownloadDock.hold])
        dockCard.hold = true
        Job.only = todo.map { adapter.keyOf(it) }.toSet()
        Job.fixing = fix
        Job.forceReplace = false; Job.quiet = false
        if (fix) { Job.skippedHasLyrics = 0; Job.skippedTracks = emptyList() }
        Job.roundTracks = todo
        Job.uncensoredTracks.clear()
        report.reportCat = null
        adapter.clearSelection()
        InfoJob.cancel() // para a leitura; ela recomeça quando o download terminar
        startForegroundService(Intent(this, DownloadService::class.java))
        Job.running = true // a tela já mostra "Stop" antes de o serviço começar
        Job.paused = false; Net.blocked = false
        Job.finished = false; Job.done = 0; Job.total = todo.size; Job.counts = Counts()
        // No quadro seguinte (depois de a lista ser redesenhada), o cartão anima todo junto: o
        // conteúdo e a altura primeiro, os botões dentro da mesma animação
        dock.post {
            dockCard.hold = false
            dockCard.renderDock()
            dockCard.setDownloadButton()
            dockCard.updateDockButtons()
        }
    }

    internal fun stopDownload() {
        startService(Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_STOP))
        Job.stop = true
        dockCard.setDownloadButton()
    }

    override fun onTrackChanged() {
        // Durante o download, isto roda várias vezes por música. Sem filtro, sem busca e sem a ordem
        // "Most missing lyrics", nenhuma música muda de lugar: basta redesenhar as linhas visíveis.
        if (adapter.narrowed || adapter.effectiveSort == Sort.MISSING) adapter.refresh() else adapter.notifyDataSetChanged()
        chipBar.scheduleChips()
        if (!running) header.renderLibrary()
    }

    override fun onProgress() {
        wasRunning = running
        // Terminou agora: monta o relatório com os números finais
        dockCard.renderDock(force = !running)
        dockCard.setDownloadButton()
        dockCard.updateDockButtons()
    }

    override fun onStart() {
        super.onStart()
        // Laboratório de movimento: só o adb (permissão DUMP, que apps comuns não têm) aciona as cenas
        labReceiver = MotionLab.receiver(this).also { r ->
            val f = android.content.IntentFilter(MotionLab.action(this))
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, android.Manifest.permission.DUMP, null, RECEIVER_EXPORTED)
            else registerReceiver(r, f, android.Manifest.permission.DUMP, null)
        }
        // Preto puro mudou em Settings: recria a tela com as cores novas (a procura e o download
        // continuam fora da tela)
        if (prefs.getBoolean("black", false) != blackAtCreate || prefs.getBoolean("dynamic", false) != dynamicAtCreate ||
            prefs.getString(com.vidal.ttmldownloader.ui.Palette.THEME, "system") != themeAtCreate) { recreate(); return }
        reloadFolders() // podem ter mudado em Settings
        Updater.onScreenStart(this, ui) // voltou para o app: procura atualização (com Auto update ligado)
        Job.listener = this
        ScanJob.listener = this
        if (leftAtTop && ::list.isInitialized) {
            pinTopUntil = android.os.SystemClock.uptimeMillis() + 1500
            list.viewTreeObserver.removeOnPreDrawListener(pinTop)
            list.viewTreeObserver.addOnPreDrawListener(pinTop)
        }
        npCard.start()
        InfoJob.listener = this
        // "Group using tags" mudou em Settings: regrupa (e, ligado, lê as tags do MediaStore)
        if (adapter.byTags != prefs.getBoolean("byTags", false)) {
            adapter.byTags = prefs.getBoolean("byTags", false)
            header.updateSortButton()
            loadTags(refresh = false)
        }
        // Voltou da tela de permissão de instalar apps: abre a instalação da atualização
        Updater.pending?.let { f -> if (packageManager.canRequestPackageInstalls()) Updater.install(this, f) }
        // Ao voltar para o app, mostra o que aconteceu enquanto ele estava fechado.
        adapter.refresh()
        renderLayout()
        dockCard.setDownloadButton()
        // Pastas mudaram em Settings ou letras foram apagadas na prévia: relê as pastas
        if (Job.needsRescan && !running && !scanning) { Job.needsRescan = false; askGroupingThen { rescan() } }
        // Lê o que faltar (se nada estiver lendo, scan e download já pedem a leitura quando terminam)
        else if (!scanning && !running && InfoJob.reader == null) InfoJob.request(this)
        wasRunning = running
        header.updateRescanButton()
    }

    /**
     * A lista estava no topo quando a tela saiu: ao voltar, ela continua no topo. Antes, voltando do
     * segundo plano, o cartão do Now playing e as linhas eram refeitos e a lista parava um pouco
     * rolada para baixo. Por 1,5 s depois de voltar, cada passada de layout que tirar a lista do
     * topo a devolve antes de desenhar ([pinTop], a cada quadro).
     */
    private var leftAtTop = false
    private var pinTopUntil = 0L
    private val pinTop = android.view.ViewTreeObserver.OnPreDrawListener {
        // A cada quadro (também quando a lista rola sem refazer o layout): fora do topo, volta e
        // pula o desenho deste quadro, para o deslocamento não aparecer
        if (android.os.SystemClock.uptimeMillis() > pinTopUntil) return@OnPreDrawListener true
        val top = list.getChildAt(0)?.top ?: 0
        if (list.firstVisiblePosition != 0 || top != 0) { list.setSelectionFromTop(0, 0); false } else true
    }

    private fun atTop() = ::list.isInitialized && list.firstVisiblePosition == 0 && (list.getChildAt(0)?.top ?: 0) == 0

    override fun onStop() {
        leftAtTop = atTop()
        super.onStop()
        labReceiver?.let { try { unregisterReceiver(it) } catch (_: Exception) { } }
        labReceiver = null
        if (labRunning != null || dockCard.labPanel != null || npCard.demo != null) MotionLab.reset(this)
        npCard.stop()
        Updater.onScreenStop(this)
        if (Job.listener === this) Job.listener = null
        if (ScanJob.listener === this) ScanJob.listener = null
        if (InfoJob.listener === this) InfoJob.listener = null
    }

    /** A janela voltou ao foco (tela acesa de novo, painel de notificações fechado): confere o cartão do Now playing. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) npCard.render()
    }

    internal fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object {
        /** Grupos do topo da lista cujas capas o fim do scan espera (mais que os que cabem na tela). */
        private const val LEAD_ROWS = 16
        private const val PERMISSION_TAGS = 6
    }
}
