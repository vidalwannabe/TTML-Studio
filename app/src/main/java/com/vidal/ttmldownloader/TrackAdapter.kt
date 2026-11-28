package com.vidal.ttmldownloader

import android.net.Uri
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Uma música encontrada nas pastas. */
class Track(
    val tree: Uri,
    val dirId: String,
    val docId: String,
    val name: String,
    /** Pasta da música, para mostrar na lista ("Artista · Álbum"). */
    val folder: String,
    var ttmlId: String?,
    var lrcId: String?,
) {
    var isrc: String? = null
    var state: State = State.PENDING
    var status: String = ""

    val base get() = name.substringBeforeLast('.')

    /** Nome sem o número da faixa no começo ("07 - Viva La Vida - Coldplay" → "Viva La Vida - Coldplay"). */
    val title get() = base.replace(Regex("""^\d{1,3}\s*[-.]\s*"""), "").ifEmpty { base }
}

enum class State { PENDING, WORKING, TTML, LRC, HAS_LRC, SKIPPED, NONE, INSTRUMENTAL, ERROR }

enum class Filter(val label: String) { ALL("All"), WITH("With lyrics"), WITHOUT("Missing"), ERRORS("Errors") }

/** Lista de músicas com um ícone colorido por status, o nome, a pasta e o que aconteceu. */
class TrackAdapter(private val ui: Ui, private val all: List<Track>) : BaseAdapter() {

    var filter = Filter.ALL
        set(v) { field = v; refresh() }

    private var visible: List<Track> = emptyList()

    fun count(f: Filter) = all.count { matches(it, f) }

    private fun matches(t: Track, f: Filter) = when (f) {
        Filter.ALL -> true
        Filter.WITH -> t.ttmlId != null || t.lrcId != null
        Filter.WITHOUT -> t.ttmlId == null && t.lrcId == null
        Filter.ERRORS -> t.state == State.ERROR
    }

    fun refresh() {
        visible = all.filter { matches(it, filter) }
        notifyDataSetChanged()
    }

    override fun getCount() = visible.size
    override fun getItem(position: Int) = visible[position]
    override fun getItemId(position: Int) = position.toLong()

    private class Holder(val badge: ImageView, val title: TextView, val folder: TextView, val status: TextView, val tags: LinearLayout)

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val p = ui.p
        val row = convertView ?: ui.horizontal().apply {
            background = ui.rounded(p.surface, 20)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            gravity = android.view.Gravity.TOP
            val badge = ui.badge(R.drawable.ic_music, Tone(p.surfaceVariant, p.onSurfaceVariant))
            val title = ui.text("", 15.5f, p.onSurface, ui.medium).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val folder = ui.text("", 13f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val status = ui.text("", 13f, p.onSurfaceVariant, ui.medium).apply { maxLines = 3 }
            val tags = ui.horizontal()
            addView(badge)
            addView(ui.hgap(14))
            addView(ui.vertical().apply {
                addView(title); addView(folder); addView(status)
                addView(tags, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            tag = Holder(badge, title, folder, status, tags)
        }
        val h = row.tag as Holder
        val t = visible[position]
        val (icon, tone) = look(t)
        h.badge.setImageDrawable(ui.ctx.getDrawable(icon)!!.mutate().apply { setTint(tone.content) })
        (h.badge.background.mutate() as android.graphics.drawable.GradientDrawable).setColor(tone.container)
        h.title.text = t.title
        h.folder.text = t.folder
        h.status.visibility = if (t.status.isEmpty()) View.GONE else View.VISIBLE
        h.status.text = t.status
        h.status.setTextColor(if (t.state == State.PENDING || t.state == State.SKIPPED) p.onSurfaceVariant else tone.content)
        h.tags.removeAllViews()
        if (t.ttmlId != null) h.tags.addView(ui.pill("TTML", Tone(p.successContainer, p.success)))
        if (t.ttmlId != null && t.lrcId != null) h.tags.addView(ui.hgap(6))
        if (t.lrcId != null) h.tags.addView(ui.pill("LRC", Tone(p.infoContainer, p.info)))
        h.tags.visibility = if (h.tags.childCount == 0) View.GONE else View.VISIBLE
        return row
    }

    /** Ícone e cores de cada status. */
    private fun look(t: Track): Pair<Int, Tone> {
        val p = ui.p
        val neutral = Tone(p.surfaceVariant, p.onSurfaceVariant)
        return when (t.state) {
            State.PENDING -> when {
                t.ttmlId != null -> R.drawable.ic_check to Tone(p.successContainer, p.success)
                t.lrcId != null -> R.drawable.ic_lyrics to Tone(p.infoContainer, p.info)
                else -> R.drawable.ic_music to neutral
            }
            State.WORKING -> R.drawable.ic_hourglass to Tone(p.primaryContainer, p.onPrimaryContainer)
            State.TTML, State.SKIPPED -> R.drawable.ic_check to Tone(p.successContainer, p.success)
            State.LRC, State.HAS_LRC -> R.drawable.ic_lyrics to Tone(p.infoContainer, p.info)
            State.NONE -> R.drawable.ic_remove to Tone(p.warningContainer, p.warning)
            State.INSTRUMENTAL -> R.drawable.ic_music to neutral
            State.ERROR -> R.drawable.ic_error to Tone(p.errorContainer, p.error)
        }
    }
}
