package com.vidal.ttmldownloader.model

import android.net.Uri
import com.vidal.ttmldownloader.lyrics.Sync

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
