package com.vidal.ttmldownloader.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.ui.Palette
import com.vidal.ttmldownloader.ui.Tone
import com.vidal.ttmldownloader.ui.Ui
import com.vidal.ttmldownloader.ui.picker.FolderPickerActivity
import com.vidal.ttmldownloader.update.Updater
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela Settings: pastas de música, fontes, formato, ajustes finos, downloads, atualizações e "About".
 *
 * Os toggles, os ajustes e as pastas ficam num rascunho e só são gravados nas preferências ao tocar
 * no botão de salvar. Sair com mudanças sem salvar pergunta antes ("Discard changes?"). Com as
 * pastas mudadas, salvar liga [Job.needsRescan] e a tela inicial relê as pastas quando volta.
 */
class SettingsActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)
    private lateinit var ui: Ui
    private val p get() = ui.p

    private lateinit var folderCard: LinearLayout
    private var foldersExpanded = false
    private lateinit var scroll: ScrollView
    private lateinit var fab: LinearLayout

    // Rascunho: o que está na tela, ainda não salvo
    private var lrcred = true
    private var lrclib = true
    private var apple = false
    private var force = false
    /** Backup instead of replacing: só vale com "Download and replace" ligado. */
    private var backup = false
    private var folders: List<MusicFolder> = emptyList()
    private var autoUpdate = false
    /** Alcance do slider de ajuste de tempo da prévia, em segundos (de 5 s a 4 min, de 5 em 5). */
    private var shiftRange = 5
    private var black = false
    /** Cores dinâmicas (do papel de parede); desligado, as cores do ícone do app. */
    private var dynamic = true
    private var byArtist = false
    /** Preto puro das cores desta tela (salvar com outro valor recria a tela). */
    private var blackShown = false
    private var dynamicShown = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))

        lrcred = prefs.getBoolean("lrcred", true)
        lrclib = prefs.getBoolean("lrclib", true)
        apple = prefs.getBoolean("apple", false)
        force = prefs.getBoolean("force", false)
        backup = prefs.getBoolean("backup", false)
        folders = MusicFolder.load(prefs)
        autoUpdate = prefs.getBoolean("autoUpdate", false)
        shiftRange = prefs.getInt("shiftRange", 5)
        black = prefs.getBoolean("black", false)
        dynamic = prefs.getBoolean("dynamic", true)
        dynamicShown = dynamic
        byArtist = prefs.getBoolean("byArtist", false)
        blackShown = black
        foldersExpanded = intent.getBooleanExtra(EXTRA_FOLDERS_OPEN, false)

        // Espaço embaixo para o botão de salvar não cobrir o fim da tela
        val content = ui.vertical().apply { setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(100)) }

        // Pastas de música (também só valem ao salvar)
        content.addView(ui.sectionHeader("Music folders"))
        folderCard = ui.card()
        content.addView(folderCard)
        renderFolders()

        // Fontes das letras: lrc.red, LRCLIB e como o app escolhe entre elas
        content.addView(ui.sectionHeader("Sources").apply { setPadding(ui.dp(6), ui.dp(14), ui.dp(6), ui.dp(2)) })
        // Como o app escolhe entre as fontes (resumo das regras de Decision.kt), logo abaixo do título
        content.addView(ui.text(
            "The app doesn't favor a source: the best sync wins (word synced > line synced > plain lyrics). On a tie, lrc.red is used.",
            13f, p.onSurfaceVariant,
        ).apply { setPadding(ui.dp(6), 0, ui.dp(6), ui.dp(10)) })
        content.addView(ui.toggleCard().apply {
            ui.addRow(this, ui.switchRow("lrc.red", lrcred) { lrcred = it; updateFab() })
            ui.addRow(this, ui.switchRow("LRCLIB", lrclib) { lrclib = it; updateFab() })
        })

        // Formato dos arquivos
        content.addView(ui.sectionHeader("Format"))
        content.addView(ui.toggleCard().apply {
            ui.addRow(this, ui.switchRow(
                "TTML lyrics in Apple Music format",
                // "Symfonium" em negrito
                SpannableStringBuilder("Some music players don't support standard TTML, like ").apply {
                    val start = length
                    append("Symfonium")
                    setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(". Turn this on if your synced lyrics show up at the wrong time.")
                },
                apple,
            ) { apple = it; updateFab() })
        })

        // O que fazer com as letras que já existem
        content.addView(ui.sectionHeader("Downloads"))
        content.addView(ui.toggleCard().apply {
            // Backup só pode ser ligado com "Download and replace" ligado (sem ele, nada é substituído)
            lateinit var backupRow: LinearLayout
            ui.addRow(this, ui.switchRow(
                "Download and replace",
                "Replace existing lyrics instead of skipping them.",
                force,
            ) { force = it; ui.setRowEnabled(backupRow, it); updateFab() })
            backupRow = ui.switchRow(
                "Backup instead of replacing",
                "Move the lyrics being replaced to an old_lyrics folder instead of deleting them.",
                backup,
            ) { backup = it; updateFab() }
            ui.setRowEnabled(backupRow, force)
            ui.addRow(this, backupRow)
        })

        // Ajustes finos
        content.addView(ui.sectionHeader("Tweaks"))
        content.addView(ui.toggleCard().apply {
            // Alcance do slider de ajuste de tempo da prévia: −, o número e + em grupo (button
            // group do M3 Expressive), de 5 em 5 segundos; o número em destaque ("emphasized")
            val value = ui.text("", 18f, p.onSurface, ui.numbers).apply {
                fontFeatureSettings = "tnum"; gravity = android.view.Gravity.CENTER
                minWidth = ui.dp(64)
                setPadding(ui.dp(6), 0, ui.dp(6), 0)
                setTag(R.id.tone_now, Tone(p.surfaceVariant, p.onSurface))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(44))
            }
            fun showRange() {
                value.text = "$shiftRange s"
                value.contentDescription = "Timing range, $shiftRange seconds"
            }
            showRange()
            fun step(res: Int, description: String, by: Int) = ui.iconButton(res, p.onSecondaryContainer, description, p.secondaryContainer, 44).apply {
                setTag(R.id.tone_now, Tone(p.secondaryContainer, p.onSecondaryContainer))
                layoutParams = LinearLayout.LayoutParams(ui.dp(44), ui.dp(44))
                setOnClickListener { shiftRange = (shiftRange + by).coerceIn(5, 240); showRange(); updateFab() }
            }
            ui.addRow(this, ui.horizontal().apply {
                setPadding(ui.dp(20), ui.dp(14), ui.dp(12), ui.dp(14))
                addView(ui.vertical().apply {
                    addView(ui.text("Timing range", 15.5f, p.onSurface, ui.medium))
                    addView(ui.text("How far the timing slider in the lyrics preview goes.", 13.5f, p.onSurfaceVariant))
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.hgap(8))
                addView(ui.buttonGroup(listOf(
                    step(R.drawable.ic_remove, "Smaller range, 5 seconds less", -5),
                    value,
                    step(R.drawable.ic_add, "Larger range, 5 seconds more", 5),
                )))
            })
            ui.addRow(this, ui.switchRow("Pure black", "Black background in dark mode, for AMOLED screens.", black) { black = it; updateFab() })
            // Cores do papel de parede (Android 12+) ou as do ícone do app
            if (android.os.Build.VERSION.SDK_INT >= 31) ui.addRow(this, ui.switchRow("Dynamic colors", "Use colors from your wallpaper. Turn off to use the app's own colors.", dynamic) { dynamic = it; updateFab() })
            ui.addRow(this, ui.switchRow("Group by artist", "Group the list by artist > album > song.", byArtist) { byArtist = it; updateFab() })
        })

        // Atualização automática pelos releases do GitHub
        content.addView(ui.sectionHeader("Updates"))
        content.addView(ui.toggleCard().apply {
            ui.addRow(this, ui.switchRow(
                "Auto update",
                "Check for a new version when the app opens.",
                autoUpdate,
            ) { autoUpdate = it; updateFab() })
        })

        content.addView(ui.sectionHeader("About"))
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }
        content.addView(ui.card().apply {
            addView(ui.horizontal().apply {
                addView(ImageView(context).apply {
                    setImageDrawable(getDrawable(R.drawable.ic_logo))
                    layoutParams = LinearLayout.LayoutParams(ui.dp(40), ui.dp(40))
                })
                addView(ui.hgap(14))
                addView(ui.vertical().apply {
                    addView(ui.text("${getString(R.string.app_name)} $version", 15.5f, p.onSurface, ui.medium))
                    addView(ui.text(credits(p.primary), 13.5f, p.onSurfaceVariant).apply {
                        movementMethod = LinkMovementMethod.getInstance()
                        highlightColor = 0
                    })
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        })

        // Botão de salvar fixo no canto de baixo à direita: FAB do M3 Expressive (quadrado de
        // cantos arredondados) que, com mudanças, cresce e vira o extended FAB "Save"
        fab = ui.button("Save", R.drawable.ic_save, Tone(p.primaryContainer, p.onPrimaryContainer), 56, 16f).apply {
            ui.shape(this, FloatArray(8) { ui.dp(18).toFloat() })
            elevation = ui.dp(6).toFloat()
            contentDescription = "Save settings"
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); save() }
        }
        ui.squish(fab)
        updateFab()

        val root = FrameLayout(this)
        setContentView(root.apply {
            setBackgroundColor(p.bg)
            addView(ui.vertical().apply {
                addView(ui.topBar(R.drawable.ic_back, "Back", "Settings", large = true) { leave() })
                scroll = ScrollView(context)
                addView(scroll.apply {
                    isVerticalScrollBarEnabled = false
                    addView(content)
                }, ui.lp(h = 0, weight = 1f))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(fab, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, ui.dp(20), ui.dp(24))
            })
        })
        // Barras do sistema transparentes: o topo abaixo da barra de status; o fim da lista e o
        // botão de salvar acima da barra de navegação (e do teclado)
        ui.edgeToEdge(this)
        // Aberta de novo pelo preto puro: volta ao mesmo ponto da rolagem
        intent.getIntExtra(EXTRA_SCROLL, -1).takeIf { it > 0 }?.let { y -> scroll.post { scroll.scrollTo(0, y) } }
        ui.onInsets(root) { b ->
            root.setPadding(b.left, b.top, b.right, 0)
            content.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(100) + b.bottom)
            (fab.layoutParams as FrameLayout.LayoutParams).bottomMargin = ui.dp(24) + b.bottom
            fab.requestLayout()
        }
    }

    // ---------------------------------------------------------------- salvar

    private fun foldersChanged() = folders.map { it.encode() }.toSet() != MusicFolder.load(prefs).map { it.encode() }.toSet()

    /** O rascunho é diferente do que está gravado. */
    private fun dirty(): Boolean =
        foldersChanged() ||
            lrcred != prefs.getBoolean("lrcred", true) ||
            lrclib != prefs.getBoolean("lrclib", true) ||
            apple != prefs.getBoolean("apple", false) ||
            force != prefs.getBoolean("force", false) ||
            backup != prefs.getBoolean("backup", false) ||
            autoUpdate != prefs.getBoolean("autoUpdate", false) ||
            shiftRange != prefs.getInt("shiftRange", 5) ||
            black != prefs.getBoolean("black", false) ||
            dynamic != prefs.getBoolean("dynamic", true) ||
            byArtist != prefs.getBoolean("byArtist", false)

    /**
     * Com mudanças pendentes, o botão de salvar fica na cor principal e ganha o texto "Save"
     * (extended FAB); sem mudanças, volta a ser só o ícone, no primary container.
     */
    private fun updateFab() {
        if (!::fab.isInitialized) return
        val dirty = dirty()
        val tone = if (dirty) Tone(p.primary, p.onPrimary) else Tone(p.primaryContainer, p.onPrimaryContainer)
        ui.setTone(fab, tone)
        val label = fab.findViewWithTag<View>("label")
        val show = if (dirty) View.VISIBLE else View.GONE
        if (label != null && label.visibility != show) {
            (fab.parent as? ViewGroup)?.takeIf { fab.isLaidOut }?.let { parent ->
                android.transition.TransitionManager.beginDelayedTransition(parent, android.transition.TransitionSet().apply {
                    ordering = android.transition.TransitionSet.ORDERING_TOGETHER
                    addTransition(android.transition.ChangeBounds()); addTransition(android.transition.Fade())
                    duration = 400; interpolator = com.vidal.ttmldownloader.ui.Motion.spatial(400)
                })
            }
            label.visibility = show
            fab.getChildAt(1)?.visibility = show // espaço entre o ícone e o texto
            if (dirty) fab.setPadding(ui.dp(16), 0, ui.dp(20), 0) else fab.setPadding(ui.dp(18), 0, ui.dp(18), 0)
        }
    }

    private fun save() {
        val newFolders = foldersChanged()
        if (newFolders && Job.running) { toast("Wait until the download finishes to change the folders, or tap Stop."); return }
        // Auto update acabou de ser ligado: procura uma versão nova agora (e avisa o resultado)
        val updateTurnedOn = autoUpdate && !prefs.getBoolean("autoUpdate", false)
        if (newFolders) {
            MusicFolder.save(prefs, folders)
            MusicFolder.releaseUnused(contentResolver, prefs)
            val kept = folders.map { it.docId }.toSet()
            Job.folderCounts.keys.retainAll(kept)
            Job.needsRescan = true
        }
        prefs.edit()
            .putBoolean("lrcred", lrcred)
            .putBoolean("lrclib", lrclib)
            .putBoolean("apple", apple)
            .putBoolean("force", force)
            .putBoolean("backup", backup)
            .putBoolean("autoUpdate", autoUpdate)
            .putInt("shiftRange", shiftRange)
            .putBoolean("black", black)
            .putBoolean("dynamic", dynamic)
            .putBoolean("byArtist", byArtist)
            .apply()
        if (updateTurnedOn) Updater.checkAndOffer(this, ui, quiet = false)
        if (black != blackShown || dynamic != dynamicShown) {
            // Preto puro ou cores dinâmicas mudaram: abre a tela de novo com as cores novas, num fade rápido, no mesmo
            // ponto da rolagem e com as pastas abertas ou fechadas como estavam
            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, SettingsActivity::class.java)
                .putExtra(EXTRA_SCROLL, scroll.scrollY)
                .putExtra(EXTRA_FOLDERS_OPEN, foldersExpanded))
            finish()
            @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            return
        }
        updateFab()
        Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
    }

    /** Sair (barra de cima ou Voltar do Android): com mudanças não salvas, pergunta antes. */
    private fun leave() {
        if (!dirty()) { finish(); return }
        ui.dialog()
            .setTitle("Discard changes?")
            .setMessage("Your changes to the settings aren't saved yet.")
            .setPositiveButton("Discard") { _, _ -> finish() }
            .setNegativeButton("Keep editing", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { leave() }

    override fun onStop() {
        super.onStop()
        Updater.onScreenStop(this)
    }

    override fun onStart() {
        super.onStart()
        Updater.onScreenStart(this, ui)
        // Voltou da tela de permissão de instalar apps (atualização baixada a partir daqui): instala
        Updater.pending?.let { f -> if (packageManager.canRequestPackageInstalls()) Updater.install(this, f) }
    }

    // ---------------------------------------------------------------- pastas

    private fun plural(n: Int, one: String, many: String) = nf.format(n) + " " + if (n == 1) one else many

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    /**
     * Cartão das pastas: uma linha por pasta (com o número de músicas, contado na última procura
     * da tela inicial, e um botão para tirar) e o botão Add folders. Com mais de 2 pastas, mostra
     * só um resumo, que abre ao tocar.
     */
    private fun renderFolders() {
        folderCard.removeAllViews()
        val counts = Job.folderCounts
        if (folders.isEmpty()) {
            folderCard.addView(ui.text(
                "Choose where your music is. The app looks for .flac, .mp3, .m4a, .opus and .ogg files there and in every folder inside.",
                14f, p.onSurfaceVariant,
            ).apply { setPadding(0, 0, 0, ui.dp(14)) })
        }
        val collapsible = folders.size > 2
        if (collapsible) {
            val total = folders.sumOf { counts[it.docId] ?: 0 }
            folderCard.addView(ui.horizontal().apply {
                background = ui.touchable(p.surfaceVariant, 18)
                setPadding(ui.dp(14), ui.dp(12), ui.dp(10), ui.dp(12))
                addView(ui.text(plural(folders.size, "folder", "folders") + if (total > 0) "  ·  " + plural(total, "song", "songs") else "", 14.5f, p.onSurface, ui.medium), ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.text(if (foldersExpanded) "Hide" else "Show", 14f, p.primary, ui.medium))
                addView(ui.icon(R.drawable.ic_chevron_right, p.primary, 20).apply { rotation = if (foldersExpanded) 270f else 90f })
                contentDescription = "Music folders, " + if (foldersExpanded) "expanded" else "collapsed"
                setOnClickListener { foldersExpanded = !foldersExpanded; animateFolders(); renderFolders() }
            }, ui.lp().apply { bottomMargin = ui.dp(8) })
        }
        val rows = ArrayList<View>()
        for (f in if (collapsible && !foldersExpanded) emptyList() else folders) {
            val songs = counts[f.docId]
            folderCard.addView(ui.horizontal().apply {
                rows += this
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
            }, ui.lp().apply { bottomMargin = ui.dp(Ui.GROUP_GAP) })
        }
        // As pastas formam um grupo (cantos grandes só nas pontas), dentro do cartão
        ui.segment(rows, 18, 4) { p.surfaceVariant }
        folderCard.addView(ui.horizontal().apply {
            addView(ui.tonalButton("Add folders", R.drawable.ic_add).apply { setOnClickListener { pickFolders() } })
        }, ui.lp().apply { topMargin = ui.dp(10) })
    }

    /** Anima a próxima mudança do cartão das pastas (abrir, fechar, tirar ou pôr pastas). */
    private fun animateFolders() {
        if (folderCard.isLaidOut) android.transition.TransitionManager.beginDelayedTransition(folderCard,
            android.transition.AutoTransition().setDuration(ui.quick).setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER))
    }

    /** Tira a pasta do rascunho (vale ao salvar). Bloqueado durante o download. */
    private fun removeFolder(f: MusicFolder) {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        folders = folders.filter { it.docId != f.docId }
        animateFolders(); renderFolders(); updateFab()
    }

    /** Abre o seletor com o rascunho; as pastas escolhidas voltam para o rascunho (vale ao salvar). */
    private fun pickFolders() {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        startActivityForResult(
            Intent(this, FolderPickerActivity::class.java)
                .putStringArrayListExtra(FolderPickerActivity.EXTRA_DRAFT, ArrayList(folders.map { it.encode() })),
            2,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK) {
            val added = data?.getStringArrayListExtra(FolderPickerActivity.EXTRA_ADDED).orEmpty().mapNotNull { MusicFolder.decode(it) }
            folders = MusicFolder.normalize(folders + added)
            animateFolders(); renderFolders(); updateFab()
        }
    }

    // ---------------------------------------------------------------- About

    /** "Lyrics from lrc.red and LRCLIB", "Designed by vidalwannabe" e "Made by Claude Opus 5.5", com os nomes tocáveis. */
    private fun credits(color: Int): CharSequence = SpannableStringBuilder().apply {
        fun clickable(label: String, url: String) {
            val start = length
            append(label)
            setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                override fun updateDrawState(ds: TextPaint) { ds.color = color; ds.isUnderlineText = false; ds.isFakeBoldText = true }
            }, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        append("Lyrics from ")
        clickable("lrc.red", "https://lrc.red")
        append(" and ")
        clickable("LRCLIB", "https://lrclib.net")
        append("\nDesigned by ")
        clickable("vidalwannabe", "https://github.com/vidalwannabe")
        append("\nMade by Claude Opus 5.5")
    }

    companion object {
        /** Posição da rolagem e pastas abertas, ao abrir a tela de novo depois de mudar o preto puro. */
        private const val EXTRA_SCROLL = "scrollY"
        private const val EXTRA_FOLDERS_OPEN = "foldersOpen"
    }
}
