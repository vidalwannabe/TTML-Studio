package com.vidal.ttmldownloader.model

import android.net.Uri
import com.vidal.ttmldownloader.lyrics.Sync

/** Uma música encontrada nas pastas. */
class Track(
    val tree: Uri,
    val dirId: String,
    @Volatile var docId: String,
    val name: String,
    /** Pasta da música, para mostrar na lista ("Artista · Álbum"). */
    val folder: String,
    ttml: String?,
    lrc: String?,
    /** Imagem de capa na pasta do álbum (cover.jpg e parecidas), se houver. */
    val coverId: String? = null,
    /** Data de modificação do arquivo de música (ms), para ordenar por data. */
    @Volatile var mtime: Long = 0,
    /** Data de modificação do .ttml e do .lrc quando a pasta foi lida (0 = desconhecida). */
    @Volatile var ttmlMtime: Long = 0,
    @Volatile var lrcMtime: Long = 0,
) {
    /**
     * Trocar a letra (download ou exclusão) apaga o que se sabia só daquele arquivo: o outro tipo
     * continua valendo. Quem grava a letra (o download) pode marcar [ttmlFacts]/[lrcFacts] logo
     * depois, sem ler o arquivo de novo.
     */
    @Volatile var ttmlId: String? = ttml
        set(v) { if (field == v) return; field = v; ttmlMtime = 0; ttmlFacts = null; ttmlName = null }
    @Volatile var lrcId: String? = lrc
        set(v) { if (field == v) return; field = v; lrcMtime = 0; lrcFacts = null; lrcName = null }

    /**
     * Nome do arquivo de letra quando não é "<música>.ttml" / "<música>.lrc" ([Scanner]): .xml no
     * lugar do TTML; .elrc, .srt, .vtt, .yrc ou .txt no lugar do LRC; ou um nome um pouco diferente
     * ("Música.en.lrc"). Nulo = o nome padrão. Gravar a letra de novo (download) volta ao padrão.
     */
    @Volatile var ttmlName: String? = null
    @Volatile var lrcName: String? = null
    val ttmlFile get() = ttmlName ?: "$base.ttml"
    val lrcFile get() = lrcName ?: "$base.lrc"

    @Volatile var isrc: String? = null
    /** O LRCLIB diz que é instrumental ([Instrumentals]); a pill só aparece sem letra. */
    @Volatile var instrumental = false
    @Volatile var state: State = State.PENDING
    @Volatile var status: String = ""

    /** Pasta escolhida (docId) de onde a música veio. */
    var root: String = ""

    /**
     * O que se sabe de um arquivo de letra: a sincronia, se tem palavras com asteriscos, se foi
     * gravado por este app ([AppMark]) e se o app não consegue ler o formato ([LyricsFormat]).
     */
    /** [converted]: o app gravou esta letra convertida do outro formato (Settings › Lyrics type). */
    class Facts(
        val sync: Sync,
        val censored: Boolean,
        val byApp: Boolean = false,
        val unknown: Boolean = false,
        val converted: Boolean = false,
        val voicesEdited: Boolean = false,
        /** O app trocou palavras censuradas desta letra ([AppMark.TTML_WORDS_FIXED]). */
        val wordsFixed: Boolean = false,
    )

    // Informações lidas em segundo plano por [TrackInfoReader] (ou marcadas pelo download), para as
    // etiquetas de sincronia e os filtros mais lentos. Nulo = ainda não se sabe (ou não há o arquivo).
    @Volatile var ttmlFacts: Facts? = null
    @Volatile var lrcFacts: Facts? = null
    @Volatile var embeddedChecked: Boolean = false
    @Volatile var embeddedFacts: Facts? = null
    val hasEmbedded get() = embeddedFacts != null

    /** As letras que a música tem já foram lidas ([lyricSync] e [censored] valem). */
    val lyricsRead get() = (ttmlId == null || ttmlFacts != null) && (lrcId == null || lrcFacts != null) && embeddedChecked
    /** Fatos da letra principal: o .ttml, ou o .lrc, ou a letra embutida. */
    private val mainFacts get() = when {
        ttmlId != null -> ttmlFacts
        lrcId != null -> lrcFacts
        else -> embeddedFacts
    }
    /** Sincronia da letra principal; nulo sem letra (ou ainda não lida). */
    val lyricSync: Sync? get() = mainFacts?.sync
    /** O app não consegue ler a letra principal ("Unknown format"). */
    val unknownFormat get() = mainFacts?.unknown == true
    /** A letra principal tem palavras com asteriscos. */
    val censored get() = mainFacts?.censored == true
    /** O .ttml ou o .lrc da música tem palavras com asteriscos (o que o "Fix censored words" corrige). */
    val fileCensored get() = (ttmlId != null && ttmlFacts?.censored == true) || (lrcId != null && lrcFacts?.censored == true)
    /** Alguma das letras foi gravada por este app. */
    val byApp get() = ttmlFacts?.byApp == true || lrcFacts?.byApp == true
    /** Alguma das letras foi editada pelo usuário (vozes ou tempo). */
    val voicesEdited get() = ttmlFacts?.voicesEdited == true || lrcFacts?.voicesEdited == true
    /** O app trocou palavras censuradas de alguma das letras (pill "Uncensored"). */
    val wordsFixed get() = ttmlFacts?.wordsFixed == true || lrcFacts?.wordsFixed == true

    val base get() = name.substringBeforeLast('.')

    /** Nome sem o número da faixa no começo ("07 - Viva La Vida - Coldplay" → "Viva La Vida - Coldplay"). */
    val title by lazy { base.replace(TRACK_NUMBER, "").ifEmpty { base } }

    /** Chave da música (pasta mãe + id), montada uma vez (era refeita várias vezes por linha). */
    val key by lazy { "$tree|$docId" }

    // ---------------------------------------------------------------- artista e álbum

    /**
     * Dados da música no MediaStore, o índice de músicas do Android ([com.vidal.ttmldownloader.scan.TagIndex]):
     * id no índice, tags e duração. [track] vem como o MediaStore guarda: disco × 1000 + faixa.
     */
    data class Media(
        val id: Long, val title: String?, val artist: String?, val albumArtist: String?,
        val album: String?, val track: Int?, val durationMs: Long?,
    ) {
        val disc get() = track?.let { it / 1000 }
        val number get() = track?.let { it % 1000 }?.takeIf { it > 0 }
    }

    @Volatile var media: Media? = null
        private set

    fun setMedia(m: Media?) {
        if (m == media) return
        media = m; group = null; mediaSearchText = null
    }

    /**
     * Nome mostrado na lista: com "Group using tags", o número da faixa e o título da tag
     * ("1 • Título"); sem a opção, ou sem número ou título na tag, o nome cru do arquivo (sem a
     * extensão). [title] continua sendo o nome usado nas buscas e decisões do download.
     */
    val shownTitle: String get() {
        val m = media
        val n = m?.number
        return if (useTags && m?.title != null && n != null) "$n • ${m.title}" else base
    }

    /** Nomes e chaves do grupo, calculados uma vez para cada modo (pasta ou tags). */
    private class Group(val tagged: Boolean, val mediaRef: Media?, val albumName: String, val artistName: String, val albumKey: String, val albumSort: String, val artistSort: String)
    @Volatile private var group: Group? = null

    private fun group(): Group {
        val m = media
        val u = useTags
        val tagArt = m?.let { it.albumArtist ?: it.artist }
        val tagAlb = m?.album
        val t = u && (tagArt != null || tagAlb != null)
        group?.takeIf { it.tagged == t && it.mediaRef === m }?.let { return it }
        val folderAlbum = folder.substringAfterLast("  ·  ")
        val folderArtist = if ("  ·  " in folder) folder.substringBefore("  ·  ") else ""
        val g = if (t) {
            val artist = tagArt ?: folderArtist
            val album = tagAlb ?: folderAlbum
            // Mesmo artista e álbum nas tags = um grupo só, em qualquer pasta
            Group(true, m, album, artist, "tags|" + norm(artist) + "|" + norm(album), norm(album), norm(artist.ifEmpty { "Unknown artist" }))
        } else {
            Group(false, m, folderAlbum, folderArtist, "$tree|$dirId", norm(folderAlbum), norm(folderArtist.ifEmpty { "Unknown artist" }))
        }
        group = g
        return g
    }

    /** Chave do álbum: a pasta da música ou, agrupando por tags, o artista e o álbum das tags. */
    val albumKey get() = group().albumKey
    val albumName get() = group().albumName
    val artistName get() = group().artistName

    val hasLyrics get() = ttmlId != null || lrcId != null

    private class MediaSearch(val mediaRef: Media, val text: String)

    /** Título e pasta (e tags do MediaStore com "Group using tags") sem acentos e em minúsculas. */
    private val fileSearchText by lazy { norm(title + "\n" + folder) }
    @Volatile private var mediaSearchText: MediaSearch? = null
    val searchText: String
        get() {
            if (!useTags) return fileSearchText
            val m = media ?: return fileSearchText
            mediaSearchText?.takeIf { it.mediaRef === m }?.let { return it.text }
            val built = buildString {
                append(fileSearchText)
                m.title?.let { append('\n').append(norm(it)) }
                m.artist?.let { append('\n').append(norm(it)) }
                m.albumArtist?.let { append('\n').append(norm(it)) }
                m.album?.let { append('\n').append(norm(it)) }
            }
            mediaSearchText = MediaSearch(m, built)
            return built
        }
    /** Nome do álbum e do artista sem acentos e em minúsculas, calculados uma vez (agrupar e ordenar a lista). */
    val albumSort get() = group().albumSort
    val artistSort get() = group().artistSort

    companion object {
        /** "Group using tags" ligado (Settings › Tweaks): grupos pelas tags, não pelas pastas. */
        @Volatile var useTags = false
        private val MARKS = Regex("\\p{M}")
        private val TRACK_NUMBER = Regex("""^\d{1,3}\s*[-.]\s*""")
        fun norm(s: String): String {
            for (i in 0 until s.length) {
                if (s[i].code >= 128) {
                    return java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(MARKS, "")
                }
            }
            return s.lowercase()
        }
    }
}

enum class State { PENDING, WORKING, TTML, LRC, HAS_LRC, NONE, NOT_FIXED, INSTRUMENTAL, ERROR }

/** Contagem do que aconteceu na rodada, para o resumo no fim. */
data class Counts(
    var ttml: Int = 0,
    var lrc: Int = 0,
    var none: Int = 0,
    var kept: Int = 0,
    var errors: Int = 0,
    var uncensored: Int = 0,
    /** Instrumentais no LRCLIB (inclusive as que só tinham uma letra falsa). */
    var instrumental: Int = 0,
    /** Fix censored words: letras corrigidas e as que ficaram como estavam ("couldn't fix"). */
    var fixed: Int = 0,
    var notFixed: Int = 0,
)
