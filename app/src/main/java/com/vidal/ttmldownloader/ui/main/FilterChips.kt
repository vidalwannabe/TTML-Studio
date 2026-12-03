package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import java.text.NumberFormat

/**
 * Faixa de chips de filtro da tela inicial: All, With lyrics e Missing ficam na faixa de cima (um
 * por vez); os outros podem ser combinados e descem para a fileira de baixo. Chips lentos mostram
 * o indicador de leitura do M3 Expressive e a porcentagem até a leitura terminar.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FilterChipRows(
    filters: List<Filter>,
    counts: IntArray,
    selectedFilter: Filter,
    multi: List<Filter>,
    searching: Boolean,
    scanning: Boolean,
    lyricsDone: Boolean,
    infoPercent: Int?,
    fadeCountsTrigger: Int,
    nf: NumberFormat,
    onToggle: (Filter) -> Unit,
) {
    val chosenKeys = remember(multi) { multi.map { it.key }.toSet() }
    fun isSelected(f: Filter) = if (f.exclusive) multi.isEmpty() && selectedFilter.key == f.key else f.key in chosenKeys
    fun isLoading(f: Filter) = !scanning && f.slow && !lyricsDone

    val countFade = remember { Animatable(1f) }
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    LaunchedEffect(fadeCountsTrigger) {
        if (fadeCountsTrigger == 0) return@LaunchedEffect
        countFade.snapTo(0.25f)
        countFade.animateTo(1f, effects)
    }

    val indexByKey = remember(filters) { filters.withIndex().associate { it.value.key to it.index } }
    val bottom = multi
    var lastBottom by remember { mutableStateOf<List<Filter>>(emptyList()) }
    SideEffect {
        if (bottom.isNotEmpty()) lastBottom = bottom
    }
    val shownBottom = if (bottom.isNotEmpty()) bottom else lastBottom

    // Molas firmes sem passagem de alvo para respostas rápidas ao toque.
    // Row com horizontalScroll (sem reciclagem de LazyRow) evita glitches de animateContentSize/placement no fling rápido.
    val rowSpec = spring<androidx.compose.ui.unit.IntSize>(Spring.DampingRatioNoBouncy, stiffness = 700f)
    var prevSearching by remember { mutableStateOf(searching) }
    SideEffect { prevSearching = searching }
    val instantHideShow = searching || prevSearching
    val topScroll = rememberScrollState()
    val bottomScroll = rememberScrollState()
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(topScroll)
                    .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = if (bottom.isNotEmpty()) 8.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for ((i, f) in filters.withIndex()) {
                    key(f.key) {
                        val count = counts.getOrElse(i) { 0 }
                        val visibleInTop = f.key !in chosenKeys && !(f.hideEmpty && count == 0 && !isLoading(f) && !isSelected(f))
                        AnimatedVisibility(
                            visible = visibleInTop,
                            enter = if (instantHideShow) EnterTransition.None else expandHorizontally(rowSpec, expandFrom = Alignment.Start) + fadeIn(tween(120)),
                            exit = if (instantHideShow) ExitTransition.None else shrinkHorizontally(rowSpec, shrinkTowards = Alignment.Start) + fadeOut(tween(90)),
                        ) {
                            ChipItem(
                                filter = f,
                                count = count,
                                selected = isSelected(f),
                                loading = isLoading(f),
                                infoPercent = infoPercent,
                                countAlpha = { countFade.value },
                                nf = nf,
                                onClick = { onToggle(f) },
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = bottom.isNotEmpty(),
                enter = expandVertically(rowSpec, expandFrom = Alignment.Top) + fadeIn(tween(120)),
                exit = shrinkVertically(rowSpec, shrinkTowards = Alignment.Top) + fadeOut(tween(90)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(bottomScroll)
                        .padding(start = 16.dp, top = 0.dp, end = 8.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (f in shownBottom) {
                        key("b:${f.key}") {
                            val idx = indexByKey[f.key] ?: 0
                            val count = counts.getOrElse(idx) { 0 }
                            ChipItem(
                                filter = f,
                                count = count,
                                selected = true,
                                loading = isLoading(f),
                                infoPercent = infoPercent,
                                countAlpha = { countFade.value },
                                nf = nf,
                                onClick = { onToggle(f) },
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChipItem(
    filter: Filter,
    count: Int,
    selected: Boolean,
    loading: Boolean,
    infoPercent: Int?,
    countAlpha: () -> Float,
    nf: NumberFormat,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val view = LocalView.current
    val bg by animateColorAsState(if (selected) surfaces.selection else surfaces.selection.copy(alpha = 0f), tween(120), label = "chip bg")
    val fg by animateColorAsState(if (selected) surfaces.onSelection else colors.onSurfaceVariant, tween(120), label = "chip fg")
    val border by animateColorAsState(if (selected) Color.Transparent else colors.outline, tween(120), label = "chip border")
    val desc = (if (loading) "${filter.label}, ${nf.format(count)} so far, checking files" + (infoPercent?.let { ", $it percent" } ?: "") else filter.label) +
        if (selected) ", selected" else ""
    FilterChip(
        selected = selected,
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        },
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = bg,
            labelColor = fg,
            iconColor = fg,
            selectedContainerColor = bg,
            selectedLabelColor = fg,
            selectedLeadingIconColor = fg,
            selectedTrailingIconColor = fg,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = border,
            selectedBorderColor = border,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.dp,
        ),
        leadingIcon = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
        trailingIcon = if (loading) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(modifier = Modifier.size(16.dp), color = fg.copy(alpha = 0.75f))
                    if (infoPercent != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "$infoPercent%",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = fg.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        } else null,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    filter.label,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    nf.format(count),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    modifier = Modifier.graphicsLayer { alpha = countAlpha() },
                )
            }
        },
        modifier = modifier
            .semantics { contentDescription = desc },
    )
}
