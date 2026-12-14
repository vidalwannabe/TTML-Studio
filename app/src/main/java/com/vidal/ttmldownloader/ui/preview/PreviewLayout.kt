package com.vidal.ttmldownloader.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Mantém a medida do conteúdo durante a transição, sem refazer as quebras de texto. */
internal fun Modifier.revealHeight(fraction: Float, direction: Float = 0f) =
    clipToBounds().layout { measurable, constraints ->
        val child = measurable.measure(constraints.copy(minHeight = 0))
        val height = (child.height * fraction).roundToInt()
        layout(child.width, height) {
            child.placeRelativeWithLayer(0, height - child.height) {
                alpha = fraction
                translationX = direction * (1f - fraction) * child.width * 0.22f
            }
        }
    }

/**
 * A primeira linha de selos termina na base da capa. As demais continuam na
 * coluna do título e aumentam a altura do cabeçalho sem comprimir o texto.
 */
@Composable
internal fun PreviewHeader(
    modifier: Modifier,
    cover: @Composable () -> Unit,
    title: @Composable () -> Unit,
    album: @Composable () -> Unit,
    pills: @Composable () -> Unit,
) {
    Layout(contents = listOf(cover, title, album, pills), modifier = modifier) { (art, name, sub, badges), bounds ->
        val width = bounds.maxWidth
        val loose = Constraints(maxWidth = width)
        val image = art.singleOrNull()?.measure(loose)
        val start = image?.let { (it.width + 13.dp.roundToPx()).coerceAtMost(width) } ?: 0
        val textWidth = width - start
        val gap = 2.dp.roundToPx()
        val spacing = 4.dp.roundToPx()
        val textBounds = Constraints(maxWidth = textWidth)
        val chips = badges.map { it.measure(textBounds) }
        val rows = wrapPreviewPills(width, start, spacing, chips.size) { chips[it].width }
        val chipHeight = chips.maxOfOrNull { it.height } ?: 0
        val reserve = if (chips.isNotEmpty()) chipHeight + gap else 0
        val subtitle = sub.firstOrNull()?.measure(textBounds)
        val subHeight = if (subtitle != null) subtitle.height + gap else 0
        val titleRoom = image?.let { (it.height - reserve - subHeight).coerceAtLeast(16.sp.roundToPx()) } ?: Constraints.Infinity
        val heading = name.single().measure(Constraints(maxWidth = textWidth, maxHeight = titleRoom))
        val base = maxOf(image?.height ?: 0, heading.height + subHeight + reserve)
        val extraRows = rows.lastOrNull()?.row ?: 0
        layout(width, base + extraRows * (chipHeight + spacing)) {
            image?.placeRelative(0, 0)
            heading.placeRelative(start, 0)
            subtitle?.placeRelative(start, heading.height + gap)
            chips.forEachIndexed { i, chip ->
                val pos = rows[i]
                chip.placeRelative(pos.x, base - chip.height + pos.row * (chipHeight + spacing))
            }
        }
    }
}

internal data class PillPosition(val x: Int, val row: Int)

internal inline fun wrapPreviewPills(
    width: Int, start: Int, spacing: Int, count: Int, widthAt: (Int) -> Int,
): List<PillPosition> {
    var x = start
    var row = 0
    return List(count) { i ->
        val w = widthAt(i)
        if (x > start && x + w > width) {
            row++
            x = start
        }
        val position = PillPosition(x, row)
        x += w + spacing
        position
    }
}

/** Centraliza a ficha inteira ou não a posiciona. O botão e o player têm prioridade. */
internal fun Modifier.onlyIfFits() = layout { measurable, bounds ->
    val child = measurable.measure(bounds.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(bounds.maxWidth, bounds.maxHeight) {
        if (child.height <= bounds.maxHeight) child.placeRelative(0, (bounds.maxHeight - child.height) / 2)
    }
}
