package com.vidal.ttmldownloader.ui.preview

internal data class LineTarget(val index: Int, val bg: Boolean = false) {
    val key get() = index * 2 + if (bg) 1 else 0
}

/** A ordem visual é sempre principal, apoio, próxima linha. Um apoio avulso ocupa o primeiro lugar. */
internal class EditorSelection(models: List<LineModel>) {
    private val targets = buildList {
        models.forEachIndexed { i, model ->
            if (model.main != null || model.bg != null) add(LineTarget(i))
            if (model.main != null && model.bg != null) add(LineTarget(i, true))
        }
    }
    private val positions = IntArray(models.size * 2) { -1 }.also { out ->
        targets.forEachIndexed { i, target -> out[target.key] = i }
    }

    fun position(target: LineTarget) = positions.getOrNull(target.key) ?: -1

    /** A seleção anterior fica intacta até soltar. Recuar o dedo restaura a área abandonada. */
    inner class Drag(private val base: Set<LineTarget>, private val start: Int, val end: Int = start) {
        private val select = targets[start] !in base
        private val interval = minOf(start, end)..maxOf(start, end)
        operator fun contains(target: LineTarget) = if (position(target) in interval) select else target in base
        fun move(to: Int) = if (to == end || to !in targets.indices) this else Drag(base, start, to)
        fun finish(): Set<LineTarget> = base.toMutableSet().apply {
            for (i in interval) if (select) add(targets[i]) else remove(targets[i])
        }
    }
}

/** Velocidade em dp/s. Acelera quanto mais o dedo ultrapassa o limite da letra. */
internal fun edgeSpeed(y: Float, bottom: Float): Float {
    if (bottom <= 0f) return 0f
    val distance = y - y.coerceIn(0f, bottom)
    return (distance * 8f).coerceIn(-640f, 640f)
}

internal class VerticalBounds(var top: Float = 0f, var bottom: Float = 0f)
