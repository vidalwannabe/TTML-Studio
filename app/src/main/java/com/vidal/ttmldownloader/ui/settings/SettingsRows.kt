@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.preferences.*
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import com.vidal.ttmldownloader.ui.theme.groupItemShapes

// Textos (os tamanhos da versão em Views, nos estilos do M3)
internal val titleStyle: TextStyle @Composable get() = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, lineHeight = 21.sp)
internal val subtitleStyle: TextStyle @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp)

/** Cores das linhas dos grupos: o cartão da 4.0, também com a linha desativada. */
internal val rowColors: ListItemColors
    @Composable get() = groupItemColors(LocalAppSurfaces.current.card)

/** Botões tonais redondos que mudam de formato ao apertar (M3 Expressive). */
internal val pillShapes @Composable get() = ButtonDefaults.shapes(shape = CircleShape)


@Composable
internal fun CategoryRow(title: String, subtitle: String, iconRes: Int, shapes: ListItemShapes, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        colors = rowColors,
        contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            Box(
                Modifier.size(40.dp).background(colors.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(iconRes), contentDescription = null, tint = colors.onSecondaryContainer, modifier = Modifier.size(20.dp))
            }
        },
        supportingContent = { Text(subtitle, style = subtitleStyle, color = colors.onSurfaceVariant) },
        trailingContent = {
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(22.dp))
        },
    ) { Text(title, style = titleStyle, color = colors.onSurface) }
}

@Composable
internal fun ExtraRow(title: String, value: String, shapes: ListItemShapes, select: () -> Unit) {
    SegmentedListItem(onClick = select, shapes = shapes, colors = rowColors,
        supportingContent = { Text(value, style = subtitleStyle) },
        trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) }
    ) { Text(title, style = titleStyle) }
}

/** Título de seção (como "Sources" e "Tweaks"). */
@Composable
internal fun Header(text: String, bottom: Int = 8) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmallEmphasized.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.01.em),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 14.dp, end = 6.dp, bottom = bottom.dp),
    )
}

/** Linhas de um [Group]; cada uma recebe os formatos que lhe cabem no grupo. */
internal class GroupScope {
    val rows = mutableListOf<@Composable (ListItemShapes) -> Unit>()
    fun item(content: @Composable (ListItemShapes) -> Unit) { rows += content }
}

/**
 * Grupo de linhas ([SegmentedListItem]): cada linha num cartão próprio, 3 dp entre elas, cantos
 * de 24 dp nas pontas do grupo e 6 dp entre as linhas (os da 4.0). Uma linha só tem os quatro
 * cantos de 24 dp.
 */
@Composable
internal fun Group(build: GroupScope.() -> Unit) {
    val rows = GroupScope().apply(build).rows
    Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEachIndexed { i, row -> row(groupItemShapes(i, rows.size, 24.dp, 6.dp)) }
    }
}

/** Linha com título, explicação e chave: a linha inteira liga e desliga. */
@Composable
internal fun SwitchRow(
    title: String, checked: Boolean, shapes: ListItemShapes, subtitle: AnnotatedString? = null, enabled: Boolean = true,
    colors: ListItemColors = rowColors,
    padding: PaddingValues = PaddingValues(start = 20.dp, top = if (subtitle == null) 16.dp else 14.dp, end = 16.dp, bottom = if (subtitle == null) 16.dp else 14.dp),
    onChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onChange,
        shapes = shapes,
        enabled = enabled,
        colors = colors,
        contentPadding = padding,
        verticalAlignment = Alignment.CenterVertically,
        supportingContent = subtitle?.let { { Text(it, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                thumbContent = if (checked) {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                } else null,
            )
        },
    ) { Text(title, style = titleStyle, color = MaterialTheme.colorScheme.onSurface) }
}

/**
 * Linha de escolha: título, explicação e um botão tonal com a opção atual e a seta. Tocar na
 * linha ou no botão abre o menu, com a escolhida em destaque e o visto
 * ([SelectableDropdownMenuItem]).
 */
@Composable
internal fun ChoiceRow(
    title: String, subtitle: String?, options: List<String>, selected: Int,
    shapes: ListItemShapes, labelMaxLines: Int = 1, onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val surfaces = LocalAppSurfaces.current
    SegmentedListItem(
        onClick = { open = true },
        shapes = shapes,
        colors = rowColors,
        contentPadding = PaddingValues(start = 20.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        supportingContent = subtitle?.let { { Text(it, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        trailingContent = {
            Box {
                FilledTonalButton(
                    onClick = { open = true },
                    shapes = pillShapes,
                    contentPadding = PaddingValues(start = 14.dp, end = 8.dp),
                    modifier = Modifier.heightIn(min = 40.dp).semantics { contentDescription = "$title: ${options[selected]}" },
                ) {
                    Text(options[selected], style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), maxLines = labelMaxLines)
                    Spacer(Modifier.width(4.dp))
                    Icon(painterResource(R.drawable.ic_arrow_down), contentDescription = null, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = surfaces.inset,
                ) {
                    val itemShape = RoundedCornerShape(14.dp)
                    options.forEachIndexed { i, label ->
                        SelectableDropdownMenuItem(
                            selected = i == selected,
                            onClick = { open = false; if (i != selected) onPick(i) },
                            text = { Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp)) },
                            shapes = MenuDefaults.itemShapes(shape = itemShape, selectedShape = itemShape),
                            // O visto só na escolhida; nas outras, o mesmo espaço vazio (textos alinhados)
                            leadingIcon = { Spacer(Modifier.size(20.dp)) },
                            selectedLeadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(20.dp)) },
                            colors = MenuDefaults.selectableItemColors(
                                containerColor = Color.Transparent,
                                selectedContainerColor = surfaces.selection,
                                selectedTextColor = surfaces.onSelection,
                                selectedLeadingIconColor = surfaces.onSelection,
                            ),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        },
    ) { Text(title, style = titleStyle, color = MaterialTheme.colorScheme.onSurface) }
}
