package com.vidal.ttmldownloader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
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
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela Settings: pastas de música, fontes (com o contato do lrc.red), formato, downloads e "About".
 *
 * Os toggles, os campos e as pastas ficam num rascunho e só são gravados nas preferências ao tocar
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
    private lateinit var fab: ImageView

    // Rascunho: o que está na tela, ainda não salvo
    private var email = ""
    private var link = ""
    private var lrcred = true
    private var lrclib = true
    private var apple = false
    private var force = false
    private var folders: List<MusicFolder> = emptyList()
    private var autoUpdate = false
    /** Alcance do slider de ajuste de tempo da prévia, em segundos (de 5 s a 4 min, de 5 em 5). */
    private var shiftRange = 5
    private var black = false
    private var byArtist = false
    /** Preto puro das cores desta tela (salvar com outro valor recria a tela). */
    private var blackShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))

        email = prefs.getString("email", "") ?: ""
        link = prefs.getString("link", "") ?: ""
        lrcred = prefs.getBoolean("lrcred", true)
        lrclib = prefs.getBoolean("lrclib", true)
        apple = prefs.getBoolean("apple", false)
        force = prefs.getBoolean("force", false)
        folders = MusicFolder.load(prefs)
        autoUpdate = prefs.getBoolean("autoUpdate", false)
        shiftRange = prefs.getInt("shiftRange", 5)
        black = prefs.getBoolean("black", false)
        byArtist = prefs.getBoolean("byArtist", false)
        blackShown = black

        // Espaço embaixo para o botão de salvar não cobrir o fim da tela
        val content = ui.vertical().apply { setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(100)) }


        // Pastas de música (também só valem ao salvar)
        content.addView(ui.sectionHeader("Music folders"))
        folderCard = ui.card()
        content.addView(folderCard)
        renderFolders()

        // Fontes das letras: lrc.red (com o contato), LRCLIB e como o app escolhe entre elas
        content.addView(ui.sectionHeader("Sources").apply { setPadding(ui.dp(6), ui.dp(14), ui.dp(6), ui.dp(2)) })
        // Como o app escolhe entre as fontes (resumo das regras de Decision.kt), logo abaixo do título
        content.addView(ui.text(
            "The app doesn't favor a source: the best sync wins (word synced > line synced > plain lyrics). On a tie, lrc.red is used.",
            13f, p.onSurfaceVariant,
        ).apply { setPadding(ui.dp(6), 0, ui.dp(6), ui.dp(10)) })
        // Contato do lrc.red: uma linha que abre um popup com o e-mail e o link (só com o lrc.red ligado).
        // A linha diz só se o contato está preenchido, sem mostrar o e-mail.
        val contactRow = ui.horizontal().apply {
            isClickable = true
            background = ui.touchable(0x00000000, Ui.ROW_RADIUS)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(12), ui.dp(12))
        }
        val contactState = ui.text("", 13.5f, p.onSurfaceVariant)
        fun updateContact() {
            val set = email.contains('@') && link.isNotBlank()
            contactState.text = if (set) "Set" else "Not set"
            contactState.setTextColor(if (set) p.onSurfaceVariant else p.warning)
            contactRow.contentDescription = "Contact for lrc.red, " + if (set) "set" else "not set"
        }
        contactRow.apply {
            addView(ui.icon(R.drawable.ic_mail, p.onSurfaceVariant, 22))
            addView(ui.hgap(14))
            addView(ui.vertical().apply {
                addView(ui.text("Contact", 15.5f, p.onSurface, ui.medium))
                addView(contactState)
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.icon(R.drawable.ic_chevron_right, p.onSurfaceVariant, 20))
            setOnClickListener { editContact { updateContact(); updateFab() } }
        }
        updateContact()
        fun updateSources() {
            contactRow.visibility = if (lrcred) View.VISIBLE else View.GONE
        }
        content.addView(ui.toggleCard().apply {
            ui.addRow(this, ui.switchRow("lrc.red", lrcred) { lrcred = it; updateSources(); updateFab() })
            ui.addRow(this, contactRow)
            ui.addRow(this, ui.switchRow("LRCLIB", lrclib) { lrclib = it; updateFab() })
        })
        updateSources()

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

        // Ajustes finos
        content.addView(ui.sectionHeader("Tweaks"))
        content.addView(ui.toggleCard().apply {
            // Alcance do slider de ajuste de tempo da prévia: − e + de 5 em 5 segundos
            val value = ui.text("", 15f, p.onSurface, ui.medium).apply {
                fontFeatureSettings = "tnum"; gravity = android.view.Gravity.CENTER
                minWidth = ui.dp(84)
            }
            fun showRange() { value.text = rangeLabel(shiftRange) }
            showRange()
            ui.addRow(this, ui.horizontal().apply {
                setPadding(ui.dp(16), ui.dp(10), ui.dp(8), ui.dp(10))
                addView(ui.vertical().apply {
                    addView(ui.text("Timing range", 15.5f, p.onSurface, ui.medium))
                    addView(ui.text("How far the timing slider in the lyrics preview goes.", 13.5f, p.onSurfaceVariant))
                }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.hgap(8))
                addView(ui.iconButton(R.drawable.ic_remove, p.onSurfaceVariant, "Smaller range", p.surfaceVariant, 40).apply {
                    setOnClickListener { shiftRange = maxOf(5, shiftRange - 5); showRange(); updateFab() }
                })
                addView(value)
                addView(ui.iconButton(R.drawable.ic_add, p.onSurfaceVariant, "Larger range", p.surfaceVariant, 40).apply {
                    setOnClickListener { shiftRange = minOf(240, shiftRange + 5); showRange(); updateFab() }
                })
            })
            ui.addRow(this, ui.switchRow("Pure black", "Black background in dark mode, for AMOLED screens.", black) { black = it; updateFab() })
            ui.addRow(this, ui.switchRow("Songs by artist", "Group the list by artist, then album, then song.", byArtist) { byArtist = it; updateFab() })
        })

        // O que fazer com as letras que já existem
        content.addView(ui.sectionHeader("Downloads"))
        content.addView(ui.toggleCard().apply {
            ui.addRow(this, ui.switchRow(
                "Download and replace",
                "Replace existing lyrics instead of skipping them.",
                force,
            ) { force = it; updateFab() })
        })

        // Atualização automática pelos releases do GitHub
        content.addView(ui.sectionHeader("Updates"))
        content.addView(ui.toggleCard().apply {
            ui.addRow(this, ui.switchRow(
                "Automatic updates",
                "When the app opens, check GitHub for a new version and offer to install it.",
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

        // Botão redondo de salvar, fixo no canto de baixo à direita
        fab = ui.iconButton(R.drawable.ic_save, p.onPrimaryContainer, "Save settings", p.primaryContainer, 56).apply {
            elevation = ui.dp(6).toFloat()
            setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); save() }
        }
        updateFab()

        val root = FrameLayout(this)
        setContentView(root.apply {
            setBackgroundColor(p.bg)
            addView(ui.vertical().apply {
                addView(ui.topBar(R.drawable.ic_back, "Back", "Settings") { leave() })
                addView(ScrollView(context).apply {
                    isVerticalScrollBarEnabled = false
                    addView(content)
                }, ui.lp(h = 0, weight = 1f))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(fab, FrameLayout.LayoutParams(ui.dp(56), ui.dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, ui.dp(20), ui.dp(24))
            })
        })
        // Barras do sistema transparentes: o topo abaixo da barra de status; o fim da lista e o
        // botão de salvar acima da barra de navegação (e do teclado)
        ui.edgeToEdge(this)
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
        email != (prefs.getString("email", "") ?: "") ||
            link != (prefs.getString("link", "") ?: "") ||
            lrcred != prefs.getBoolean("lrcred", true) ||
            lrclib != prefs.getBoolean("lrclib", true) ||
            apple != prefs.getBoolean("apple", false) ||
            force != prefs.getBoolean("force", false) ||
            autoUpdate != prefs.getBoolean("autoUpdate", false) ||
            shiftRange != prefs.getInt("shiftRange", 5) ||
            black != prefs.getBoolean("black", false) ||
            byArtist != prefs.getBoolean("byArtist", false)

    /** Com mudanças pendentes, o botão de salvar fica na cor principal (mais forte). */
    private fun updateFab() {
        if (!::fab.isInitialized) return
        val tone = if (dirty()) Tone(p.primary, p.onPrimary) else Tone(p.primaryContainer, p.onPrimaryContainer)
        fab.background = ui.touchable(tone.container, 50, tone.content)
        fab.drawable?.setTint(tone.content)
    }

    private fun save() {
        val newFolders = foldersChanged()
        if (newFolders && Job.running) { toast("Wait until the download finishes to change the folders, or tap Stop."); return }
        if (newFolders) {
            MusicFolder.save(prefs, folders)
            MusicFolder.releaseUnused(contentResolver, prefs)
            val kept = folders.map { it.docId }.toSet()
            Job.folderCounts.keys.retainAll(kept)
            Job.needsRescan = true
        }
        prefs.edit()
            .putString("email", email)
            .putString("link", link)
            .putBoolean("lrcred", lrcred)
            .putBoolean("lrclib", lrclib)
            .putBoolean("apple", apple)
            .putBoolean("force", force)
            .putBoolean("autoUpdate", autoUpdate)
            .putInt("shiftRange", shiftRange)
            .putBoolean("black", black)
            .putBoolean("byArtist", byArtist)
            .apply()
        if (black != blackShown) { recreate(); Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show(); return }
        updateFab()
        Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
    }

    /** "±5 s", "±1 min", "±1 min 30 s". */
    private fun rangeLabel(sec: Int): String {
        val m = sec / 60; val s = sec % 60
        return "±" + when {
            m == 0 -> "$s s"
            s == 0 -> "$m min"
            else -> "$m min $s s"
        }
    }

    /**
     * Popup com o e-mail e o link do contato do lrc.red. Confirmar põe os valores no rascunho (só
     * são gravados ao salvar); cancelar não muda nada.
     */
    private fun editContact(done: () -> Unit) {
        var e = email; var l = link
        val box = ui.vertical().apply {
            setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0)
            addView(ui.text(
                "lrc.red asks apps to identify who downloads lyrics. Your email and link are only sent with each request to lrc.red.",
                14f, p.onSurfaceVariant,
            ).apply { setPadding(0, 0, 0, ui.dp(14)) })
            addView(ui.labeledField(R.drawable.ic_mail, "Email", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, email, "your_email@proton.me") { e = it })
            addView(ui.labeledField(R.drawable.ic_link, "Your link (website, GitHub…)", InputType.TYPE_TEXT_VARIATION_URI, link, "github.com/your_user") { l = it })
        }
        ui.dialog()
            .setTitle("Contact for lrc.red")
            .setView(box)
            .setPositiveButton("OK") { _, _ -> email = e; link = l; done() }
            .setNegativeButton("Cancel", null)
            .show()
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
                setOnClickListener { foldersExpanded = !foldersExpanded; renderFolders() }
            }, ui.lp().apply { bottomMargin = ui.dp(8) })
        }
        for (f in if (collapsible && !foldersExpanded) emptyList() else folders) {
            val songs = counts[f.docId]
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
        }, ui.lp().apply { topMargin = ui.dp(4) })
    }

    /** Tira a pasta do rascunho (vale ao salvar). Bloqueado durante o download. */
    private fun removeFolder(f: MusicFolder) {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        folders = folders.filter { it.docId != f.docId }
        renderFolders(); updateFab()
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
            renderFolders(); updateFab()
        }
    }

    // ---------------------------------------------------------------- About

    /** "Lyrics from lrc.red and LRCLIB", "Designed by vidalwannabe" e "Made by Claude Opus 5.5", com os nomes tocáveis. */
    private fun credits(color: Int): CharSequence = SpannableStringBuilder().apply {
        fun link(label: String, url: String) {
            val start = length
            append(label)
            setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                override fun updateDrawState(ds: TextPaint) { ds.color = color; ds.isUnderlineText = false; ds.isFakeBoldText = true }
            }, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        append("Lyrics from ")
        link("lrc.red", "https://lrc.red")
        append(" and ")
        link("LRCLIB", "https://lrclib.net")
        append("\nDesigned by ")
        link("vidalwannabe", "https://github.com/vidalwannabe")
        append("\nMade by Claude Opus 5.5")
    }
}
