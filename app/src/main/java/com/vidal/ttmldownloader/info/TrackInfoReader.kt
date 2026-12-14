package com.vidal.ttmldownloader.info

import com.vidal.ttmldownloader.storage.readLyricsBytes
import android.content.Context
import android.provider.DocumentsContract
import android.util.JsonReader
import android.util.JsonWriter
import android.util.Log
import com.vidal.ttmldownloader.lyrics.AppMark
import com.vidal.ttmldownloader.lyrics.Censor
import com.vidal.ttmldownloader.lyrics.LrcInfo
import com.vidal.ttmldownloader.lyrics.LyricsFormat
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.lyrics.TtmlInfo
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.scan.EmbeddedLyrics
import java.io.File
import java.util.LinkedList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Lê, em segundo plano, o que as etiquetas de sincronia e os filtros mais lentos precisam: de cada
 * letra (.ttml e .lrc), a sincronia (Word/Line synced) e os asteriscos (Censored).
 *
 * Guarda o resultado de cada arquivo em `info_cache.json`, junto com a data de modificação dele.
 * Na próxima vez, só lê de novo os arquivos cuja data mudou. Arquivos com data desconhecida (0, como
 * uma letra que acabou de ser baixada) não entram no cache.
 *
 * Lê 4 músicas ao mesmo tempo: a maior parte do tempo é a espera para abrir cada arquivo. As músicas
 * ficam numa fila; [prioritize] passa as de um álbum aberto para a frente.
 */
class TrackInfoReader(private val ctx: Context, private val ignoreCache: Boolean = false) {

    private val file = cacheFile(ctx)
    /** Cache guardado, lido só quando a leitura começa (na thread dela, nunca na principal). */
    private val old: Map<String, Pair<Long, String>> by lazy {
        if (ignoreCache) emptyMap() else consumeHandedOff(file) ?: load(file)
    }
    private val fresh: MutableMap<String, Pair<Long, String>> = ConcurrentHashMap()
    /** Músicas que ainda faltam ler, na ordem de leitura. Sempre usada dentro de synchronized(queue). */
    private val queue = LinkedList<Track>()

    /** Músicas já lidas (inclusive as que já estavam lidas antes) e o total, para mostrar o avanço. */
    val done = AtomicInteger(0)
    @Volatile var total = 0

    /**
     * Lê as músicas de [tracks] que ainda não foram lidas. Para quando [cancelled] devolver true.
     * [onProgress] é chamado de tempos em tempos (na thread de leitura).
     * Devolve true se leu todas.
     */
    fun run(tracks: List<Track>, cancelled: () -> Boolean, onProgress: () -> Unit): Boolean {
        val start = System.currentTimeMillis()
        total = tracks.size
        done.set(0)
        val lastReport = AtomicLong(start)
        val lastSave = AtomicLong(start)
        val read = AtomicInteger(0)
        // Já lidas antes (pelo cache ou pelo download): só guarda o que se sabe delas, sem abrir nada
        val pending = ArrayList<Track>()
        for (t in tracks) {
            if (t.lyricsRead) { remember(t); done.incrementAndGet() } else pending += t
        }
        synchronized(queue) { queue.clear(); queue.addAll(pending) }
        val workers = (1..THREADS).map {
            Thread {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                while (!cancelled()) {
                    val t: Track = synchronized(queue) { queue.pollFirst() } ?: break
                    try {
                        if (!t.lyricsRead) { readLyrics(t, cancelled); read.incrementAndGet() } else remember(t)
                    } catch (e: Throwable) {
                        // Um arquivo com problema não pode travar a leitura: fica marcado como lido, sem informação
                        Log.w(TAG, "can't read ${t.name}", e)
                        if (!cancelled()) {
                            t.ttmlId?.let { id ->
                                if (t.ttmlFacts == null) {
                                    transientFailed += key(t, id)
                                    t.ttmlFacts = Track.Facts(Sync.NONE, false, unknown = true)
                                }
                            }
                            t.lrcId?.let { id ->
                                if (t.lrcFacts == null) {
                                    transientFailed += key(t, id)
                                    t.lrcFacts = Track.Facts(Sync.NONE, false, unknown = true)
                                }
                            }
                            if (!t.embeddedChecked) {
                                transientFailed += embeddedKey(t)
                                t.embeddedChecked = true
                            }
                        }
                    }
                    done.incrementAndGet()
                    val now = System.currentTimeMillis(); val last = lastReport.get()
                    if (now - last >= 400 && lastReport.compareAndSet(last, now)) onProgress()
                    // Guarda o progresso de tempos em tempos: se o app for encerrado, a próxima leitura
                    // continua daqui. Era a cada segundo, mas cada gravação refaz o arquivo inteiro
                    // (megabytes com bibliotecas grandes) e pesava na memória durante a leitura
                    val saved = lastSave.get()
                    if (now - saved >= SAVE_MS && lastSave.compareAndSet(saved, now)) save(complete = false)
                }
            }
        }
        workers.forEach { it.start() }
        workers.forEach { it.join() }
        val ok = !cancelled() && done.get() == tracks.size
        save(complete = ok)
        Log.i(TAG, "read ${read.get()} new of ${tracks.size} songs in ${System.currentTimeMillis() - start} ms" + if (ok) "" else " (stopped)")
        return ok
    }

