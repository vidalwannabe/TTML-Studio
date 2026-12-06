package com.vidal.ttmldownloader.model

/**
 * Filtro, ordenação, agrupamento (por pastas ou pelas tags de artista/álbum), busca com ranking,
 * seleção e contagens dos chips da biblioteca, sem dependência de interface.
 */
class Library {

    sealed class Row {
        abstract val stableKey: String

        /** Artista ou álbum. [parent]: chave do grupo de cima (null no primeiro nível). */
        class Group(
            val key: String,
            val tracks: List<Track>,
            val depth: Int,
            val artist: Boolean,
            val parent: String?,
            val shown: List<Track>,
            val open: Boolean,
        ) : Row() {
            override val stableKey get() = "g:$key"
        }

        /** [grand]: grupo acima do álbum (o artista, na lista por artista), ou null. */
        class Song(
            val track: Track,
            val depth: Int,
            val parent: String,
            val grand: String? = null,
        ) : Row() {
            override val stableKey get() = "s:${track.key}"
        }
    }

    @Volatile var filter: Filter = Filter.ALL
        private set
    @Volatile var multi: List<Filter> = emptyList()
        private set
    @Volatile private var multiGrouped: List<List<Filter>> = emptyList()
    @Volatile var query: String = ""
        private set
    @Volatile private var normQuery: String = ""

    @Volatile var sort: Sort = Sort.ALBUM
        private set
    @Volatile var ascending: Boolean = true
        private set
    @Volatile var byTags: Boolean = false
        private set

    private val lock = Any()

    private class ViewSnap(
        val effectiveSort: Sort,
        val activeKeys: Set<String>,
        val slowFilter: Boolean,
        val narrowed: Boolean,
    )

    @Volatile
    private var viewSnap = ViewSnap(Sort.ALBUM, setOf(Filter.ALL.key), false, false)

    private fun refreshSnapLocked() {
        val effSort = if (byTags && sort == Sort.ARTIST) Sort.ALBUM else sort
        val keys = if (multi.isEmpty()) setOf(filter.key) else multi.mapTo(LinkedHashSet()) { it.key }
        val slow = filter.slow || multi.any { it.slow }
        val isNarrowed = filter.key != Filter.ALL.key || multi.isNotEmpty() || normQuery.isNotEmpty()
        viewSnap = ViewSnap(effSort, keys, slow, isNarrowed)
    }

    /**
     * Ordem usada de fato: com a lista por artista, a opção Artist some do menu e, se era a
     * escolhida, a lista fica por nome (a preferência guardada não muda).
     */
    val effectiveSort: Sort get() = viewSnap.effectiveSort

    val activeKeys: Set<String> get() = viewSnap.activeKeys
    val slowFilter: Boolean get() = viewSnap.slowFilter
    val narrowed: Boolean get() = viewSnap.narrowed

    private val expanded = mutableSetOf<String>()
    private val searchClosed = mutableSetOf<String>()
    private val searchOpened = mutableSetOf<String>()
    private var searchCollapseChildren = false
    val selected = linkedSetOf<String>()
    val selecting: Boolean get() = selected.isNotEmpty()

    private var groupsKey: List<Any?>? = null
    private var albumGroups: List<Map.Entry<String, List<Track>>> = emptyList()
    private var artistGroups: List<Pair<Map.Entry<String, List<Track>>, List<Map.Entry<String, List<Track>>>>> = emptyList()
    private var version = 0

    fun invalidate() = synchronized(lock) {
        version++
    }

    private fun isCollapsedByDefaultInSearch(key: String): Boolean =
        searchCollapseChildren && byTags && !key.startsWith("artist:")

    fun isOpen(key: String): Boolean = synchronized(lock) {
        when {
            query.isEmpty() -> key in expanded
            isCollapsedByDefaultInSearch(key) -> key in searchOpened
            else -> key !in searchClosed
        }
    }

    /** Abre ou fecha o grupo [key]; devolve true se abriu. */
    fun toggleOpen(key: String): Boolean = synchronized(lock) {
        val opening = !isOpen(key)
        when {
            query.isEmpty() -> if (opening) expanded += key else expanded.remove(key)
            isCollapsedByDefaultInSearch(key) -> if (opening) searchOpened += key else searchOpened.remove(key)
            else -> if (opening) searchClosed.remove(key) else searchClosed += key
        }
        opening
    }

