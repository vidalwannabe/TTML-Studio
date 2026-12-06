package com.vidal.ttmldownloader.ui.picker

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.scan.FolderLister
import com.vidal.ttmldownloader.scan.FolderLister.Sub
import com.vidal.ttmldownloader.ui.NavDeadZone
import com.vidal.ttmldownloader.ui.UpdateDialog
import com.vidal.ttmldownloader.ui.theme.AppTheme
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import com.vidal.ttmldownloader.ui.theme.groupItemShapes
import com.vidal.ttmldownloader.ui.theme.prepareWindow
import com.vidal.ttmldownloader.update.Updater
import java.io.File
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela Add folders, em Compose com os componentes do Material 3 Expressive (segunda tela do port).
 * O seletor do Android só escolhe uma pasta por vez, então o app pede uma pasta "mãe" (por
 * exemplo, Music) e, dentro do app, deixa navegar pelas subpastas dela e marcar quantas quiser, em
 * qualquer nível (a seta entra na pasta; o caminho no topo volta). A última pasta mãe fica salva:
 * da próxima vez, a tela abre direto nela.
 *
 * O visual repete o da versão em Views (4.0): caminho num cartão, contagem com "Select all",
 * a pasta aberta inteira num grupo e as subpastas noutro ([SegmentedListItem], cantos de 24/6 dp),
 * botão Add folders embaixo. Uma linha marcada não muda de fundo: a caixa já mostra (pedido do
 * usuário). A leitura das pastas fica em [FolderLister].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class FolderPickerActivity : ComponentActivity() {

    /** Toques que começam na barra de navegação não chegam ao app ([NavDeadZone]). */
    private val deadZone = NavDeadZone(this)
    override fun dispatchTouchEvent(e: MotionEvent): Boolean = !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf = NumberFormat.getIntegerInstance(Locale.US)
    private val lister by lazy { FolderLister(contentResolver, File(filesDir, "folder_cache.json")) }

    private data class Level(val docId: String, val name: String)

    private var tree by mutableStateOf<Uri?>(null)
    /** Caminho da pasta mãe até a pasta aberta agora. */
    private val path = mutableStateListOf<Level>()
    /** Subpastas já lidas, por pasta (para voltar sem ler de novo). */
    private val listings = mutableStateMapOf<String, List<Sub>>()
    /** Pastas marcadas, em qualquer nível (na ordem em que foram marcadas). */
    private var selected by mutableStateOf<Set<String>>(emptySet())
    private var saved: Set<String> = emptySet()
    /** Pastas do rascunho de Settings; nulo quando aberto pela tela inicial (aí grava direto). */
    private var draft: List<MusicFolder>? = null
    private var loading by mutableStateOf(false)
    /** Pastas já conferidas nesta visita (não precisam ser lidas de novo até fechar a tela). */
    private val fresh = mutableSetOf<String>()
    /** Subpasta que está sendo lida para abrir (a tela só troca quando a leitura termina). */
    private var opening by mutableStateOf<String?>(null)
    /** Direção da última navegação entre pastas (+1 entrou, -1 voltou, 0 abertura inicial). */
    private var navDir by mutableIntStateOf(0)
    private var enterGen = 0L

    /** Seletor do Android para a pasta mãe. Cancelado sem nenhuma pasta aberta: fecha a tela. */
    private val treePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data
        if (r.resultCode != RESULT_OK || uri == null) {
            if (tree == null) finish()
            return@registerForActivityResult
        }
        val modeFlags = r.data?.flags?.and(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            ?: (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            contentResolver.takePersistableUriPermission(uri, modeFlags)
        } catch (_: SecurityException) { }
        prefs.edit().putString(MusicFolder.LAST_PARENT, uri.toString()).apply()
        MusicFolder.releaseUnused(contentResolver, prefs, draft ?: emptyList())
        openTree(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Aberto por Settings: as pastas vêm de lá e as escolhidas voltam no resultado
        draft = intent.getStringArrayListExtra(EXTRA_DRAFT)?.mapNotNull { MusicFolder.decode(it) }
        saved = (draft ?: MusicFolder.load(prefs)).map { it.docId }.toSet()
        val look = Appearance.load(this)
        prepareWindow(this, look)
        setContent { AppTheme(look) { Screen(); UpdateDialog() } }
        // Abre direto na última pasta mãe, se o acesso a ela ainda existir
        val last = prefs.getString(MusicFolder.LAST_PARENT, null)?.let(Uri::parse)
        if (last != null && contentResolver.persistedUriPermissions.any { it.uri == last && it.isReadPermission }) openTree(last)
        else pickParent()
    }

    override fun onStart() { super.onStart(); Updater.onScreenStart(this) }

    override fun onStop() { super.onStop(); Updater.onScreenStop(this) }

    // ---------------------------------------------------------------- navegação e leitura

    private fun pickParent() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
        tree?.let { i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it))) }
        treePicker.launch(i)
    }

    private fun openTree(t: Uri) {
        enterGen++
        opening = null
        tree = t
        navDir = 0
        listings.clear(); fresh.clear(); selected = emptySet(); path.clear()
        val rootId = DocumentsContract.getTreeDocumentId(t)
        path += Level(rootId, MusicFolder(t, rootId).name)
        load()
    }

    /** Volta até o nível [index] do caminho. */
    private fun go(index: Int) {
        enterGen++
        opening = null
        navDir = -1
        while (path.size > index + 1) path.removeAt(path.size - 1)
        load()
    }

    /**
     * Entra numa subpasta. Se já foi lida nesta visita, abre na hora; senão tenta cache em disco
     * e lê em segundo plano antes de trocar a tela.
     */
    private fun enter(s: Sub) {
        if (opening != null) return
        val t = tree ?: return
        if (listings.containsKey(s.docId)) { navDir = 1; path += Level(s.docId, s.name); load(); return }
        val gen = ++enterGen
        opening = s.docId
        Thread {
            val cached = lister.cached(t, s.docId)
            if (cached != null) {
                runOnUiThread {
                    if (isDestroyed || gen != enterGen) return@runOnUiThread
                    opening = null
                    if (tree != t) return@runOnUiThread
                    listings[s.docId] = cached
                    navDir = 1
                    path += Level(s.docId, s.name)
                    load()
                }
                return@Thread
            }
            val found = lister.readLevel(t, s.docId, null)
            lister.remember(t, s.docId, found)
            runOnUiThread {
                if (isDestroyed || gen != enterGen) return@runOnUiThread
                opening = null
                if (tree != t) return@runOnUiThread
                store(s.docId, found)
                navDir = 1
                path += Level(s.docId, s.name)
                load()
            }
        }.start()
    }

    private fun store(dir: String, subs: List<Sub>) {
        listings[dir] = subs
        fresh += dir
    }

    /**
     * Mostra a pasta aberta. Se já foi lida antes (mesmo em outra visita), mostra o guardado na hora
     * e confere em segundo plano; só relê as subpastas cuja data de modificação mudou.
     */
    private fun load() {
        val t = tree ?: return
        val dir = path.last().docId
        if (dir in fresh) {
            loading = false
            return
        }
        val before = listings[dir]
        loading = true
        Thread {
            val cached = before ?: lister.cached(t, dir)
            if (before == null && cached != null) {
                runOnUiThread {
                    if (isDestroyed || tree != t) return@runOnUiThread
                    if (!listings.containsKey(dir)) listings[dir] = cached
                }
            }
            val found = lister.readLevel(t, dir, cached)
            lister.remember(t, dir, found)
            runOnUiThread {
                if (isDestroyed || tree != t) return@runOnUiThread
                store(dir, found)
                if (path.last().docId == dir) loading = false
            }
        }.start()
    }

    // ---------------------------------------------------------------- seleção

    private fun inside(child: String, parent: String) = FolderLister.inside(child, parent)

    /** Estado de uma pasta: "Added" (já está no app), "Included" (dentro de uma marcada ou já adicionada) ou null. */
    private fun stateOf(docId: String): String? = when {
        docId in saved -> "Added"
        saved.any { inside(docId, it) } || selected.any { inside(docId, it) } -> "Included"
        else -> null
    }

    private fun toggle(docId: String) {
        selected = if (docId in selected) selected - docId
        // Marcar a pasta de cima já inclui as de dentro
        else LinkedHashSet(selected.filterNot { inside(it, docId) }) + docId
    }

    private fun toggleAll() {
        val open = listings[path.last().docId].orEmpty().filter { stateOf(it.docId) == null }
        selected = if (open.all { it.docId in selected }) selected - open.map { it.docId }.toSet()
        else open.fold(selected) { acc, s -> LinkedHashSet(acc.filterNot { inside(it, s.docId) }) + s.docId }
    }

    /** O que será adicionado: o que foi marcado, sem o que já está no app e sem pastas dentro de outras marcadas. */
    private fun selection(): List<MusicFolder> {
        val t = tree ?: return emptyList()
        return selected.filter { id -> id !in saved && saved.none { inside(id, it) } && selected.none { inside(id, it) } }
            .map { MusicFolder(t, it) }
    }

    private fun addSelected() {
        val add = selection()
        if (add.isEmpty()) return
        val d = draft
        if (d != null) {
            setResult(RESULT_OK, Intent().putStringArrayListExtra(EXTRA_ADDED, ArrayList(add.map { it.encode() })))
        } else {
            MusicFolder.save(prefs, MusicFolder.load(prefs) + add)
            setResult(RESULT_OK)
        }
        finish()
    }

    private fun info(folders: Int, songs: Int, files: Int): String {
        fun pl(n: Int, one: String, many: String) = nf.format(n) + " " + if (n == 1) one else many
        return when {
            folders > 0 && songs > 0 -> pl(folders, "folder", "folders") + " · " + pl(songs, "song", "songs")
            folders > 0 -> pl(folders, "folder", "folders") + " inside"
            songs > 0 -> pl(songs, "song", "songs")
            files > 0 -> pl(files, "file", "files")
            else -> "Empty"
        }
    }

    // ---------------------------------------------------------------- tela

    private val titleStyle: TextStyle @Composable get() = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, lineHeight = 21.sp)
    private val subtitleStyle: TextStyle @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp, lineHeight = 17.sp)

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen() {
        val surfaces = LocalAppSurfaces.current
        // Botão "voltar" do celular: sobe um nível; na pasta mãe, fecha a tela
        BackHandler(enabled = path.size > 1) { go(path.size - 2) }
        Scaffold(
            containerColor = surfaces.screen,
            topBar = {
                TopAppBar(
                    title = { Text("Add folders", style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Medium)) },
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = { finish() },
                            shapes = IconButtonDefaults.shapes(shape = CircleShape),
                            modifier = Modifier.padding(start = 8.dp, end = 4.dp).size(48.dp),
                        ) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Close") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = surfaces.screen, scrolledContainerColor = surfaces.screen),
                )
            },
            bottomBar = { AddButton() },
        ) { bars ->
            val here = path.lastOrNull()
            val subs = here?.let { listings[it.docId] }
            Column(Modifier.fillMaxSize().padding(bars)) {
                Box(Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp)) { PathCard() }
                Box(Modifier.padding(horizontal = 16.dp)) { CountRow(subs) }
                AnimatedContent(
                    targetState = here,
                    contentKey = { it?.docId },
                    transitionSpec = {
                        val enterSlide = when {
                            navDir > 0 -> slideInHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { it / 5 }
                            navDir < 0 -> slideInHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { -it / 5 }
                            else -> EnterTransition.None
                        }
                        val exitSlide = when {
                            navDir > 0 -> slideOutHorizontally(tween(150)) { -it / 6 }
                            navDir < 0 -> slideOutHorizontally(tween(150)) { it / 6 }
                            else -> ExitTransition.None
                        }
                        (enterSlide + fadeIn(tween(180))) togetherWith (exitSlide + fadeOut(tween(110)))
                    },
                    label = "folder page",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { pageLevel ->
                    val pageSubs = pageLevel?.let { listings[it.docId] }
                    val pageList = rememberLazyListState()
                    LazyColumn(
                        state = pageList,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 24.dp),
                    ) {
                        if (pageLevel != null) {
                            // Primeira linha: a pasta aberta inteira (com tudo o que tem dentro), num grupo só
                            item(key = "w|${pageLevel.docId}") {
                                val wholeSub = if (pageSubs != null && pageSubs.isEmpty()) "Add this folder and everything inside" else "Includes every folder below"
                                FolderRow(
                                    "Whole folder: ${pageLevel.name}", wholeSub, pageLevel.docId, folders = 0, onEnter = null,
                                    shapes = groupItemShapes(0, 1),
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(160),
                                        placementSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                                    ),
                                )
                            }
                            // Depois, as subpastas, noutro grupo logo abaixo
                            val all = pageSubs.orEmpty()
                            itemsIndexed(all, key = { _, s -> "s|${s.docId}" }) { i, s ->
                                FolderRow(
                                    s.name, info(s.folders, s.songs, s.files), s.docId, s.folders, onEnter = { enter(s) },
                                    shapes = groupItemShapes(i, all.size),
                                    modifier = Modifier
                                        .padding(top = if (i == 0) 10.dp else 3.dp)
                                        .animateItem(
                                            fadeInSpec = tween(160),
                                            placementSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** Caminho no topo, num cartão: seta para subir, o nome de cada nível (o último em destaque) e "Change". */
    @Composable
    private fun PathCard() {
        val surfaces = LocalAppSurfaces.current
        val up = path.size > 1
        val crumbs = rememberScrollState()
        // Rola até o fim só se o caminho não couber (sem pular quando cabe)
        LaunchedEffect(path.toList()) {
            withFrameNanos { }
            crumbs.animateScrollTo(crumbs.maxValue, tween(180))
        }
        Surface(shape = RoundedCornerShape(24.dp), color = surfaces.card, modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                // Fora da área que rola, sempre com a mesma largura (na pasta mãe, vira só o ícone de pasta)
                IconButton(
                    onClick = { if (up) go(path.size - 2) },
                    enabled = up,
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurface, disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    modifier = Modifier.size(40.dp),
                ) {
                    Crossfade(up, animationSpec = tween(140), label = "path icon") { canUp ->
                        Icon(painterResource(if (canUp) R.drawable.ic_back else R.drawable.ic_folder), contentDescription = if (canUp) "Up one folder" else null)
                    }
                }
                Row(
                    Modifier
                        .weight(1f)
                        .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                        .horizontalScroll(crumbs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    path.forEachIndexed { i, level ->
                        if (i > 0) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        val last = i == path.size - 1
                        val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = if (last) FontWeight.Medium else FontWeight.Normal)
                        if (last) {
                            Text(level.name, style = style, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
                        } else {
                            // Nomes de cima encurtados, para o da pasta aberta caber; tocar volta até ele
                            TextButton(
                                onClick = { go(i) },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.widthIn(max = 140.dp),
                            ) {
                                Text(level.name, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                TextButton(onClick = { pickParent() }, shapes = ButtonDefaults.shapes()) {
                    Text("Change", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
                }
            }
        }
    }

    /** Quantas subpastas há, o indicador de leitura e "Select all"/"Clear all". */
    @Composable
    private fun CountRow(subs: List<Sub>?) {
        val count = when {
            loading && subs == null -> "Looking for folders…"
            subs.isNullOrEmpty() -> "No folders inside"
            else -> info(subs.size, 0, 0).removeSuffix(" inside")
        }
        val open = subs.orEmpty().filter { stateOf(it.docId) == null }
        val selectAllAlpha by animateFloatAsState(if (open.isEmpty()) 0f else 1f, tween(140), label = "select all alpha")
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = count,
                transitionSpec = { (fadeIn(tween(130)) togetherWith fadeOut(tween(80))).using(null) },
                label = "folder count",
                modifier = Modifier.weight(1f),
            ) { text ->
                Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // O espaço do indicador e do botão fica, mesmo escondidos (nada pula)
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                if (loading || opening != null) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
            TextButton(onClick = { toggleAll() }, enabled = open.isNotEmpty(), shapes = ButtonDefaults.shapes(), modifier = Modifier.alpha(selectAllAlpha)) {
                Text(if (open.isNotEmpty() && open.all { it.docId in selected }) "Clear all" else "Select all", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
            }
        }
    }

    /**
     * Uma pasta: ícone, nome e o que há dentro; a seta para entrar (só com subpastas); a caixa de
     * marcar, ou "Added"/"Included" no lugar dela. A linha inteira marca e desmarca.
     */
    @Composable
    private fun FolderRow(title: String, subtitle: String, docId: String, folders: Int, onEnter: (() -> Unit)?, shapes: ListItemShapes, modifier: Modifier = Modifier) {
        val surfaces = LocalAppSurfaces.current
        val state = stateOf(docId)
        val checked = docId in selected
        val dim by animateFloatAsState(if (state == "Included") 0.55f else 1f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "included")
        val colors = groupItemColors(surfaces.card)
        val padding = PaddingValues(start = 20.dp, top = 10.dp, end = 16.dp, bottom = 10.dp) // as margens das linhas do Settings
        val leading: @Composable () -> Unit = {
            Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        }
        val supporting: @Composable () -> Unit = { Text(subtitle, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val trailing: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onEnter != null && folders > 0) {
                    FilledTonalIconButton(
                        onClick = onEnter,
                        shapes = IconButtonDefaults.shapes(shape = CircleShape),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = surfaces.inset, contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        // Outra pasta está sendo aberta: a seta fica apagada
                        modifier = Modifier.size(40.dp).alpha(if (opening != null) 0.4f else 1f),
                    ) { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "Open $title") }
                    Spacer(Modifier.width(10.dp))
                } else Spacer(Modifier.width(8.dp))
                // Caixa ou estado: a troca é um fade (motionScheme)
                val fadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(state, transitionSpec = { fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec) }, label = "state") { st ->
                    if (st != null) {
                        Surface(shape = CircleShape, color = surfaces.inset) {
                            Text(st, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                    } else {
                        val checkBounce = remember { Animatable(1f) }
                        var wasChecked by remember { mutableStateOf(checked) }
                        val bounceSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
                        LaunchedEffect(checked) {
                            if (checked != wasChecked) {
                                wasChecked = checked
                                checkBounce.snapTo(0.84f)
                                checkBounce.animateTo(1f, bounceSpec)
                            }
                        }
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            modifier = Modifier.graphicsLayer {
                                scaleX = checkBounce.value
                                scaleY = checkBounce.value
                            },
                        )
                    }
                }
            }
        }
        val headline: @Composable () -> Unit = {
            Text(title, style = titleStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SegmentedListItem(
            checked = checked,
            enabled = state == null,
            onCheckedChange = { if (state == null) toggle(docId) },
            shapes = shapes,
            colors = colors,
            contentPadding = padding,
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = leading,
            supportingContent = supporting,
            trailingContent = trailing,
            modifier = modifier.graphicsLayer { alpha = dim },
            content = headline,
        )
    }

    /** Botão Add folders, embaixo: apagado sem pastas marcadas; o texto diz quantas serão adicionadas. */
    @Composable
    private fun AddButton() {
        val colors = MaterialTheme.colorScheme
        val surfaces = LocalAppSurfaces.current
        val n = selection().size
        val enabled = n > 0
        val label = when (n) { 0 -> "Select folders"; 1 -> "Add 1 folder"; else -> "Add ${nf.format(n)} folders" }
        val btnBg by animateColorAsState(if (enabled) colors.primary else surfaces.inset, tween(160), label = "add btn bg")
        val btnFg by animateColorAsState(if (enabled) colors.onPrimary else colors.onSurfaceVariant, tween(160), label = "add btn fg")
        Surface(color = surfaces.screen) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 20.dp)) {
                Button(
                    onClick = { addSelected() },
                    enabled = enabled,
                    shapes = ButtonDefaults.shapes(shape = CircleShape),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = btnBg,
                        contentColor = btnFg,
                        disabledContainerColor = btnBg,
                        disabledContentColor = btnFg,
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    AnimatedContent(
                        targetState = label,
                        transitionSpec = { (fadeIn(tween(120)) togetherWith fadeOut(tween(80))).using(null) },
                        label = "add btn label",
                    ) { text ->
                        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 17.sp))
                    }
                }
            }
        }
    }

    companion object {
        /** Pastas do rascunho de Settings (codificadas com [MusicFolder.encode]). */
        const val EXTRA_DRAFT = "draft"
        /** Pastas escolhidas, devolvidas a Settings sem gravar. */
        const val EXTRA_ADDED = "added"
    }
}
