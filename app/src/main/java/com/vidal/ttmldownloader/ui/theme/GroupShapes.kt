package com.vidal.ttmldownloader.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun groupItemShapes(index: Int, count: Int, big: Dp = 24.dp, small: Dp = 6.dp): ListItemShapes {
    val top = if (count <= 1 || index == 0) big else small
    val bottom = if (count <= 1 || index == count - 1) big else small
    return groupCorners(index, count, top, bottom)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun groupCorners(index: Int, count: Int, top: Dp, bottom: Dp): ListItemShapes {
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
