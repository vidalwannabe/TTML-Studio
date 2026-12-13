package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/** O editor só pode criar um offset depois de confirmar o valor para este arquivo. */
internal class OffsetConfirmation(val value: Long) :
    IllegalStateException("Keeping these lines separate requires [offset:+$value].")

/** Plano único para marcas de linha, palavras, fins e vocais de fundo. */
internal class LrcTiming private constructor(
    private val doc: LrcDocument,
    private val delta: Long,
    private val header: Long = -doc.offset,
) {
    val insert = if (doc.headers.isEmpty() && header != 0L) "[offset:+$header]" else null

    // Ao atrasar, o zero já ouvido é o ponto de partida, mesmo quando o tempo escrito é menor.
    private fun stored(raw: Long): Long {
        val base = if (delta > 0) maxOf(raw, header) else raw
        return (base + delta).coerceAtLeast(0L)
    }

    fun needsSplit(group: List<LrcEntry>): Boolean {
        val limit = when {
            delta < 0 -> -delta
            delta > 0 && header > 0 -> header
            else -> return false
        }
        // Sem marcas de palavra, os tempos de linha podem continuar agrupados.
        val first = group.first()
        if (group.size == 1 || (first.words.isEmpty() && first.backing.none { it.words.isNotEmpty() })) return false
        return group.any { it.hasMarkBefore(limit) }
    }

    fun render(row: Int, line: String): String {
        val match = doc.headers[row]
        if (match != null && header != -doc.offset) {
            val value = if (header > 0 && match.groupValues[1].startsWith('+')) "+$header" else header.toString()
            return line.replaceRange(match.groups[1]!!.range, value)
        }
        if (delta == 0L) return line
        return Lrc.mapTimed(line, { marks -> LyricsShift.mapMarks(marks, LyricsText.LRC_STAMP, ::stored) }) {
            body, regex -> LyricsShift.mapMarks(body, regex, ::stored)
        }
    }

    companion object {
        // O tempo audível em zero já perdeu a distância original até a primeira palavra.
        // Inspecionar as marcas escritas, inclusive fins sem texto, antes de separar um refrão.
        private fun LrcEntry.hasMarkBefore(limit: Long): Boolean {
            if (rawMs == null) return false
            if (rawMs < limit) return true
            fun before(m: MatchResult) = LyricsText.parseLrcMs(m) + deltaMs < limit
            return Lrc.wordMarks(body).scan(body).any(::before) ||
                backing.any { LyricsText.LRC_WORD.scan(it.body).any(::before) }
        }

        fun plan(doc: LrcDocument, ms: Long, approvedOffset: Long?): LrcTiming {
            check(!doc.invalidOffset) { "Invalid or conflicting LRC offset tags. Check the original file." }
            check(ms in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "Timing adjustment is out of range." }
            if (ms == 0L) return LrcTiming(doc, 0)
            // Com [offset:-N], o menor tempo reproduzível é N. Se necessário,
            // incorporar o offset e o ajuste juntos e manter a etiqueta no lugar.
            val bake = doc.offset > 0 && ms < 0 && doc.entries.any { it.hasMarkBefore(-ms) }
            val plan = if (bake) LrcTiming(doc, ms + doc.offset, 0) else LrcTiming(doc, ms)
            // A projeção é monótona. Basta comparar vizinhos, incluindo pausas e duetos.
            var previous: Long? = null
            for (entry in doc.timeline) {
                val raw = entry.rawMs ?: continue
                if (previous != null && previous != raw && plan.stored(previous) == plan.stored(raw)) {
                    check(ms < 0) {
                        "Delaying lines already at zero would merge them. Reduce the original offset first."
                    }
                    // Adiantar pelo cabeçalho preserva todas as distâncias e todos os pares originais.
                    val header = -doc.offset - ms
                    check(header in 1..Int.MAX_VALUE.toLong()) { "The required LRC offset is out of range." }
                    if (doc.headers.isEmpty() && approvedOffset != header) throw OffsetConfirmation(header)
                    return LrcTiming(doc, 0, header)
                }
                previous = raw
            }
            return plan
        }
    }
}
