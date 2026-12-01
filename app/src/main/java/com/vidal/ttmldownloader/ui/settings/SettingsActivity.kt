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
import android.widget.TextView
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
 * Cada mudança (toggles, ajustes e pastas) é gravada na hora ([commit]). Com as pastas mudadas,
 * [Job.needsRescan] é ligado e a tela inicial relê as pastas quando volta.
 */
class SettingsActivity : Activity() {

    /** Toques que começam na barra de navegação não chegam ao app ([com.vidal.ttmldownloader.ui.NavDeadZone]). */
    private val deadZone = com.vidal.ttmldownloader.ui.NavDeadZone(this)
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean = !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)
    private lateinit var ui: Ui
    private val p get() = ui.p

    private lateinit var folderCard: LinearLayout
    private var foldersExpanded = false
    private lateinit var scroll: ScrollView

    // O que está na tela (gravado a cada mudança por [commit])
    private var lrcred = true
    private var lrclib = true
    private var apple = false
    private var force = false
    /** Sync preference ("word", "line", "plain") e Lyrics type ("both", "ttml", "lrc"). */
    private var syncPref = "word"
    private var lyricsType = "both"
    /** Backup instead of replacing: só vale com "Download and replace" ligado. */
    private var backup = false
    private var folders: List<MusicFolder> = emptyList()
    private var autoUpdate = false
    /** Alcance do slider de ajuste de tempo da prévia, em segundos (de 5 s a 4 min, de 5 em 5). */
    private var shiftRange = 5
    private var black = false
    private var theme = "system"
    private var themeShown = "system"
    /** Cores dinâmicas (do papel de parede); desligado, as cores do ícone do app. */
    private var dynamic = false
    /** Agrupar por tags (artista e álbum do MediaStore) em vez das pastas. */
    private var byTags = false
    /** Animação das letras sincronizadas na tela de letra. */
    private var animateLyrics = false
    private var nowPlaying = false
    /** Foi liberar o acesso a notificações para o Now playing: ao voltar, confere se deu certo. */
    private var npPending = false
    private lateinit var npRow: LinearLayout
    /** Linha de "Group using tags" (a chave volta a desligar se a permissão for negada). */
    private lateinit var tagsRow: LinearLayout
    /** Preto puro das cores desta tela (salvar com outro valor recria a tela). */
    private var blackShown = false
    private var dynamicShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))

        lrcred = prefs.getBoolean("lrcred", true)
        lrclib = prefs.getBoolean("lrclib", true)
        apple = prefs.getBoolean("apple", false)
        force = prefs.getBoolean("force", false)
        syncPref = prefs.getString(com.vidal.ttmldownloader.download.Downloader.SYNC_PREF, "word") ?: "word"
        lyricsType = prefs.getString(com.vidal.ttmldownloader.download.Downloader.TYPE_PREF, "both") ?: "both"
        backup = prefs.getBoolean("backup", false)
        folders = MusicFolder.load(prefs)
        autoUpdate = prefs.getBoolean("autoUpdate", false)
        shiftRange = prefs.getInt("shiftRange", 5)
        black = prefs.getBoolean("black", false)
        theme = prefs.getString(com.vidal.ttmldownloader.ui.Palette.THEME, "system") ?: "system"
        themeShown = theme
        dynamic = prefs.getBoolean("dynamic", false)
        dynamicShown = dynamic
        byTags = prefs.getBoolean("byTags", false)
        animateLyrics = prefs.getBoolean("animateLyrics", false)
        nowPlaying = prefs.getBoolean(com.vidal.ttmldownloader.nowplaying.NowPlaying.PREF, false) && com.vidal.ttmldownloader.nowplaying.NowPlaying.isGranted(this)
        blackShown = black
        foldersExpanded = intent.getBooleanExtra(EXTRA_FOLDERS_OPEN, false)

        val content = ui.vertical().apply { setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24)) }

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
            ui.addRow(this, ui.switchRow("lrc.red", lrcred) { lrcred = it; commit() })
            ui.addRow(this, ui.switchRow("LRCLIB", lrclib) { lrclib = it; commit() })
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
            ) { apple = it; commit() })
        })

        // O que fazer com as letras que já existem
        content.addView(ui.sectionHeader("Downloads"))
        content.addView(ui.toggleCard().apply {
            // Sincronia e formato das letras baixadas (o download converte o que vier)
            val syncValues = listOf("word", "line", "plain")
            ui.addRow(this, ui.choiceRow(
                "Sync preference",
                "",
                listOf("Word synced", "Line synced", "Plain lyrics"),
                syncValues.indexOf(syncPref).coerceAtLeast(0),
            ) { syncPref = syncValues[it]; commit() })
            val typeValues = listOf("both", "ttml", "lrc")
            ui.addRow(this, ui.choiceRow(
                "Lyrics type",
                "In both, TTML is preferred.",
                listOf("Both", "TTML", "LRC"),
                typeValues.indexOf(lyricsType).coerceAtLeast(0),
            ) { lyricsType = typeValues[it]; commit() })
            // Backup só pode ser ligado com "Download and replace" ligado (sem ele, nada é substituído)
            lateinit var backupRow: LinearLayout
            ui.addRow(this, ui.switchRow(
                "Download and replace",
                "Replace existing lyrics instead of skipping them.",
                force,
            ) { force = it; ui.setRowEnabled(backupRow, it); commit() })
            backupRow = ui.switchRow(
                "Backup instead of replacing",
                "Move the lyrics being replaced to an old_lyrics folder instead of deleting them.",
                backup,
            ) { backup = it; commit() }
            ui.setRowEnabled(backupRow, force)
            ui.addRow(this, backupRow)
        })

        // Aparência: tema (claro, escuro ou o do sistema), Dynamic colors e Pure black
        content.addView(ui.sectionHeader("Appearance"))
        content.addView(ui.toggleCard().apply {
            val themeValues = listOf("system", "light", "dark")
            ui.addRow(this, ui.choiceRow(
                "Theme",
                "",
                listOf("Follow system", "Light", "Dark"),
                themeValues.indexOf(theme).coerceAtLeast(0),
            ) { theme = themeValues[it]; commit() })
            // Cores do papel de parede (Android 12+) ou as do ícone do app
            if (android.os.Build.VERSION.SDK_INT >= 31) ui.addRow(this, ui.switchRow("Dynamic colors", "Use colors from your wallpaper.", dynamic) { dynamic = it; commit() })
            ui.addRow(this, ui.switchRow("Pure black", "Black background in dark mode, for AMOLED screens.", black) { black = it; commit() })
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
                setOnClickListener {
                    val before = shiftRange
                    shiftRange = (shiftRange + by).coerceIn(5, 240); showRange(); commit()
                    // O número dá um "pulo" quando muda (no limite, não muda e não pula)
                    if (shiftRange != before) ui.pulse(value)
                }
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
            // Now playing: o que outro app está tocando, no topo da lista e na tela de letra (pede o acesso a notificações)
            npRow = ui.switchRow("Now playing", "Show the song playing in other apps at the top of the list. Needs notification access.", nowPlaying) { on ->
                if (on && !com.vidal.ttmldownloader.nowplaying.NowPlaying.isGranted(this@SettingsActivity)) askNotificationAccess()
                else { nowPlaying = on; commit() }
            }
            ui.addRow(this, npRow)
            ui.addRow(this, ui.switchRow("Animate lyrics", "On the lyrics screen, zoom into the line being sung and fill word synced lyrics.", animateLyrics) { animateLyrics = it; commit() })
        })

        // Atualização automática pelos releases do GitHub (fora da build da branch compose)
        if (com.vidal.ttmldownloader.BuildConfig.UPDATES) {
            content.addView(ui.sectionHeader("Updates"))
            content.addView(ui.toggleCard().apply {
                ui.addRow(this, ui.switchRow(
                    "Auto update",
                    "Check for a new version when the app opens.",
                    autoUpdate,
                ) { autoUpdate = it; commit() })
            })
        }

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

        val root = FrameLayout(this)
        setContentView(root.apply {
            setBackgroundColor(p.bg)
            addView(ui.vertical().apply {
                addView(ui.topBar(R.drawable.ic_back, "Back", "Settings", large = true) { finish() })
                scroll = ScrollView(context)
                addView(scroll.apply {
                    isVerticalScrollBarEnabled = false
                    addView(content)
                }, ui.lp(h = 0, weight = 1f))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        // Barras do sistema transparentes: o topo abaixo da barra de status; o fim da lista acima
        // da barra de navegação (e do teclado)
        ui.edgeToEdge(this)
        // Aberta de novo pelo preto puro: volta ao mesmo ponto da rolagem
        intent.getIntExtra(EXTRA_SCROLL, -1).takeIf { it > 0 }?.let { y -> scroll.post { scroll.scrollTo(0, y) } }
        ui.onInsets(root) { b ->
            root.setPadding(b.left, b.top, b.right, 0)
            content.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24) + b.bottom)
        }
    }

    // ---------------------------------------------------------------- salvar

    private fun foldersChanged() = folders.map { it.encode() }.toSet() != MusicFolder.load(prefs).map { it.encode() }.toSet()

    /**
     * Grava o que está na tela (a cada mudança). Pastas mudadas ligam [Job.needsRescan]; o Pure
     * black e as Dynamic colors refazem a tela na hora com as cores novas, no mesmo ponto da
     * rolagem; ligar o Auto update já procura uma versão nova.
     */
    private fun commit() {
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
            .putString(com.vidal.ttmldownloader.download.Downloader.SYNC_PREF, syncPref)
            .putString(com.vidal.ttmldownloader.download.Downloader.TYPE_PREF, lyricsType)
            .putBoolean("backup", backup)
            .putBoolean("autoUpdate", autoUpdate)
            .putInt("shiftRange", shiftRange)
            .putBoolean("black", black)
            .putString(com.vidal.ttmldownloader.ui.Palette.THEME, theme)
            .putBoolean("dynamic", dynamic)
            .putBoolean("byTags", byTags)
            .putBoolean("animateLyrics", animateLyrics)
            .putBoolean(com.vidal.ttmldownloader.nowplaying.NowPlaying.PREF, nowPlaying)
            .apply()
        if (updateTurnedOn) Updater.checkAndOffer(this, ui, quiet = false)
        if (black != blackShown || dynamic != dynamicShown || theme != themeShown) {
            // Cores mudaram: abre a tela de novo com as cores novas, num fade rápido, no mesmo
            // ponto da rolagem e com as pastas abertas ou fechadas como estavam (depois de a
            // chave terminar de mexer: a animação dela dura ~300 ms)
            blackShown = black; dynamicShown = dynamic; themeShown = theme
            scroll.postDelayed({
                if (isFinishing) return@postDelayed
                startActivity(Intent(this, SettingsActivity::class.java)
                    .putExtra(EXTRA_SCROLL, scroll.scrollY)
                    .putExtra(EXTRA_FOLDERS_OPEN, foldersExpanded))
                finish()
                @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }, 420)
        }
    }

    /** Resposta ao pedido de acesso às músicas ("Group using tags"). Negado: a chave volta a desligar. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PERMISSION_TAGS) return
        val ok = grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (ok) { byTags = true; commit(); return }
        toast("Group using tags needs access to your music files.")
        (tagsRow.getChildAt(tagsRow.childCount - 1) as? com.vidal.ttmldownloader.ui.ToggleSwitch)?.isChecked = false
        byTags = false; commit()
    }

    override fun onStop() {
        super.onStop()
        Updater.onScreenStop(this)
    }

    /**
     * Explica o acesso a notificações e abre a página do Android. Num APK instalado fora da Play
     * Store, o Android 13+ marca a opção como restrita: o botão App info leva para onde liberar.
     */
    private fun askNotificationAccess() {
        ui.dialog()
            .setTitle("Allow notification access")
            .setMessage("Android only shares what other apps are playing with apps that have notification access. TTML Downloader doesn't read your notifications.\n\nIf Android says the setting is restricted, open App info, tap ⋮ and choose Allow restricted settings, then try again.")
            .setPositiveButton("Open settings") { _, _ -> npPending = true; com.vidal.ttmldownloader.nowplaying.NowPlaying.openSettings(this) }
            .setNeutralButton("App info") { _, _ -> npPending = true; com.vidal.ttmldownloader.nowplaying.NowPlaying.openAppInfo(this) }
            .setNegativeButton("Cancel") { _, _ -> setNowPlayingSwitch(false) }
            .setOnCancelListener { setNowPlayingSwitch(false) }
            .show()
    }

    private fun setNowPlayingSwitch(on: Boolean) {
        (npRow.getChildAt(npRow.childCount - 1) as? com.vidal.ttmldownloader.ui.ToggleSwitch)?.isChecked = on
        nowPlaying = on; commit()
    }

    override fun onStart() {
        super.onStart()
        // Voltou da página do acesso a notificações: liga o Now playing se deu certo; senão, a chave volta
        if (npPending) {
            npPending = false
            val ok = com.vidal.ttmldownloader.nowplaying.NowPlaying.isGranted(this)
            if (!ok) toast("Now playing needs notification access.")
            setNowPlayingSwitch(ok)
        }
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
    // Partes fixas do cartão das pastas: montadas uma vez; abrir, fechar, tirar ou pôr pastas só
    // troca as linhas das pastas (antes, o cartão inteiro era refeito e tudo piscava na transição)
    private var folderHint: TextView? = null
    private lateinit var folderHeader: LinearLayout
    private lateinit var folderHeaderText: TextView
    private lateinit var folderHeaderAction: TextView
    private lateinit var folderChevron: ImageView
    private lateinit var folderRows: LinearLayout

    private fun buildFolderCard() {
        folderHint = ui.text(
            "Choose where your music is. The app looks for .flac, .mp3, .m4a, .opus and .ogg files there and in every folder inside.",
            14f, p.onSurfaceVariant,
        ).apply { setPadding(0, 0, 0, ui.dp(14)) }
        folderCard.addView(folderHint)
        folderHeaderText = ui.text("", 14.5f, p.onSurface, ui.medium)
        folderHeaderAction = ui.text("", 14f, p.primary, ui.medium)
        folderChevron = ui.icon(R.drawable.ic_chevron_right, p.primary, 20).apply { rotation = if (foldersExpanded) 270f else 90f }
        folderHeader = ui.horizontal().apply {
            background = ui.touchable(p.surfaceVariant, 18)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(10), ui.dp(12))
            addView(folderHeaderText, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(folderHeaderAction)
            addView(folderChevron)
            setOnClickListener { foldersExpanded = !foldersExpanded; animateFolders(); renderFolders() }
        }
        folderCard.addView(folderHeader, ui.lp().apply { bottomMargin = ui.dp(8) })
        folderRows = ui.vertical()
        folderCard.addView(folderRows)
        folderCard.addView(ui.horizontal().apply {
            addView(ui.tonalButton("Add folders", R.drawable.ic_add).apply { setOnClickListener { pickFolders() } })
        }, ui.lp().apply { topMargin = ui.dp(10) })
        // Agrupar pelas tags de artista e álbum (MediaStore); pede a permissão de músicas ao ligar
        tagsRow = ui.switchRow("Group using tags", "Group the list by the artist and album tags of your songs, read from Android's music index (MediaStore). Off: one group per folder.", byTags) { on ->
            if (on && !com.vidal.ttmldownloader.scan.TagIndex.granted(this)) {
                requestPermissions(arrayOf(com.vidal.ttmldownloader.scan.TagIndex.permission()), PERMISSION_TAGS)
            } else { byTags = on; commit() }
        }.apply { setPadding(0, ui.dp(14), 0, 0) }
        folderCard.addView(tagsRow, ui.lp().apply { topMargin = ui.dp(6) })
    }

    private fun renderFolders() {
        if (folderHint == null) buildFolderCard()
        val counts = Job.folderCounts
        folderHint?.visibility = if (folders.isEmpty()) View.VISIBLE else View.GONE
        val collapsible = folders.size > 2
        folderHeader.visibility = if (collapsible) View.VISIBLE else View.GONE
        if (collapsible) {
            val total = folders.sumOf { counts[it.docId] ?: 0 }
            folderHeaderText.text = plural(folders.size, "folder", "folders") + if (total > 0) "  ·  " + plural(total, "song", "songs") else ""
            folderHeaderAction.text = if (foldersExpanded) "Hide" else "Show"
            folderHeader.contentDescription = "Music folders, " + if (foldersExpanded) "expanded" else "collapsed"
            // Seta: gira para cima (aberto) ou para baixo (fechado), com a mesma mola das linhas
            val target = if (foldersExpanded) 270f else 90f
            if (folderChevron.rotation != target) {
                folderChevron.animate().cancel()
                if (folderChevron.isLaidOut) folderChevron.animate().rotation(target).setDuration(300).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(300)).start()
                else folderChevron.rotation = target
            }
        }
        folderRows.removeAllViews()
        val rows = ArrayList<View>()
        for (f in if (collapsible && !foldersExpanded) emptyList() else folders) {
            val songs = counts[f.docId]
            folderRows.addView(ui.horizontal().apply {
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
    }

    /** Anima a próxima mudança do cartão das pastas (abrir, fechar, tirar ou pôr pastas). */
    private fun animateFolders() {
        // Na página inteira (e não só no cartão): os cartões de baixo deslizam junto com o cartão
        // que cresce ou encolhe, em vez de pular. As linhas que entram aparecem com fade; as que
        // saem somem com fade, enquanto o resto desliza (300 ms, mola espacial)
        val scene = folderCard.parent as? ViewGroup ?: folderCard
        if (folderCard.isLaidOut) android.transition.TransitionManager.beginDelayedTransition(scene,
            android.transition.AutoTransition().setDuration(300).setInterpolator(com.vidal.ttmldownloader.ui.Motion.spatial(300))
                .setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER))
    }

    /** Tira a pasta do rascunho (vale ao salvar). Bloqueado durante o download. */
    private fun removeFolder(f: MusicFolder) {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        folders = folders.filter { it.docId != f.docId }
        animateFolders(); renderFolders(); commit()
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
            animateFolders(); renderFolders(); commit()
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
        private const val PERMISSION_TAGS = 5
    }
}
