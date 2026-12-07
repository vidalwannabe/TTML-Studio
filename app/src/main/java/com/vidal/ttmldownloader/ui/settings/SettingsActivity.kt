package com.vidal.ttmldownloader.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.BuildConfig
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Downloader
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.scan.TagIndex
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.UpdateDialog
import com.vidal.ttmldownloader.ui.picker.FolderPickerActivity
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.appVersionName
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import com.vidal.ttmldownloader.ui.theme.groupItemShapes
import com.vidal.ttmldownloader.ui.theme.plural
import com.vidal.ttmldownloader.ui.theme.prepareWindow
import com.vidal.ttmldownloader.ui.theme.toast
import com.vidal.ttmldownloader.update.Updater
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela Settings, em Compose com os componentes do Material 3 Expressive (primeira tela do port):
 * pastas de música, fontes, formato, downloads, aparência, ajustes finos, atualizações e "About".
 *
 * O visual repete o da versão em Views (4.0), que já imitava o M3 Expressive, com os componentes
 * oficiais do M3 Expressive: grupos de [SegmentedListItem] (cantos de 24 dp nas pontas e 6 dp
 * entre as linhas, 3 dp de espaço), [ButtonGroup] com botões ligados, menu com
 * [SelectableDropdownMenuItem], botões que mudam de formato ao apertar; fundo, cartões e
 * preenchimentos com as mesmas cores ([LocalAppSurfaces]), margens e tamanhos de texto da 4.0.
 * As animações próprias (seta das pastas, cartão que cresce, número que "pula") usam as molas do
 * [MaterialTheme.motionScheme] expressivo.
 *
 * Funciona como a versão em Views: cada mudança (chaves, escolhas e pastas) é gravada na hora
 * ([commit]); com as pastas mudadas, [Job.needsRescan] é ligado e a tela inicial relê as pastas
 * quando volta. Theme, Dynamic colors e Pure black mudam as cores na hora, sem abrir a tela de novo.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class SettingsActivity : ComponentActivity() {

    /** Toques que começam na barra de navegação não chegam ao app ([NavDeadZone]). */
    private val deadZone = NavDeadZone(this)
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)

    // O que está na tela (gravado a cada mudança por [commit])
    private var lrcred by mutableStateOf(true)
    private var zarz by mutableStateOf(true)
    private var lrclib by mutableStateOf(true)
    private var apple by mutableStateOf(false)
    private var force by mutableStateOf(false)
    private var cleanDownload by mutableStateOf(false)
    /** Sync preference ("word", "line", "plain") e Lyrics type ("both", "ttml", "lrc"). */
    private var syncPref by mutableStateOf("word")
    private var lyricsType by mutableStateOf("both")
    /** Backup instead of replacing: só vale com "Download and replace" ligado. */
    private var backup by mutableStateOf(false)
    private var folders by mutableStateOf<List<MusicFolder>>(emptyList())
    private var foldersExpanded by mutableStateOf(false)
    private var autoUpdate by mutableStateOf(false)
    /** Alcance do slider de ajuste de tempo da prévia, em segundos (de 5 s a 4 min, de 5 em 5). */
    private var shiftRange by mutableStateOf(5)
    private var black by mutableStateOf(false)
    private var theme by mutableStateOf("system")
    /** Cores dinâmicas (do papel de parede); desligado, as cores do ícone do app. */
    private var dynamic by mutableStateOf(false)
    /** Agrupar por tags (artista e álbum do MediaStore) em vez das pastas. */
    private var byTags by mutableStateOf(false)
    private enum class SettingsPage { ROOT, APPEARANCE, LIBRARY, DOWNLOADS, ABOUT }

    /** Página atual dentro de Settings (raiz ou uma das sub-telas). */
    private var page by mutableStateOf(SettingsPage.ROOT)
    /** Rolar a página de Downloads até o fim uma vez ao abrir ([EXTRA_DOWNLOADS_END]). */
    private var scrollToEnd = false
    /** Rolar automaticamente o grupo expandido até o topo da lista. */
    private var autoScroll by mutableStateOf(true)
    private var nowPlaying by mutableStateOf(false)
    /** Aviso do acesso a notificações na tela. */
    private var askingNotificationAccess by mutableStateOf(false)
    /** Foi liberar o acesso a notificações para o Now playing: ao voltar, confere se deu certo. */
    private var npPending = false

    /** Seletor de pastas: as pastas escolhidas entram na lista. */
    private val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        if (Job.running) { toast("Wait until the download finishes to change the folders, or tap Stop."); return@registerForActivityResult }
        val added = r.data?.getStringArrayListExtra(FolderPickerActivity.EXTRA_ADDED).orEmpty().mapNotNull { MusicFolder.decode(it) }
        folders = MusicFolder.normalize(folders + added)
        commit()
    }

    /** Resposta ao pedido de acesso às músicas ("Use MediaStore"). Negado: a chave volta a desligar. */
    private val tagsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast("Organize with MediaStore needs access to your music files.")
        byTags = ok
        commit()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        npPending = savedInstanceState?.getBoolean("npPending", false) == true
        page = savedInstanceState?.getString("settingsPage")
            ?.let { name -> SettingsPage.entries.firstOrNull { it.name == name } }
            ?: if (intent.getBooleanExtra(EXTRA_DOWNLOADS_END, false)) SettingsPage.DOWNLOADS else SettingsPage.ROOT
        // Aberta pelo aviso "already has lyrics": abre em Downloads, já rolada até o fim
        scrollToEnd = savedInstanceState == null && intent.getBooleanExtra(EXTRA_DOWNLOADS_END, false)
        lrcred = prefs.getBoolean("lrcred", true)
        zarz = prefs.getBoolean("zarz", true)
        lrclib = prefs.getBoolean("lrclib", true)
        apple = prefs.getBoolean("apple", false)
        force = prefs.getBoolean("force", false)
        cleanDownload = prefs.getBoolean("smartReplace", false)
        syncPref = prefs.getString(Downloader.SYNC_PREF, "word") ?: "word"
        lyricsType = prefs.getString(Downloader.TYPE_PREF, "both") ?: "both"
        backup = prefs.getBoolean("backup", false)
        folders = MusicFolder.load(prefs)
        autoUpdate = prefs.getBoolean("autoUpdate", false)
        shiftRange = prefs.getInt("shiftRange", 5)
        val look = Appearance.load(this)
        prepareWindow(this, look)
        black = look.black
        theme = look.theme
        dynamic = look.dynamic
        byTags = prefs.getBoolean("byTags", false)
        autoScroll = prefs.getBoolean("autoScroll", true)
        nowPlaying = prefs.getBoolean(NowPlaying.PREF, false) && NowPlaying.isGranted(this)
        setContent {
            AppTheme(Appearance(theme, dynamic, black)) { Screen(); UpdateDialog() }
        }
    }

    // ---------------------------------------------------------------- salvar

    private fun foldersChanged() = folders.map { it.encode() }.toSet() != MusicFolder.load(prefs).map { it.encode() }.toSet()

    /**
     * Grava o que está na tela (a cada mudança). Pastas mudadas ligam [Job.needsRescan]; ligar o
     * Auto update já procura uma versão nova. As cores mudam sozinhas (o tema lê o mesmo estado).
     */
    private fun commit() {
        val newFolders = foldersChanged()
        if (newFolders && Job.running) {
            // Não deixa pastas alteradas travarem o salvamento das demais opções durante o download
            toast("Wait until the download finishes to change the folders, or tap Stop.")
            folders = MusicFolder.load(prefs)
        } else if (newFolders) {
            MusicFolder.save(prefs, folders)
            MusicFolder.releaseUnused(contentResolver, prefs)
            val kept = folders.map { it.docId }.toSet()
            Job.folderCounts.keys.retainAll(kept)
            Job.needsRescan = true
        }
        // Auto update acabou de ser ligado: procura uma versão nova agora (e avisa o resultado)
        val updateTurnedOn = autoUpdate && !prefs.getBoolean("autoUpdate", false)
        prefs.edit()
            .putBoolean("lrcred", lrcred)
            .putBoolean("zarz", zarz)
            .putBoolean("lrclib", lrclib)
            .putBoolean("apple", apple)
            .putBoolean("force", force)
            .putBoolean("smartReplace", cleanDownload)
            .putString(Downloader.SYNC_PREF, syncPref)
            .putString(Downloader.TYPE_PREF, lyricsType)
            .putBoolean("backup", backup)
            .putBoolean("autoUpdate", autoUpdate)
            .putInt("shiftRange", shiftRange)
            .putBoolean("black", black)
            .putString(Appearance.THEME, theme)
            .putBoolean("dynamic", dynamic)
            .putBoolean("byTags", byTags)
            .also { e -> if (byTags) e.putBoolean("groupAsked", true).remove("pendingGrouping") }
            .putBoolean("autoScroll", autoScroll)
            .putBoolean(NowPlaying.PREF, nowPlaying)
            .apply()
        if (updateTurnedOn) Updater.checkAndOffer(this, quiet = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("npPending", npPending)
        outState.putString("settingsPage", page.name)
    }

    private fun switchNowPlaying(on: Boolean) { nowPlaying = on; commit() }

    override fun onStart() {
        super.onStart()
        // Voltou da página do acesso a notificações: liga o Now playing se deu certo; senão, a chave volta
        if (npPending) {
            npPending = false
            val ok = NowPlaying.isGranted(this)
            if (!ok) toast("Now playing needs notification access.")
            switchNowPlaying(ok)
        }
        Updater.onScreenStart(this)
        // Voltou da tela de permissão de instalar apps (atualização baixada a partir daqui): instala
        Updater.pending?.let { f -> if (packageManager.canRequestPackageInstalls()) Updater.install(this, f) }
    }

    override fun onStop() {
        super.onStop()
        Updater.onScreenStop(this)
    }

    // ---------------------------------------------------------------- pastas

    /** Tira a pasta da lista. Bloqueado durante o download. */
    private fun removeFolder(f: MusicFolder) {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        folders = folders.filter { it.docId != f.docId }
        commit()
    }

    /** Abre o seletor de pastas com a lista atual. Bloqueado durante o download. */
    private fun pickFolders() {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        folderPicker.launch(
            Intent(this, FolderPickerActivity::class.java)
                .putStringArrayListExtra(FolderPickerActivity.EXTRA_DRAFT, ArrayList(folders.map { it.encode() })),
        )
    }

    // ---------------------------------------------------------------- tela

    // Textos (os tamanhos da versão em Views, nos estilos do M3)
    private val titleStyle: TextStyle @Composable get() = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, lineHeight = 21.sp)
    private val subtitleStyle: TextStyle @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp)

    /** Cores das linhas dos grupos: o cartão da 4.0, também com a linha desativada. */
    private val rowColors: ListItemColors
        @Composable get() = groupItemColors(LocalAppSurfaces.current.card)

    /** Botões tonais redondos que mudam de formato ao apertar (M3 Expressive). */
    private val pillShapes @Composable get() = ButtonDefaults.shapes(shape = CircleShape)

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen() {
        val surfaces = LocalAppSurfaces.current
        BackHandler(enabled = page != SettingsPage.ROOT) { page = SettingsPage.ROOT }
        val pageTitle = when (page) {
            SettingsPage.ROOT -> "Settings"
            SettingsPage.APPEARANCE -> "Appearance and behavior"
            SettingsPage.LIBRARY -> "Library"
            SettingsPage.DOWNLOADS -> "Downloads"
            SettingsPage.ABOUT -> "About"
        }
        Scaffold(
            containerColor = surfaces.screen,
            topBar = {
                // Voltar num círculo tonal e o título grande na tipografia "emphasized"; a barra não encolhe
                TopAppBar(
                    title = {
                        Text(
                            pageTitle,
                            style = MaterialTheme.typography.headlineLargeEmphasized.copy(fontFamily = LocalAppFonts.current.display, fontSize = 30.sp, letterSpacing = (-0.01).em),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = { if (page == SettingsPage.ROOT) finish() else page = SettingsPage.ROOT },
                            shapes = IconButtonDefaults.shapes(shape = CircleShape),
                            modifier = Modifier.padding(start = 8.dp, end = 4.dp).size(48.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = surfaces.screen, scrolledContainerColor = surfaces.screen),
                )
            },
        ) { bars ->
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    val back = targetState == SettingsPage.ROOT
                    val slideSpec = spring<androidx.compose.ui.unit.IntOffset>(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
                    val enter = slideInHorizontally(slideSpec) { w -> if (back) -w / 4 else w / 3 } + fadeIn(tween(180))
                    val exit = slideOutHorizontally(slideSpec) { w -> if (back) w / 3 else -w / 4 } + fadeOut(tween(130))
                    enter togetherWith exit
                },
                label = "settings page",
                modifier = Modifier.fillMaxSize().padding(top = bars.calculateTopPadding()),
            ) { current ->
                val scroll = rememberScrollState()
                if (current == SettingsPage.DOWNLOADS && scrollToEnd) {
                    LaunchedEffect(scroll.maxValue) {
                        if (scroll.maxValue > 0) { scroll.scrollTo(scroll.maxValue); scrollToEnd = false }
                    }
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(start = 16.dp, end = 16.dp, bottom = bars.calculateBottomPadding() + 24.dp),
                ) {
                    when (current) {
                        SettingsPage.ROOT -> RootPage()
                        SettingsPage.APPEARANCE -> AppearancePage()
                        SettingsPage.LIBRARY -> LibraryPage()
                        SettingsPage.DOWNLOADS -> DownloadsPage()
                        SettingsPage.ABOUT -> AboutPage()
                    }
                }
            }
        }
        if (askingNotificationAccess) NotificationAccessDialog()
    }

    @Composable
    private fun RootPage() {
        val version = remember { appVersionName() }
        val librarySummary = if (folders.isEmpty()) {
            "Music folders, MediaStore"
        } else {
            "${nf.plural(folders.size, "folder", "folders")}  ·  ${if (byTags) "MediaStore" else "By folders"}"
        }
        val aboutSummary = if (BuildConfig.UPDATES) "Version $version  ·  Updates" else "Version $version"
        Spacer(Modifier.height(8.dp))
        Group {
            item { CategoryRow("Appearance and behavior", "Theme, colors, now playing, timing", R.drawable.ic_palette, it) { page = SettingsPage.APPEARANCE } }
            item { CategoryRow("Library", librarySummary, R.drawable.ic_folder, it) { page = SettingsPage.LIBRARY } }
            item { CategoryRow("Downloads", "Sources, format, replacing", R.drawable.ic_download, it) { page = SettingsPage.DOWNLOADS } }
            item { CategoryRow("About", aboutSummary, R.drawable.ic_info, it) { page = SettingsPage.ABOUT } }
        }
    }

    @Composable
    private fun AppearancePage() {
        Header("Appearance")
        Group {
            val themeValues = listOf("system", "light", "dark")
            item {
                ChoiceRow("Theme", null, listOf("Follow system", "Light", "Dark"), themeValues.indexOf(theme).coerceAtLeast(0), it) { i ->
                    theme = themeValues[i]; commit()
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                item { SwitchRow("Dynamic colors", dynamic, it, AnnotatedString("Use colors from your wallpaper.")) { v -> dynamic = v; commit() } }
            }
            item { SwitchRow("Pure black", black, it, AnnotatedString("Black background in dark mode, for AMOLED screens.")) { v -> black = v; commit() } }
        }

        Header("Behavior")
        Group {
            item {
                SwitchRow("Now playing", nowPlaying, it, AnnotatedString("Show the song playing in other apps at the top of the list. Needs notification access.")) { on ->
                    if (on && !NowPlaying.isGranted(this@SettingsActivity)) askingNotificationAccess = true
                    else switchNowPlaying(on)
                }
            }
            item {
                SwitchRow("Auto scroll", autoScroll, it, AnnotatedString("Scroll the expanded artist or album to the top of the list.")) { v ->
                    autoScroll = v; commit()
                }
            }
            item { TimingRangeRow(it) }
        }
    }

    @Composable
    private fun LibraryPage() {
        Header("Music folders")
        FoldersCard()
    }

    @Composable
    private fun DownloadsPage() {
        Header("Sources")
        Group {
            item { SwitchRow("lrc.red", lrcred, it) { v -> lrcred = v; commit() } }
            item { SwitchRow("Apple Music (Zarz)", zarz, it) { v -> zarz = v; commit() } }
            item { SwitchRow("LRCLIB", lrclib, it) { v -> lrclib = v; commit() } }
        }

        Header("Format")
        Group {
            val syncValues = listOf("word", "line", "plain")
            item {
                ChoiceRow("Sync preference", null, listOf("Word sync", "Line sync", "Plain lyrics"), syncValues.indexOf(syncPref).coerceAtLeast(0), it) { i ->
                    syncPref = syncValues[i]; commit()
                }
            }
            val typeValues = listOf("both", "ttml", "lrc")
            item {
                ChoiceRow("Lyrics type", "In both, TTML is preferred.", listOf("Both", "TTML", "LRC"), typeValues.indexOf(lyricsType).coerceAtLeast(0), it) { i ->
                    lyricsType = typeValues[i]; commit()
                }
            }
            item {
                SwitchRow(
                    "TTML lyrics in Apple Music format",
                    apple,
                    it,
                    buildAnnotatedString {
                        append("Some music players don't support standard TTML, like ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Symfonium") }
                        append(". Turn this on if your synced lyrics show up at the wrong time.")
                    },
                ) { v -> apple = v; commit() }
            }
        }

        Header("Downloads")
        Group {
            item { SwitchRow("Download and replace", force, it, AnnotatedString("Replaces existing lyrics instead of skipping them. Fills in missing details (voices, uncensored words) and converts them according to the format setting.")) { v -> force = v; commit() } }
            item {
                SwitchRow(
                    "Clean download", cleanDownload, it,
                    AnnotatedString("Adds a button next to Download. Downloads fresh lyrics straight from the source, only converting them according to the format setting."),
                ) { v -> cleanDownload = v; commit() }
            }
            item {
                SwitchRow(
                    "Backup instead of replacing", backup, it,
                    AnnotatedString("Move the lyrics being replaced to an old_lyrics folder instead of deleting them."),
                ) { v -> backup = v; commit() }
            }
        }
    }

    @Composable
    private fun AboutPage() {
        if (BuildConfig.UPDATES) {
            val linkColor = MaterialTheme.colorScheme.primary
            val releasesLink = remember(linkColor) {
                buildAnnotatedString {
                    withLink(
                        LinkAnnotation.Url(
                            "https://github.com/vidalwannabe/TTML-Studio/releases",
                            TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.Bold)),
                        ),
                    ) { append("GitHub release page") }
                }
            }
            Header("Updates")
            Group {
                item { SwitchRow("Auto update", autoUpdate, it, releasesLink) { v -> autoUpdate = v; commit() } }
            }
            Header("About")
        } else {
            Spacer(Modifier.height(8.dp))
        }
        AboutCard()
    }

    @Composable
    private fun CategoryRow(title: String, subtitle: String, iconRes: Int, shapes: ListItemShapes, onClick: () -> Unit) {
        val colors = MaterialTheme.colorScheme
        SegmentedListItem(
            onClick = onClick,
            shapes = shapes,
            colors = rowColors,
            contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = {
                Box(
                    Modifier.size(40.dp).background(colors.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(iconRes), contentDescription = null, tint = colors.onSecondaryContainer, modifier = Modifier.size(20.dp))
                }
            },
            supportingContent = { Text(subtitle, style = subtitleStyle, color = colors.onSurfaceVariant) },
            trailingContent = {
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
            },
        ) { Text(title, style = titleStyle, color = colors.onSurface) }
    }

    /** Título de seção (como "Sources" e "Tweaks"). */
    @Composable
    private fun Header(text: String, bottom: Int = 8) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmallEmphasized.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.01.em),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 6.dp, top = 14.dp, end = 6.dp, bottom = bottom.dp),
        )
    }

    /** Linhas de um [Group]; cada uma recebe os formatos que lhe cabem no grupo. */
    private class GroupScope {
        val rows = mutableListOf<@Composable (ListItemShapes) -> Unit>()
        fun item(content: @Composable (ListItemShapes) -> Unit) { rows += content }
    }

    /**
     * Grupo de linhas ([SegmentedListItem]): cada linha num cartão próprio, 3 dp entre elas, cantos
     * de 24 dp nas pontas do grupo e 6 dp entre as linhas (os da 4.0). Uma linha só tem os quatro
     * cantos de 24 dp.
     */
    @Composable
    private fun Group(build: GroupScope.() -> Unit) {
        val rows = GroupScope().apply(build).rows
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            rows.forEachIndexed { i, row -> row(groupItemShapes(i, rows.size, 24.dp, 6.dp)) }
        }
    }

    /** Linha com título, explicação e chave: a linha inteira liga e desliga. */
    @Composable
    private fun SwitchRow(
        title: String, checked: Boolean, shapes: ListItemShapes, subtitle: AnnotatedString? = null, enabled: Boolean = true,
        colors: ListItemColors = rowColors,
        padding: PaddingValues = PaddingValues(start = 20.dp, top = if (subtitle == null) 16.dp else 14.dp, end = 16.dp, bottom = if (subtitle == null) 16.dp else 14.dp),
        onChange: (Boolean) -> Unit,
    ) {
        SegmentedListItem(
            checked = checked,
            onCheckedChange = onChange,
            shapes = shapes,
            enabled = enabled,
            colors = colors,
            contentPadding = padding,
            verticalAlignment = Alignment.CenterVertically,
            supportingContent = subtitle?.let { { Text(it, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
            trailingContent = {
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    thumbContent = if (checked) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                    } else null,
                )
            },
        ) { Text(title, style = titleStyle, color = MaterialTheme.colorScheme.onSurface) }
    }

    /**
     * Linha de escolha: título, explicação e um botão tonal com a opção atual e a seta. Tocar na
     * linha ou no botão abre o menu, com a escolhida em destaque e o visto
     * ([SelectableDropdownMenuItem]).
     */
    @Composable
    private fun ChoiceRow(title: String, subtitle: String?, options: List<String>, selected: Int, shapes: ListItemShapes, onPick: (Int) -> Unit) {
        var open by remember { mutableStateOf(false) }
        val surfaces = LocalAppSurfaces.current
        SegmentedListItem(
            onClick = { open = true },
            shapes = shapes,
            colors = rowColors,
            contentPadding = PaddingValues(start = 20.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            supportingContent = subtitle?.let { { Text(it, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
            trailingContent = {
                Box {
                    FilledTonalButton(
                        onClick = { open = true },
                        shapes = pillShapes,
                        contentPadding = PaddingValues(start = 14.dp, end = 8.dp),
                        modifier = Modifier.heightIn(min = 40.dp).semantics { contentDescription = "$title: ${options[selected]}" },
                    ) {
                        Text(options[selected], style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        Icon(painterResource(R.drawable.ic_arrow_down), contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(
                        expanded = open,
                        onDismissRequest = { open = false },
                        shape = RoundedCornerShape(20.dp),
                        containerColor = surfaces.inset,
                    ) {
                        val itemShape = RoundedCornerShape(14.dp)
                        options.forEachIndexed { i, label ->
                            SelectableDropdownMenuItem(
                                selected = i == selected,
                                onClick = { open = false; if (i != selected) onPick(i) },
                                text = { Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp)) },
                                shapes = MenuDefaults.itemShapes(shape = itemShape, selectedShape = itemShape),
                                // O visto só na escolhida; nas outras, o mesmo espaço vazio (textos alinhados)
                                leadingIcon = { Spacer(Modifier.size(20.dp)) },
                                selectedLeadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(20.dp)) },
                                colors = MenuDefaults.selectableItemColors(
                                    containerColor = Color.Transparent,
                                    selectedContainerColor = surfaces.selection,
                                    selectedTextColor = surfaces.onSelection,
                                    selectedLeadingIconColor = surfaces.onSelection,
                                ),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            },
        ) { Text(title, style = titleStyle, color = MaterialTheme.colorScheme.onSurface) }
    }

    /**
     * Alcance do slider de ajuste de tempo da prévia: −, o número e + num [ButtonGroup] de botões
     * ligados (formatos do M3 Expressive: pontas redondas, cantos pequenos entre os botões; o botão
     * apertado cresce e muda de formato), de 5 em 5 segundos. O número "pula" quando muda.
     */
    @Composable
    private fun TimingRangeRow(shapes: ListItemShapes) {
        val surfaces = LocalAppSurfaces.current
        val pulse = remember { Animatable(1f) }
        var shown by remember { mutableStateOf(shiftRange) }
        val bounce = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        LaunchedEffect(shiftRange) {
            if (shiftRange == shown) return@LaunchedEffect
            shown = shiftRange
            pulse.snapTo(0.88f)
            pulse.animateTo(1f, bounce)
        }
        fun step(by: Int) { shiftRange = (shiftRange + by).coerceIn(5, 240); commit() }
        val leading = ButtonGroupDefaults.connectedLeadingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
        val trailing = ButtonGroupDefaults.connectedTrailingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
        val middle = ButtonGroupDefaults.connectedMiddleButtonShapes().shape
        val less = remember { MutableInteractionSource() }
        val more = remember { MutableInteractionSource() }
        SegmentedListItem(
            shapes = shapes,
            colors = rowColors,
            contentPadding = PaddingValues(start = 20.dp, top = 14.dp, end = 12.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            supportingContent = { Text("How far the timing slider in the lyrics preview goes.", style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingContent = {
                ButtonGroup(
                    overflowIndicator = { menu -> ButtonGroupDefaults.OverflowIndicator(menu) },
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    customItem(
                        buttonGroupContent = {
                            FilledTonalIconButton(onClick = { step(-5) }, shapes = leading, interactionSource = less, modifier = Modifier.animateWidth(less).height(44.dp).widthIn(min = 44.dp)) {
                                Icon(painterResource(R.drawable.ic_remove), contentDescription = "Smaller range, 5 seconds less")
                            }
                        },
                        menuContent = {},
                    )
                    customItem(
                        buttonGroupContent = {
                            Surface(
                                shape = middle,
                                color = surfaces.inset,
                                modifier = Modifier.height(44.dp).widthIn(min = 64.dp).semantics { contentDescription = "Timing range, $shiftRange seconds" },
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                    Text(
                                        "$shiftRange s",
                                        style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFamily = LocalAppFonts.current.numbers, fontSize = 18.sp, fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.scale(pulse.value),
                                    )
                                }
                            }
                        },
                        menuContent = {},
                    )
                    customItem(
                        buttonGroupContent = {
                            FilledTonalIconButton(onClick = { step(5) }, shapes = trailing, interactionSource = more, modifier = Modifier.animateWidth(more).height(44.dp).widthIn(min = 44.dp)) {
                                Icon(painterResource(R.drawable.ic_add), contentDescription = "Larger range, 5 seconds more")
                            }
                        },
                        menuContent = {},
                    )
                }
            },
        ) { Text("Timing range", style = titleStyle, color = MaterialTheme.colorScheme.onSurface) }
    }

    /**
     * Cartão das pastas: uma linha por pasta (com o número de músicas, contado na última procura
     * da tela inicial, e um botão para tirar), o botão Add folders e "Group using tags". Com mais
     * de 2 pastas, mostra um resumo que abre e fecha.
     */
    @Composable
    private fun FoldersCard() {
        val counts = Job.folderCounts
        val surfaces = LocalAppSurfaces.current
        val motion = MaterialTheme.motionScheme
        val insetColors = groupItemColors(surfaces.inset)
        Group {
            item { shapes ->
                Card(
                    shape = shapes.shape,
                    colors = CardDefaults.cardColors(containerColor = surfaces.card),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 18.dp)) {
                        if (folders.isEmpty()) {
                            Text(
                                "Choose where your music is. The app looks for .flac, .mp3, .m4a, .opus and .ogg files there and in every folder inside.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 14.dp),
                            )
                        }
                        val collapsible = folders.size > 2
                        if (collapsible) {
                            val total = folders.sumOf { counts[it.docId] ?: 0 }
                            val angle by animateFloatAsState(if (foldersExpanded) 270f else 90f, motion.defaultSpatialSpec(), label = "chevron")
                            SegmentedListItem(
                                onClick = { foldersExpanded = !foldersExpanded },
                                shapes = groupItemShapes(0, 1, 18.dp, 18.dp),
                                colors = insetColors,
                                contentPadding = PaddingValues(start = 14.dp, top = 12.dp, end = 10.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                trailingContent = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (foldersExpanded) "Hide" else "Show", style = titleStyle.copy(fontSize = 14.sp), color = MaterialTheme.colorScheme.primary)
                                        Icon(
                                            painterResource(R.drawable.ic_chevron_right), contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp).rotate(angle),
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .padding(bottom = 8.dp)
                                    .semantics { contentDescription = "Music folders, " + if (foldersExpanded) "expanded" else "collapsed" },
                            ) {
                                Text(
                                    nf.plural(folders.size, "folder", "folders") + if (total > 0) "  ·  " + nf.plural(total, "song", "songs") else "",
                                    style = titleStyle.copy(fontSize = 14.5.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        // As pastas formam um grupo (cantos de 18 dp nas pontas, 4 dp entre as linhas)
                        AnimatedVisibility(
                            visible = !collapsible || foldersExpanded,
                            enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Top) + fadeIn(tween(160)),
                            exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                folders.forEachIndexed { i, f ->
                                    key(f.docId) { FolderRow(f, counts[f.docId], groupItemShapes(i, folders.size, 18.dp, 4.dp), insetColors) }
                                }
                            }
                        }
                        FilledTonalButton(
                            onClick = { pickFolders() },
                            shapes = pillShapes,
                            contentPadding = PaddingValues(horizontal = 22.dp),
                            modifier = Modifier.padding(top = 10.dp).heightIn(min = 48.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Add folders", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
                        }
                    }
                }
            }
            // Agrupar pelas tags de artista e álbum (MediaStore); pede a permissão de músicas ao ligar.
            // Cartão próprio no mesmo grupo das pastas (como lrc.red e LRCLIB em Sources)
            item { shapes ->
                SwitchRow(
                    "Organize with MediaStore",
                    byTags,
                    shapes,
                    AnnotatedString("Group the list by artist and album tags. Off: one group per folder."),
                ) { on ->
                    if (on && !TagIndex.granted(this@SettingsActivity)) tagsPermission.launch(TagIndex.permission())
                    else { byTags = on; commit() }
                }
            }
        }
    }

    @Composable
    private fun FolderRow(f: MusicFolder, songs: Int?, shapes: ListItemShapes, colors: ListItemColors) {
        SegmentedListItem(
            shapes = shapes,
            colors = colors,
            contentPadding = PaddingValues(start = 14.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) },
            supportingContent = {
                Text(
                    f.path + if (songs == null) "" else "  ·  " + nf.plural(songs, "song", "songs"),
                    style = subtitleStyle.copy(fontSize = 12.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            },
            trailingContent = {
                IconButton(onClick = { removeFolder(f) }, shapes = IconButtonDefaults.shapes()) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove folder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        ) {
            Text(f.name, style = titleStyle.copy(fontSize = 15.sp), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    // ---------------------------------------------------------------- About e avisos

    @Composable
    private fun AboutCard() {
        val version = remember { appVersionName() }
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = LocalAppSurfaces.current.card),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        ) {
            Row(Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("${getString(R.string.app_name)} $version", style = titleStyle, color = MaterialTheme.colorScheme.onSurface)
                    Text(credits(MaterialTheme.colorScheme.primary), style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    /** "Lyrics from lrc.red, zarz and LRCLIB", "Designed by vidalwannabe" e "Made with Opus 5.5 and Neon 4", com os nomes tocáveis. */
    private fun credits(color: Color): AnnotatedString = buildAnnotatedString {
        val style = TextLinkStyles(SpanStyle(color = color, fontWeight = FontWeight.Bold))
        fun link(label: String, url: String) = withLink(LinkAnnotation.Url(url, style)) { append(label) }
        append("Lyrics from ")
        link("lrc.red", "https://lrc.red")
        append(", ")
        link("zarz", "https://api.zarz.moe/apple-music/docs")
        append(" and ")
        link("LRCLIB", "https://lrclib.net")
        append("\nDesigned by ")
        link("vidalwannabe", "https://github.com/vidalwannabe")
        append("\nMade with Opus 5.5 and Neon 4")
    }

    /**
     * Explica o acesso a notificações e abre a página do Android. Num APK instalado fora da Play
     * Store, o Android 13+ marca a opção como restrita: o botão App info leva para onde liberar.
     */
    @Composable
    private fun NotificationAccessDialog() {
        fun close() { askingNotificationAccess = false }
        AlertDialog(
            onDismissRequest = { close(); switchNowPlaying(false) },
            title = { Text("Allow notification access") },
            text = {
                Text("Android only shares what other apps are playing with apps that have notification access. TTML Studio doesn't read your notifications.")
            },
            confirmButton = {
                TextButton(onClick = { close(); npPending = true; NowPlaying.openSettings(this) }, shapes = ButtonDefaults.shapes()) { Text("Open settings") }
            },
            dismissButton = {
                TextButton(onClick = { close(); switchNowPlaying(false) }, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
            },
        )
    }

    companion object {
        /** Abre direto em Settings › Downloads, rolada até o fim ("Download and replace" à vista). */
        const val EXTRA_DOWNLOADS_END = "downloadsEnd"
    }
}