    /** Passa as músicas de [first] (um álbum aberto) para a frente da fila, na ordem em que estão. */
    fun prioritize(first: List<Track>) {
        val set = first.toHashSet()
        synchronized(queue) {
            val moved = ArrayList<Track>()
            val iter = queue.iterator()
            while (iter.hasNext()) { val t = iter.next(); if (t in set) { iter.remove(); moved += t } }
            for (t in moved.asReversed()) queue.addFirst(t)
        }
    }

    companion object {
        private const val TAG = "TrackInfoReader"
        /** Letras lidas ao mesmo tempo (prioridade baixa para não disputar com as animações da UI). */
        private const val THREADS = 4
        /** Intervalo entre as gravações do progresso (ms). */
        private const val SAVE_MS = 10_000L
        /** Uma gravação por vez, de qualquer leitura (uma cancelada e uma nova podiam gravar juntas). */
        private val SAVE_LOCK = Any()
        @Volatile private var handedOff: Pair<Long, Map<String, Pair<Long, String>>>? = null
        private val transientFailed = java.util.Collections.synchronizedSet(HashSet<String>())

        fun cacheFile(ctx: Context) = File(ctx.filesDir, "info_cache.json")

        fun key(t: Track, id: String) = t.tree.toString() + "|" + id
        fun embeddedKey(t: Track) = t.tree.toString() + "|" + t.docId + "|emb"

        /**
         * Valor guardado: "W", "L" ou "N" (sincronia), "1" se tiver asteriscos, "1" se foi gravado
         * pelo app, "1" se o formato é desconhecido, "1" se foi convertida do outro formato, "1" se
         * teve a voz ou o tempo editado pelo usuário e "1" se o app trocou palavras censuradas.
         */
        fun code(f: Track.Facts): String = f.sync.name.first() + (if (f.censored) "1" else "0") + (if (f.byApp) "1" else "0") + (if (f.unknown) "1" else "0") + (if (f.converted) "1" else "0") + (if (f.voicesEdited) "1" else "0") + (if (f.wordsFixed) "1" else "0") + CODE_VERSION

        /**
         * Versão das regras de leitura no fim do valor guardado. Valores de regras antigas (antes
         * da 3.50) fazem o arquivo ser lido de novo uma vez.
         */
        // "3": a 3.45 gravou valores de uma leitura que falhou no Android (padrão de texto inválido)
        // "4": a 3.73 guarda também se a letra foi convertida
        // "5": guarda também se as vozes foram editadas pelo usuário
        // "6": guarda também se o app trocou palavras censuradas. Os valores "5" continuam valendo
        // (nenhuma letra tinha a marca antes), para a biblioteca não ser lida de novo.
        // "7": o .lrc conta como censurado com um tempo por letra ("<t>*<t>*"). Só os .lrc são lidos
        // de novo; os valores "5" e "6" do .ttml e da letra embutida continuam valendo.
        private const val CODE_VERSION = "7"
        private const val NO_EMBEDDED = "-" + CODE_VERSION
        private fun current(v: String) = (v.length >= 8 && v.substring(7) in setOf("6", CODE_VERSION)) || (v.length == 7 && v[6] == '5')
        /** Valor guardado de um .lrc: só o da regra atual. */
        private fun currentLrc(v: String) = v.length >= 8 && v.substring(7) == CODE_VERSION
        private fun noEmbedded(v: String) = v == NO_EMBEDDED || v == "-6" || v == "-5"

        /** Lê o valor guardado (de [code]). */
        fun facts(v: String) = Track.Facts(
            when (v.firstOrNull()) { 'W' -> Sync.WORD; 'L' -> Sync.LINE; else -> Sync.NONE },
            v.getOrNull(1) == '1',
            v.getOrNull(2) == '1',
            v.getOrNull(3) == '1',
            v.getOrNull(4) == '1',
            v.getOrNull(5) == '1',
            v.getOrNull(6) == '1',
        )

        /** Asteriscos num .lrc, também com um tempo por letra ([Censor.countLrc]). */
        fun lrcCensored(text: String) = Censor.countLrc(text) > 0

        fun ttmlFacts(text: String): Track.Facts {
            val unknown = LyricsFormat.ttmlUnknown(text)
            val info = runCatching { TtmlInfo.of(com.vidal.ttmldownloader.lyrics.TtmlPrep.prepare(text)) }.getOrNull()
            return Track.Facts(info?.sync ?: Sync.NONE, (info?.censored ?: 0) > 0, AppMark.inTtml(text), unknown || info == null, AppMark.convertedTtml(text), AppMark.editedTtml(text), AppMark.wordsFixedTtml(text))
        }

        /** .lrc e os outros formatos no lugar dele (.elrc, .srt, .vtt, .yrc, .txt): a sincronia vem da leitura completa. */
        fun lrcFacts(text: String, name: String = "x.lrc", parsedSync: Sync? = null): Track.Facts {
            val sync = parsedSync ?: runCatching { com.vidal.ttmldownloader.lyrics.LyricsTimeline.syncOf(com.vidal.ttmldownloader.lyrics.LyricsTimeline.parseText(name, text)) }
                .getOrElse { LrcInfo.of(text).sync }
            return Track.Facts(sync, lrcCensored(text), AppMark.inLrc(text), sync == Sync.NONE && LyricsFormat.lrcUnknown(text), AppMark.convertedLrc(text), AppMark.editedLrc(text), AppMark.wordsFixedLrc(text))
        }

        fun embeddedFacts(text: String): Track.Facts {
            if (text.contains("<tt") && text.contains("</")) return ttmlFacts(text)
            val name = if (EmbeddedLyrics.looksSynced(text)) "embedded.lrc" else "embedded.txt"
            return lrcFacts(text, name)
        }

        /**
         * Aplica de uma vez o que já está no cache (sem abrir nenhum arquivo): cada letra cuja data
         * não mudou ganha a sincronia e os asteriscos guardados. As que faltarem ficam para [run].
         */
        fun applyCached(ctx: Context, tracks: List<Track>) {
            val f = cacheFile(ctx)
            val ts = f.lastModified()
            val old = load(f)
            if (old.isEmpty()) return
            synchronized(SAVE_LOCK) { handedOff = ts to old }
            for (t in tracks) {
                val ttml = t.ttmlId
                if (ttml != null && t.ttmlFacts == null && t.ttmlMtime > 0) {
                    val e = old[key(t, ttml)]
                    if (e != null && e.first == t.ttmlMtime && current(e.second)) t.ttmlFacts = facts(e.second)
                }
                val lrc = t.lrcId
                if (lrc != null && t.lrcFacts == null && t.lrcMtime > 0) {
                    val e = old[key(t, lrc)]
                    if (e != null && e.first == t.lrcMtime && currentLrc(e.second)) t.lrcFacts = facts(e.second)
                }
                if (!t.embeddedChecked && t.mtime > 0) {
                    val e = old[embeddedKey(t)]
                    if (e != null && e.first == t.mtime) {
                        if (noEmbedded(e.second)) {
                            t.embeddedFacts = null
                            t.embeddedChecked = true
                        } else if (current(e.second)) {
                            t.embeddedFacts = facts(e.second)
                            t.embeddedChecked = true
                        }
                    }
                }
            }
        }

        private fun consumeHandedOff(file: File): Map<String, Pair<Long, String>>? = synchronized(SAVE_LOCK) {
            val h = handedOff ?: return null
            handedOff = null
            if (file.lastModified() == h.first) h.second else null
        }

        private fun load(file: File): Map<String, Pair<Long, String>> = synchronized(SAVE_LOCK) {
            if (!file.isFile) return emptyMap()
            try {
                JsonReader(file.bufferedReader(Charsets.UTF_8)).use { r ->
                    val out = HashMap<String, Pair<Long, String>>(4096)
                    r.beginObject()
                    while (r.hasNext()) {
                        val k = r.nextName()
                        r.beginArray()
                        val m = r.nextLong()
                        val c = r.nextString()
                        while (r.hasNext()) r.skipValue()
                        r.endArray()
                        out[k] = m to c
                    }
                    r.endObject()
                    out
                }
            } catch (_: Exception) { emptyMap() }
        }
    }

