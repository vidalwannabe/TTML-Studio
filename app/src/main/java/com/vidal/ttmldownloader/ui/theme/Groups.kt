package com.vidal.ttmldownloader.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Grupos de linhas das telas em Compose (listas segmentadas do M3 Expressive, `SegmentedListItem`),
 * com o visual da versão em Views (4.0).
 *
 * Formatos de um item: em repouso, [big] nas pontas do grupo e [small] entre os itens (os cantos
 * da 4.0: 24 e 6 dp); apertado, focado ou arrastado, os formatos do M3 Expressive
 * ([ListItemDefaults.segmentedShapes]). Ligado/marcado ("selected"), o formato não muda: o
 * controle (chave, caixa) já mostra o estado.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun groupItemShapes(index: Int, count: Int, big: Dp = 24.dp, small: Dp = 6.dp): ListItemShapes {
    val top = if (index == 0) big else small
    val bottom = if (index == count - 1) big else small
    val rest = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    val m3 = ListItemDefaults.segmentedShapes(index, count)
    return ListItemShapes(
        shape = rest,
        selectedShape = rest,
        pressedShape = m3.pressedShape,
        focusedShape = m3.focusedShape,
        hoveredShape = m3.hoveredShape,
        draggedShape = m3.draggedShape,
    )
}

/**
 * Cores de um item de grupo: sempre o mesmo fundo [container], ligado/marcado ou desativado (o
 * controle já mostra o estado; pedido do usuário).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun groupItemColors(container: Color): ListItemColors =
    ListItemDefaults.segmentedColors(containerColor = container, disabledContainerColor = container, selectedContainerColor = container)