    /** Atualiza apenas o nó alterado em [current] sem reconstruir a árvore inteira nem reordenar. */
    fun toggleOpenInTree(current: List<GroupNode>, key: String): Pair<Boolean, List<GroupNode>> = synchronized(lock) {
        val opened = toggleOpen(key)
        val updated = current.map { artist ->
            when {
                artist.row.key == key -> {
                    val r = artist.row
                    GroupNode(Row.Group(r.key, r.tracks, r.depth, r.artist, r.parent, r.shown, opened), artist.children, artist.songs)
                }
                artist.children.any { it.row.key == key } -> {
                    val newChildren = artist.children.map { child ->
                        if (child.row.key == key) {
                            val r = child.row
                            GroupNode(Row.Group(r.key, r.tracks, r.depth, r.artist, r.parent, r.shown, opened), child.children, child.songs)
                        } else child
                    }
                    GroupNode(artist.row, newChildren, artist.songs)
                }
                else -> artist
            }
        }
        opened to updated
    }

    fun updateQuery(v: String, collapseChildren: Boolean = false): Boolean = synchronized(lock) {
        val t = v.trim()
        val effectiveCollapse = t.isNotEmpty() && collapseChildren
        if (t == query && effectiveCollapse == searchCollapseChildren) {
            if (!effectiveCollapse) return@synchronized false
            if (searchOpened.isEmpty() && searchClosed.isEmpty()) return@synchronized false
            searchOpened.clear()
            searchClosed.clear()
            return@synchronized true
        }
        query = t
        normQuery = Track.norm(t)
        searchCollapseChildren = effectiveCollapse
        // Pesquisa nova: reseta os estados manuais da busca
        searchClosed.clear()
        searchOpened.clear()
        refreshSnapLocked()
        true
    }

    fun setFilters(f: Filter, m: List<Filter>): Boolean = synchronized(lock) {
        if (f.key == filter.key && m.map { it.key } == multi.map { it.key }) return@synchronized false
        filter = f
        multi = m
        multiGrouped = if (m.isEmpty()) emptyList() else m.groupBy { it.group }.values.map { it.toList() }
        refreshSnapLocked()
        true
    }

    fun setSort(s: Sort, asc: Boolean): Boolean = synchronized(lock) {
        if (s == sort && asc == ascending) return@synchronized false
        sort = s
        ascending = asc
        refreshSnapLocked()
        true
    }

    fun updateByTags(v: Boolean): Boolean = synchronized(lock) {
        if (v == byTags) return@synchronized false
        byTags = v
        Track.useTags = v
        version++
        refreshSnapLocked()
        true
    }

    fun syncByTags(v: Boolean) = synchronized(lock) {
        byTags = v
        Track.useTags = v
        version++
        refreshSnapLocked()
    }

    fun keyOf(t: Track) = t.key
    fun selectedTracks(all: List<Track>) = orderedTracks(all).filter { it.key in selected }
    fun visibleTracks(all: List<Track>) = orderedTracks(all).filter { matches(it) }

    /** Todas as músicas de [all] na ordem exata da lista (sort + busca/agrupamento atuais). */
    fun orderedTracks(all: List<Track>): List<Track> = synchronized(lock) {
        regroup(all)
        val out = ArrayList<Track>(all.size)
        if (byTags) {
            for ((_, albumsInside) in searchRanked()) {
                for ((_, group) in albumRanked(albumsInside)) {
                    out.addAll(group)
                }
            }
        } else {
            for ((_, group) in albumGroups) {
                out.addAll(group)
            }
        }
        out
    }

    fun clearSelection(): Boolean {
        if (selected.isEmpty()) return false
        selected.clear()
        return true
    }

    fun selectSingle(t: Track) {
        selected.clear()
        selected += t.key
    }

    fun selectAllVisible(all: List<Track>) {
        all.filter { matches(it) }.forEach { selected += it.key }
    }

    fun invertSelection(all: List<Track>) {
        for (t in all) {
            if (!matches(t)) continue
            if (!selected.remove(t.key)) selected += t.key
        }
    }

    fun toggleSong(t: Track) {
        if (!selected.remove(t.key)) selected += t.key
    }

    fun toggleGroup(tracks: List<Track>) {
        val shown = tracks.filter { matches(it) }
        if (shown.isEmpty()) return
        if (shown.all { it.key in selected }) shown.forEach { selected.remove(it.key) }
        else shown.forEach { selected += it.key }
    }

    fun matchesQuery(t: Track): Boolean = synchronized(lock) { matchesQueryLocked(t) }
    fun matches(t: Track): Boolean = synchronized(lock) { matchesLocked(t) }

