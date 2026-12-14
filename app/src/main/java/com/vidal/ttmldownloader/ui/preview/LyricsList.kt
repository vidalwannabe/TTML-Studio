@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Brush
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.preferences.downloadPreferences
import com.vidal.ttmldownloader.ui.download.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A letra: uma linha por item, numa lista que rola até a linha do momento (que fica no alto,
 * 8 dp abaixo do cabeçalho), com uma mola. As linhas que já passaram somem aos poucos sob o
 * cabeçalho (borda de 28 dp com fade). Sobra espaço embaixo para a última linha subir até o
 * topo por cima dos controles.
 */
@Composable
internal fun LyricsPreviewActivity.Lyrics(
    modifier: Modifier,
    editProgress: State<Float>,
    controlsRootTop: State<Float>,
    width: Dp,
    landscapeHeight: Dp?,
    headerHeight: State<Int>,
) {
    val list = rememberLazyListState()
    val density = LocalDensity.current
    val view = LocalView.current
    val gap = with(density) { 8.dp.toPx() }
    val fadePx = with(density) { 28.dp.toPx() }
    val background = LocalAppSurfaces.current.screen
    val fade = remember(background, fadePx) {
        Brush.verticalGradient(listOf(background, background.copy(alpha = 0f)), endY = fadePx)
    }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val listAlpha = remember { Animatable(1f) }
    // Reutiliza as coordenadas enquanto o item está na lista.
    val order = loaded?.selection
    val targetBounds = remember(order) { HashMap<LineTarget, VerticalBounds>() }
    val scope = rememberCoroutineScope()
    var listRootTop by remember { mutableFloatStateOf(0f) }
    var listHeight by remember { mutableFloatStateOf(0f) }
    val curControlsTop by controlsRootTop
    val editLocked by rememberUpdatedState(editBusy)

    // Detecta rolagem manual do usuário (ignora rolagem automática da letra) para desligar Follow
    val userScrollDetector = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && abs(available.y) > 0.5f && following) {
                    following = false
                }
                return Offset.Zero
            }
        }
    }

    // A linha da tela mudou (ou Follow/slider): acompanha direto no drag do slider e com mola no resto
    LaunchedEffect(scrollLine, settleRequest, following, dragging, draggingSelect, width) {
        if (draggingSelect) return@LaunchedEffect
        val idx = scrollLine
        if (idx < -1 || swapping) return@LaunchedEffect
        if (idx == -1) {
            if (dragging) list.scrollToItem(0) else if (following) list.animateScrollToItem(0)
            return@LaunchedEffect
        }
        if (dragging) {
            list.scrollToItem(idx, -gap.roundToInt())
            return@LaunchedEffect
        }
        if (!following) return@LaunchedEffect
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
        if (item != null) list.animateScrollBy(item.offset - gap, spatial)
        else list.animateScrollToItem(idx, -gap.roundToInt())
    }
    // Letra nova ([applyNew]): sai com fade, troca estado + linhas atomicamente e volta já na linha do momento
    LaunchedEffect(swapRequest) {
        if (swapRequest == 0) return@LaunchedEffect
        try {
            listAlpha.animateTo(0f, tween(150))
            val swap = pendingSwap
            pendingSwap = null
            if (swap != null) {
                if (isFinishing || isDestroyed || (reloading && hasPendingEdits)) return@LaunchedEffect
                swap.nextIntent?.let { intent = it }
                lyricsId = swap.lyricsId
                lyricsName = swap.lyricsName
                dirId = swap.dirId
                copyContentEnabled = prefs.downloadPreferences().copyContent
                voiceEditorOpen = false
                following = true
                showLines(swap.loaded)
            }
            setOffset(0)
            flushPendingPlayerChange()
            val idx = scrollLine
            if (idx >= 0) list.scrollToItem(idx, -gap.roundToInt()) else list.scrollToItem(0)
            listAlpha.animateTo(1f, tween(220))
        } finally {
            swapping = false
            reloading = false
            deleting = false
            withContext(NonCancellable) {
                if (listAlpha.value < 1f) listAlpha.snapTo(1f)
            }
        }
    }

    fun visibleBottom(): Float = if (curControlsTop > 0f) minOf(curControlsTop, listRootTop + listHeight)
        else listRootTop + listHeight

    fun targetAtRootY(rootY: Float): LineTarget? {
        val bottom = visibleBottom()
        if (bottom <= listRootTop) return null
        val y = rootY.coerceIn(listRootTop, bottom)
        var best: LineTarget? = null
        var distance = fadePx
        val visible = list.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return null
        for ((target, bounds) in targetBounds) {
            if (target.index < visible.first().index || target.index > visible.last().index) continue
            if (bounds.top >= bottom || bounds.bottom <= listRootTop) continue
            val d = abs(y - y.coerceIn(bounds.top, bounds.bottom))
            if (d < distance || (d == distance && best != null && target.key < best.key)) {
                best = target
                distance = d
            }
        }
        return best
    }

    // Multitoque no editor: segurar com o dedo 1 seleciona/arrasta faixa; dedo 2 rola a lista ao mesmo tempo
    val dragSelectMod = if (voiceEditorOpen && !editBusy && order != null) {
        Modifier.pointerInput(order, controlsRootTop) {
            val longPressTimeout = viewConfiguration.longPressTimeoutMillis
            val touchSlop = viewConfiguration.touchSlop
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (editLocked) continue
                    val primaryId = down.id
                    val downPos = down.position
                    var longPressed = false
                    var cancelled = false
                    val deadline = SystemClock.uptimeMillis() + longPressTimeout
                    while (!cancelled && !longPressed) {
                        val remaining = deadline - SystemClock.uptimeMillis()
                        if (remaining <= 0L) {
                            longPressed = true
                            break
                        }
                        val event = withTimeoutOrNull(remaining) {
                            awaitPointerEvent(PointerEventPass.Main)
                        }
                        if (event == null) {
                            longPressed = true
                            break
                        }
                        val p = event.changes.firstOrNull { it.id == primaryId }
                        if (p == null || !p.pressed || (p.position - downPos).getDistance() > touchSlop) {
                            cancelled = true
                        }
                    }
                    if (!longPressed || editLocked || dragging || timingDragging) continue
                    val startRootY = listRootTop + downPos.y
                    if (startRootY >= visibleBottom()) continue
                    val initial = targetAtRootY(startRootY) ?: continue
                    val start = order.position(initial)
                    if (start < 0) continue
                    var range = order.Drag(selectedTargets, start)
                    selectionDrag = range
                    var primaryY = downPos.y
                    var secondaryDelta = 0f
                    var secondaryActive = false
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

                    fun updateSelection() {
                        val hit = targetAtRootY(listRootTop + primaryY) ?: return
                        val next = range.move(order.position(hit))
                        if (next === range) return
                        range = next
                        selectionDrag = next
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }

                    val scrollJob = scope.launch {
                        list.stopScroll()
                        var previous = withFrameNanos { it }
                        while (isActive && selectionDrag === range) {
                            val now = withFrameNanos { it }
                            if (selectionDrag !== range) break
                            val dt = ((now - previous) / 1e9f).coerceIn(0f, 0.05f)
                            previous = now
                            val scale = density.density
                            // Com painel lateral a lista termina na barra do sistema.
                            // Reserve uma faixa interna para não exigir um gesto de navegação.
                            val inset = if (curControlsTop > 0f) 0f else 32f
                            val bottom = (visibleBottom() - listRootTop) / scale - inset
                            val delta = if (secondaryActive || secondaryDelta != 0f) secondaryDelta
                                else edgeSpeed(primaryY / scale, bottom) * scale * dt
                            secondaryDelta = 0f
                            if (delta != 0f) {
                                following = false
                                list.dispatchRawDelta(delta)
                            }
                            updateSelection()
                        }
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val primary = event.changes.firstOrNull { it.id == primaryId } ?: break
                            if (primary.isConsumed || selectionDrag !== range) break
                            primary.consume()
                            primaryY = primary.position.y
                            if (!primary.pressed) {
                                if (selectionDrag === range && voiceEditorOpen && !editLocked) {
                                    updateSelection()
                                    selectedTargets = range.finish()
                                }
                                break
                            }
                            secondaryActive = false
                            for (other in event.changes) {
                                if (other.id == primaryId) continue
                                if (other.pressed && !secondaryActive) {
                                    secondaryDelta -= other.positionChange().y
                                    secondaryActive = true
                                }
                                other.consume()
                            }
                        }
                    } finally {
                        scrollJob.cancel()
                        if (selectionDrag === range) selectionDrag = null
                    }
                }
            }
        }
    } else Modifier

    Box(modifier.fillMaxWidth()) {
        val rowInnerW = (width - 32.dp).coerceAtLeast(160.dp)
        val zoomRoom = if (animate) (rowInnerW * (1f - 1f / LyricsPreviewActivity.ZOOM)) else 0.dp
        LazyColumn(
            state = list,
            userScrollEnabled = !draggingSelect,
            contentPadding = PaddingValues(start = 8.dp, top = 16.dp, end = 8.dp, bottom = landscapeHeight ?: 360.dp),
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(userScrollDetector)
                .onGloballyPositioned { coords ->
                    listRootTop = coords.positionInRoot().y
                    listHeight = coords.size.height.toFloat()
                }
                .then(dragSelectMod)
                .drawWithContent {
                    drawContent()
                    // O fundo opaco permite os dois fades sem uma textura do tamanho da lista.
                    drawRect(fade, size = Size(size.width, minOf(fadePx, size.height)))
                    val cover = 1f - listAlpha.value
                    if (cover > 0f) drawRect(background, alpha = cover)
                },
        ) {
            if (lines.isEmpty() && lyricsReady) item(key = "empty") {
                Text(
                    if (rawText == null && lyricsId.isEmpty()) "No lyrics for this song." else "Couldn't read these lyrics.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(lines, key = { idx, _ -> idx }) { i, l ->
                models.getOrNull(i)?.let { m ->
                    DisposableEffect(targetBounds, i, voiceEditorOpen) {
                        onDispose {
                            targetBounds.remove(LineTarget(i))
                            targetBounds.remove(LineTarget(i, true))
                        }
                    }
                    val mainSelected by remember(i) { derivedStateOf { selected(LineTarget(i)) } }
                    val bgSelected by remember(i) { derivedStateOf { selected(LineTarget(i, true)) } }
                    LyricLine(
                        i = i,
                        l = l,
                        m = m,
                        rowInnerW = rowInnerW,
                        zoomRoom = zoomRoom,
                        editProgress = editProgress,
                        isMainSelected = voiceEditorOpen && mainSelected,
                        isBgSelected = voiceEditorOpen && bgSelected,
                        mainTag = effectiveTag(i),
                        bgTag = effectiveBgTag(i),
                        onReportBounds = { target, top, bottom ->
                            val bounds = targetBounds.getOrPut(target) { VerticalBounds() }
                            bounds.top = top
                            bounds.bottom = bottom
                        },
                    )
                }
            }
            // Compensa a área que sai da tela sem mudar o limite de rolagem.
            if (landscapeHeight == null) item(key = "headerInset") {
                Spacer(Modifier.layout { measurable, constraints ->
                    val spacer = measurable.measure(constraints.copy(minHeight = headerHeight.value))
                    layout(spacer.width, spacer.height) { spacer.place(0, 0) }
                })
            }
        }
    }
}
