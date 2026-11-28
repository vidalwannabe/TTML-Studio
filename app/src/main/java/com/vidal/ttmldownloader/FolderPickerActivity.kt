package com.vidal.ttmldownloader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.text.NumberFormat
import java.util.Locale

/**
 * Tela Add folders. O seletor do Android só escolhe uma pasta por vez, então o app pede uma
 * pasta "mãe" (por exemplo, Music) e mostra as subpastas dela para marcar várias de uma vez.
 * A última pasta mãe fica salva: da próxima vez, a tela abre direto nela.
 */
class FolderPickerActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val nf = NumberFormat.getIntegerInstance(Locale.US)
    private lateinit var ui: Ui
    private val p get() = ui.p

    private class Sub(val docId: String, val name: String, val folders: Int, val songs: Int, val files: Int) {
        var checked = false
    }

    private var tree: Uri? = null
    private var subs: List<Sub> = emptyList()
    private var whole = false // a pasta mãe inteira está marcada
    private var saved: Set<String> = emptySet()

    private lateinit var parentName: TextView
    private lateinit var countText: TextView
    private lateinit var selectAll: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var spinner: ProgressBar
    private lateinit var addButton: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this, Palette(this))
        window.statusBarColor = p.bg
        window.navigationBarColor = p.bg
        saved = MusicFolder.load(prefs).map { it.docId }.toSet()

        parentName = ui.text("", 15.5f, p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.START }
        val inside = ui.horizontal().apply {
            background = ui.rounded(p.surface, 18)
            setPadding(ui.dp(14), ui.dp(10), ui.dp(6), ui.dp(10))
            addView(ui.icon(R.drawable.ic_folder, p.onSurfaceVariant, 20))
            addView(ui.hgap(12))
            addView(ui.vertical().apply {
                addView(ui.text("Inside", 12f, p.onSurfaceVariant))
                addView(parentName)
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.textButton("Change").apply { setOnClickListener { pickParent() } })
        }
        countText = ui.text("", 14f, p.onSurfaceVariant)
        selectAll = ui.textButton("Select all").apply { setOnClickListener { toggleAll() } }
        spinner = ProgressBar(this, null, android.R.attr.progressBarStyleSmall).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(p.primary)
        }
        listBox = ui.vertical().apply {
            background = ui.rounded(p.surface, 28)
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
        }
        addButton = ui.primaryButton("Add folders", R.drawable.ic_add).apply { setOnClickListener { addSelected() } }

        val content = ui.vertical().apply {
            setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(24))
            addView(inside, ui.lp().apply { bottomMargin = ui.dp(14) })
            addView(ui.horizontal().apply {
                setPadding(ui.dp(14), 0, ui.dp(2), ui.dp(4))
                addView(countText, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(spinner); addView(selectAll)
            })
            addView(listBox)
        }
        setContentView(ui.vertical().apply {
            setBackgroundColor(p.bg)
            addView(ui.topBar(R.drawable.ic_close, "Close", "Add folders") { finish() })
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            }, ui.lp(h = 0, weight = 1f))
            addView(addButton, ui.lp().apply { setMargins(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(20)) })
        })

        // Abre direto na última pasta mãe, se o acesso a ela ainda existir.
        val last = prefs.getString(MusicFolder.LAST_PARENT, null)?.let(Uri::parse)
        if (last != null && contentResolver.persistedUriPermissions.any { it.uri == last && it.isReadPermission }) load(last)
        else pickParent()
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
        MusicFolder.releaseUnused(contentResolver, prefs)
        load(uri)
    }

    /** Lista as subpastas da pasta mãe e conta o que há dentro de cada uma. */
    private fun load(t: Uri) {
        tree = t
        whole = false
        subs = emptyList()
        val rootId = DocumentsContract.getTreeDocumentId(t)
        parentName.text = MusicFolder(t, rootId).path
        countText.text = "Looking for folders…"
        spinner.visibility = View.VISIBLE
        selectAll.visibility = View.GONE
        render()
        Thread {
            val found = children(t, rootId).filter { it.third }.map { (id, name, _) ->
                val inside = children(t, id)
                Sub(
                    id, name,
                    folders = inside.count { it.third },
                    songs = inside.count { !it.third && isAudio(it.second) },
                    files = inside.count { !it.third },
                )
            }.sortedBy { it.name.lowercase() }
            runOnUiThread {
                if (tree != t) return@runOnUiThread
                subs = found
                spinner.visibility = View.GONE
                selectAll.visibility = if (subs.any { it.docId !in saved }) View.VISIBLE else View.GONE
                render()
            }
        }.start()
    }

    private fun isAudio(name: String) = name.endsWith(".flac", true) || name.endsWith(".mp3", true)

    /** Filhos de uma pasta: (id, nome, é pasta). */
    private fun children(t: Uri, id: String): List<Triple<String, String, Boolean>> {
        val out = mutableListOf<Triple<String, String, Boolean>>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        try {
            contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(t, id), cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (name.startsWith(".")) continue
                    out.add(Triple(c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR))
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

    private fun render() {
        val t = tree ?: return
        listBox.removeAllViews()
        val rootId = DocumentsContract.getTreeDocumentId(t)
        val parentSaved = rootId in saved
        // Primeira linha: a pasta mãe inteira (útil quando você escolheu a própria pasta das músicas)
        listBox.addView(row(
            "Whole folder: ${MusicFolder(t, rootId).name}",
            if (subs.isEmpty() && spinner.visibility == View.GONE) "Add this folder and everything inside" else "Includes every folder below",
            checked = whole, state = if (parentSaved) "Added" else null, dim = false,
        ) { whole = !whole; render() })
        if (subs.isNotEmpty()) listBox.addView(View(this).apply { setBackgroundColor(p.outline) }, ui.lp(h = 1).apply { setMargins(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(4)) })
        for (s in subs) {
            val state = when {
                s.docId in saved -> "Added"
                parentSaved || whole -> "Included"
                else -> null
            }
            listBox.addView(row(s.name, info(s.folders, s.songs, s.files), s.checked && state == null, state, dim = state == "Included") {
                s.checked = !s.checked; render()
            })
        }
        val n = selection().size
        if (spinner.visibility == View.GONE) countText.text = if (subs.isEmpty()) "No folders inside" else info(subs.size, 0, 0).removeSuffix(" inside")
        val allChecked = subs.filter { it.docId !in saved }.all { it.checked }
        selectAll.text = if (allChecked && subs.isNotEmpty()) "Clear all" else "Select all"
        val label = when (n) { 0 -> "Select folders"; 1 -> "Add 1 folder"; else -> "Add ${nf.format(n)} folders" }
        if (n == 0) ui.setTone(addButton, Tone(p.surfaceVariant, p.onSurfaceVariant), label)
        else ui.setTone(addButton, Tone(p.primary, p.onPrimary), label)
        addButton.isEnabled = n > 0
    }

    private fun row(title: String, subtitle: String, checked: Boolean, state: String?, dim: Boolean, onClick: () -> Unit): View {
        val on = checked && state == null
        return ui.horizontal().apply {
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            background = ui.touchable(if (on) p.primaryContainer else 0x00000000, 18)
            alpha = if (dim) 0.45f else 1f
            addView(ui.icon(R.drawable.ic_folder, if (on) p.onPrimaryContainer else p.primary, 24))
            addView(ui.hgap(14))
            addView(ui.vertical().apply {
                addView(ui.text(title, 15.5f, if (on) p.onPrimaryContainer else p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(ui.text(subtitle, 12.5f, p.onSurfaceVariant))
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.hgap(8))
            if (state != null) addView(ui.pill(state, Tone(p.surfaceVariant, p.onSurfaceVariant)))
            else addView(ui.checkbox(checked))
            if (state == null) { isClickable = true; setOnClickListener { onClick() } }
        }.also { it.layoutParams = ui.lp().apply { bottomMargin = ui.dp(2) } }
    }

    private fun toggleAll() {
        val open = subs.filter { it.docId !in saved }
        val all = open.all { it.checked }
        open.forEach { it.checked = !all }
        if (!all) whole = false
        render()
    }

    private fun selection(): List<MusicFolder> {
        val t = tree ?: return emptyList()
        val rootId = DocumentsContract.getTreeDocumentId(t)
        if (whole && rootId !in saved) return listOf(MusicFolder(t, rootId))
        if (whole || rootId in saved) return emptyList()
        return subs.filter { it.checked && it.docId !in saved }.map { MusicFolder(t, it.docId) }
    }

    private fun addSelected() {
        val add = selection()
        if (add.isEmpty()) return
        MusicFolder.save(prefs, MusicFolder.load(prefs) + add)
        setResult(RESULT_OK)
        finish()
    }
}
