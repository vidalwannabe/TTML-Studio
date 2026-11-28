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

class MainActivity : Activity(), Job.Listener {

    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val tracks get() = Job.tracks
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(java.util.Locale.US)

    private lateinit var ui: Ui
    private val p get() = ui.p
    private lateinit var adapter: TrackAdapter

    // Partes da tela que mudam
    private lateinit var folderCard: LinearLayout
    private lateinit var libraryHeader: LinearLayout
    private lateinit var refreshButton: ImageView
    private lateinit var download: LinearLayout
    private lateinit var progressCard: LinearLayout
    private lateinit var progressBadge: ImageView
    private lateinit var progressTitle: TextView
    private lateinit var progressPercent: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var progressDetail: TextView
    private lateinit var progressPills: LinearLayout
    private lateinit var librarySummary: TextView
    private lateinit var scanSpinner: ProgressBar
    private lateinit var chips: LinearLayout
    private lateinit var empty: LinearLayout
    private lateinit var emptyBadge: ImageView
    private lateinit var emptyTitle: TextView
    private lateinit var emptyText: TextView

    @Volatile private var scanning = false
    private val running get() = Job.running
    private val stop get() = Job.stop

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))
        window.statusBarColor = p.bg
        window.navigationBarColor = p.bg

        adapter = TrackAdapter(ui, tracks)
        val list = ListView(this).apply {
            setBackgroundColor(p.bg)
            divider = ColorDrawable(0)
            dividerHeight = ui.dp(8)
            selector = ColorDrawable(0)
            clipToPadding = false
            setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(28))
            isVerticalScrollBarEnabled = false
        }
        list.addHeaderView(buildHeader(), null, false)
        list.addFooterView(buildFooter(), null, false)
        list.adapter = adapter
        setContentView(list)
        renderFolders()
        if (!running) rescan(cacheFirst = true)
    }

    // ---------------------------------------------------------------- tela

    private fun buildHeader(): View = ui.vertical().apply {
        // Topo: logo, nome, uma frase e a engrenagem (Settings)
        addView(ui.horizontal().apply {
            setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(20))
            addView(ImageView(context).apply {
                setImageDrawable(getDrawable(R.drawable.ic_logo))
                layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
                contentDescription = getString(R.string.app_name)
            })
            addView(ui.hgap(12))
            // Título e frase numa linha só, para caber ao lado dos botões de refresh e de Settings
            addView(ui.vertical().apply {
                addView(ui.text(getString(R.string.app_name), 20f, p.onSurface, ui.bold).apply {
                    // Encolhe o título (de 20 até 15 sp) para caber numa linha em telas estreitas
                    maxLines = 1
                    setAutoSizeTextTypeUniformWithConfiguration(15, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                }, ui.lp(h = ui.dp(28)))
                addView(ui.text("Synced lyrics for your music", 13f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            refreshButton = ui.iconButton(R.drawable.ic_refresh, p.onSurfaceVariant, "Look for changes in your folders", p.surface, 40).apply {
                setOnClickListener { rescan(announce = true) }
            }
            addView(refreshButton)
            addView(ui.hgap(6))
            addView(ui.iconButton(R.drawable.ic_settings, p.onSurfaceVariant, "Settings", p.surface, 40).apply {
                setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
            })
        })

        folderCard = ui.card(); addView(folderCard)

        // Botão principal
        download = ui.primaryButton("Download lyrics", R.drawable.ic_download).apply {
            setOnClickListener { if (running) stopDownload() else startDownload() }
        }
        addView(download, ui.lp().apply { topMargin = ui.dp(4); bottomMargin = ui.dp(16) })

        // Progresso (aparece quando começa a baixar)
        progressCard = ui.card().apply {
            visibility = View.GONE
            progressBadge = ui.badge(R.drawable.ic_hourglass, Tone(p.primaryContainer, p.onPrimaryContainer), 36, 18)
            progressTitle = ui.text("", 17f, p.onSurface, ui.medium)
            progressPercent = ui.text("", 15f, p.primary, ui.medium)
            addView(ui.horizontal().apply {
                addView(progressBadge); addView(ui.hgap(12))
                addView(progressTitle, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(progressPercent)
            })
            progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = false
                // Barra grossa e arredondada nas pontas
                progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                    ui.rounded(p.surfaceVariant, 50),
                    android.graphics.drawable.ClipDrawable(ui.rounded(p.primary, 50), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL),
                )).apply {
                    setId(0, android.R.id.background); setId(1, android.R.id.progress)
                }
            }
            addView(progressBar, ui.lp(h = ui.dp(8)).apply { topMargin = ui.dp(16); bottomMargin = ui.dp(10) })
            progressDetail = ui.text("", 13.5f, p.onSurfaceVariant).apply { maxLines = 2 }
            addView(progressDetail)
            progressPills = ui.horizontal()
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(progressPills)
            }, ui.lp().apply { topMargin = ui.dp(12) })
        }
        addView(progressCard)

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
        librarySummary = ui.text("", 13.5f, p.onSurfaceVariant).apply { setPadding(ui.dp(4), ui.dp(2), ui.dp(4), 0) }
        libraryHeader.addView(librarySummary)
        chips = ui.horizontal().apply { setPadding(ui.dp(2), ui.dp(12), ui.dp(2), ui.dp(12)) }
        libraryHeader.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(chips)
        })
    }

    private fun buildFooter(): View = ui.vertical().apply {
        empty = ui.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(24), ui.dp(28), ui.dp(24), ui.dp(12))
            emptyBadge = ui.badge(R.drawable.ic_folder, Tone(p.primaryContainer, p.onPrimaryContainer), 72, 34)
            emptyTitle = ui.text("", 17f, p.onSurface, ui.medium).apply { gravity = Gravity.CENTER }
            emptyText = ui.text("", 14f, p.onSurfaceVariant).apply { gravity = Gravity.CENTER }
            addView(emptyBadge)
            addView(emptyTitle, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(16) })
            addView(emptyText, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(4) })
        }
        addView(empty)
    }

    private fun hasContact() = prefs.getString("email", "")!!.contains('@') && prefs.getString("link", "")!!.isNotBlank()

    /** Cartão das pastas: uma linha por pasta (com o número de músicas e um botão para tirar) e o botão Add folders. */
    private fun renderFolders() {
        folderCard.removeAllViews()
        val folders = MusicFolder.load(prefs)
        folderCard.addView(ui.cardTitle(
            R.drawable.ic_folder, "Music folders",
            if (folders.isEmpty()) null else ui.pill(nf.format(folders.size), Tone(p.surfaceVariant, p.onSurfaceVariant)),
        ))
        folderCard.addView(ui.space(12))
        if (folders.isEmpty()) {
            folderCard.addView(ui.text(
                "Choose where your music is. The app looks for .flac and .mp3 files there and in every folder inside.",
                14f, p.onSurfaceVariant,
            ).apply { setPadding(0, 0, 0, ui.dp(14)) })
        }
        for (f in folders) {
            val songs = folderCounts[f.docId]
            folderCard.addView(ui.horizontal().apply {
                background = ui.rounded(p.surfaceVariant, 18)
                setPadding(ui.dp(14), ui.dp(6), ui.dp(6), ui.dp(6))
                addView(ui.icon(R.drawable.ic_folder, p.primary, 22))
                addView(ui.hgap(12))
                addView(ui.vertical().apply {
                    addView(ui.text(f.name, 15f, p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addView(ui.text(f.path + if (songs == null) "" else "  ·  " + plural(songs, "song", "songs"), 12.5f, p.onSurfaceVariant).apply {
                        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START
                    })
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.iconButton(R.drawable.ic_close, p.onSurfaceVariant, "Remove folder").apply {
                    setOnClickListener { removeFolder(f) }
                })
            }, ui.lp().apply { bottomMargin = ui.dp(8) })
        }
        folderCard.addView(ui.horizontal().apply {
            addView(ui.tonalButton("Add folders", R.drawable.ic_add).apply { setOnClickListener { pickFolders() } })
            addView(View(context), ui.lp(0, 1, 1f))
            // Apagar todas as letras das pastas, para baixar de novo do zero
            if (folders.isNotEmpty()) addView(ui.textButton("Delete all lyrics").apply {
                setTextColor(p.error)
                background = ui.touchable(0x00000000, 50, p.error)
                setOnClickListener { confirmDeleteLyrics() }
            })
        }, ui.lp().apply { topMargin = ui.dp(4) })
        // Sem pasta, só o cartão "Music folders" aparece: somem o botão de download, o refresh,
        // o progresso e a lista de músicas.
        val none = folders.isEmpty()
        download.visibility = if (none) View.GONE else View.VISIBLE
        refreshButton.visibility = if (none) View.GONE else View.VISIBLE
        libraryHeader.visibility = if (none) View.GONE else View.VISIBLE
        if (none && !running) progressCard.visibility = View.GONE
        if (::empty.isInitialized) renderLibrary()
    }

    /** Pergunta antes de apagar todos os .ttml e .lrc das pastas escolhidas. Não dá para desfazer. */
    private fun confirmDeleteLyrics() {
        if (running) { toast("Wait until the download finishes, or tap Stop."); return }
        if (scanning) { toast("Wait for the song search to finish."); return }
        val ttml = tracks.count { it.ttmlId != null }
        val lrc = tracks.count { it.lrcId != null }
        if (ttml + lrc == 0) { toast("There are no lyrics in these folders."); return }
        android.app.AlertDialog.Builder(this)
            .setTitle("Delete all lyrics?")
            .setMessage(
                "This deletes ${plural(ttml, "TTML file", "TTML files")} and ${plural(lrc, "LRC file", "LRC files")} " +
                    "from your music folders. Your music files stay. This can't be undone.",
            )
            .setPositiveButton("Delete") { _, _ -> deleteLyrics() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteLyrics() {
        scanning = true; setRefreshing(true); renderLibrary()
        val list = tracks.toList()
        Thread {
            var deleted = 0; var failed = 0
            for (t in list) for (id in listOfNotNull(t.ttmlId, t.lrcId)) {
                try {
                    if (DocumentsContract.deleteDocument(contentResolver, DocumentsContract.buildDocumentUriUsingTree(t.tree, id))) deleted++ else failed++
                } catch (_: Exception) { failed++ }
            }
            runOnUiThread {
                scanning = false; setRefreshing(false)
                toast("Deleted ${plural(deleted, "lyrics file", "lyrics files")}" + if (failed > 0) ", $failed failed." else ".")
                rescan()
            }
        }.start()
    }

    private fun removeFolder(f: MusicFolder) {
        if (running) { toast("Wait until it finishes, or tap Stop."); return }
        MusicFolder.save(prefs, MusicFolder.load(prefs).filter { it.docId != f.docId })
        MusicFolder.releaseUnused(contentResolver, prefs)
        renderFolders()
        rescan()
    }

    /** Filtros da lista, com a contagem de cada um. */
    private fun renderChips() {
        chips.removeAllViews()
        for (f in Filter.values()) {
            if (f == Filter.ERRORS && adapter.count(f) == 0 && adapter.filter != f) continue
            val sel = adapter.filter == f
            val tone = if (sel) Tone(p.primaryContainer, p.onPrimaryContainer) else Tone(0x00000000, p.onSurfaceVariant)
            chips.addView(ui.horizontal().apply {
                isClickable = true
                background = ui.touchable(tone.container, 50, tone.content, if (sel) null else p.outline)
                setPadding(ui.dp(if (sel) 10 else 14), ui.dp(7), ui.dp(14), ui.dp(7))
                if (sel) { addView(ui.icon(R.drawable.ic_check, tone.content, 16)); addView(ui.hgap(6)) }
                addView(ui.text("${f.label}  ${nf.format(adapter.count(f))}", 13.5f, tone.content, ui.medium))
                setOnClickListener { adapter.filter = f; renderLibrary() }
            }, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(8) })
        }
    }

    private fun plural(n: Int, one: String, many: String) = nf.format(n) + " " + if (n == 1) one else many

    /** Resumo da biblioteca, filtros e mensagem de lista vazia. */
    private fun renderLibrary() {
        val n = tracks.size
        scanSpinner.visibility = if (scanning) View.VISIBLE else View.GONE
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
        empty.visibility = if (showEmpty && !noFolders) View.VISIBLE else View.GONE
        if (showEmpty) {
            val (icon, title, text) = when {
                noFolders -> Triple(R.drawable.ic_folder, "No folders yet", "Tap “Add folders” and choose where your music is.")
                scanning -> Triple(R.drawable.ic_search, "Looking for songs…", "This can take a minute for big libraries.")
                n == 0 -> Triple(R.drawable.ic_music, "No songs found", "The app looks for .flac and .mp3 files in the chosen folders and in every folder inside.")
                else -> Triple(R.drawable.ic_check, "Nothing here", "Pick another filter to see the other songs.")
            }
            emptyBadge.setImageDrawable(getDrawable(icon)!!.mutate().apply { setTint(p.onPrimaryContainer) })
            emptyTitle.text = title
            emptyText.text = text
        }
    }

    private fun setDownloadButton() {
        when {
            running && stop -> ui.setTone(download, Tone(p.surfaceVariant, p.onSurfaceVariant), "Stopping after this song…", R.drawable.ic_hourglass)
            running -> ui.setTone(download, Tone(p.errorContainer, p.error), "Stop", R.drawable.ic_stop)
            else -> ui.setTone(download, Tone(p.primary, p.onPrimary), "Download lyrics", R.drawable.ic_download)
        }
    }

    /** Atualiza o cartão de progresso com o estado do download ([Job]). */
    private fun renderProgress() {
        val done = Job.done; val total = Job.total; val c = Job.counts; val current = Job.current; val finished = !running
        progressCard.visibility = View.VISIBLE
        progressBar.max = maxOf(total, 1)
        progressBar.progress = done
        progressPercent.text = if (total == 0) "" else "${done * 100 / total}%"
        val (icon, tone) = when {
            !finished -> R.drawable.ic_hourglass to Tone(p.primaryContainer, p.onPrimaryContainer)
            c.errors > 0 -> R.drawable.ic_error to Tone(p.errorContainer, p.error)
            else -> R.drawable.ic_check to Tone(p.successContainer, p.success)
        }
        progressBadge.setImageDrawable(getDrawable(icon)!!.mutate().apply { setTint(tone.content) })
        (progressBadge.background.mutate() as android.graphics.drawable.GradientDrawable).setColor(tone.container)
        progressTitle.text = when {
            !finished -> "Downloading lyrics…"
            stop -> "Stopped"
            else -> "Done"
        }
        progressDetail.text = if (!finished && current != null) "${nf.format(done)} of ${nf.format(total)}  ·  now: ${current.title}"
        else "${nf.format(done)} of ${plural(total, "song", "songs")} checked"
        progressPills.removeAllViews()
        fun add(n: Int, label: String, tone: Tone, always: Boolean = false) {
            if (n == 0 && !always) return
            if (progressPills.childCount > 0) progressPills.addView(ui.hgap(8))
            progressPills.addView(ui.pill("$label  ${nf.format(n)}", tone))
        }
        add(c.ttml, "TTML", Tone(p.successContainer, p.success), always = true)
        add(c.lrcSynced + c.lrcPlain, "LRC", Tone(p.infoContainer, p.info), always = true)
        add(c.none, "missing", Tone(p.warningContainer, p.warning))
        add(c.hasLrc + c.keptLrc, "kept LRC", Tone(p.surfaceVariant, p.onSurfaceVariant))
        add(c.uncensored, "words fixed", Tone(p.successContainer, p.success))
        add(c.skipped, "skipped", Tone(p.surfaceVariant, p.onSurfaceVariant))
        add(c.errors, "errors", Tone(p.errorContainer, p.error))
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
            renderFolders()
            rescan()
        }
    }

    /** Número de músicas em cada pasta escolhida, contado na última procura. */
    private val folderCounts = mutableMapOf<String, Int>()

    /**
     * Procura músicas nas pastas escolhidas. Lê de novo só as pastas que mudaram (veja [Scanner]).
     * Com [cacheFirst], mostra antes a lista guardada da última vez, para o app abrir na hora.
     */
    private fun rescan(cacheFirst: Boolean = false, announce: Boolean = false) {
        if (scanning) return
        if (running) { toast("Wait until the download finishes, or tap Stop."); return }
        val folders = MusicFolder.load(prefs)
        scanning = true
        setRefreshing(true); renderLibrary()
        Thread {
            if (cacheFirst) Scanner(this).scan(folders, useCacheOnly = true)?.let { r -> runOnUiThread { applyScan(r) } }
            val r = Scanner(this).scan(folders)!!
            runOnUiThread {
                scanning = false
                setRefreshing(false)
                applyScan(r)
                r.errors.firstOrNull()?.let { toast("Can't open $it") }
                if (announce) toast("Read ${plural(r.read, "folder", "folders")}, ${nf.format(r.reused)} unchanged.")
            }
        }.start()
    }

    private fun applyScan(r: Scanner.Result) {
        folderCounts.clear(); folderCounts.putAll(r.counts)
        tracks.clear(); tracks.addAll(r.tracks); adapter.refresh()
        renderFolders(); renderLibrary()
    }

    private var spin: android.animation.ObjectAnimator? = null

    /** Gira o botão de refresh enquanto procura músicas. */
    private fun setRefreshing(on: Boolean) {
        spin?.cancel(); spin = null
        refreshButton.rotation = 0f
        if (on) spin = android.animation.ObjectAnimator.ofFloat(refreshButton, View.ROTATION, 0f, 360f).apply {
            duration = 900; repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator(); start()
        }
    }

    // ---------------------------------------------------------------- download

    /** Começa o download no [DownloadService], que continua mesmo com o app em segundo plano. */
    /**
     * Sem e-mail e link, o lrc.red não pode ser usado. Pergunta se a pessoa quer adicionar o contato
     * ou baixar só do LRCLIB (se o LRCLIB estiver ligado).
     */
    private fun startDownload() {
        if (!hasContact()) {
            val lrclibOn = prefs.getBoolean("lrclib", true)
            val b = android.app.AlertDialog.Builder(this)
                .setTitle("Add your contact?")
                .setMessage(
                    "lrc.red only allows downloads from apps that send an email and a website. " +
                        if (lrclibOn) "Without them, lyrics will be downloaded from LRCLIB only."
                        else "Without them, nothing can be downloaded, because “Use LRCLIB as fallback” is off.",
                )
                .setPositiveButton("Add") { _, _ -> startActivity(Intent(this, SettingsActivity::class.java)) }
            if (lrclibOn) b.setNegativeButton("Not now") { _, _ -> beginDownload() }
            else b.setNegativeButton("Not now", null)
            b.show()
            return
        }
        beginDownload()
    }

    private fun beginDownload() {
        if (scanning) { toast("Wait for the song search to finish."); return }
        if (tracks.isEmpty()) { toast(if (MusicFolder.load(prefs).isEmpty()) "Add a music folder first." else "No songs in these folders."); return }
        // Android 13 ou mais novo: pede para mostrar a notificação de progresso (o download roda mesmo sem ela).
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
        }
        startForegroundService(Intent(this, DownloadService::class.java))
        Job.running = true // a tela já mostra "Stop" antes de o serviço começar
        Job.finished = false; Job.done = 0; Job.total = tracks.size; Job.counts = Counts()
        setDownloadButton()
        renderProgress()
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
        renderProgress()
        setDownloadButton()
    }

    override fun onStart() {
        super.onStart()
        Job.listener = this
        // Ao voltar para o app, mostra o que aconteceu enquanto ele estava fechado.
        adapter.refresh()
        renderLibrary()
        if (running || Job.finished) renderProgress()
        setDownloadButton()
    }

    override fun onStop() {
        super.onStop()
        if (Job.listener === this) Job.listener = null
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
