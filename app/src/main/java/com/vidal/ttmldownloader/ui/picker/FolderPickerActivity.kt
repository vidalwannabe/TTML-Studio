package com.vidal.ttmldownloader.ui.picker

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.scan.Scanner
import com.vidal.ttmldownloader.scan.Tags
import com.vidal.ttmldownloader.ui.Palette
import com.vidal.ttmldownloader.ui.Tone
import com.vidal.ttmldownloader.ui.Ui
import com.vidal.ttmldownloader.update.Updater
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela Add folders. O seletor do Android só escolhe uma pasta por vez, então o app pede uma
 * pasta "mãe" (por exemplo, Music) e, dentro do app, deixa navegar pelas subpastas dela e marcar
 * quantas quiser, em qualquer nível (a seta entra na pasta; o caminho no topo volta).
 * A última pasta mãe fica salva: da próxima vez, a tela abre direto nela.
 */
class FolderPickerActivity : Activity() {

    /** Toques que começam na barra de navegação não chegam ao app ([com.vidal.ttmldownloader.ui.NavDeadZone]). */
    private val deadZone = com.vidal.ttmldownloader.ui.NavDeadZone(this)
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean = !deadZone.swallow(e) && super.dispatchTouchEvent(e)
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf = NumberFormat.getIntegerInstance(Locale.US)
    private lateinit var ui: Ui
    private val p get() = ui.p

    /** Uma subpasta: id, nome, data de modificação e o que há dentro dela. */
    private data class Sub(val docId: String, val name: String, val mtime: Long, val folders: Int, val songs: Int, val files: Int)
    private class Child(val id: String, val name: String, val isDir: Boolean, val mtime: Long)

    /**
     * O que a tela já leu, guardado em `folder_cache.json` (sobrevive ao fechar a tela e o app).
     * Ao abrir uma pasta, a tela mostra o guardado na hora e, em segundo plano, lê só a pasta aberta
     * (uma leitura); as subpastas com a mesma data de modificação não são lidas de novo.
     */
    private class DiskCache(private val file: java.io.File) {
        private val map: MutableMap<String, List<Sub>> = load()

        fun get(key: String): List<Sub>? = map[key]
        fun put(key: String, subs: List<Sub>) { map[key] = subs }

        private fun load(): MutableMap<String, List<Sub>> = try {
            val o = org.json.JSONObject(file.readText())
            val out = mutableMapOf<String, List<Sub>>()
            for (k in o.keys()) {
                val arr = o.getJSONArray(k)
                out[k] = (0 until arr.length()).map {
                    val e = arr.getJSONArray(it)
                    Sub(e.getString(0), e.getString(1), e.getLong(2), e.getInt(3), e.getInt(4), e.getInt(5))
                }
            }
            out
        } catch (_: Exception) { mutableMapOf() }

        fun save() {
            val o = org.json.JSONObject()
            for ((k, subs) in map) {
                val arr = org.json.JSONArray()
                for (s in subs) arr.put(org.json.JSONArray().put(s.docId).put(s.name).put(s.mtime).put(s.folders).put(s.songs).put(s.files))
                o.put(k, arr)
            }
            val tmp = java.io.File(file.path + ".part")
            tmp.writeText(o.toString())
            tmp.renameTo(file)
        }
    }
    private class Level(val docId: String, val name: String)

    private var tree: Uri? = null
    /** Caminho da pasta mãe até a pasta aberta agora. */
    private val path = mutableListOf<Level>()
    /** Subpastas já lidas, por pasta (para voltar sem ler de novo). */
    private val listings = mutableMapOf<String, List<Sub>>()
    /** Pastas marcadas, em qualquer nível. */
    private val selected = linkedSetOf<String>()
    private var saved: Set<String> = emptySet()
    /** Pastas do rascunho de Settings; nulo quando aberto pela tela inicial (aí grava direto). */
    private var draft: List<MusicFolder>? = null
    private var loading = false
    private val disk by lazy { DiskCache(java.io.File(filesDir, "folder_cache.json")) }
    /** Pastas já conferidas nesta visita (não precisam ser lidas de novo até fechar a tela). */
    private val fresh = mutableSetOf<String>()
    /** Subpasta que está sendo lida para abrir (a tela só troca quando a leitura termina). */
    private var opening: String? = null

