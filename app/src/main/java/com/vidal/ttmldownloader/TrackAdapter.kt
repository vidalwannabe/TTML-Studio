package com.vidal.ttmldownloader

import android.graphics.Outline
import android.net.Uri
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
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
    ttml: String?,
    lrc: String?,
    /** Imagem de capa na pasta do álbum (cover.jpg e parecidas), se houver. */
    val coverId: String? = null,
    /** Data de modificação do arquivo de música (ms), para ordenar por data. */
    val mtime: Long = 0,
    /** Data de modificação do .ttml e do .lrc quando a pasta foi lida (0 = desconhecida). */
    var ttmlMtime: Long = 0,
    var lrcMtime: Long = 0,
) {
    /**
     * Trocar a letra (download ou exclusão) apaga o que se sabia só daquele arquivo: o outro tipo
     * continua valendo. Quem grava a letra (o download) pode marcar [ttmlFacts]/[lrcFacts] logo
     * depois, sem ler o arquivo de novo.
     */
    var ttmlId: String? = ttml
        set(v) { field = v; ttmlMtime = 0; ttmlFacts = null }
    var lrcId: String? = lrc
        set(v) { field = v; lrcMtime = 0; lrcFacts = null }

    var isrc: String? = null
    /** O LRCLIB diz que é instrumental ([Instrumentals]); a pill só aparece sem letra. */
    @Volatile var instrumental = false
    var state: State = State.PENDING
    var status: String = ""

    /** Pasta escolhida (docId) de onde a música veio. */
    var root: String = ""

    /**
     * O que se sabe de um arquivo de letra: a sincronia, se tem palavras com asteriscos, se foi
     * gravado por este app ([AppMark]) e se o app não consegue ler o formato ([LyricsFormat]).
     */
    class Facts(val sync: Sync, val censored: Boolean, val byApp: Boolean = false, val unknown: Boolean = false)

    // Informações lidas em segundo plano por [TrackInfoReader] (ou marcadas pelo download), para as
    // etiquetas de sincronia e os filtros mais lentos. Nulo = ainda não se sabe (ou não há o arquivo).
    @Volatile var ttmlFacts: Facts? = null
    @Volatile var lrcFacts: Facts? = null

    /** As letras que a música tem já foram lidas ([lyricSync] e [censored] valem). */
    val lyricsRead get() = (ttmlId == null || ttmlFacts != null) && (lrcId == null || lrcFacts != null)
    /** Fatos da letra principal: o .ttml, ou o .lrc se não houver .ttml. */
    private val mainFacts get() = if (ttmlId != null) ttmlFacts else lrcFacts
    /** Sincronia da letra principal; nulo sem letra (ou ainda não lida). */
    val lyricSync: Sync? get() = mainFacts?.sync
    /** O app não consegue ler a letra principal ("Unknown format"). */
    val unknownFormat get() = mainFacts?.unknown == true
    /** A letra principal tem palavras com asteriscos. */
    val censored get() = mainFacts?.censored == true
    /** Alguma das letras foi gravada por este app. */
    val byApp get() = ttmlFacts?.byApp == true || lrcFacts?.byApp == true

    val base get() = name.substringBeforeLast('.')

    /** Nome sem o número da faixa no começo ("07 - Viva La Vida - Coldplay" → "Viva La Vida - Coldplay"). */
    val title by lazy { base.replace(TRACK_NUMBER, "").ifEmpty { base } }

    /** Chave do álbum (a pasta da música). */
    val albumKey by lazy { "$tree|$dirId" }
    /** Chave da música (pasta mãe + id), montada uma vez (era refeita várias vezes por linha). */
    val key by lazy { "$tree|$docId" }
    val albumName get() = folder.substringAfterLast("  ·  ")
    val artistName get() = if ("  ·  " in folder) folder.substringBefore("  ·  ") else ""

    val hasLyrics get() = ttmlId != null || lrcId != null

    /** Título e pasta sem acentos e em minúsculas, calculado uma vez, para a busca e a ordem. */
    val searchText by lazy { norm(title + "\n" + folder) }
    /** Nome do álbum e do artista sem acentos e em minúsculas, calculados uma vez (agrupar e ordenar a lista). */
    val albumSort by lazy { norm(albumName) }
    val artistSort by lazy { norm(artistName.ifEmpty { "Unknown artist" }) }

    companion object {
        private val MARKS = Regex("\\p{M}")
        private val TRACK_NUMBER = Regex("""^\d{1,3}\s*[-.]\s*""")
        fun norm(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(MARKS, "")
    }
}

enum class State { PENDING, WORKING, TTML, LRC, HAS_LRC, NONE, NOT_FIXED, INSTRUMENTAL, ERROR }

/**
 * Filtro da lista (um por vez).
 * [slow]: depende de abrir as letras ([TrackInfoReader]); até a leitura terminar, o chip mostra um
 * indicador de carregamento. [hideEmpty]: o chip some quando não há nenhuma música.
 */
class Filter(val key: String, val label: String, val slow: Boolean = false, val hideEmpty: Boolean = false, val test: (Track) -> Boolean) {
    companion object {
        val ALL = Filter("all", "All") { true }
        val WITH = Filter("with", "With lyrics", hideEmpty = true) { it.hasLyrics }
        val WITHOUT = Filter("missing", "Missing", hideEmpty = true) { !it.hasLyrics }
        val ERRORS = Filter("errors", "Errors", hideEmpty = true) { it.state == State.ERROR }
        val TTML = Filter("ttml", "TTML", hideEmpty = true) { it.ttmlId != null }
        val LRC = Filter("lrc", "LRC", hideEmpty = true) { it.lrcId != null }
        val BOTH = Filter("both", "Both", hideEmpty = true) { it.ttmlId != null && it.lrcId != null }
        val WORD = Filter("word", "Word-synced", slow = true, hideEmpty = true) { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.WORD }
        val LINE = Filter("line", "Line-synced", slow = true, hideEmpty = true) { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.LINE }
        val PLAIN = Filter("plain", "Plain lyrics", slow = true, hideEmpty = true) { it.lyricsRead && !it.unknownFormat && it.lyricSync == Sync.NONE }
        val UNKNOWN = Filter("unknown", "Unknown format", slow = true, hideEmpty = true) { it.lyricsRead && it.unknownFormat }
        val CENSORED = Filter("censored", "Censored", slow = true, hideEmpty = true) { it.lyricsRead && it.censored }

        /** Filtros fixos, na ordem dos chips. Os filtros por pasta vêm depois ([folder]). */
        val FIXED = listOf(ALL, WITH, WITHOUT, ERRORS, TTML, LRC, BOTH, WORD, LINE, PLAIN, UNKNOWN, CENSORED)

        /** Só as músicas de uma das pastas escolhidas. */
        fun folder(f: MusicFolder) = Filter("folder:" + f.docId, f.name, hideEmpty = true) { it.root == f.docId }
    }
}

/** Ordem dos álbuns. [natural]: direção usada ao escolher a opção (true = crescente). */
enum class Sort(val key: String, val label: String, val natural: Boolean) {
    ALBUM("album", "Name", true),
    ARTIST("artist", "Artist", true),
    MODIFIED("modified", "Date modified", false),
    MISSING("missing", "Most missing lyrics", false),
    SONGS("songs", "Most songs", false);

    companion object {
        fun of(key: String?) = values().firstOrNull { it.key == key } ?: ALBUM
    }
}

/**
 * Lista agrupada por álbum (ou, com [byArtist], por artista → álbum → música): cada grupo é um
 * cabeçalho com capa, nome e quantas músicas têm letra; tocar abre ou fecha o que está dentro, com
 * uma animação curta. Cada nível aninhado tem um pequeno recuo à esquerda. Com uma busca digitada,
 * os grupos com resultado abrem sozinhos. Tocar numa música com letra abre a prévia.
 */
class TrackAdapter(
    private val ui: Ui,
    private val all: List<Track>,
    private val covers: CoverLoader,
    private val onSongClick: (Track) -> Unit,
) : BaseAdapter() {

    private sealed class Row {
        /** Artista ou álbum. [parent]: chave do grupo de cima (null no primeiro nível). */
        class Group(val key: String, val tracks: List<Track>, val depth: Int, val artist: Boolean, val parent: String?) : Row()
        /** [grand]: grupo acima do álbum (o artista, na lista por artista), ou null. */
        class Song(val track: Track, val depth: Int, val parent: String, val grand: String? = null) : Row()
    }

    /** Filtro escolhido (só um por vez). */
    var filter = Filter.ALL
        set(v) { field = v; refresh() }

    var query = ""
        set(v) { field = v.trim(); normQuery = Track.norm(field); refresh() }
    private var normQuery = ""

    var sort = Sort.ALBUM
        set(v) { field = v; refresh() }
    /** Crescente: A→Z, mais antigo primeiro, menos músicas (ou menos letras faltando) primeiro. */
    var ascending = true
        set(v) { field = v; refresh() }
    /** Lista por artista (Tweaks): artista → álbuns → músicas. */
    var byArtist = false
        set(v) { field = v; refresh() }
    /**
     * Ordem usada de fato: com a lista por artista, a opção Artist some do menu e, se era a
     * escolhida, a lista fica por nome (a preferência guardada não muda).
     */
    val effectiveSort get() = if (byArtist && sort == Sort.ARTIST) Sort.ALBUM else sort

    private val expanded = mutableSetOf<String>()
    private var rows: List<Row> = emptyList()
    /** Grupo que acabou de abrir e quando: as linhas de dentro dele entram com animação. */
    private var openedKey: String? = null
    private var openedAt = 0L
    /**
     * Linhas que já entraram com a animação desde que [openedKey] abriu. A lista é redesenhada
     * várias vezes por segundo enquanto a sincronia é lida em segundo plano; sem isto, cada
     * redesenho recomeçava a animação do zero e as linhas novas piscavam ou ficavam em branco.
     */
    private val animated = HashSet<String>()

    // ---------------------------------------------------------------- seleção
    /** Lista da tela (para animar as linhas que mudam de lugar ao abrir ou fechar um grupo, em [flip]). */
    var listView: android.widget.ListView? = null

    /**
     * Abre ou fecha um grupo com animação: guarda onde cada linha visível estava, aplica [change] e,
     * no próximo desenho, faz cada linha que mudou de lugar deslizar da posição antiga para a nova.
     * Assim as linhas abaixo do grupo descem (ou sobem) junto com as que entram ou saem, em vez de
     * pular de uma vez. Linhas que vêm de fora da tela acompanham o maior deslocamento.
     */
    private fun flip(change: () -> Unit) {
        val lv = listView
        if (lv == null || !lv.isLaidOut) { change(); flushPending(); return }
        val before = HashMap<String, Int>()
        for (i in 0 until lv.childCount) {
            val c = lv.getChildAt(i)
            (c.getTag(R.id.anim_row) as? String)?.let { before[it] = c.top }
        }
        pendingIn.clear()
        flipPending = true
        change()
        lv.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                lv.viewTreeObserver.removeOnPreDrawListener(this)
                flipPending = false
                val moved = ArrayList<Pair<View, Int>>()
                var maxDy = 0
                var firstMovedTop = Int.MAX_VALUE
                for (i in 0 until lv.childCount) {
                    val c = lv.getChildAt(i)
                    val old = before[c.getTag(R.id.anim_row) as? String ?: continue] ?: continue
                    val dy = old - c.top
                    if (dy == 0) continue
                    moved += c to dy
                    if (kotlin.math.abs(dy) > kotlin.math.abs(maxDy)) maxDy = dy
                    firstMovedTop = minOf(firstMovedTop, c.top)
                }
                // Fechando: linhas que estavam fora da tela, abaixo, sobem junto com as outras
                if (maxDy > 0) for (i in 0 until lv.childCount) {
                    val c = lv.getChildAt(i)
                    val k = c.getTag(R.id.anim_row) as? String ?: continue
                    if (k !in before && c.top > firstMovedTop) moved += c to maxDy
                }
                // Duração fixa, qualquer que seja o número de linhas
                val ms = ANIM_MS
                val until = android.os.SystemClock.uptimeMillis() + ms
                for ((c, dy) in moved) {
                    c.animate().cancel()
                    c.alpha = 1f
                    c.translationY = dy.toFloat()
                    c.setTag(R.id.move_until, until)
                    c.animate().translationY(0f).setStartDelay(0).setDuration(ms).setInterpolator(EASE).start()
                }
                // Linhas novas: todas ao mesmo tempo, junto com o deslize (com o cache, não há o que esperar)
                val ins = pendingIn.filter { it.parent === lv }
                pendingIn.clear()
                for (c in ins) enter(c, 0, ms)
                return true
            }
        })
    }

    /** Um flip vai rodar no próximo desenho (as linhas novas esperam por ele em [pendingIn]). */
    private var flipPending = false
    private val pendingIn = ArrayList<View>()

    /** Entrada de uma linha nova: fade e um deslize curto de cima, com a mesma curva do flip. */
    private fun enter(v: View, delay: Long, ms: Long) {
        v.animate().cancel()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(maxOf(MIN_MS / 2, ms)).setInterpolator(EASE).start()
    }

    /** Começa na hora as entradas que esperavam um flip que não vai rodar. */
    private fun flushPending() {
        flipPending = false
        for (v in pendingIn) enter(v, 0, MIN_MS)
        pendingIn.clear()
    }

    /** Músicas selecionadas (chave = pasta mãe + id da música). Vazio = nada selecionado. */
    val selected = linkedSetOf<String>()
    /** Chamado quando um álbum (ou artista) é aberto (a tela passa as músicas para a frente da leitura). */
    var onAlbumOpened: (List<Track>) -> Unit = {}
    /** Chamado quando a seleção muda (a tela atualiza a barra e os botões). */
    var onSelectionChanged: () -> Unit = {}
    /** Se pode selecionar agora (durante o download, não). */
    var canSelect: () -> Boolean = { true }
    val selecting get() = selected.isNotEmpty()

    fun keyOf(t: Track) = t.key
    fun selectedTracks() = all.filter { keyOf(it) in selected }
    /** Músicas que aparecem na lista agora (filtro e busca de agora); sem filtro nem busca, todas. */
    fun visibleTracks() = all.filter { matches(it) }
    /** Há filtro ou busca: a lista mostra só parte das músicas. */
    val narrowed get() = filter.key != Filter.ALL.key || normQuery.isNotEmpty()

    fun clearSelection() { selected.clear(); refresh(); onSelectionChanged() }

    /** Seleciona todas as músicas visíveis (com o filtro e a busca de agora). */
    fun selectAllVisible() { all.filter { matches(it) }.forEach { selected += keyOf(it) }; refresh(); onSelectionChanged() }

    private fun toggle(t: Track) {
        if (!canSelect()) return
        if (!selected.remove(keyOf(t))) selected += keyOf(t)
        refresh(); onSelectionChanged()
    }

    /** Marca ou desmarca o grupo inteiro (só as músicas visíveis com o filtro e a busca). */
    private fun toggleGroup(tracks: List<Track>) {
        if (!canSelect()) return
        val shown = tracks.filter { matches(it) }
        if (shown.all { keyOf(it) in selected }) shown.forEach { selected.remove(keyOf(it)) }
        else shown.forEach { selected += keyOf(it) }
        refresh(); onSelectionChanged()
    }

    private fun matchesQuery(t: Track) = normQuery.isEmpty() || t.searchText.contains(normQuery)

    private fun matches(t: Track) = matchesQuery(t) && filter.test(t)

    /** O número de cada filtro de [filters], numa passada só pela lista (a busca é conferida uma vez por música). */
    fun counts(filters: List<Filter>): IntArray {
        val out = IntArray(filters.size)
        for (t in all) {
            if (!matchesQuery(t)) continue
            for (i in filters.indices) if (filters[i].test(t)) out[i]++
        }
        return out
    }

    private fun artistOf(t: Track) = t.artistName.ifEmpty { "Unknown artist" }

    /**
     * Grupos na ordem escolhida. [name] dá o nome usado no desempate (sempre de A a Z) e na ordem
     * por nome.
     */
    private fun sorted(groups: Map<String, List<Track>>, name: (List<Track>) -> String): List<Map.Entry<String, List<Track>>> {
        // As chaves de cada grupo são calculadas uma vez antes de ordenar (antes, o comparador
        // tirava acentos e contava músicas a cada comparação, milhares de vezes por atualização)
        class Keyed(val e: Map.Entry<String, List<Track>>, val name: String, val primary: Comparable<*>)
        val keyed = groups.entries.map { e ->
            val g = e.value
            Keyed(e, name(g), when (effectiveSort) {
                Sort.ALBUM -> name(g)
                Sort.ARTIST -> g.first().artistSort
                Sort.MODIFIED -> g.maxOf { it.mtime }
                Sort.MISSING -> g.count { !it.hasLyrics }
                Sort.SONGS -> g.size
            })
        }
        @Suppress("UNCHECKED_CAST")
        val byPrimary = Comparator<Keyed> { a, b -> (a.primary as Comparable<Any>).compareTo(b.primary) }
        val byName = compareBy<Keyed> { it.name }
        return keyed.sortedWith((if (ascending) byPrimary else byPrimary.reversed()).then(byName)).map { it.e }
    }

    fun refresh() {
        val out = mutableListOf<Row>()
        val open = query.isNotEmpty()
        fun albums(tracks: List<Track>, depth: Int, parent: String?) {
            for ((key, group) in sorted(tracks.groupBy { it.albumKey }) { it.first().albumSort }) {
                val shown = group.filter { matches(it) }
                if (shown.isEmpty()) continue
                out += Row.Group(key, group, depth, false, parent)
                if (key in expanded || open) shown.forEach { out += Row.Song(it, depth + 1, key, parent) }
            }
        }
        if (byArtist) {
            for ((key, group) in sorted(all.groupBy { "artist:" + it.artistSort }) { it.first().artistSort }) {
                if (group.none { matches(it) }) continue
                out += Row.Group(key, group, 0, true, null)
                if (key in expanded || open) albums(group, 1, key)
            }
        } else albums(all, 0, null)
        rows = out
        notifyDataSetChanged()
    }

    override fun getCount() = rows.size
    override fun getItem(position: Int): Any = rows[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getViewTypeCount() = 2
    override fun getItemViewType(position: Int) = if (rows[position] is Row.Group) 0 else 1

    /**
     * Linhas montadas antes de serem precisas ([prewarm]): na primeira vez que um grupo abre, a
     * lista usa estas em vez de criar todas as linhas novas no meio da animação.
     */
    private val spareGroups = ArrayList<View>()
    private val spareSongs = ArrayList<View>()

    /** Monta linhas de reserva aos poucos, quando a tela está parada. Chame depois do scan. */
    fun prewarm() {
        val first = all.firstOrNull() ?: return
        android.os.Looper.myQueue().addIdleHandler {
            when {
                spareSongs.size < SPARE_SONGS -> spareSongs += songView(first, 1, null)
                spareGroups.size < SPARE_GROUPS -> spareGroups += groupView(Row.Group(first.albumKey, listOf(first), 1, false, null), null)
            }
            spareSongs.size < SPARE_SONGS || spareGroups.size < SPARE_GROUPS
        }
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val r = rows[position]
        val v = when (r) {
            is Row.Group -> groupView(r, convertView ?: spareGroups.removeLastOrNull())
            is Row.Song -> songView(r.track, r.depth, convertView ?: spareSongs.removeLastOrNull())
        }
        // Linhas do grupo que acabou de abrir (inclusive as de um álbum já aberto dentro do artista):
        // entram com fade e um deslize leve, uma vez só cada
        val rowKey = when (r) { is Row.Group -> "g:" + r.key; is Row.Song -> "s:" + keyOf(r.track) }
        val inside = openedKey != null && when (r) {
            is Row.Group -> r.parent == openedKey
            is Row.Song -> r.parent == openedKey || r.grand == openedKey
        }
        val showing = v.getTag(R.id.anim_row) == rowKey
        v.setTag(R.id.anim_row, rowKey)
        val now = android.os.SystemClock.uptimeMillis()
        if (inside && now - openedAt < ANIM_MS && animated.add(rowKey)) {
            v.animate().cancel()
            v.alpha = 0f; v.translationY = -ui.dp(10).toFloat()
            // Com o flip em andamento, ele começa a entrada (todas juntas, com a duração do
            // deslize); senão (linha que apareceu rolando a lista logo depois), entra na hora
            if (flipPending) pendingIn += v else enter(v, 0, MIN_MS)
        } else if (inside && rowKey in animated && showing) {
            // A mesma linha, no mesmo lugar, ainda entrando: deixa a animação terminar
        } else if (showing && (v.getTag(R.id.move_until) as? Long ?: 0L) > now) {
            // A mesma linha ainda deslizando para o lugar novo ([flip]): deixa terminar
        } else if (v.alpha != 1f || v.translationY != 0f) {
            v.animate().cancel(); v.alpha = 1f; v.translationY = 0f
        }
        return v
    }

    // ---------------------------------------------------------------- cabeçalho do grupo (artista ou álbum)

    private class GroupHolder(val row: LinearLayout, val cover: ImageView, val title: TextView, val sub: TextView, val pill: LinearLayout, val chevron: ImageView) {
        var lastKey: String? = null
    }

    private fun groupView(r: Row.Group, convertView: View?): View {
        val p = ui.p
        // Moldura com recuo à esquerda conforme o nível (artista → álbum)
        val outer = convertView ?: android.widget.FrameLayout(ui.ctx).apply {
            val row = ui.horizontal().apply {
                background = ui.rounded(p.surface, 20)
                setPadding(ui.dp(10), ui.dp(10), ui.dp(12), ui.dp(10))
            }
            val cover = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(ui.dp(52), ui.dp(52))
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.dp(12).toFloat())
                }
                clipToOutline = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val title = ui.text("", 15.5f, p.onSurface, ui.medium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val sub = ui.text("", 13f, p.onSurfaceVariant).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val pill = ui.horizontal()
            val chevron = ui.iconButton(R.drawable.ic_chevron_right, p.onSurfaceVariant, "Open or close", 0x00000000, 40).apply { background = null }
            row.addView(cover); row.addView(ui.hgap(14))
            row.addView(ui.vertical().apply { addView(title); addView(sub) }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(pill); row.addView(ui.hgap(6)); row.addView(chevron)
            addView(row, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            tag = GroupHolder(row, cover, title, sub, pill, chevron)
        }
        outer.setPadding(ui.dp(INDENT * r.depth), 0, 0, 0)
        val h = outer.tag as GroupHolder
        val row = h.row
        val first = r.tracks.first()
        val withLyrics = r.tracks.count { it.hasLyrics }
        val open = r.key in expanded || query.isNotEmpty()
        val counts = "$withLyrics of ${r.tracks.size} with lyrics"
        if (r.artist) {
            h.title.text = artistOf(first)
            val albums = r.tracks.map { it.albumKey }.distinct().size
            h.sub.text = "${if (albums == 1) "1 album" else "$albums albums"}  ·  $counts"
        } else {
            h.title.text = first.albumName
            h.sub.text = if (first.artistName.isEmpty() || r.depth > 0) counts else "${first.artistName}  ·  $counts"
        }
        // Seta: gira com animação quando o mesmo grupo abre ou fecha
        val target = if (open) 90f else 0f
        if (h.lastKey == r.key && h.chevron.rotation != target) h.chevron.animate().rotation(target).setDuration(ANIM_MS).setInterpolator(EASE).start()
        else { h.chevron.animate().cancel(); h.chevron.rotation = target }
        h.lastKey = r.key
        // Etiqueta de estado durante o download (baixando agora ou com erro)
        h.pill.removeAllViews()
        when {
            r.tracks.any { it.state == State.WORKING } -> h.pill.addView(ui.pill("Downloading", Tone(p.primaryContainer, p.onPrimaryContainer)))
            r.tracks.any { it.state == State.ERROR } -> h.pill.addView(ui.pill("${r.tracks.count { it.state == State.ERROR }} errors", Tone(p.errorContainer, p.error)))
        }
        // Capa: a do álbum (no artista, a do primeiro álbum)
        covers.load(first.albumKey, first.tree, first.coverId, first.docId, h.cover, placeholder = {
            // Sem capa (ou ainda carregando): nota musical num quadrado claro
            h.cover.setImageDrawable(ui.ctx.getDrawable(R.drawable.ic_music)!!.mutate().apply { setTint(p.onSurfaceVariant) })
            h.cover.background = ui.rounded(p.surfaceVariant, 12)
            h.cover.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
        }) { bmp ->
            h.cover.setPadding(0, 0, 0, 0); h.cover.background = null
            h.cover.setImageBitmap(bmp)
        }
        // Seleção do grupo: todo marcado = fundo de destaque; parte marcada = etiqueta com o número
        val shown = r.tracks.filter { matches(it) }
        val sel = shown.count { keyOf(it) in selected }
        val allSel = sel > 0 && sel == shown.size
        fill(row, if (allSel) p.primaryContainer else p.surface, 20)
        if (sel > 0 && !allSel) { h.pill.removeAllViews(); h.pill.addView(ui.pill("$sel selected", Tone(p.primaryContainer, p.onPrimaryContainer))) }
        if (allSel) { h.pill.removeAllViews(); h.pill.addView(ui.icon(R.drawable.ic_check, p.onPrimaryContainer, 22)) }
        val expand = {
            if (query.isEmpty()) {
                if (!expanded.remove(r.key)) {
                    expanded += r.key
                    openedKey = r.key; openedAt = android.os.SystemClock.uptimeMillis()
                    animated.clear()
                    onAlbumOpened(shown)
                    flip { refresh() }
                } else {
                    openedKey = null
                    animated.clear()
                    flip { refresh() }
                }
            }
        }
        h.chevron.setOnClickListener { expand() }
        row.contentDescription = "${h.title.text}, ${h.sub.text}, " + (if (open) "expanded" else "collapsed") +
            (if (allSel) ", selected" else if (sel > 0) ", $sel selected" else "") + ". Long press to select"
        // Toque: abre/fecha (ou, selecionando, marca o grupo). Toque longo: marca o grupo inteiro.
        row.setOnClickListener { if (selecting) toggleGroup(r.tracks) else expand() }
        row.setOnLongClickListener { if (!canSelect()) return@setOnLongClickListener false; it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); toggleGroup(r.tracks); true }
        return outer
    }

    // ---------------------------------------------------------------- música

    private class SongHolder(val badge: ImageView, val byApp: TextView, val title: TextView, val status: TextView, val tags: LinearLayout, val ttml: LyricTag, val lrc: LyricTag, val instr: TextView, val edit: ImageView) {
        var lastKey: String? = null
        var lastState: State? = null
    }

    /** Cor de uma letra pela sincronia, qualquer que seja o formato: verde, azul ou laranja. */
    private fun syncTone(s: Sync?): Tone {
        val p = ui.p
        return when (s) {
            Sync.WORD -> Tone(p.successContainer, p.success)
            Sync.LINE -> Tone(p.infoContainer, p.info)
            Sync.NONE -> Tone(p.warningContainer, p.warning)
            null -> Tone(p.surfaceVariant, p.onSurfaceVariant)
        }
    }

    /**
     * Etiqueta de uma letra: o formato (TTML ou LRC) e, ao lado, a sincronia ("Word synced",
     * "Line synced" ou "Plain lyrics"), na cor da sincronia. Enquanto a sincronia não chega, um
     * traço no lugar dela pisca de leve; quando chega, o texto entra com uma animação curta.
     */
    private inner class LyricTag(format: String) {
        val box: LinearLayout = ui.horizontal().apply { setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4)) }
        private val name: TextView = ui.text(format, 12.5f, ui.p.onSurfaceVariant, ui.medium)
        private val sync: TextView = ui.text("", 12.5f, ui.p.onSurfaceVariant)
        private val dot: TextView = ui.text("·", 12.5f, ui.p.onSurfaceVariant, ui.medium)
        private val placeholder = View(ui.ctx)
        private val pulse = android.animation.ObjectAnimator.ofFloat(placeholder, "alpha", 0.35f, 1f).apply {
            duration = 650
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
        }
        private var key: String? = null
        private var lastTone: Tone? = null
        /** Texto mostrado agora (para animar quando a sincronia chega); null enquanto não se sabe. */
        private var shown: String? = null

        init {
            // O pulso só roda com a linha na tela: linhas fora dela (recicladas ou de reserva)
            // continuavam pulsando para sempre e seguravam a tela na memória
            box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { if (placeholder.visibility == View.VISIBLE && box.visibility == View.VISIBLE) pulse.start() }
                override fun onViewDetachedFromWindow(v: View) { pulse.cancel() }
            })
            box.addView(name)
            box.addView(dot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.dp(5); rightMargin = ui.dp(5) })
            box.addView(sync)
            box.addView(placeholder, LinearLayout.LayoutParams(ui.dp(58), ui.dp(8)))
        }

        /**
         * Mostra a etiqueta da música [trackKey]; [present] = a música tem este tipo de letra.
         * [facts] null = ainda não lida; formato desconhecido fica em cinza ("Unknown format").
         */
        fun bind(trackKey: String, present: Boolean, facts: Track.Facts?) {
            if (!present) { box.visibility = View.GONE; pulse.cancel(); key = trackKey; shown = null; return }
            box.visibility = View.VISIBLE
            val value = facts?.sync
            val text = facts?.let { if (it.unknown) "Unknown format" else label(it.sync) }
            val tone = if (facts?.unknown == true) syncTone(null) else syncTone(value)
            // As cores só são trocadas quando mudam (a lista é redesenhada várias vezes por segundo)
            if (tone != lastTone) {
                lastTone = tone
                box.background = ui.rounded(tone.container, 50)
                name.setTextColor(tone.content)
                dot.setTextColor(ui.alpha(tone.content, 0.6f))
                sync.setTextColor(ui.alpha(tone.content, 0.85f))
                placeholder.background = ui.rounded(ui.alpha(tone.content, 0.3f), 50)
            }
            if (text == null) {
                sync.visibility = View.GONE
                placeholder.visibility = View.VISIBLE
                if (!pulse.isStarted && box.isAttachedToWindow) pulse.start()
            } else {
                pulse.cancel()
                placeholder.visibility = View.GONE
                sync.visibility = View.VISIBLE
                sync.text = text
                // Chegou agora (na mesma música): entra deslizando de leve
                if (key == trackKey && shown == null) {
                    sync.alpha = 0f; sync.translationX = -ui.dp(6).toFloat()
                    sync.animate().alpha(1f).translationX(0f).setDuration(220).start()
                } else {
                    sync.animate().cancel(); sync.alpha = 1f; sync.translationX = 0f
                }
            }
            key = trackKey; shown = text
        }
    }

    /**
     * Fundo do card, sem o círculo de toque. Só troca quando a cor muda: antes, cada atualização
     * da lista (como depois de tocar para abrir um álbum) trocava o fundo de todos os cards, e eles
     * piscavam.
     */
    private fun fill(row: View, color: Int, radiusDp: Int) {
        if (row.getTag(R.id.tone_now) == color) return
        row.setTag(R.id.tone_now, color)
        row.background = ui.rounded(color, radiusDp)
    }

    private fun label(s: Sync) = when (s) {
        Sync.WORD -> "Word synced"
        Sync.LINE -> "Line synced"
        Sync.NONE -> "Plain lyrics"
    }

    private fun songView(t: Track, depth: Int, convertView: View?): View {
        val p = ui.p
        // O bloco da música fica dentro de uma moldura com recuo à esquerda: parece "dentro" do álbum
        val outer = convertView ?: android.widget.FrameLayout(ui.ctx).apply {
            val inner = ui.horizontal().apply {
            background = ui.rounded(p.surface, 18)
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10))
            gravity = android.view.Gravity.TOP
            val badge = ui.badge(R.drawable.ic_music, Tone(p.surfaceVariant, p.onSurfaceVariant), 34, 18)
            val title = ui.text("", 15f, p.onSurface, ui.medium).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val status = ui.text("", 13f, p.onSurfaceVariant, ui.medium).apply { maxLines = 3 }
            val tags = ui.horizontal()
            val ttmlTag = LyricTag("TTML")
            val lrcTag = LyricTag("LRC")
            tags.addView(ttmlTag.box)
            tags.addView(lrcTag.box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.dp(6) })
            // Sem letra e instrumental no LRCLIB: pill rosa
            val instr = ui.pill("Instrumental", Tone(p.pinkContainer, p.pink)).apply { visibility = View.GONE }
            tags.addView(instr)
            // Embaixo do ícone de estado: "by app" quando a letra foi baixada por este app
            val byApp = ui.text("by app", 10f, p.primary, ui.medium).apply {
                background = ui.rounded(ui.alpha(p.primary, 0.12f), 50)
                setPadding(ui.dp(6), ui.dp(1), ui.dp(6), ui.dp(2))
                maxLines = 1
                contentDescription = "Downloaded by TTML Downloader"
                visibility = View.GONE
            }
            addView(ui.vertical().apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                addView(badge)
                addView(byApp, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
            })
            addView(ui.hgap(12))
            addView(ui.vertical().apply {
                addView(title); addView(status)
                addView(tags, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // Lápis à direita: abre a letra em tela cheia (prévia e ajuste de tempo). Botão com fundo
            // próprio e uma sombra leve, para ter relevo; fica inteiro dentro do card (antes, uma
            // margem negativa o levava para o espaço interno do card, que cortava o círculo)
            val edit = ui.iconButton(R.drawable.ic_edit, p.onSurfaceVariant, "Open the lyrics", p.surfaceVariant, 40).apply {
                elevation = ui.dp(3).toFloat()
            }
            addView(edit, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { gravity = android.view.Gravity.CENTER_VERTICAL; leftMargin = ui.dp(8) })
            // A sombra do botão passa um pouco da borda dele: o card não corta
            clipToPadding = false
            clipChildren = false
            tag = SongHolder(badge, byApp, title, status, tags, ttmlTag, lrcTag, instr, edit)
            }
            addView(inner, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            tag = inner
        }
        outer.setPadding(ui.dp(INDENT * depth), 0, 0, 0)
        val row = outer.tag as LinearLayout
        val h = row.tag as SongHolder
        val (icon, tone, label) = look(t)
        h.badge.setImageDrawable(ui.ctx.getDrawable(icon)!!.mutate().apply { setTint(tone.content) })
        (h.badge.background.mutate() as android.graphics.drawable.GradientDrawable).setColor(tone.container)
        h.badge.contentDescription = label
        // Animação curta quando o estado da música muda
        if (h.lastKey == t.docId && h.lastState != null && h.lastState != t.state) {
            h.badge.scaleX = 0.6f; h.badge.scaleY = 0.6f; h.badge.alpha = 0.4f
            h.badge.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start()
        }
        h.lastKey = t.docId; h.lastState = t.state
        h.title.text = t.title
        h.status.visibility = if (t.status.isEmpty()) View.GONE else View.VISIBLE
        h.status.text = t.status
        h.status.setTextColor(if (t.state == State.PENDING) p.onSurfaceVariant else tone.content)
        // Etiquetas TTML e LRC, cada uma com a sincronia (e a cor) do próprio arquivo
        val k = keyOf(t)
        h.ttml.bind(k, t.ttmlId != null, t.ttmlFacts)
        h.lrc.bind(k, t.lrcId != null, t.lrcFacts)
        (h.lrc.box.layoutParams as? LinearLayout.LayoutParams)?.leftMargin = if (t.ttmlId != null) ui.dp(6) else 0
        val instrumental = !t.hasLyrics && (t.instrumental || t.state == State.INSTRUMENTAL)
        h.instr.visibility = if (instrumental) View.VISIBLE else View.GONE
        h.tags.visibility = if (t.hasLyrics || instrumental) View.VISIBLE else View.GONE
        h.byApp.visibility = if (t.byApp) View.VISIBLE else View.GONE
        val hasLyrics = t.ttmlId != null || t.lrcId != null
        val isSel = keyOf(t) in selected
        fill(row, if (isSel) p.primaryContainer else p.surface, 18)
        if (isSel) {
            // Selecionada: o ícone vira um "visto" na cor principal
            h.badge.setImageDrawable(ui.ctx.getDrawable(R.drawable.ic_check)!!.mutate().apply { setTint(p.onPrimary) })
            (h.badge.background.mutate() as android.graphics.drawable.GradientDrawable).setColor(p.primary)
        }
        row.contentDescription = "${t.title}, $label" + (if (isSel) ", selected" else "") + ". Long press to select"
        row.isClickable = true
        // A letra abre pelo lápis (antes, pelo toque no card inteiro). Selecionando, o lápis some e
        // o toque no card marca a música. Toque longo: marca a música.
        h.edit.visibility = if (hasLyrics && !selecting) View.VISIBLE else View.GONE
        h.edit.setOnClickListener { if (selecting) toggle(t) else onSongClick(t) }
        row.setOnClickListener { if (selecting) toggle(t) }
        row.setOnLongClickListener { if (!canSelect()) return@setOnLongClickListener false; it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); toggle(t); true }
        return outer
    }

    /**
     * Ícone, cores e descrição (para leitores de tela) de cada status. Com letra, a cor segue a
     * sincronia da letra principal (a mesma das etiquetas).
     */
    private fun look(t: Track): Triple<Int, Tone, String> {
        val p = ui.p
        val neutral = Tone(p.surfaceVariant, p.onSurfaceVariant)
        val pink = Tone(p.pinkContainer, p.pink)
        val lyrics = if (t.unknownFormat) neutral else syncTone(t.lyricSync)
        return when (t.state) {
            State.PENDING -> when {
                t.ttmlId != null -> Triple(R.drawable.ic_check, lyrics, "has TTML")
                t.lrcId != null -> Triple(R.drawable.ic_lyrics, lyrics, "has LRC")
                t.instrumental -> Triple(R.drawable.ic_music, pink, "instrumental")
                else -> Triple(R.drawable.ic_music, neutral, "no lyrics")
            }
            State.WORKING -> Triple(R.drawable.ic_hourglass, Tone(p.primaryContainer, p.onPrimaryContainer), "downloading")
            State.TTML -> Triple(R.drawable.ic_check, lyrics, "has TTML")
            State.LRC, State.HAS_LRC -> Triple(R.drawable.ic_lyrics, lyrics, "has LRC")
            State.NONE -> Triple(R.drawable.ic_remove, Tone(p.warningContainer, p.warning), "no lyrics found")
            State.NOT_FIXED -> Triple(R.drawable.ic_lyrics, Tone(p.warningContainer, p.warning), "couldn't fix censored words")
            State.INSTRUMENTAL -> Triple(R.drawable.ic_music, pink, "instrumental")
            State.ERROR -> Triple(R.drawable.ic_error, Tone(p.errorContainer, p.error), "error")
        }
    }

    companion object {
        /** Abrir e fechar grupos: duração (fixa) e duração mínima de uma entrada. */
        private const val ANIM_MS = 300L
        private const val MIN_MS = 150L
        /** Linhas de reserva ([prewarm]): mais que as que cabem numa tela. */
        private const val SPARE_SONGS = 16
        private const val SPARE_GROUPS = 8
        /** Curva única para as linhas que entram e as que deslizam (terminam juntas). */
        private val EASE = android.view.animation.DecelerateInterpolator(1.5f)

        /** Recuo à esquerda de cada nível aninhado (dp). */
        private const val INDENT = 28
    }
}
