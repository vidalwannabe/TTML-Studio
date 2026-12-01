package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.model.Filter
import com.vidal.ttmldownloader.model.Sort
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import java.text.NumberFormat
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Cabeçalho fixo da tela inicial (logo + nome do app, "Songs", resumo com números em destaque,
 * busca, botão de ordenação e chips de filtro) e a barra de seleção no topo. Ao rolar a lista,
 * a linha do nome do app sobe sob a barra de status e o grupo Rescan + Settings desce para a linha
 * do "Songs".
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PinnedLibraryHeader(
    appName: String,
    hasFolders: Boolean,
    scanning: Boolean,
    scanFound: Int,
    trackCount: Int,
    ttmlCount: Int,
    lrcCount: Int,
    query: String,
    sort: Sort,
    ascending: Boolean,
    byTags: Boolean,
    filters: List<Filter>,
    filterCounts: IntArray,
    selectedFilter: Filter,
    multi: List<Filter>,
    lyricsDone: Boolean,
    infoPercent: Int?,
    fadeCountsTrigger: Int,
    scrolledPx: Float,
    nf: NumberFormat,
    onRescan: () -> Unit,
    onOpenSettings: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearchBoundsChanged: (Rect) -> Unit,
    onSearchFocusChanged: (Boolean) -> Unit,
    onPickSort: (Sort, Boolean) -> Unit,
    onToggleFilter: (Filter) -> Unit,
    onMeasuredHeight: (Int) -> Unit,
    onCollapseLimit: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val density = LocalDensity.current
    val btnHeightPx = with(density) { 48.dp.roundToPx() }
    val songsTopPadPx = with(density) { 4.dp.roundToPx() }

    var appRowHeightPx by remember { mutableIntStateOf(0) }
    var songsRowHeightPx by remember { mutableIntStateOf(0) }
    val collapseFraction = if (hasFolders && appRowHeightPx > 0) (scrolledPx / appRowHeightPx).coerceIn(0f, 1f) else 0f
    val translateY = -collapseFraction * appRowHeightPx

    val topBtnY = ((appRowHeightPx - btnHeightPx) / 2f).coerceAtLeast(0f)
    val songsBtnY = if (hasFolders && appRowHeightPx > 0 && songsRowHeightPx > 0) {
        val inner = (songsRowHeightPx - songsTopPadPx - btnHeightPx).coerceAtLeast(0)
        appRowHeightPx + songsTopPadPx + inner / 2f
    } else {
        topBtnY
    }

    // Giro do botão Rescan: 1 volta/s rodando, completa a volta com mola ao parar, 1 volta ao tocar
    val spinAngle = remember { Animatable(0f) }
    LaunchedEffect(scanning) {
        if (scanning) {
            while (true) {
                spinAngle.animateTo(spinAngle.value + 360f, tween(1000, easing = LinearEasing))
            }
        } else {
            val rem = spinAngle.value % 360f
            if (rem > 0.5f) {
                spinAngle.animateTo(spinAngle.value + (360f - rem), motion.defaultSpatialSpec())
            } else if (rem != 0f) {
                spinAngle.snapTo(0f)
            }
        }
    }

    var sortOpen by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { onMeasuredHeight(it.height) }
            .graphicsLayer { translationY = translateY }
            .background(surfaces.screen)
            .statusBarsPadding(),
    ) {
        // Linha do nome do app e linha do "Songs" compartilham um Box para o grupo Rescan + Settings nunca sair dos limites do pai
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged {
                            appRowHeightPx = it.height
                            onCollapseLimit(it.height)
                        }
                        .padding(start = 20.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).graphicsLayer { alpha = 1f - collapseFraction },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(painterResource(R.drawable.ic_logo), contentDescription = appName, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                appName,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.Bold,
                                ),
                                maxLines = 1,
                                autoSize = TextAutoSize.StepBased(minFontSize = 15.sp, maxFontSize = 20.sp, stepSize = 1.sp),
                            )
                            Text(
                                "Synced lyrics for your music",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(if (hasFolders) 114.dp else 60.dp).height(48.dp))
                }

                if (hasFolders) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { songsRowHeightPx = it.height }
                            .padding(start = 20.dp, top = 4.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Songs",
                            style = MaterialTheme.typography.displaySmallEmphasized.copy(fontSize = 34.sp, letterSpacing = (-0.01).em),
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(114.dp).height(48.dp))
                    }
                }
            }

            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp)
                    .offset { IntOffset(0, (topBtnY + (songsBtnY - topBtnY) * collapseFraction).roundToInt()) },
            ) {
                HeaderButtonGroup(
                    hasFolders = hasFolders,
                    scanning = scanning,
                    spinDegrees = spinAngle.value,
                    onRescan = {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        if (!scanning) {
                            scope.launch { spinAngle.animateTo(spinAngle.value + 360f, motion.defaultSpatialSpec()) }
                            onRescan()
                        }
                    },
                    onOpenSettings = onOpenSettings,
                )
            }
        }

        if (hasFolders) {
            Column(Modifier.fillMaxWidth()) {
                // Resumo e contagem do scan
                val summaryKind = if (scanning) 0 else if (trackCount == 0) 1 else 2
                val summaryText = when (summaryKind) {
                    0 -> AnnotatedString("Looking for songs in your folders…")
                    1 -> AnnotatedString("No songs yet.")
                    else -> buildSummary(trackCount, ttmlCount, lrcCount, colors.onSurface, nf)
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 24.dp).padding(start = 20.dp, top = 2.dp, end = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = summaryKind to summaryText,
                            contentKey = { it.first },
                            transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                            label = "summary",
                        ) { (_, text) ->
                            Text(
                                text,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = scanning && scanFound >= 0,
                        enter = fadeIn(motion.defaultEffectsSpec()),
                        exit = fadeOut(motion.fastEffectsSpec()),
                    ) {
                        val word = if (scanFound == 1) "song" else "songs"
                        Text(
                            "${nf.format(scanFound)} $word",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = colors.primary,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }

                // Busca e ordenação
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = surfaces.inset,
                        modifier = Modifier
                            .weight(1f)
                            .onGloballyPositioned { onSearchBoundsChanged(it.boundsInWindow()) },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.weight(1f).padding(vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(
                                        "Search songs, artists or albums",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                        color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = onQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, color = colors.onSurface),
                                    cursorBrush = SolidColor(colors.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { onSearchFocusChanged(it.isFocused) },
                                )
                            }
                            AnimatedVisibility(
                                visible = query.isNotEmpty(),
                                enter = fadeIn(motion.fastEffectsSpec()) + expandHorizontally(motion.defaultSpatialSpec()),
                                exit = fadeOut(motion.fastEffectsSpec()) + shrinkHorizontally(motion.defaultSpatialSpec()),
                            ) {
                                IconButton(
                                    onClick = { onQueryChange("") },
                                    shapes = IconButtonDefaults.shapes(),
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear search", tint = colors.onSurfaceVariant)
                                }
                            }
                            if (query.isEmpty()) Spacer(Modifier.width(10.dp))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box {
                        val sortDesc = "Sort: ${sort.label}, " + if (ascending) "ascending" else "descending"
                        FilledTonalIconButton(
                            onClick = { sortOpen = true },
                            shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(16.dp)),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = colors.secondaryContainer,
                                contentColor = colors.onSecondaryContainer,
                            ),
                            modifier = Modifier.size(48.dp).semantics { contentDescription = sortDesc },
                        ) {
                            Icon(painterResource(R.drawable.ic_sort), contentDescription = null)
                        }
                        SortDropdownMenu(
                            expanded = sortOpen,
                            sort = sort,
                            ascending = ascending,
                            byTags = byTags,
                            onDismiss = { sortOpen = false },
                            onToggleDir = { asc ->
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                onPickSort(sort, asc)
                            },
                            onSelectSort = { s ->
                                sortOpen = false
                                if (s != sort) onPickSort(s, s.natural)
                            },
                        )
                    }
                }

                FilterChipRows(
                    filters = filters,
                    counts = filterCounts,
                    selectedFilter = selectedFilter,
                    multi = multi,
                    scanning = scanning,
                    lyricsDone = lyricsDone,
                    infoPercent = infoPercent,
                    fadeCountsTrigger = fadeCountsTrigger,
                    nf = nf,
                    onToggle = onToggleFilter,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeaderButtonGroup(
    hasFolders: Boolean,
    scanning: Boolean,
    spinDegrees: Float,
    onRescan: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val rescanBg by animateColorAsState(
        if (scanning) colors.secondaryContainer.copy(alpha = 0.5f) else colors.secondaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "rescan bg",
    )
    val rescanFg by animateColorAsState(
        if (scanning) colors.onSecondaryContainer.copy(alpha = 0.7f) else colors.onSecondaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "rescan fg",
    )
    if (!hasFolders) {
        FilledTonalIconButton(
            onClick = onOpenSettings,
            shapes = IconButtonDefaults.shapes(shape = CircleShape),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
            ),
            modifier = Modifier.size(width = 52.dp, height = 48.dp),
        ) {
            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
        }
        return
    }

    val leading = ButtonGroupDefaults.connectedLeadingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
    val trailing = ButtonGroupDefaults.connectedTrailingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
    val iRescan = remember { MutableInteractionSource() }
    val iSettings = remember { MutableInteractionSource() }

    ButtonGroup(
        overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        customItem(
            buttonGroupContent = {
                FilledTonalIconButton(
                    onClick = onRescan,
                    enabled = !scanning,
                    shapes = leading,
                    interactionSource = iRescan,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = rescanBg,
                        contentColor = rescanFg,
                        disabledContainerColor = rescanBg,
                        disabledContentColor = rescanFg,
                    ),
                    modifier = Modifier.animateWidth(iRescan).height(48.dp).widthIn(min = 52.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_refresh),
                        contentDescription = "Rescan all folders",
                        modifier = Modifier.rotate(spinDegrees),
                    )
                }
            },
            menuContent = {},
        )
        customItem(
            buttonGroupContent = {
                FilledTonalIconButton(
                    onClick = onOpenSettings,
                    shapes = trailing,
                    interactionSource = iSettings,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = colors.tertiaryContainer,
                        contentColor = colors.onTertiaryContainer,
                    ),
                    modifier = Modifier.animateWidth(iSettings).height(48.dp).widthIn(min = 52.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                }
            },
            menuContent = {},
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    sort: Sort,
    ascending: Boolean,
    byTags: Boolean,
    onDismiss: () -> Unit,
    onToggleDir: (Boolean) -> Unit,
    onSelectSort: (Sort) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = surfaces.card,
        modifier = Modifier.width(272.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = surfaces.inset,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            val iAsc = remember { MutableInteractionSource() }
            val iDesc = remember { MutableInteractionSource() }
            val ascBg by animateColorAsState(if (ascending) colors.secondaryContainer else Color.Transparent, motion.fastEffectsSpec(), label = "asc_bg")
            val ascFg by animateColorAsState(if (ascending) colors.onSecondaryContainer else colors.onSurfaceVariant, motion.fastEffectsSpec(), label = "asc_fg")
            val descBg by animateColorAsState(if (!ascending) colors.secondaryContainer else Color.Transparent, motion.fastEffectsSpec(), label = "desc_bg")
            val descFg by animateColorAsState(if (!ascending) colors.onSecondaryContainer else colors.onSurfaceVariant, motion.fastEffectsSpec(), label = "desc_fg")
            val ascColors = ToggleButtonDefaults.colors(
                containerColor = ascBg,
                contentColor = ascFg,
                checkedContainerColor = ascBg,
                checkedContentColor = ascFg,
            )
            val descColors = ToggleButtonDefaults.colors(
                containerColor = descBg,
                contentColor = descFg,
                checkedContainerColor = descBg,
                checkedContentColor = descFg,
            )
            ButtonGroup(
                overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth().padding(4.dp),
            ) {
                customItem(
                    buttonGroupContent = {
                        ToggleButton(
                            checked = ascending,
                            onCheckedChange = { if (!ascending) onToggleDir(true) },
                            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                            colors = ascColors,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            interactionSource = iAsc,
                            modifier = Modifier.weight(1f).animateWidth(iAsc),
                        ) {
                            Icon(painterResource(R.drawable.ic_arrow_up), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ascending", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), maxLines = 1)
                        }
                    },
                    menuContent = {},
                )
                customItem(
                    buttonGroupContent = {
                        ToggleButton(
                            checked = !ascending,
                            onCheckedChange = { if (ascending) onToggleDir(false) },
                            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                            colors = descColors,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            interactionSource = iDesc,
                            modifier = Modifier.weight(1f).animateWidth(iDesc),
                        ) {
                            Icon(painterResource(R.drawable.ic_arrow_down), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Descending", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), maxLines = 1)
                        }
                    },
                    menuContent = {},
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        val itemShape = RoundedCornerShape(16.dp)
        for (s in Sort.values()) {
            if (s == Sort.ARTIST && byTags) continue
            val on = sort == s
            SelectableDropdownMenuItem(
                selected = on,
                onClick = { onSelectSort(s) },
                text = { Text(s.label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium)) },
                shapes = MenuDefaults.itemShapes(shape = itemShape, selectedShape = itemShape),
                leadingIcon = { Spacer(Modifier.size(20.dp)) },
                selectedLeadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(20.dp)) },
                colors = MenuDefaults.selectableItemColors(
                    containerColor = Color.Transparent,
                    selectedContainerColor = colors.secondaryContainer,
                    selectedTextColor = colors.onSecondaryContainer,
                    selectedLeadingIconColor = colors.onSecondaryContainer,
                ),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SelectionTopBar(
    selectedCount: Int,
    nf: NumberFormat,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = selectedCount > 0,
        enter = slideInVertically(motion.defaultSpatialSpec()) { -it } + fadeIn(motion.defaultEffectsSpec()),
        exit = slideOutVertically(motion.fastEffectsSpec()) { -it } + fadeOut(motion.fastEffectsSpec()),
    ) {
        Surface(
            color = colors.primaryContainer,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 8.dp, top = 6.dp, end = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClear, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(44.dp)) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear selection", tint = colors.onPrimaryContainer)
                }
                Spacer(Modifier.width(6.dp))
                val label = nf.format(selectedCount) + " " + if (selectedCount == 1) "lyric selected" else "lyrics selected"
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    color = colors.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onSelectAll,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer),
                ) {
                    Text("Select all", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
                }
            }
        }
    }
}

private fun buildSummary(total: Int, ttml: Int, lrc: Int, numColor: Color, nf: NumberFormat): AnnotatedString {
    val songWord = if (total == 1) "song" else "songs"
    val raw = "${nf.format(total)} $songWord  ·  ${nf.format(ttml)} with TTML  ·  ${nf.format(lrc)} with LRC"
    val numStyle = SpanStyle(color = numColor, fontSize = (13.5 * 1.25).sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    return buildAnnotatedString {
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c.isDigit()) {
                var j = i + 1
                while (j < raw.length && (raw[j].isDigit() || raw[j] == ',' || raw[j] == '.')) j++
                withStyle(numStyle) { append(raw.substring(i, j)) }
                i = j
            } else {
                append(c)
                i++
            }
        }
    }
}