    /** Guarda o que já se sabe da música (sem abrir arquivos), para não sumir do cache. */
    private fun remember(t: Track) {
        t.ttmlId?.let { id ->
            val k = key(t, id)
            if (k !in transientFailed) store(k, t.ttmlMtime, t.ttmlFacts)
        }
        t.lrcId?.let { id ->
            val k = key(t, id)
            if (k !in transientFailed) store(k, t.lrcMtime, t.lrcFacts)
        }
        val ek = embeddedKey(t)
        if (t.embeddedChecked && t.mtime > 0) {
            if (ek !in transientFailed) fresh[ek] = t.mtime to (t.embeddedFacts?.let { code(it) } ?: NO_EMBEDDED)
        } else if (t.mtime > 0) {
            old[ek]?.let { fresh[ek] = it }
        }
    }

    private fun store(k: String, mtime: Long, f: Track.Facts?) {
        if (f != null && mtime > 0) fresh[k] = mtime to code(f) else old[k]?.let { fresh[k] = it }
    }

    /** Valor guardado para o arquivo, se a data dele não mudou; senão, [compute] e guarda. */
    private fun cached(k: String, mtime: Long, lrc: Boolean = false, compute: () -> String): String {
        if (mtime > 0) {
            val e = old[k]
            val valid = if (lrc) currentLrc(e?.second ?: "") else e != null && (noEmbedded(e.second) || current(e.second))
            if (e != null && e.first == mtime && valid) { fresh[k] = e; return e.second }
        }
        val v = compute()
        if (mtime > 0) fresh[k] = mtime to v
        return v
    }