    private fun matchesQueryLocked(t: Track) = normQuery.isEmpty() || t.searchText.contains(normQuery)
    private fun matchesLocked(t: Track) = matchesQueryLocked(t) && matchesFilterLocked(t)

    private fun matchesFilterLocked(t: Track): Boolean {
        val g = multiGrouped
        if (g.isEmpty()) return filter.test(t)
        return g.all { group -> group.any { it.test(t) } }
    }

    /** O número de cada filtro de [filters], numa passada só pela lista (a busca é conferida uma vez por música). */
    fun counts(all: List<Track>, filters: List<Filter>): IntArray = synchronized(lock) {
        countsLocked(all, filters)
    }

    private fun countsLocked(all: List<Track>, filters: List<Filter>): IntArray {
        val out = IntArray(filters.size)
        val hasQuery = normQuery.isNotEmpty()
        for (t in all) {
            if (hasQuery && !matchesQueryLocked(t)) continue
            for (i in filters.indices) if (filters[i].test(t)) out[i]++
        }
        return out
    }

    fun artistOf(t: Track) = t.artistName.ifEmpty { "Unknown artist" }

    private fun sorted(groups: Map<String, List<Track>>, name: (List<Track>) -> String): List<Map.Entry<String, List<Track>>> {
        class Keyed(val e: Map.Entry<String, List<Track>>, val name: String, val primary: Comparable<*>)
        val keyed = groups.entries.map { e ->
            val g = e.value
            Keyed(
                e,
                name(g),
                when (effectiveSort) {
                    Sort.ALBUM -> name(g)
                    Sort.ARTIST -> g.first().artistSort
                    Sort.MODIFIED -> g.maxOf { it.mtime }
                    Sort.MISSING -> g.count { !it.hasLyrics }
                    Sort.SONGS -> g.size
                },
            )
        }
        @Suppress("UNCHECKED_CAST")
        val byPrimary = Comparator<Keyed> { a, b -> (a.primary as Comparable<Any>).compareTo(b.primary) }
        val byName = compareBy<Keyed> { it.name }
        return keyed.sortedWith((if (ascending) byPrimary else byPrimary.reversed()).then(byName)).map { it.e }
    }

    private fun albumsOf(tracks: List<Track>): List<Map.Entry<String, List<Track>>> {
        val groups = tracks.groupBy { it.albumKey }
        val ordered = if (!byTags) groups else groups.mapValues { (_, g) ->
            g.sortedWith(compareBy<Track>({ it.media?.disc ?: Int.MAX_VALUE }, { it.media?.number ?: Int.MAX_VALUE }, { it.name.lowercase() }))
        }
        return sorted(ordered) { it.first().albumSort }
    }