    private lateinit var crumbs: LinearLayout
    private lateinit var upButton: android.widget.ImageView
    private lateinit var crumbsScroll: HorizontalScrollView
    private lateinit var countText: TextView
    private lateinit var selectAll: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var spinner: ProgressBar
    private lateinit var addButton: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))
        // Aberto por Settings: as pastas vêm do rascunho de lá e as escolhidas voltam no resultado
        // (só são gravadas quando a pessoa salva em Settings)
        draft = intent.getStringArrayListExtra(EXTRA_DRAFT)?.mapNotNull { MusicFolder.decode(it) }
        saved = (draft ?: MusicFolder.load(prefs)).map { it.docId }.toSet()

        // Caminho: seta para subir um nível e os nomes das pastas (toque para voltar até ela)
        crumbs = ui.horizontal()
        crumbsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(crumbs)
        }
        // Botão de subir fora da área que rola, sempre com a mesma largura (na pasta mãe, vira só o ícone de pasta)
        upButton = ui.iconButton(R.drawable.ic_back, p.onSurface, "Up one folder", 0x00000000, 40).apply {
            setOnClickListener { if (path.size > 1) go(path.size - 2) }
        }
        val pathCard = ui.horizontal().apply {
            background = ui.rounded(p.surface, Ui.BIG)
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            addView(upButton)
            addView(crumbsScroll, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.textButton("Change").apply { setOnClickListener { pickParent() } })
        }
        countText = ui.text("", 14f, p.onSurfaceVariant)
        selectAll = ui.textButton("Select all").apply { setOnClickListener { toggleAll() } }
        spinner = ProgressBar(this, null, android.R.attr.progressBarStyleSmall).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(p.primary)
        }
        // Lista em grupos do M3 Expressive: cada linha é um cartão ([render] pinta os cantos)
        listBox = ui.vertical()
        addButton = ui.primaryButton("Add folders", R.drawable.ic_add).apply { setOnClickListener { addSelected() } }

        val content = ui.vertical().apply {
            setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(24))
            addView(pathCard, ui.lp().apply { bottomMargin = ui.dp(14) })
            addView(ui.horizontal().apply {
                setPadding(ui.dp(14), 0, ui.dp(2), ui.dp(4))
                addView(countText, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(spinner); addView(selectAll)
            })
            addView(listBox)
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        val root = ui.vertical().apply {
            setBackgroundColor(p.bg)
            addView(ui.topBar(R.drawable.ic_close, "Close", "Add folders") { finish() })
            addView(scroll, ui.lp(h = 0, weight = 1f))
            addView(addButton, ui.lp().apply { setMargins(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(20)) })
        }
        setContentView(root)
        // Barras do sistema transparentes, sem cobrir o topo nem o botão Add folders
        ui.edgeToEdge(this)
        ui.onInsets(root) { b -> root.setPadding(b.left, b.top, b.right, b.bottom) }

        // Abre direto na última pasta mãe, se o acesso a ela ainda existir.
        val last = prefs.getString(MusicFolder.LAST_PARENT, null)?.let(Uri::parse)
        if (last != null && contentResolver.persistedUriPermissions.any { it.uri == last && it.isReadPermission }) openTree(last)
        else pickParent()
    }

    override fun onStart() { super.onStart(); Updater.onScreenStart(this, ui) }

    override fun onStop() { super.onStop(); Updater.onScreenStop(this) }

    /** Botão "voltar" do celular: sobe um nível; na pasta mãe, fecha a tela. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (path.size > 1) go(path.size - 2) else super.onBackPressed()
    }

    private fun pickParent() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
        tree?.let { i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it))) }
        startActivityForResult(i, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != 1 || resultCode != RESULT_OK || uri == null) {
            if (tree == null) finish() // cancelou sem escolher nada
            return
        }
        contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        prefs.edit().putString(MusicFolder.LAST_PARENT, uri.toString()).apply()
        MusicFolder.releaseUnused(contentResolver, prefs, draft ?: emptyList())
        openTree(uri)
    }

    private fun openTree(t: Uri) {
        tree = t
        listings.clear(); fresh.clear(); selected.clear(); path.clear()
        val rootId = DocumentsContract.getTreeDocumentId(t)
        path += Level(rootId, MusicFolder(t, rootId).name)
        load()
    }

    /** Volta até o nível [index] do caminho. */
    private fun go(index: Int) {
        while (path.size > index + 1) path.removeAt(path.size - 1)
        load()
        fadeInList()
    }

    /** Fade curto da lista ao entrar numa pasta ou voltar para outra. */
    private fun fadeInList() {
        listBox.animate().cancel()
        listBox.alpha = 0.3f
        listBox.animate().alpha(1f).setDuration(200).start()
    }

    /**
     * Entra numa subpasta. Se ela ainda não foi lida, lê primeiro e só depois troca a tela, para
     * não mostrar uma lista vazia por um instante (era o que fazia a tela piscar).
     */
    private fun enter(s: Sub) {
        if (opening != null) return
        val t = tree ?: return
        // Já lida (nesta visita ou numa anterior): abre na hora e confere em segundo plano
        if (listings.containsKey(s.docId) || disk.get(key(t, s.docId)) != null) { path += Level(s.docId, s.name); load(); fadeInList(); return }
        opening = s.docId
        render()
        Thread {
            val found = readLevel(t, s.docId, null)
            runOnUiThread {
                opening = null
                if (tree != t) return@runOnUiThread
                remember(t, s.docId, found)
                path += Level(s.docId, s.name)
                load()
                fadeInList()
            }
        }.start()
    }

    private fun key(t: Uri, dir: String) = "$t|$dir"

    private fun remember(t: Uri, dir: String, subs: List<Sub>) {
        listings[dir] = subs
        fresh += dir
        disk.put(key(t, dir), subs)
        disk.save()
    }

    /**
     * Mostra a pasta aberta. Se já foi lida antes (mesmo em outra visita), mostra o guardado na hora
     * e confere em segundo plano; só relê as subpastas cuja data de modificação mudou.
     */
    private fun load() {
        val t = tree ?: return
        val dir = path.last().docId
        if (!listings.containsKey(dir)) disk.get(key(t, dir))?.let { listings[dir] = it }
        render()
        scroll.scrollTo(0, 0)
        if (dir in fresh) return
        val before = listings[dir]
        loading = true
        render()
        Thread {
            val found = readLevel(t, dir, before)
            runOnUiThread {
                if (tree != t) return@runOnUiThread
                remember(t, dir, found)
                if (path.last().docId == dir) loading = false
                render()
            }
        }.start()
    }

    /**
     * Subpastas de uma pasta, com o que há dentro de cada uma. Uma subpasta que já estava em
     * [previous] com a mesma data de modificação não é lida de novo (nada entrou nem saiu dela).
     */
    private fun readLevel(t: Uri, dir: String, previous: List<Sub>?): List<Sub> {
        val prev = previous?.associateBy { it.docId }.orEmpty()
        return children(t, dir).filter { it.isDir }.map { c ->
            val old = prev[c.id]
            if (old != null && c.mtime > 0 && old.mtime == c.mtime) old.copy(name = c.name)
            else {
                val inside = children(t, c.id)
                Sub(
                    c.id, c.name, c.mtime,
                    folders = inside.count { it.isDir },
                    songs = inside.count { !it.isDir && isAudio(it.name) },
                    files = inside.count { !it.isDir },
                )
            }
        }.sortedBy { it.name.lowercase() }
    }

    private fun isAudio(name: String) = Tags.isAudio(name)

    /** Filhos de uma pasta: id, nome, se é pasta e data de modificação. */
    private fun children(t: Uri, id: String): List<Child> {
        val out = mutableListOf<Child>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        try {
            contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(t, id), cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (Scanner.skipDir(name)) continue
                    out.add(Child(c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, if (c.isNull(3)) 0 else c.getLong(3)))
                }
            }
        } catch (_: Exception) { }
        return out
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

    /** [child] fica dentro de [parent] (ids como "primary:Music/Albums/50 Cent"). */
    private fun inside(child: String, parent: String): Boolean {
        if (child == parent) return false
        val prefix = if (parent.endsWith(":") || parent.endsWith("/")) parent else "$parent/"
        return child.startsWith(prefix)
    }

    /** Estado de uma pasta: "Added" (já está no app), "Included" (dentro de uma marcada ou já adicionada) ou null. */
    private fun stateOf(docId: String): String? = when {
        docId in saved -> "Added"
        saved.any { inside(docId, it) } || selected.any { inside(docId, it) } -> "Included"
        else -> null
    }

    /** Assinatura de cada linha da lista (pasta e estado), para trocar só as que mudaram. */
    private val rowSigs = ArrayList<String>()
    private val rowKeys = ArrayList<String>()

    /**
     * Monta a lista da pasta aberta. Com [animate] (marcar ou desmarcar), só as linhas que mudaram
     * são trocadas: a nova aparece por cima da antiga com fade (180 ms) e a caixa marcada dá um
     * "pulo". Antes, a lista inteira era refeita e tudo trocava de uma vez.
     */
    private fun render(animate: Boolean = false) {
        renderCrumbs()
        val here = path.lastOrNull() ?: return
        val subs = listings[here.docId]
        spinner.visibility = if (loading || opening != null) View.VISIBLE else View.INVISIBLE

        // Primeira linha: a pasta aberta inteira (com tudo o que tem dentro); depois, as subpastas
        class Spec(val key: String, val sig: String, val checked: Boolean, val make: () -> View)
        val hereState = stateOf(here.docId)
        val specs = ArrayList<Spec>()
        val wholeSub = if (subs != null && subs.isEmpty()) "Add this folder and everything inside" else "Includes every folder below"
        specs += Spec("w|${here.docId}", "w|${here.docId}|${here.docId in selected}|$hereState|$wholeSub", here.docId in selected && hereState == null) {
            row("Whole folder: ${here.name}", wholeSub, here.docId in selected, hereState, folders = 0, onEnter = null) { toggle(here.docId) }
        }
        for (sf in subs.orEmpty()) {
            val st = stateOf(sf.docId)
            specs += Spec("s|${sf.docId}", "s|${sf.docId}|${sf.docId in selected}|$st|${opening != null}", sf.docId in selected && st == null) {
                row(sf.name, info(sf.folders, sf.songs, sf.files), sf.docId in selected, st, sf.folders, { enter(sf) }) { toggle(sf.docId) }
            }
        }
        val sameKeys = animate && listBox.childCount == specs.size && specs.map { it.key } == rowKeys
        if (sameKeys) {
            val changed = specs.indices.filter { rowSigs[it] != specs[it].sig }
            if (changed.isNotEmpty() && listBox.isLaidOut) android.transition.TransitionManager.beginDelayedTransition(listBox,
                android.transition.TransitionSet().addTransition(android.transition.Fade()).addTransition(android.transition.ChangeBounds())
                    .setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER).setDuration(180))
            for (i in changed) {
                val old = listBox.getChildAt(i)
                val v = specs[i].make()
                listBox.removeViewAt(i)
                listBox.addView(v, i, old.layoutParams)
                rowSigs[i] = specs[i].sig
                // Caixa que acabou de ser marcada: "pulo" de escala
                if (specs[i].checked) v.post { (v as? ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }.lastOrNull { it is android.widget.ImageView && it.background != null }?.let { ui.pulse(it) } } }
            }
        } else {
            listBox.removeAllViews()
            rowSigs.clear(); rowKeys.clear()
            for ((i, sp) in specs.withIndex()) {
                listBox.addView(sp.make(), ui.lp().apply { topMargin = if (i == 0) 0 else ui.dp(if (i == 1) Ui.GROUPS_GAP else Ui.GROUP_GAP) })
                rowSigs += sp.sig; rowKeys += sp.key
            }
        }
        // A pasta inteira é um grupo; as subpastas, outro, logo abaixo
        val all = (0 until listBox.childCount).map { listBox.getChildAt(it) }
        ui.segment(all.take(1)) { it.tag as Int }
        ui.segment(all.drop(1)) { it.tag as Int }

        countText.text = when {
            loading && subs == null -> "Looking for folders…"
            subs.isNullOrEmpty() -> "No folders inside"
            else -> info(subs.size, 0, 0).removeSuffix(" inside")
        }
        val open = subs.orEmpty().filter { stateOf(it.docId) == null }
        selectAll.visibility = if (open.isEmpty()) View.INVISIBLE else View.VISIBLE
        selectAll.text = if (open.all { it.docId in selected }) "Clear all" else "Select all"

        val n = selection().size
        val label = when (n) { 0 -> "Select folders"; 1 -> "Add 1 folder"; else -> "Add ${nf.format(n)} folders" }
        if (n == 0) ui.setTone(addButton, Tone(p.surfaceVariant, p.onSurfaceVariant), label)
        else ui.setTone(addButton, Tone(p.primary, p.onPrimary), label)
        addButton.isEnabled = n > 0
    }

    /** Caminho no topo: seta para subir e o nome de cada nível (o último em destaque). */
    private fun renderCrumbs() {
        crumbs.removeAllViews()
        val up = path.size > 1
        upButton.setImageDrawable(getDrawable(if (up) R.drawable.ic_back else R.drawable.ic_folder)!!.mutate().apply {
            setTint(if (up) p.onSurface else p.onSurfaceVariant)
        })
        upButton.isClickable = up
        upButton.contentDescription = if (up) "Up one folder" else null
        for ((i, level) in path.withIndex()) {
            if (i > 0) crumbs.addView(ui.icon(R.drawable.ic_chevron_right, p.onSurfaceVariant, 18))
            val last = i == path.size - 1
            crumbs.addView(ui.text(level.name, 15f, if (last) p.onSurface else p.onSurfaceVariant, if (last) ui.medium else null).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                if (!last) maxWidth = ui.dp(140) // nomes de cima encurtados, para o da pasta aberta caber
                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
                if (!last) { isClickable = true; background = ui.touchable(0x00000000, 50); setOnClickListener { go(i) } }
            })
        }
        // Rola até o fim só se o caminho não couber (sem pular quando cabe)
        crumbsScroll.post { crumbsScroll.scrollTo(maxOf(0, crumbs.width - crumbsScroll.width), 0) }
    }

    private fun row(title: String, subtitle: String, checked: Boolean, state: String?, folders: Int, onEnter: (() -> Unit)?, onClick: () -> Unit): View {
        val on = checked && state == null
        return ui.horizontal().apply {
            setPadding(ui.dp(16), ui.dp(10), ui.dp(8), ui.dp(10))
            // Cor do cartão (o grupo pinta os cantos em [render]): marcada no secondary container
            tag = if (on) p.secondaryContainer else p.surface
            addView(ui.icon(R.drawable.ic_folder, if (on) p.onSecondaryContainer else p.primary, 24))
            addView(ui.hgap(14))
            addView(ui.vertical().apply {
                addView(ui.text(title, 15.5f, if (on) p.onSecondaryContainer else p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(ui.text(subtitle, 12.5f, p.onSurfaceVariant))
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // Seta para entrar na pasta (só se ela tem subpastas)
            if (onEnter != null && folders > 0) {
                addView(ui.iconButton(R.drawable.ic_chevron_right, p.onSurfaceVariant, "Open $title", p.surfaceVariant, 40).apply {
                    setOnClickListener { onEnter() }
                    if (opening != null) alpha = 0.4f // outra pasta está sendo aberta
                })
                addView(ui.hgap(10))
            } else addView(ui.hgap(8))
            if (state != null) addView(ui.pill(state, Tone(p.surfaceVariant, p.onSurfaceVariant)))
            else addView(ui.checkbox(checked).apply { (layoutParams as LinearLayout.LayoutParams).rightMargin = ui.dp(8) })
            if (state == null) { isClickable = true; setOnClickListener { onClick() } }
            alpha = if (state == "Included") 0.55f else 1f
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun toggle(docId: String) {
        if (!selected.remove(docId)) {
            selected += docId
            selected.removeAll { inside(it, docId) } // marcar a pasta de cima já inclui as de dentro
        }
        render(animate = true)
    }

    private fun toggleAll() {
        val open = listings[path.last().docId].orEmpty().filter { stateOf(it.docId) == null }
        if (open.all { it.docId in selected }) open.forEach { selected.remove(it.docId) }
        else open.forEach { s -> selected += s.docId; selected.removeAll { inside(it, s.docId) } }
        render(animate = true)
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
            setResult(RESULT_OK, android.content.Intent().putStringArrayListExtra(EXTRA_ADDED, ArrayList(add.map { it.encode() })))
        } else {
            MusicFolder.save(prefs, MusicFolder.load(prefs) + add)
            setResult(RESULT_OK)
        }
        finish()
    }

    companion object {
        /** Pastas do rascunho de Settings (codificadas com [MusicFolder.encode]). */
        const val EXTRA_DRAFT = "draft"
        /** Pastas escolhidas, devolvidas a Settings sem gravar. */
        const val EXTRA_ADDED = "added"
    }
}
