@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.ui.download.*

/**
 * Uma parte da linha (vocal principal ou de fundo). Com [fill] (a animação por palavra), a parte
 * é desenhada de novo por cima na cor [fill], recortada no trecho já cantado de cada palavra: o
 * texto não é refeito a cada passo, então as letras não mudam de posição nem parecem crescer. O
 * vocal de fundo ([dim]) fica mais fraco nas duas camadas.
 */
@Composable
internal fun LyricsPreviewActivity.KaraokeText(lineIndex: Int, part: Part, style: TextStyle, base: Color, fill: Color?, dim: Boolean, fillWidth: Boolean = true) {
    val fade = if (dim) 0.6f else 1f
    var layout by remember(part.text) { mutableStateOf<TextLayoutResult?>(null) }
    val highlight = if (fill == null) Modifier else remember(lineIndex, part, fill, fade) {
        Modifier.drawWithCache {
            val geometry = layout?.takeIf { part.text.isNotEmpty() && it.layoutInput.text.text == part.text }
                ?.let { KaraokeGeometry(it, part.ranges) }
            val color = fill.copy(alpha = fill.alpha * fade)
            onDrawWithContent {
                drawContent()
                val fractions = karaokeFrame.fills(lineIndex) ?: return@onDrawWithContent
                geometry?.draw(this, fractions, color)
            }
        }
    }
    Text(
        part.text,
        style = style,
        color = base.copy(alpha = base.alpha * fade),
        textAlign = part.side.align(),
        onTextLayout = { layout = it },
        modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier).then(highlight),
    )
}


internal fun LyricsTimeline.Side.align() = when (this) {
    LyricsTimeline.Side.LEFT -> TextAlign.Left
    LyricsTimeline.Side.RIGHT -> TextAlign.Right
    LyricsTimeline.Side.CENTER -> TextAlign.Center
}
