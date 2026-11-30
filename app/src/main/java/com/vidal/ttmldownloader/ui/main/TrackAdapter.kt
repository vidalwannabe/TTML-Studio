package com.vidal.ttmldownloader.ui.main

import android.graphics.Outline
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.ui.CoverLoader
import com.vidal.ttmldownloader.ui.Tone
import com.vidal.ttmldownloader.ui.Ui

/**
 * Lista agrupada por pasta (ou, com [byTags], pelas tags: artista → álbum → música): cada grupo é um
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

    /** Filtro escolhido entre All, With lyrics e Missing (um por vez). */
    var filter = Filter.ALL
        set(v) { field = v; if (!suppress) changed() }
    /**
     * Chips escolhidos juntos (todos menos All, With lyrics e Missing). Com algum, [filter] fica em
     * All: os do mesmo grupo somam e grupos diferentes se cruzam ([Filter.group]).
     */
    var multi: List<Filter> = emptyList()
        set(v) { field = v; if (!suppress) changed() }
    /** Ordem e direção de uma vez (uma animação só). */
    fun setSort(s: Sort, asc: Boolean) {
        if (s == sort && asc == ascending) return
        val lv = listView
        val apply = { suppress = true; sort = s; ascending = asc; suppress = false; rebuild() }
        if (lv == null || !lv.isLaidOut || !lv.isShown) apply() else { lastFlipAt = android.os.SystemClock.uptimeMillis(); animator.flip(enterNew = true) { apply() } }
    }

    /** Troca os dois de uma vez (um chip só muda a lista uma vez, com uma animação só). */
    fun setFilters(f: Filter, m: List<Filter>) {
        if (f.key == filter.key && m.map { it.key } == multi.map { it.key }) return
        val lv = listView
        val apply = { filterField(f); multiField(m); rebuild() }
        if (lv == null || !lv.isLaidOut || !lv.isShown) apply() else { lastFlipAt = android.os.SystemClock.uptimeMillis(); animator.flip(enterNew = true) { apply() } }
    }
    private fun filterField(f: Filter) { suppress = true; filter = f; suppress = false }
    private fun multiField(m: List<Filter>) { suppress = true; multi = m; suppress = false }
    private var suppress = false

    /** Chaves dos filtros valendo agora. */
    val activeKeys: Set<String> get() = if (multi.isEmpty()) setOf(filter.key) else multi.map { it.key }.toSet()
    /** Algum filtro escolhido depende da leitura das letras (a lista muda enquanto ela anda). */
    val slowFilter get() = filter.slow || multi.any { it.slow }

    var query = ""
        set(v) {
            val t = v.trim(); if (t == field) return; field = t; normQuery = Track.norm(field)
            // Pesquisa nova: todos os grupos abrem de novo
            searchClosed.clear()
            changed()
        }
    /** Grupos fechados à mão durante a pesquisa (com ela, os outros ficam abertos). */
    private val searchClosed = mutableSetOf<String>()
    /** O grupo [key] está aberto: na pesquisa, todos menos os fechados à mão; sem ela, os abertos à mão. */
    private fun isOpen(key: String) = if (query.isNotEmpty()) key !in searchClosed else key in expanded
    private var normQuery = ""

    var sort = Sort.ALBUM
        set(v) { field = v; if (!suppress) changed() }
    /** Crescente: A→Z, mais antigo primeiro, menos músicas (ou menos letras faltando) primeiro. */
    var ascending = true
        set(v) { field = v; if (!suppress) changed() }
    /** "Group using tags" (Tweaks): artista → álbuns → músicas, pelas tags; desligado, um grupo por pasta. */
    var byTags = false
        set(v) { field = v; com.vidal.ttmldownloader.model.Track.useTags = v; invalidate(); refresh() }
    /**
     * Ordem usada de fato: com a lista por artista, a opção Artist some do menu e, se era a
     * escolhida, a lista fica por nome (a preferência guardada não muda).
     */
    val effectiveSort get() = if (byTags && sort == Sort.ARTIST) Sort.ALBUM else sort

    private val expanded = mutableSetOf<String>()
    /** Último ângulo mostrado da seta de cada grupo (0 fechado, 90 aberto). */
    private val chevronAngle = HashMap<String, Float>()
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
    /** Animações de abrir e fechar grupos ([RowAnimator]). */
    private val animator = RowAnimator()
    /** Lista da tela (para animar as linhas que mudam de lugar ao abrir ou fechar um grupo). */
    var listView: android.widget.ListView?
        get() = animator.listView
        set(v) { animator.listView = v }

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
    val narrowed get() = filter.key != Filter.ALL.key || multi.isNotEmpty() || normQuery.isNotEmpty()

    fun clearSelection() { selected.clear(); notifyDataSetChanged(); onSelectionChanged() }

    /** Seleciona todas as músicas visíveis (com o filtro e a busca de agora). */
    fun selectAllVisible() { all.filter { matches(it) }.forEach { selected += keyOf(it) }; notifyDataSetChanged(); onSelectionChanged() }

    /** Laboratório de movimento ([MotionLab]): marca ou desmarca a n-ésima música da lista. */
    fun labToggleSong(n: Int) { rows.filterIsInstance<Row.Song>().getOrNull(n)?.let { toggle(it.track) } }

    private fun toggle(t: Track) {
        if (!canSelect()) return
        if (!selected.remove(keyOf(t))) selected += keyOf(t)
        notifyDataSetChanged(); onSelectionChanged()
    }

    /** Marca ou desmarca o grupo inteiro (só as músicas visíveis com o filtro e a busca). */
    private fun toggleGroup(tracks: List<Track>) {
        if (!canSelect()) return
        val shown = tracks.filter { matches(it) }
        if (shown.all { keyOf(it) in selected }) shown.forEach { selected.remove(keyOf(it)) }
        else shown.forEach { selected += keyOf(it) }
        notifyDataSetChanged(); onSelectionChanged()
    }

    private fun matchesQuery(t: Track) = normQuery.isEmpty() || t.searchText.contains(normQuery)

    private fun matches(t: Track) = matchesQuery(t) && matchesFilter(t)

    private fun matchesFilter(t: Track): Boolean {
        val m = multi
        if (m.isEmpty()) return filter.test(t)
        return m.groupBy { it.group }.values.all { g -> g.any { it.test(t) } }
    }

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

    /**
     * Grupos já agrupados e ordenados, guardados entre uma atualização e outra. Antes, cada
     * atualização (tocar numa música, cada mudança de estado durante o download, cada passo da
     * leitura) reagrupava e reordenava a biblioteca inteira; agora isso só acontece quando as
     * músicas, a ordem ou a lista por artista mudam ([invalidate] depois do scan). Com a ordem
     * "Most missing lyrics", que muda durante o download, a ordem é refeita a cada vez.
     */
    private var groupsKey: List<Any?>? = null
    private var albumGroups: List<Map.Entry<String, List<Track>>> = emptyList()
    private var artistGroups: List<Pair<Map.Entry<String, List<Track>>, List<Map.Entry<String, List<Track>>>>> = emptyList()
    private var version = 0

    /** As músicas mudaram (scan): os grupos são refeitos na próxima atualização. */
    fun invalidate() { version++ }

    /**
     * Grupos de álbum. Agrupando por tags, as músicas de cada álbum seguem a ordem das faixas da tag
     * (disco e faixa); as sem número vão para o fim, pelo nome do arquivo.
     */
    private fun albumsOf(tracks: List<Track>): List<Map.Entry<String, List<Track>>> {
        val groups = tracks.groupBy { it.albumKey }
        val ordered = if (!byTags) groups else groups.mapValues { (_, g) ->
            g.sortedWith(compareBy<Track>({ it.media?.disc ?: Int.MAX_VALUE }, { it.media?.number ?: Int.MAX_VALUE }, { it.name.lowercase() }))
        }
        return sorted(ordered) { it.first().albumSort }
    }

    /** Nome da música na lista: com tags, "1 • Título", com a bolinha menor que o texto. */
    private fun titleText(t: Track): CharSequence {
        val s = t.shownTitle
        val dot = s.indexOf(" • ")
        if (dot <= 0 || t.media?.number == null) return s
        return android.text.SpannableString(s).apply {
            setSpan(android.text.style.RelativeSizeSpan(0.6f), dot + 1, dot + 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun regroup() {
        val key = listOf(version, all.size, all.firstOrNull()?.let { System.identityHashCode(it) }, all.lastOrNull()?.let { System.identityHashCode(it) }, effectiveSort, ascending, byTags)
        if (key == groupsKey && effectiveSort != Sort.MISSING) return
        groupsKey = key
        if (byTags) {
            artistGroups = sorted(all.groupBy { "artist:" + it.artistSort }) { it.first().artistSort }.map { it to albumsOf(it.value) }
            albumGroups = emptyList()
        } else {
            albumGroups = albumsOf(all)
            artistGroups = emptyList()
        }
    }

    /**
     * A lista mudou de conteúdo (filtro, busca, ordem): as linhas que continuam deslizam para o
     * lugar novo e as que chegam entram com fade, em vez de a lista trocar de uma vez.
     */
    private fun changed() {
        if (holding) return
        val lv = listView
        if (lv == null || !lv.isLaidOut || !lv.isShown) { rebuild(); return }
        lastFlipAt = android.os.SystemClock.uptimeMillis()
        animator.flip(enterNew = true) { rebuild() }
    }

    fun refresh() {
        if (holding) { notifyDataSetChanged(); return }
        // Lista vazia ganhando músicas (fim do scan, pastas novas): as linhas entram com fade e um
        // deslize curto, uma depois da outra, em vez de surgirem de uma vez
        val lv = listView
        if (rows.isEmpty() && !refreshing && lv != null && lv.isLaidOut && lv.isShown && all.isNotEmpty()) {
            refreshing = true
            try { animator.flip(enterNew = true) { rebuild() } } finally { refreshing = false }
            return
        }
        // Lista vazia ganhando músicas antes de a tela estar montada (abrindo o app): entra no primeiro desenho
        val firstFill = rows.isEmpty() && all.isNotEmpty() && lv != null && !lv.isLaidOut
        rebuild()
        if (firstFill && rows.isNotEmpty()) animator.entranceOnFirstDraw()
    }

    /** Atualiza a lista animando a mudança (fim do scan, tags lidas): as linhas deslizam e as novas entram. */
    fun refreshAnimated() = changed()

    /**
     * Fim do scan, esperando as tags e as capas: as linhas ficam como estão (vazias, na primeira
     * abertura) e nada as refaz, nem a leitura da sincronia em segundo plano. Sem isso, a lista
     * aparecia agrupada pelas pastas e se refazia logo depois com as tags e as capas novas.
     */
    var holding = false

    /**
     * Primeira música de cada um dos [n] primeiros grupos, na ordem que a lista vai mostrar: as
     * capas das linhas que aparecem primeiro (no artista, a do primeiro álbum).
     */
    fun leadTracks(n: Int): List<Track> {
        regroup()
        val groups = if (byTags) artistGroups.map { it.first.value } else albumGroups.map { it.value }
        return groups.asSequence().filter { g -> g.any { matches(it) } }.take(n).map { it.first() }.toList()
    }

    private var refreshing = false

    private fun rebuild() {
        if (holding) { notifyDataSetChanged(); return }
        regroup()
        val out = mutableListOf<Row>()
        fun albums(groups: List<Map.Entry<String, List<Track>>>, depth: Int, parent: String?) {
            for ((key, group) in groups) {
                val shown = group.filter { matches(it) }
                if (shown.isEmpty()) continue
                out += Row.Group(key, group, depth, false, parent)
                if (isOpen(key)) shown.forEach { out += Row.Song(it, depth + 1, key, parent) }
            }
        }
        if (byTags) {
            for ((artist, albumsInside) in searchRanked()) {
                val (key, group) = artist
                if (group.none { matches(it) }) continue
                out += Row.Group(key, group, 0, true, null)
                if (isOpen(key)) albums(albumRanked(albumsInside), 1, key)
            }
        } else albums(albumGroups, 0, null)
        rows = out
        notifyDataSetChanged()
    }

    /**
     * Pesquisa com "Group using tags": primeiro os artistas cujo nome tem o termo, depois os que têm
     * um álbum com ele e por último os que só têm músicas com ele. Dentro de cada parte, a ordem
     * escolhida continua (a ordenação é estável).
     */
    private fun searchRanked() = if (normQuery.isEmpty()) artistGroups else artistGroups.sortedBy { (artist, albumsInside) ->
        when {
            artist.value.first().artistSort.contains(normQuery) -> 0
            albumsInside.any { it.value.first().albumSort.contains(normQuery) } -> 1
            else -> 2
        }
    }

    /** Álbuns de um artista na pesquisa: os que têm o termo no nome primeiro. */
    private fun albumRanked(albums: List<Map.Entry<String, List<Track>>>) =
        if (normQuery.isEmpty()) albums else albums.sortedBy { if (it.value.first().albumSort.contains(normQuery)) 0 else 1 }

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
        val segment = segmentOf(position)
        val v = when (r) {
            is Row.Group -> groupView(r, convertView ?: spareGroups.removeLastOrNull(), segment)
            is Row.Song -> songView(r.track, r.depth, convertView ?: spareSongs.removeLastOrNull(), segment)
        }
        // Espaço acima: pequeno dentro de um grupo, maior entre grupos (a lista não tem divisória)
        val top = ui.dp(if (position == 0) 8 else if (segment == 0 || segment == 1) Ui.GROUPS_GAP else Ui.GROUP_GAP)
        if (v.paddingTop != top) v.setPadding(v.paddingLeft, top, v.paddingRight, v.paddingBottom)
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
        if (inside && now - openedAt < RowAnimator.ANIM_MS && animated.add(rowKey)) {
            v.animate().cancel()
            v.alpha = 0f; v.translationY = -ui.dp(10).toFloat()
            // Com o flip em andamento, ele começa a entrada (todas juntas, com a duração do
            // deslize); senão (linha que apareceu rolando a lista logo depois), entra na hora
            if (animator.pending) animator.pendingIn += v else animator.enter(v, 0, RowAnimator.MIN_MS)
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

    private class GroupHolder(val row: LinearLayout, val cover: ImageView, val title: TextView, val sub: TextView, val match: TextView, val pill: LinearLayout, val chevron: ImageView) {
        var lastPill = ""
        var lastKey: String? = null
    }

    private fun groupView(r: Row.Group, convertView: View?, segment: Int = 0): View {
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
            // Terceira linha, só com um filtro escolhido: quantas do grupo batem com ele
            val match = ui.text("", 13f, p.primary, ui.medium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE }
            val pill = ui.horizontal()
            // Seta num círculo tonal (M3 Expressive), da cor do fundo da tela
            val chevron = ui.iconButton(R.drawable.ic_chevron_right, p.onSurfaceVariant, "Open or close", p.bg, 40)
            row.addView(cover); row.addView(ui.hgap(14))
            row.addView(ui.vertical().apply { addView(title); addView(sub); addView(match) }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(pill); row.addView(ui.hgap(6)); row.addView(chevron)
            addView(row, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            tag = GroupHolder(row, cover, title, sub, match, pill, chevron)
        }
        outer.setPadding(ui.dp(INDENT * r.depth), outer.paddingTop, 0, 0)
        val h = outer.tag as GroupHolder
        val row = h.row
        val first = r.tracks.first()
        val withLyrics = r.tracks.count { it.hasLyrics }
        val open = isOpen(r.key)
        val counts = "$withLyrics of ${r.tracks.size} with lyrics"
        if (r.artist) {
            h.title.text = artistOf(first)
            val albums = r.tracks.map { it.albumKey }.distinct().size
            h.sub.text = "${if (albums == 1) "1 album" else "$albums albums"}  ·  $counts"
        } else {
            h.title.text = first.albumName
            h.sub.text = if (first.artistName.isEmpty() || r.depth > 0) counts else "${first.artistName}  ·  $counts"
        }
        // Seta: gira 90° (para baixo) quando o grupo abre e volta quando fecha, com a mesma mola do
        // deslize das linhas. O último ângulo de cada grupo fica guardado: mesmo que a lista dê
        // outra linha para o grupo depois de abrir (reciclagem), a seta parte de onde estava em vez
        // de pular. Na busca os grupos começam abertos e também fecham com o toque
        val sameGroup = h.lastKey == r.key
        val target = if (open) 90f else 0f
        val from = if (sameGroup) h.chevron.rotation else chevronAngle[r.key] ?: target
        h.chevron.animate().cancel()
        h.chevron.rotation = from
        if (from != target) h.chevron.animate().rotation(target).setDuration(RowAnimator.ANIM_MS).setInterpolator(RowAnimator.EASE).start()
        chevronAngle[r.key] = target
        h.lastKey = r.key
        // Na pesquisa os grupos também abrem e fecham (antes a seta ficava apagada)
        h.chevron.alpha = 1f
        h.chevron.isEnabled = true
        // Etiqueta de estado durante o download (baixando agora ou com erro)
        val working = r.tracks.any { it.state == State.WORKING }
        val errors = r.tracks.count { it.state == State.ERROR }
        h.pill.removeAllViews()
        when {
            working -> h.pill.addView(ui.pill("Downloading", Tone(p.primaryContainer, p.onPrimaryContainer)))
            errors > 0 -> h.pill.addView(ui.pill("$errors errors", Tone(p.errorContainer, p.error)))
        }
        // Capa: a do álbum (no artista, a do primeiro álbum)
        covers.load(first.albumKey, first.tree, first.coverId, first.docId, h.cover, mediaId = if (byTags) first.media?.id else null, placeholder = {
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
        // Com um filtro (chip) escolhido: "123 lyrics match filter"; quando alguma das músicas que
        // batem não tem letra (Missing, Errors, pastas), conta músicas
        if (filter != Filter.ALL || multi.isNotEmpty()) {
            val n = shown.size
            val word = if (shown.all { it.hasLyrics }) (if (n == 1) "lyric" else "lyrics") else (if (n == 1) "song" else "songs")
            h.match.text = "$n $word ${if (n == 1) "matches" else "match"} filter"
            h.match.visibility = View.VISIBLE
        } else h.match.visibility = View.GONE
        val sel = shown.count { keyOf(it) in selected }
        val allSel = sel > 0 && sel == shown.size
        fillSegment(row, if (allSel) p.primaryContainer else p.surface, segment, Ui.BIG, animate = sameGroup, rowKey = "g:" + r.key)
        if (sel > 0 && !allSel) { h.pill.removeAllViews(); h.pill.addView(ui.pill("$sel selected", Tone(p.primaryContainer, p.onPrimaryContainer))) }
        if (allSel) { h.pill.removeAllViews(); h.pill.addView(ui.icon(R.drawable.ic_check, p.onPrimaryContainer, 22)) }
        // Etiqueta nova no mesmo grupo (Downloading, erros, selecionadas, o visto): entra com fade e
        // um "pulo" de 85% a 100% (220 ms); a que some sai com fade (antes, tudo trocava de uma vez)
        val pillSig = when { allSel -> "all"; sel > 0 -> "sel$sel"; working -> "dl"; errors > 0 -> "err$errors"; else -> "" }
        if (sameGroup && pillSig != h.lastPill && h.pill.isLaidOut) {
            h.pill.animate().cancel()
            if (pillSig.isNotEmpty()) {
                h.pill.alpha = 0f; h.pill.scaleX = 0.85f; h.pill.scaleY = 0.85f
                h.pill.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(com.vidal.ttmldownloader.ui.Motion.bouncy(220)).start()
            }
        } else if (!sameGroup) { h.pill.animate().cancel(); h.pill.alpha = 1f; h.pill.scaleX = 1f; h.pill.scaleY = 1f }
        h.lastPill = pillSig
        val expand = {
            // Na pesquisa, abrir e fechar mexe em [searchClosed]; sem ela, em [expanded]
            val opening = !isOpen(r.key)
            if (query.isNotEmpty()) { if (opening) searchClosed.remove(r.key) else searchClosed += r.key }
            run {
                if (opening) {
                    if (query.isEmpty()) expanded += r.key
                    openedKey = r.key; openedAt = android.os.SystemClock.uptimeMillis(); lastFlipAt = openedAt
                    animated.clear()
                    onAlbumOpened(shown)
                    animator.flip(RowAnimator.Kind.OPEN) { refresh() }
                } else {
                    if (query.isEmpty()) expanded.remove(r.key)
                    openedKey = null
                    lastFlipAt = android.os.SystemClock.uptimeMillis()
                    animated.clear()
                    animator.flip(RowAnimator.Kind.CLOSE) { refresh() }
                }
            }
        }
        // A seta sempre abre e fecha o grupo, também selecionando (o toque no resto da linha é que marca)
        h.chevron.setOnClickListener { expand() }
        row.contentDescription = "${h.title.text}, ${h.sub.text}, " + (if (open) "expanded" else "collapsed") +
            (if (allSel) ", selected" else if (sel > 0) ", $sel selected" else "") + ". Long press to select"
        // Toque: abre/fecha (ou, selecionando, marca o grupo). Toque longo: marca o grupo inteiro.
        row.setOnClickListener { if (selecting) toggleGroup(r.tracks) else expand() }
        row.setOnLongClickListener { if (!canSelect()) return@setOnLongClickListener false; toggleGroup(r.tracks); true }
        return outer
    }

    // ---------------------------------------------------------------- música

    private class SongHolder(val badge: ImageView, val byApp: TextView, val title: TextView, val status: TextView, val tags: ViewGroup, val ttml: LyricTag, val lrc: LyricTag, val instr: TextView, val edit: ImageView) {
        var lastKey: String? = null
        var lastState: State? = null
        var lastSelKey: String? = null
        var lastSel = false
        var lastStatusKey: String? = null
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
        private val defaultLabel = format

        /** Nome do formato: o padrão (TTML, LRC) ou o do arquivo no lugar dele (SRT, VTT, YRC…). */
        fun label(fileName: String?) {
            val ext = fileName?.substringAfterLast('.', "")?.uppercase()
            val l = when (ext) { null, "", "XML", "TTML" -> defaultLabel; else -> ext }
            if (name.text.toString() != l) name.text = l
        }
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
            // Convertida do outro formato (Settings › Lyrics type): a própria etiqueta diz
            val text = facts?.let { if (it.unknown) "Unknown format" else label(it.sync) + if (it.converted) "  ·  Converted to $defaultLabel" else "" }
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

    private fun label(s: Sync) = when (s) {
        Sync.WORD -> "Word synced"
        Sync.LINE -> "Line synced"
        Sync.NONE -> "Plain lyrics"
    }

    /**
     * Lugar da linha no seu grupo (listas do M3 Expressive): 0 = sozinha, 1 = primeira, 2 = do
     * meio, 3 = última. Um grupo são as linhas seguidas do mesmo tipo e do mesmo nível: os
     * artistas (ou álbuns) de cima, os álbuns de um artista aberto, as músicas de um álbum aberto.
     * Um grupo aberto separa os vizinhos dele. Os cantos do card seguem isso ([fillSegment]).
     */
    private fun segmentOf(position: Int): Int {
        val r = rows[position]
        fun same(o: Row?) = when {
            o is Row.Song && r is Row.Song -> o.parent == r.parent
            o is Row.Group && r is Row.Group -> o.depth == r.depth && o.parent == r.parent
            else -> false
        }
        val prev = same(rows.getOrNull(position - 1))
        val next = same(rows.getOrNull(position + 1))
        return when { !prev && !next -> 0; !prev -> 1; next -> 2; else -> 3 }
    }

    /**
     * Fundo do card da música com os cantos do grupo (M3 Expressive): grandes nas pontas do
     * álbum, pequenos entre as músicas. Só troca quando a cor ou o lugar mudam.
     */
    /**
     * Fundo da linha na cor do estado (selecionada ou não), com os cantos do lugar dela no grupo
     * (sozinha: todos grandes; primeira, do meio ou última de um grupo aberto: pequenos onde encosta
     * nas vizinhas). Com [animate] (a mesma linha, só o estado ou o lugar mudou), a cor passa da
     * antiga para a nova em 150 ms e os cantos mudam de tamanho em 300 ms, com a mesma mola do
     * deslize das linhas ao abrir ou fechar um grupo (antes, os cantos trocavam de uma vez).
     */
    /** Cantos e cor mostrados por último em cada linha (pela chave), para animar mesmo se a lista trocar a view. */
    private val segShown = HashMap<String, Pair<FloatArray, Int>>()
    /** Quando a lista mudou por um toque (abrir ou fechar grupo, filtro, ordem). */
    private var lastFlipAt = 0L

    private fun fillSegment(row: View, color: Int, segment: Int, bigDp: Int = 20, animate: Boolean = false, rowKey: String? = null) {
        // A linha veio de outra view logo depois de um toque que mexeu na lista: parte do que estava antes
        val prev = rowKey?.let { segShown[it] }
        val recent = android.os.SystemClock.uptimeMillis() - lastFlipAt < 500
        if (rowKey != null && prev != null && !animate && recent) {
            row.setTag(R.id.seg_radii, prev.first); row.setTag(R.id.tone_now, (prev.second.toLong() shl 4) or 15L)
        }
        val key = (color.toLong() shl 4) or segment.toLong()
        val oldKey = row.getTag(R.id.tone_now) as? Long
        if (oldKey == key) return
        row.setTag(R.id.tone_now, key)
        (row.getTag(R.id.bg_anim) as? android.animation.Animator)?.cancel()
        val radii = when (segment) {
            0 -> FloatArray(8) { ui.dp(bigDp).toFloat() }
            1 -> ui.segmentRadii(0, 3, bigDp, Ui.SMALL)
            2 -> ui.segmentRadii(1, 3, bigDp, Ui.SMALL)
            else -> ui.segmentRadii(2, 3, bigDp, Ui.SMALL)
        }
        val oldRadii = (row.getTag(R.id.seg_radii) as? FloatArray)?.copyOf()
        val fromColor = oldKey?.let { (it shr 4).toInt() }
        row.setTag(R.id.seg_radii, radii)
        val bg = android.graphics.drawable.GradientDrawable()
        row.background = bg
        rowKey?.let { segShown[it] = radii to color }
        val anim = animate || (prev != null && recent)
        val moveCorners = anim && oldRadii != null && !oldRadii.contentEquals(radii)
        val moveColor = anim && fromColor != null && fromColor != color
        if (!row.isLaidOut || (!moveCorners && !moveColor)) { bg.setColor(color); bg.cornerRadii = radii; return }
        val r0 = if (moveCorners) oldRadii!! else radii
        val c0 = if (moveColor) fromColor!! else color
        val now = FloatArray(8)
        val argb = android.animation.ArgbEvaluator()
        bg.setColor(c0); bg.cornerRadii = r0
        row.setTag(R.id.bg_anim, android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (moveCorners) RowAnimator.ANIM_MS else 150
            interpolator = if (moveCorners) RowAnimator.EASE else com.vidal.ttmldownloader.ui.Motion.effects(150)
            addUpdateListener {
                val f = it.animatedValue as Float
                // A cor termina em 150 ms mesmo quando os cantos levam 300
                val fc = if (moveCorners) (f * duration / 150f).coerceAtMost(1f) else f
                bg.setColor(argb.evaluate(fc, c0, color) as Int)
                for (i in 0 until 8) now[i] = (r0[i] + (radii[i] - r0[i]) * f).coerceAtLeast(0f)
                bg.cornerRadii = now
            }
            start()
        })
    }

    private fun songView(t: Track, depth: Int, convertView: View?, segment: Int = 0): View {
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
            // Pills numa fileira que quebra para a linha de baixo quando não cabem
            val tags = com.vidal.ttmldownloader.ui.FlowRow(ui.ctx, ui.dp(6), ui.dp(6))
            val ttmlTag = LyricTag("TTML")
            val lrcTag = LyricTag("LRC")
            tags.addView(ttmlTag.box)
            tags.addView(lrcTag.box)
            // Sem letra e instrumental no LRCLIB: pill rosa
            val instr = ui.pill("Instrumental", Tone(p.pinkContainer, p.pink)).apply { visibility = View.GONE }
            tags.addView(instr)
            // Depois das pills de formato: "by app" quando a letra foi baixada por este app (igual à
            // da tela de letra)
            val byApp = ui.pill("by app", Tone(ui.alpha(p.primary, 0.12f), p.primary)).apply {
                maxLines = 1
                contentDescription = "Downloaded by TTML Downloader"
                visibility = View.GONE
            }
            tags.addView(byApp)
            addView(badge)
            addView(ui.hgap(12))
            addView(ui.vertical().apply {
                addView(title); addView(status)
                addView(tags, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
            }, ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // Lápis à direita: abre a letra em tela cheia (prévia e ajuste de tempo). Botão com fundo
            // próprio, sem sombra; fica inteiro dentro do card (antes, uma margem negativa o levava
            // para o espaço interno do card, que cortava o círculo)
            val edit = ui.iconButton(R.drawable.ic_edit, p.onSurfaceVariant, "Open the lyrics", p.surfaceVariant, 40)
            addView(edit, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { gravity = android.view.Gravity.CENTER_VERTICAL; leftMargin = ui.dp(8) })
            tag = SongHolder(badge, byApp, title, status, tags, ttmlTag, lrcTag, instr, edit)
            }
            addView(inner, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            tag = inner
        }
        outer.setPadding(ui.dp(INDENT * depth), outer.paddingTop, 0, 0)
        val row = outer.tag as LinearLayout
        val h = row.tag as SongHolder
        val (icon, tone, label) = look(t)
        // Baixando: o indicador de carregamento do M3 Expressive (forma de "sol") no lugar do ícone
        // (o mesmo indicador continua entre as atualizações, para a animação não recomeçar)
        if (t.state == State.WORKING) {
            if (h.badge.drawable !is com.vidal.ttmldownloader.ui.LoadingDrawable) h.badge.setImageDrawable(com.vidal.ttmldownloader.ui.LoadingDrawable(tone.content, 1.15f))
        } else h.badge.setImageDrawable(ui.ctx.getDrawable(icon)!!.mutate().apply { setTint(tone.content) })
        (h.badge.background.mutate() as android.graphics.drawable.GradientDrawable).setColor(tone.container)
        h.badge.contentDescription = label
        // Animação curta quando o estado da música muda
        if (h.lastKey == t.docId && h.lastState != null && h.lastState != t.state) {
            h.badge.scaleX = 0.6f; h.badge.scaleY = 0.6f; h.badge.alpha = 0.4f
            h.badge.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start()
        }
        h.lastKey = t.docId; h.lastState = t.state
        h.title.text = titleText(t)
        h.status.visibility = if (t.status.isEmpty()) View.GONE else View.VISIBLE
        // Status novo da mesma música (durante o download): troca com fade curto
        if (h.lastStatusKey == t.docId && h.status.text.toString() != t.status) ui.setTextFade(h.status, t.status) else h.status.text = t.status
        h.lastStatusKey = t.docId
        h.status.setTextColor(if (t.state == State.PENDING) p.onSurfaceVariant else tone.content)
        // Etiquetas TTML e LRC, cada uma com a sincronia (e a cor) do próprio arquivo
        val k = keyOf(t)
        h.ttml.bind(k, t.ttmlId != null, t.ttmlFacts)
        h.lrc.label(t.lrcName)
        h.lrc.bind(k, t.lrcId != null, t.lrcFacts)
        val instrumental = !t.hasLyrics && (t.instrumental || t.state == State.INSTRUMENTAL)
        h.instr.visibility = if (instrumental) View.VISIBLE else View.GONE
        h.tags.visibility = if (t.hasLyrics || instrumental) View.VISIBLE else View.GONE
        h.byApp.visibility = if (t.byApp) View.VISIBLE else View.GONE
        val hasLyrics = t.ttmlId != null || t.lrcId != null
        val isSel = keyOf(t) in selected
        // A mesma música mudou de seleção: o fundo troca de cor animado e o ícone dá um "pulo"
        val sameSong = h.lastSelKey == k
        val sameSel = sameSong
        if (sameSong && h.lastSel != isSel) ui.pulse(h.badge)
        h.lastSelKey = k; h.lastSel = isSel
        fillSegment(row, if (isSel) p.primaryContainer else p.surface, segment, animate = sameSong, rowKey = "s:" + k)
        if (isSel) {
            // Selecionada: o ícone vira um "visto" na cor principal
            h.badge.setImageDrawable(ui.ctx.getDrawable(R.drawable.ic_check)!!.mutate().apply { setTint(p.onPrimary) })
            (h.badge.background.mutate() as android.graphics.drawable.GradientDrawable).setColor(p.primary)
        }
        row.contentDescription = "${t.shownTitle}, $label" + (if (isSel) ", selected" else "") + ". Long press to select"
        row.isClickable = true
        // A letra abre pelo lápis (antes, pelo toque no card inteiro). Selecionando, o lápis some e
        // o toque no card marca a música. Toque longo: marca a música.
        // Lápis: ao entrar ou sair da seleção (a mesma música), encolhe e some, ou volta crescendo
        // (160 ms); só depois sai do lugar, para o título não pular antes da hora
        val showEdit = hasLyrics && !selecting
        val editWas = h.edit.getTag(R.id.fade_target) as? Boolean ?: (h.edit.visibility == View.VISIBLE)
        h.edit.setTag(R.id.fade_target, showEdit)
        if (sameSel && editWas != showEdit && row.isLaidOut) {
            h.edit.animate().cancel()
            if (showEdit) {
                h.edit.visibility = View.VISIBLE; h.edit.scaleX = 0.5f; h.edit.scaleY = 0.5f; h.edit.alpha = 0f
                h.edit.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200).setInterpolator(com.vidal.ttmldownloader.ui.Motion.bouncy(200)).withEndAction(null).start()
            } else h.edit.animate().scaleX(0.5f).scaleY(0.5f).alpha(0f).setDuration(160)
                .withEndAction { if (h.edit.getTag(R.id.fade_target) == false) { h.edit.visibility = View.GONE; h.edit.scaleX = 1f; h.edit.scaleY = 1f; h.edit.alpha = 1f } }.start()
        } else if (editWas != showEdit || h.edit.visibility != (if (showEdit) View.VISIBLE else View.GONE)) {
            h.edit.animate().cancel(); h.edit.scaleX = 1f; h.edit.scaleY = 1f; h.edit.alpha = 1f
            h.edit.visibility = if (showEdit) View.VISIBLE else View.GONE
        }
        h.edit.setOnClickListener { if (selecting) toggle(t) else onSongClick(t) }
        // Toque no card: só marca durante a seleção (música sem letra não abre nada)
        row.setOnClickListener { if (selecting) toggle(t) }
        row.setOnLongClickListener { if (!canSelect()) return@setOnLongClickListener false; toggle(t); true }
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
            State.LRC, State.HAS_LRC -> Triple(R.drawable.ic_lyrics, lyrics, "has lyrics")
            State.NONE -> Triple(R.drawable.ic_remove, Tone(p.warningContainer, p.warning), "no lyrics found")
            State.NOT_FIXED -> Triple(R.drawable.ic_lyrics, Tone(p.warningContainer, p.warning), "couldn't fix censored words")
            State.INSTRUMENTAL -> Triple(R.drawable.ic_music, pink, "instrumental")
            State.ERROR -> Triple(R.drawable.ic_error, Tone(p.errorContainer, p.error), "error")
        }
    }

    companion object {
        /** Linhas de reserva ([prewarm]): mais que as que cabem numa tela. */
        private const val SPARE_SONGS = 16
        private const val SPARE_GROUPS = 8

        /** Recuo à esquerda de cada nível aninhado (dp). */
        /** Recuo de cada nível da lista aninhada (artista → álbum → música), em dp. */
        private const val INDENT = 14
    }
}
