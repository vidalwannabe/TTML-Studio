package com.vidal.ttmldownloader.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.vidal.ttmldownloader.BuildConfig
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Downloader
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.scan.TagIndex
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.Palette
import com.vidal.ttmldownloader.ui.Ui
import com.vidal.ttmldownloader.ui.picker.FolderPickerActivity
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.update.Updater
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela Settings, em Compose com os componentes do Material 3 Expressive como vêm (primeira tela
 * do port): pastas de música, fontes, formato, downloads, aparência, ajustes finos, atualizações e
 * "About".
 *
 * Funciona como a versão em Views: cada mudança (chaves, escolhas e pastas) é gravada na hora
 * ([commit]); com as pastas mudadas, [Job.needsRescan] é ligado e a tela inicial relê as pastas
 * quando volta. Theme, Dynamic colors e Pure black mudam as cores na hora, sem abrir a tela de novo.
 */
class SettingsActivity : ComponentActivity() {

    /** Toques que começam na barra de navegação não chegam ao app ([NavDeadZone]). */
    private val deadZone = NavDeadZone(this)
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)
    /** Peças em Views que o [Updater] ainda usa para o aviso de atualização. */
    private val ui by lazy { Ui(this, Palette(this)) }

    // O que está na tela (gravado a cada mudança por [commit])
    private var lrcred by mutableStateOf(true)
    private var lrclib by mutableStateOf(true)
    private var apple by mutableStateOf(false)
    private var force by mutableStateOf(false)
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
    /** Animação das letras sincronizadas na tela de letra. */
    private var animateLyrics by mutableStateOf(false)
    private var nowPlaying by mutableStateOf(false)
    /** Aviso do acesso a notificações na tela. */
    private var askingNotificationAccess by mutableStateOf(false)
    /** Foi liberar o acesso a notificações para o Now playing: ao voltar, confere se deu certo. */
    private var npPending = false

    /** Seletor de pastas: as pastas escolhidas entram na lista. */
    private val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        val added = r.data?.getStringArrayListExtra(FolderPickerActivity.EXTRA_ADDED).orEmpty().mapNotNull { MusicFolder.decode(it) }
        folders = MusicFolder.normalize(folders + added)
        commit()
    }

    /** Resposta ao pedido de acesso às músicas ("Group using tags"). Negado: a chave volta a desligar. */
    private val tagsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast("Group using tags needs access to your music files.")
        byTags = ok
        commit()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lrcred = prefs.getBoolean("lrcred", true)
        lrclib = prefs.getBoolean("lrclib", true)
        apple = prefs.getBoolean("apple", false)
        force = prefs.getBoolean("force", false)
        syncPref = prefs.getString(Downloader.SYNC_PREF, "word") ?: "word"
        lyricsType = prefs.getString(Downloader.TYPE_PREF, "both") ?: "both"
        backup = prefs.getBoolean("backup", false)
        folders = MusicFolder.load(prefs)
        autoUpdate = prefs.getBoolean("autoUpdate", false)
        shiftRange = prefs.getInt("shiftRange", 5)
        val look = Appearance.load(this)
        black = look.black
        theme = look.theme
        dynamic = look.dynamic
        byTags = prefs.getBoolean("byTags", false)
        animateLyrics = prefs.getBoolean("animateLyrics", false)
        nowPlaying = prefs.getBoolean(NowPlaying.PREF, false) && NowPlaying.isGranted(this)
        setContent {
            AppTheme(Appearance(theme, dynamic, black)) { Screen() }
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
            .putString(Downloader.SYNC_PREF, syncPref)
            .putString(Downloader.TYPE_PREF, lyricsType)
            .putBoolean("backup", backup)
            .putBoolean("autoUpdate", autoUpdate)
            .putInt("shiftRange", shiftRange)
            .putBoolean("black", black)
            .putString(Palette.THEME, theme)
            .putBoolean("dynamic", dynamic)
            .putBoolean("byTags", byTags)
            .putBoolean("animateLyrics", animateLyrics)
            .putBoolean(NowPlaying.PREF, nowPlaying)
            .apply()
        if (updateTurnedOn) Updater.checkAndOffer(this, ui, quiet = false)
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
        Updater.onScreenStart(this, ui)
        // Voltou da tela de permissão de instalar apps (atualização baixada a partir daqui): instala
        Updater.pending?.let { f -> if (packageManager.canRequestPackageInstalls()) Updater.install(this, f) }
    }

    override fun onStop() {
        super.onStop()
        Updater.onScreenStop(this)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun plural(n: Int, one: String, many: String) = nf.format(n) + " " + if (n == 1) one else many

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

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen() {
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                LargeTopAppBar(
                    title = { Text("Settings") },
                    navigationIcon = {
                        IconButton(onClick = { finish() }) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back") }
                    },
                    scrollBehavior = scroll,
                )
            },
        ) { bars ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = bars.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = bars.calculateBottomPadding() + 24.dp),
            ) {
                Header("Music folders")
                FoldersCard()

                // Fontes das letras: lrc.red, LRCLIB e como o app escolhe entre elas (Decision.kt)
                Header("Sources")
                Text(
                    "The app doesn't favor a source: the best sync wins (word synced > line synced > plain lyrics). On a tie, lrc.red is used.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
                Group {
                    SwitchItem("lrc.red", lrcred) { lrcred = it; commit() }
                    SwitchItem("LRCLIB", lrclib) { lrclib = it; commit() }
                }

                Header("Format")
                Group {
                    SwitchItem(
                        "TTML lyrics in Apple Music format",
                        apple,
                        // "Symfonium" em negrito
                        buildAnnotatedString {
                            append("Some music players don't support standard TTML, like ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Symfonium") }
                            append(". Turn this on if your synced lyrics show up at the wrong time.")
                        },
                    ) { apple = it; commit() }
                }

                // O que fazer com as letras que já existem, e a sincronia e o formato das baixadas
                Header("Downloads")
                Group {
                    val syncValues = listOf("word", "line", "plain")
                    ChoiceItem("Sync preference", null, listOf("Word synced", "Line synced", "Plain lyrics"), syncValues.indexOf(syncPref).coerceAtLeast(0)) {
                        syncPref = syncValues[it]; commit()
                    }
                    val typeValues = listOf("both", "ttml", "lrc")
                    ChoiceItem("Lyrics type", "In both, TTML is preferred.", listOf("Both", "TTML", "LRC"), typeValues.indexOf(lyricsType).coerceAtLeast(0)) {
                        lyricsType = typeValues[it]; commit()
                    }
                    SwitchItem("Download and replace", force, AnnotatedString("Replace existing lyrics instead of skipping them.")) { force = it; commit() }
                    // Backup só pode ser ligado com "Download and replace" ligado (sem ele, nada é substituído)
                    SwitchItem(
                        "Backup instead of replacing",
                        backup,
                        AnnotatedString("Move the lyrics being replaced to an old_lyrics folder instead of deleting them."),
                        enabled = force,
                    ) { backup = it; commit() }
                }

                // Aparência: tema (claro, escuro ou o do sistema), Dynamic colors e Pure black
                Header("Appearance")
                Group {
                    val themeValues = listOf("system", "light", "dark")
                    ChoiceItem("Theme", null, listOf("Follow system", "Light", "Dark"), themeValues.indexOf(theme).coerceAtLeast(0)) {
                        theme = themeValues[it]; commit()
                    }
                    // Cores do papel de parede (Android 12+) ou as do ícone do app
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        SwitchItem("Dynamic colors", dynamic, AnnotatedString("Use colors from your wallpaper.")) { dynamic = it; commit() }
                    }
                    SwitchItem("Pure black", black, AnnotatedString("Black background in dark mode, for AMOLED screens.")) { black = it; commit() }
                }

                Header("Tweaks")
                Group {
                    TimingRangeItem()
                    // Now playing: o que outro app está tocando, no topo da lista e na tela de letra (pede o acesso a notificações)
                    SwitchItem("Now playing", nowPlaying, AnnotatedString("Show the song playing in other apps at the top of the list. Needs notification access.")) { on ->
                        if (on && !NowPlaying.isGranted(this@SettingsActivity)) askingNotificationAccess = true
                        else switchNowPlaying(on)
                    }
                    SwitchItem("Animate lyrics", animateLyrics, AnnotatedString("On the lyrics screen, zoom into the line being sung and fill word synced lyrics.")) { animateLyrics = it; commit() }
                }

                // Atualização automática pelos releases do GitHub (fora da build da branch compose)
                if (BuildConfig.UPDATES) {
                    Header("Updates")
                    Group {
                        SwitchItem("Auto update", autoUpdate, AnnotatedString("Check for a new version when the app opens.")) { autoUpdate = it; commit() }
                    }
                }

                Header("About")
                AboutCard()
            }
        }
        if (askingNotificationAccess) NotificationAccessDialog()
    }

    @Composable
    private fun Header(text: String) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp),
        )
    }

    /** Cartão de um grupo de opções. */
    @Composable
    private fun Group(content: @Composable ColumnScope.() -> Unit) {
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(vertical = 4.dp), content = content) }
    }

    /** As linhas ficam sobre a cor do cartão. */
    private val itemColors: ListItemColors
        @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

    /** Linha com chave: a linha inteira liga e desliga. */
    @Composable
    private fun SwitchItem(title: String, checked: Boolean, subtitle: AnnotatedString? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = subtitle?.let { { Text(it) } },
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
            colors = itemColors,
            modifier = Modifier
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
                .alpha(if (enabled) 1f else 0.38f),
        )
    }

    /** Linha de escolha: mostra a opção atual e abre um menu com as outras. */
    @Composable
    private fun ChoiceItem(title: String, subtitle: String?, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        var open by remember { mutableStateOf(false) }
        Box {
            ListItem(
                headlineContent = { Text(title) },
                supportingContent = subtitle?.let { { Text(it) } },
                trailingContent = { Text(options[selected], style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) },
                colors = itemColors,
                modifier = Modifier.clickable { open = true },
            )
            // O menu abre do lado direito, embaixo da opção atual
            Box(Modifier.fillMaxWidth().wrapContentSize(Alignment.TopEnd)) {
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    options.forEachIndexed { i, label ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { open = false; if (i != selected) onPick(i) },
                            trailingIcon = if (i == selected) {
                                { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                            } else null,
                        )
                    }
                }
            }
        }
    }

    /** Alcance do slider de ajuste de tempo da prévia: −, o número e +, de 5 em 5 segundos. */
    @Composable
    private fun TimingRangeItem() {
        fun step(by: Int) { shiftRange = (shiftRange + by).coerceIn(5, 240); commit() }
        ListItem(
            headlineContent = { Text("Timing range") },
            supportingContent = { Text("How far the timing slider in the lyrics preview goes.") },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = { step(-5) }) {
                        Icon(painterResource(R.drawable.ic_remove), contentDescription = "Smaller range, 5 seconds less")
                    }
                    // O número novo entra por cima (maior) ou por baixo (menor)
                    AnimatedContent(
                        targetState = shiftRange,
                        transitionSpec = {
                            val up = targetState > initialState
                            (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith (slideOutVertically { if (up) -it else it } + fadeOut())
                        },
                        label = "timing range",
                        modifier = Modifier.semantics { contentDescription = "Timing range, $shiftRange seconds" },
                    ) { value ->
                        Text(
                            "$value s",
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(min = 56.dp),
                        )
                    }
                    FilledTonalIconButton(onClick = { step(5) }) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = "Larger range, 5 seconds more")
                    }
                }
            },
            colors = itemColors,
        )
    }

    /**
     * Cartão das pastas: uma linha por pasta (com o número de músicas, contado na última procura
     * da tela inicial, e um botão para tirar), o botão Add folders e "Group using tags". Com mais
     * de 2 pastas, mostra um resumo que abre e fecha.
     */
    @Composable
    private fun FoldersCard() {
        val counts = Job.folderCounts
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 8.dp).animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
                if (folders.isEmpty()) {
                    Text(
                        "Choose where your music is. The app looks for .flac, .mp3, .m4a, .opus and .ogg files there and in every folder inside.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                val collapsible = folders.size > 2
                if (collapsible) {
                    val total = folders.sumOf { counts[it.docId] ?: 0 }
                    val angle by animateFloatAsState(if (foldersExpanded) 270f else 90f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "chevron")
                    ListItem(
                        headlineContent = { Text(plural(folders.size, "folder", "folders") + if (total > 0) "  ·  " + plural(total, "song", "songs") else "") },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (foldersExpanded) "Hide" else "Show", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Icon(
                                    painterResource(R.drawable.ic_chevron_right), contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.rotate(angle),
                                )
                            }
                        },
                        colors = itemColors,
                        modifier = Modifier
                            .clickable { foldersExpanded = !foldersExpanded }
                            .semantics { contentDescription = "Music folders, " + if (foldersExpanded) "expanded" else "collapsed" },
                    )
                }
                AnimatedVisibility(visible = !collapsible || foldersExpanded) {
                    Column {
                        for (f in folders) key(f.docId) { FolderItem(f, counts[f.docId]) }
                    }
                }
                FilledTonalButton(onClick = { pickFolders() }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text("Add folders")
                }
                // Agrupar pelas tags de artista e álbum (MediaStore); pede a permissão de músicas ao ligar
                SwitchItem(
                    "Group using tags",
                    byTags,
                    AnnotatedString("Group the list by the artist and album tags of your songs, read from Android's music index (MediaStore). Off: one group per folder."),
                ) { on ->
                    if (on && !TagIndex.granted(this@SettingsActivity)) tagsPermission.launch(TagIndex.permission())
                    else { byTags = on; commit() }
                }
            }
        }
    }

    @Composable
    private fun FolderItem(f: MusicFolder, songs: Int?) {
        ListItem(
            leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Text(f.path + if (songs == null) "" else "  ·  " + plural(songs, "song", "songs"), maxLines = 1, overflow = TextOverflow.StartEllipsis)
            },
            trailingContent = {
                IconButton(onClick = { removeFolder(f) }) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove folder") }
            },
            colors = itemColors,
        )
    }

    // ---------------------------------------------------------------- About e avisos

    @Composable
    private fun AboutCard() {
        val version = remember { try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" } }
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("${getString(R.string.app_name)} $version", style = MaterialTheme.typography.titleMedium)
                    Text(credits(MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    /** "Lyrics from lrc.red and LRCLIB", "Designed by vidalwannabe" e "Made by Claude Opus 5.5", com os nomes tocáveis. */
    private fun credits(color: Color): AnnotatedString = buildAnnotatedString {
        val style = TextLinkStyles(SpanStyle(color = color, fontWeight = FontWeight.Bold))
        fun link(label: String, url: String) = withLink(LinkAnnotation.Url(url, style)) { append(label) }
        append("Lyrics from ")
        link("lrc.red", "https://lrc.red")
        append(" and ")
        link("LRCLIB", "https://lrclib.net")
        append("\nDesigned by ")
        link("vidalwannabe", "https://github.com/vidalwannabe")
        append("\nMade by Claude Opus 5.5")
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
                Text("Android only shares what other apps are playing with apps that have notification access. TTML Downloader doesn't read your notifications.\n\nIf Android says the setting is restricted, open App info, tap ⋮ and choose Allow restricted settings, then try again.")
            },
            confirmButton = {
                TextButton(onClick = { close(); npPending = true; NowPlaying.openSettings(this) }) { Text("Open settings") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { close(); npPending = true; NowPlaying.openAppInfo(this@SettingsActivity) }) { Text("App info") }
                    TextButton(onClick = { close(); switchNowPlaying(false) }) { Text("Cancel") }
                }
            },
        )
    }
}
