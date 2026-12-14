package com.vidal.ttmldownloader.ui.preview

import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit.VoiceTag

internal data class EditSnapshot(
    val offsetMs: Long,
    val voiceEdits: Map<Int, VoiceTag>,
    val bgVoiceEdits: Map<Int, VoiceTag>,
) {
    val size get() = voiceEdits.size + bgVoiceEdits.size + 2
}

/** Guarda as alterações recentes e limita o custo de seleções que abrangem a letra inteira. */
internal fun List<EditSnapshot>.pushEdit(next: EditSnapshot): List<EditSnapshot> {
    var size = next.size
    var first = this.size
    while (first > 0 && this.size - first < 63 && size + this[first - 1].size <= 32768) {
        size += this[--first].size
    }
    return drop(first) + next
}

/** Só índices e tags no estado do Android, sem texto, áudio ou buffers do karaokê. */
internal class EditorDraft(
    val current: EditSnapshot,
    val history: List<EditSnapshot>,
    val selected: Set<LineTarget>,
) {
    fun encode(): IntArray? {
        // No máximo 256 KiB. Prioridade para a edição atual, depois seleção e desfazer.
        val limit = 65536
        if (current.size + 1 > limit) return null
        val count = minOf(selected.size, limit - current.size - 1)
        var length = current.size + count + 1
        val recent = history.asReversed().takeWhile {
            if (length + it.size > limit) false else { length += it.size; true }
        }
        val data = IntArray(length)
        var i = 0
        data[i++] = count
        for (target in selected) {
            if (i > count) break
            data[i++] = target.key
        }
        fun append(edit: EditSnapshot) {
            data[i++] = edit.offsetMs.toInt()
            data[i++] = edit.size - 2
            fun put(index: Int, bg: Boolean, tag: VoiceTag) {
                data[i++] = LineTarget(index, bg).key * 16 + tag.ordinal
            }
            edit.voiceEdits.forEach { (index, tag) -> put(index, false, tag) }
            edit.bgVoiceEdits.forEach { (index, tag) -> put(index, true, tag) }
        }
        append(current)
        recent.forEach(::append)
        return data
    }

    companion object {
        fun decode(data: IntArray, order: EditorSelection): EditorDraft? = runCatching {
            var i = 0
            fun target(key: Int): LineTarget {
                require(key >= 0)
                return LineTarget(key / 2, key % 2 == 1).also { require(order.position(it) >= 0) }
            }
            val selected = buildSet { repeat(data[i++]) { add(target(data[i++])) } }
            fun read(): EditSnapshot {
                val offset = data[i++].toLong()
                val main = mutableMapOf<Int, VoiceTag>()
                val bg = mutableMapOf<Int, VoiceTag>()
                repeat(data[i++]) {
                    val value = data[i++]
                    val line = target(value / 16)
                    val tag = VoiceTag.entries[value % 16]
                    (if (line.bg) bg else main)[line.index] = tag
                }
                return EditSnapshot(offset, main, bg)
            }
            val current = read()
            val history = buildList { while (i < data.size) add(read()) }.asReversed()
            EditorDraft(current, history, selected)
        }.getOrNull()
    }
}