    private fun readText(t: Track, id: String): String =
        ctx.contentResolver.readLyricsBytes(DocumentsContract.buildDocumentUriUsingTree(t.tree, id))
            ?.let { com.vidal.ttmldownloader.lyrics.LyricsText.decode(it) }
            ?: throw java.io.IOException("can't open stream for $id")

    /** Lê o .ttml, o .lrc e a letra embutida que ainda não foram lidos (cada um com a própria sincronia). */
    private fun readLyrics(t: Track, cancelled: () -> Boolean) {
        val ttml = t.ttmlId
        if (ttml != null && !cancelled()) {
            val k = key(t, ttml)
            if (t.ttmlFacts != null) {
                if (k !in transientFailed) store(k, t.ttmlMtime, t.ttmlFacts)
            } else {
                // Erro ao abrir o arquivo: "Unknown format" agora, mas sem guardar no cache (antes, uma
                // falha passageira deixava a letra como desconhecida até o arquivo mudar)
                val v = try {
                    cached(k, t.ttmlMtime) { code(ttmlFacts(readText(t, ttml))) }.also { transientFailed.remove(k) }
                } catch (_: Exception) {
                    transientFailed += k
                    "N00100"
                }
                if (!cancelled() && t.ttmlId == ttml && t.ttmlFacts == null) t.ttmlFacts = facts(v)
            }
        }
        val lrc = t.lrcId
        if (lrc != null && !cancelled()) {
            val k = key(t, lrc)
            if (t.lrcFacts != null) {
                if (k !in transientFailed) store(k, t.lrcMtime, t.lrcFacts)
            } else {
                val v = try {
                    cached(k, t.lrcMtime, lrc = true) { code(lrcFacts(readText(t, lrc), t.lrcFile)) }.also { transientFailed.remove(k) }
                } catch (_: Exception) {
                    transientFailed += k
                    "N00100"
                }
                if (!cancelled() && t.lrcId == lrc && t.lrcFacts == null) t.lrcFacts = facts(v)
            }
        }
        if (!cancelled()) {
            val ek = embeddedKey(t)
            if (t.embeddedChecked) {
                if (t.mtime > 0 && ek !in transientFailed) {
                    fresh[ek] = t.mtime to (t.embeddedFacts?.let { code(it) } ?: NO_EMBEDDED)
                }
            } else {
                val v = try {
                    cached(ek, t.mtime) {
                        val stream = ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(t.tree, t.docId))
                            ?: throw java.io.IOException("can't open stream for ${t.docId}")
                        val text = stream.use { EmbeddedLyrics.read(t.name, it) }
                        if (text != null) code(embeddedFacts(text)) else NO_EMBEDDED
                    }.also { transientFailed.remove(ek) }
                } catch (_: Exception) {
                    transientFailed += ek
                    null
                }
                if (!cancelled() && !t.embeddedChecked) {
                    t.embeddedFacts = if (v != null && !noEmbedded(v)) facts(v) else null
                    t.embeddedChecked = true
                }
            }
        }
    }

    /**
     * Grava o cache. Com a leitura completa, fica só o que foi usado agora (some o que é de arquivos
     * que não existem mais). Incompleta, mantém também o que já estava guardado.
     */
    private fun save(complete: Boolean): Unit = synchronized(SAVE_LOCK) {
        handedOff = null
        if (fresh.isEmpty() && !complete) return
        try {
            val all = if (complete) fresh else old + fresh
            com.vidal.ttmldownloader.storage.SafeWrite.writeLocal(file) { tmp ->
                JsonWriter(tmp.bufferedWriter(Charsets.UTF_8)).use { w ->
                    w.beginObject()
                    for ((k, v) in all) {
                        w.name(k).beginArray().value(v.first).value(v.second).endArray()
                    }
                    w.endObject()
                }
            }
        } catch (e: Throwable) { Log.w(TAG, "can't save the cache", e) }
    }
}
