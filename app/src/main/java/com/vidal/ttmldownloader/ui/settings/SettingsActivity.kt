package com.vidal.ttmldownloader.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.BuildConfig
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.preferences.*
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.UpdateDialog
import com.vidal.ttmldownloader.ui.picker.FolderPickerActivity
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.appVersionName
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
    internal val nf: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)

    // O que está na tela (gravado a cada mudança por [commit])
    internal var downloads by mutableStateOf(DownloadPreferences())
    internal var folders by mutableStateOf<List<MusicFolder>>(emptyList())
    internal var foldersExpanded by mutableStateOf(false)
    internal var autoUpdate by mutableStateOf(false)
    /** Alcance do slider de ajuste de tempo da prévia, em segundos (de 5 s a 4 min, de 5 em 5). */
    internal var shiftRange by mutableStateOf(5)
    internal var black by mutableStateOf(false)
    internal var theme by mutableStateOf("system")
    /** Cores dinâmicas (do papel de parede); desligado, as cores do ícone do app. */
    internal var dynamic by mutableStateOf(false)
    /** Agrupar por tags (artista e álbum do MediaStore) em vez das pastas. */
    internal var byTags by mutableStateOf(false)
    private enum class SettingsPage { ROOT, APPEARANCE, LIBRARY, DOWNLOADS, ABOUT }

    /** Página atual dentro de Settings (raiz ou uma das sub-telas). */
    private var page by mutableStateOf(SettingsPage.ROOT)
    /** Rolar a página de Downloads até o fim uma vez ao abrir ([EXTRA_DOWNLOADS_END]). */
    private var scrollToEnd = false
    /** Rolar automaticamente o grupo expandido até o topo da lista. */
    internal var autoScroll by mutableStateOf(true)
    internal var nowPlaying by mutableStateOf(false)
    /** Aviso do acesso a notificações na tela. */
    internal var askingNotificationAccess by mutableStateOf(false)
    /** Foi liberar o acesso a notificações para o Now playing: ao voltar, confere se deu certo. */
    internal var npPending = false

    /** Seletor de pastas: as pastas escolhidas entram na lista. */
    private val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        if (Job.running) { toast("Wait until the download finishes to change the folders, or tap Stop."); return@registerForActivityResult }
        val added = r.data?.getStringArrayListExtra(FolderPickerActivity.EXTRA_ADDED).orEmpty().mapNotNull { MusicFolder.decode(it) }
        folders = MusicFolder.normalize(folders + added)
        commit()
    }

    /** Resposta ao pedido de acesso às músicas ("Use MediaStore"). Negado: a chave volta a desligar. */
    internal val tagsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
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
        downloads = prefs.downloadPreferences()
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
    internal fun commit() {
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
            .putDownloads(downloads)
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

    internal fun switchNowPlaying(on: Boolean) { nowPlaying = on; commit() }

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
    internal fun removeFolder(f: MusicFolder) {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        folders = folders.filter { it.docId != f.docId }
        commit()
    }

    /** Abre o seletor de pastas com a lista atual. Bloqueado durante o download. */
    internal fun pickFolders() {
        if (Job.running) { toast("Wait until the download finishes, or tap Stop."); return }
        folderPicker.launch(
            Intent(this, FolderPickerActivity::class.java)
                .putStringArrayListExtra(FolderPickerActivity.EXTRA_DRAFT, ArrayList(folders.map { it.encode() })),
        )
    }

    // ---------------------------------------------------------------- tela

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
                        val style = MaterialTheme.typography.headlineLargeEmphasized.copy(
                            fontFamily = LocalAppFonts.current.display, letterSpacing = (-0.01).em,
                            lineHeight = 1.12.em, color = MaterialTheme.colorScheme.onSurface,
                        )
                        val measurer = rememberTextMeasurer()
                        BoxWithConstraints(Modifier.fillMaxWidth().padding(end = 8.dp)) {
                            val minimum = 18.sp
                            val wrap = measurer.measure(pageTitle, style.copy(fontSize = minimum), softWrap = false).size.width > constraints.maxWidth
                            BasicText(pageTitle, style = style, maxLines = if (wrap) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                autoSize = TextAutoSize.StepBased(minFontSize = minimum, maxFontSize = if (wrap) 18.5.sp else 30.sp, stepSize = 0.5.sp))
                        }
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
            item { CategoryRow("Downloads", "Sources, file format, translation, romanization, replacing, smart merge", R.drawable.ic_download, it) { page = SettingsPage.DOWNLOADS } }
            item { CategoryRow("About", aboutSummary, R.drawable.ic_info, it) { page = SettingsPage.ABOUT } }
        }
    }

    companion object {
        /** Abre direto em Settings › Downloads, rolada até o fim ("Download and replace" à vista). */
        const val EXTRA_DOWNLOADS_END = "downloadsEnd"
    }
}