    private fun regroup(all: List<Track>) {
        val key = listOf(version, all.size, all.firstOrNull()?.let { System.identityHashCode(it) }, all.lastOrNull()?.let { System.identityHashCode(it) }, effectiveSort, ascending, byTags)
        if (key == groupsKey) return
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
     * Primeira música de cada um dos [n] primeiros grupos, na ordem que a lista vai mostrar: as
     * capas das linhas que aparecem primeiro (no artista, a do primeiro álbum).
     */
    fun leadTracks(all: List<Track>, n: Int): List<Track> = synchronized(lock) {
        regroup(all)
        if (byTags) {
            searchRanked().asSequence()
                .mapNotNull { (_, albumsInside) ->
                    albumRanked(albumsInside).asSequence()
                        .mapNotNull { (_, songs) -> songs.firstOrNull { matchesLocked(it) } }
                        .firstOrNull()
                }
                .take(n)
                .toList()
        } else {
            albumGroups.asSequence()
                .mapNotNull { (_, songs) -> songs.firstOrNull { matchesLocked(it) } }
                .take(n)
                .toList()
        }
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

    class GroupNode(
        val row: Row.Group,
        val children: List<GroupNode>,
        val songs: List<Track>,
    )

    fun buildTree(all: List<Track>): List<GroupNode> = synchronized(lock) { buildTreeLocked(all) }

    fun buildTreeAndCounts(all: List<Track>, filters: List<Filter>): Pair<List<GroupNode>, IntArray> = synchronized(lock) {
        buildTreeLocked(all) to countsLocked(all, filters)
    }

    private fun buildTreeLocked(all: List<Track>): List<GroupNode> {
        regroup(all)
        val hasNarrow = narrowed
        val hasQuery = normQuery.isNotEmpty()
        fun albumNodes(groups: List<Map.Entry<String, List<Track>>>, depth: Int, parent: String?): List<GroupNode> {
            val out = ArrayList<GroupNode>(groups.size)
            for ((key, group) in groups) {
                val shown = if (!hasNarrow) group else group.filter { matchesLocked(it) }
                if (shown.isEmpty()) continue
                val row = Row.Group(key, group, depth, false, parent, shown, isOpen(key))
                out += GroupNode(row, emptyList(), shown)
            }
            return out
        }
        if (!byTags) return albumNodes(albumGroups, 0, null)
        val out = ArrayList<Pair<Int, GroupNode>>(artistGroups.size)
        for ((artist, albumsInside) in artistGroups) {
            val (key, group) = artist
            val matchedAlbums = ArrayList<GroupNode>(albumsInside.size)
            val artistShown = if (!hasNarrow) group else ArrayList<Track>(group.size)
            for ((albumKey, albumGroup) in albumsInside) {
                val albumShown = if (!hasNarrow) albumGroup else albumGroup.filter { matchesLocked(it) }
                if (albumShown.isEmpty()) continue
                if (hasNarrow) (artistShown as ArrayList<Track>).addAll(albumShown)
                val albumRow = Row.Group(albumKey, albumGroup, 1, false, key, albumShown, isOpen(albumKey))
                matchedAlbums += GroupNode(albumRow, emptyList(), albumShown)
            }
            if (matchedAlbums.isEmpty()) continue
            val finalAlbums = if (hasQuery) {
                matchedAlbums.sortedBy { if (it.row.tracks.first().albumSort.contains(normQuery)) 0 else 1 }
            } else {
                matchedAlbums
            }
            val rank = if (!hasQuery) {
                0
            } else {
                when {
                    group.first().artistSort.contains(normQuery) -> 0
                    matchedAlbums.any { it.row.tracks.first().albumSort.contains(normQuery) } -> 1
                    else -> 2
                }
            }
            val row = Row.Group(key, group, 0, true, null, artistShown, isOpen(key))
            out += rank to GroupNode(row, finalAlbums, emptyList())
        }
        return if (hasQuery) out.sortedBy { it.first }.map { it.second } else out.map { it.second }
    }

    /** Álbuns de um artista na pesquisa: os que têm o termo no nome primeiro. */
    private fun albumRanked(albums: List<Map.Entry<String, List<Track>>>) =
        if (normQuery.isEmpty()) albums else albums.sortedBy { if (it.value.first().albumSort.contains(normQuery)) 0 else 1 }

    fun buildRows(all: List<Track>): List<Row> = synchronized(lock) {
        regroup(all)
        val out = mutableListOf<Row>()
        fun albums(groups: List<Map.Entry<String, List<Track>>>, depth: Int, parent: String?) {
            for ((key, group) in groups) {
                val shown = group.filter { matchesLocked(it) }
                if (shown.isEmpty()) continue
                val open = isOpen(key)
                out += Row.Group(key, group, depth, false, parent, shown, open)
                if (open) shown.forEach { out += Row.Song(it, depth + 1, key, parent) }
            }
        }
        if (byTags) {
            for ((artist, albumsInside) in searchRanked()) {
                val (key, group) = artist
                val shown = group.filter { matchesLocked(it) }
                if (shown.isEmpty()) continue
                val open = isOpen(key)
                out += Row.Group(key, group, 0, true, null, shown, open)
                if (open) albums(albumRanked(albumsInside), 1, key)
            }
        } else albums(albumGroups, 0, null)
        out
    }

    /**
     * Posição da linha no seu grupo para os cantos do M3 Expressive: (index, count), onde
     * sozinha = (0, 1), primeira = (0, 3), meio = (1, 3), última = (2, 3).
     */
    fun segmentOf(rows: List<Row>, position: Int): Pair<Int, Int> {
        val r = rows[position]
        fun same(o: Row?) = when {
            o is Row.Song && r is Row.Song -> o.parent == r.parent
            o is Row.Group && r is Row.Group -> o.depth == r.depth && o.parent == r.parent
            else -> false
        }
        val prev = same(rows.getOrNull(position - 1))
        val next = same(rows.getOrNull(position + 1))
        return when {
            !prev && !next -> 0 to 1
            !prev -> 0 to 3
            next -> 1 to 3
            else -> 2 to 3
        }
    }
}
