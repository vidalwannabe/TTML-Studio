package com.vidal.ttmldownloader.ui.preview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import kotlin.math.ceil

/** Geometria de uma parte da letra, válida apenas enquanto o layout do texto for o mesmo. */
internal class KaraokeGeometry(
    private val layout: TextLayoutResult,
    ranges: Map<Int, IntArray>,
) {
    private val length = layout.layoutInput.text.length
    private val horizontal = FloatArray(length) { Float.NaN }
    private val rows = Array(layout.lineCount) { Row(it) }

    private inner class Row(index: Int) {
        val left = layout.getLineLeft(index)
        val right = layout.getLineRight(index)
        val top = layout.getLineTop(index)
        val bottom = layout.getLineBottom(index)
        val end = layout.getLineEnd(index)
        val edge = if (rtl(maxOf(0, end - 1))) left else right
    }

    private fun rtl(index: Int) = layout.getBidiRunDirection(index) == ResolvedTextDirection.Rtl

    // Mede cada posição só quando a cor chega nela. Não mede toda a frase ao trocar de linha.
    private fun horizontalAt(i: Int): Float {
        val cached = horizontal[i]
        if (!cached.isNaN()) return cached
        return layout.getHorizontalPosition(i, usePrimaryDirection = true).also { horizontal[i] = it }
    }

    private fun xOf(row: Row, pos: Float): Float {
        val i = pos.toInt()
        if (i >= row.end) return row.edge
        val x = horizontalAt(i)
        if (pos == i.toFloat()) return x
        val next = if (i + 1 < row.end) horizontalAt(i + 1) else row.edge
        return x + (next - x) * (pos - i)
    }

    private inner class Word(val index: Int, val start: Int, val end: Int) {
        val firstRow = layout.getLineForOffset(start)
        val lastRow = layout.getLineForOffset(end - 1)
        val rtl = rtl(start)
        val startX = xOf(rows[firstRow], start.toFloat())
        val endX = xOf(rows[lastRow], end.toFloat())
    }

    private val words = ranges.mapNotNull { (index, range) ->
        val start = range[0]
        val end = minOf(range[1], length)
        if (start < end) Word(index, start, end) else null
    }.toTypedArray()

    fun draw(scope: DrawScope, fractions: FloatArray, color: Color) = with(scope) {
        for (word in words) {
            if (word.index !in fractions.indices) continue
            val fraction = fractions[word.index]
            if (fraction <= 0f) continue
            val pos = word.start + (word.end - word.start) * fraction
            if (pos <= word.start) continue
            val last = if (word.firstRow == word.lastRow || fraction == 1f) word.lastRow
                else layout.getLineForOffset(ceil(pos).toInt() - 1)
            for (i in word.firstRow..last) {
                val row = rows[i]
                val a = if (i == word.firstRow) word.startX else if (word.rtl) row.right else row.left
                val b = when {
                    i != last -> if (word.rtl) row.left else row.right
                    fraction == 1f -> word.endX
                    else -> xOf(row, pos)
                }
                if (a == b) continue
                clipRect(minOf(a, b), row.top, maxOf(a, b), row.bottom) {
                    drawText(layout, color = color)
                }
            }
        }
    }
}
