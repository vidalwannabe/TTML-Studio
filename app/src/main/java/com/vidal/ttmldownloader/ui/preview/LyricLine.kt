@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun LyricsPreviewActivity.voiceTagColors(tag: LyricsVoiceEdit.VoiceTag): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    return when (tag) {
        LyricsVoiceEdit.VoiceTag.V1 -> Color(0xFF121212) to Color(0xFFFFFFFF)
        LyricsVoiceEdit.VoiceTag.V2 -> Color(0xFFFFFFFF) to Color(0xFF121212)
        LyricsVoiceEdit.VoiceTag.V3 -> Color(0xFF1E6BE3) to Color(0xFFFFFFFF)
        LyricsVoiceEdit.VoiceTag.V4 -> Color(0xFFF4C419) to Color(0xFF1A1600)
        LyricsVoiceEdit.VoiceTag.V5 -> Color(0xFF8B3DFF) to Color(0xFFFFFFFF)
        LyricsVoiceEdit.VoiceTag.GP -> Color(0xFF1FA64C) to Color(0xFFFFFFFF)
        LyricsVoiceEdit.VoiceTag.BG -> Color(0xFFE03131) to Color(0xFFFFFFFF)
        LyricsVoiceEdit.VoiceTag.EXTRA, LyricsVoiceEdit.VoiceTag.NONE -> if (isDark) Color(0xFF45484C) to Color(0xFFD6D9DE) else Color(0xFFDFE2E6) to Color(0xFF52565B)
    }
}

@Composable
internal fun LyricsPreviewActivity.voiceTagBorder(tag: LyricsVoiceEdit.VoiceTag): BorderStroke? {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when {
        tag == LyricsVoiceEdit.VoiceTag.V1 && isDark -> BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
        tag == LyricsVoiceEdit.VoiceTag.V2 && !isDark -> BorderStroke(1.dp, Color.Black.copy(alpha = 0.18f))
        else -> null
    }
}

internal fun LyricsPreviewActivity.voiceTagLabel(tag: LyricsVoiceEdit.VoiceTag): String = when (tag) {
    LyricsVoiceEdit.VoiceTag.V1 -> "v1"
    LyricsVoiceEdit.VoiceTag.V2 -> "v2"
    LyricsVoiceEdit.VoiceTag.V3 -> "v3"
    LyricsVoiceEdit.VoiceTag.V4 -> "v4"
    LyricsVoiceEdit.VoiceTag.V5 -> "v5"
    LyricsVoiceEdit.VoiceTag.GP -> "gp"
    LyricsVoiceEdit.VoiceTag.BG -> "bg"
    LyricsVoiceEdit.VoiceTag.EXTRA -> "…"
    LyricsVoiceEdit.VoiceTag.NONE -> "—"
}

@Composable
private fun LyricsPreviewActivity.VoiceTagCircle(
    tag: LyricsVoiceEdit.VoiceTag, onClick: () -> Unit, enabled: Boolean = true,
    modifier: Modifier = Modifier, originalId: String? = null,
) {
    val (bg, fg) = voiceTagColors(tag)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = bg,
        border = voiceTagBorder(tag),
        modifier = modifier.size(26.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                if (tag == LyricsVoiceEdit.VoiceTag.EXTRA && originalId != null && originalId.length <= 3)
                    originalId else voiceTagLabel(tag),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = fg,
                maxLines = 1,
            )
        }
    }
}

/**
 * Uma linha da letra. As que já passaram ficam na cor de destaque (mais apagada), a do momento
 * em cor normal (por palavra: as cantadas na cor de destaque) e as próximas em cinza; perto da
 * linha do momento, a cor muda com uma animação curta. Com "Animate lyrics", a linha do momento
 * cresce 5% (do lado de quem canta) e a cor corre por dentro das palavras.
 */
@Composable
internal fun LyricsPreviewActivity.LyricLine(
    i: Int,
    l: LyricsTimeline.Line,
    m: LineModel,
    rowInnerW: androidx.compose.ui.unit.Dp,
    zoomRoom: androidx.compose.ui.unit.Dp,
    editProgress: State<Float>,
    isMainSelected: Boolean,
    isBgSelected: Boolean,
    mainTag: LyricsVoiceEdit.VoiceTag,
    bgTag: LyricsVoiceEdit.VoiceTag,
    onReportBounds: (LineTarget, Float, Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val density = LocalDensity.current
    val view = LocalView.current
    val now = current
    val isNow = i in activeLines
    val near = isNow || (now >= 0 && abs(i - now) <= 3) || (scrollLine >= 0 && abs(i - scrollLine) <= 3)
    val fillNow = animate && isNow && l.words.isNotEmpty()
    val upcoming = colors.onSurfaceVariant.copy(alpha = 0.55f)
    val target = when {
        isNow -> if (l.words.isEmpty()) colors.primary else if (fillNow) upcoming else colors.onSurface
        i < now -> colors.primary.copy(alpha = 0.6f)
        else -> upcoming
    }
    val baseAnim = remember { androidx.compose.animation.Animatable(target) }
    var prevFillNow by remember { mutableStateOf(fillNow) }
    LaunchedEffect(target, fillNow, near, dragging) {
        val leavingFillToPast = prevFillNow && !fillNow && i < now
        val enteringFill = !prevFillNow && fillNow
        prevFillNow = fillNow
        when {
            !near || dragging -> baseAnim.snapTo(target)
            // Saiu do preenchimento word-sync para linha já cantada: parte de primary 100% sem piscar cinza
            leavingFillToPast -> {
                baseAnim.snapTo(colors.primary)
                baseAnim.animateTo(target, tween(180))
            }
            // Entrando no preenchimento word-sync: base vai direto para cinza para o preenchimento correr limpo
            enteringFill -> baseAnim.snapTo(target)
            else -> baseAnim.animateTo(target, tween(180))
        }
    }
    val base = when {
        prevFillNow && !fillNow && i < now -> colors.primary
        !prevFillNow && fillNow -> upcoming
        else -> baseAnim.value
    }
    if (l.isGap) {
        Text(" ", style = TextStyle(fontSize = 4.sp), modifier = Modifier.fillMaxWidth())
        return
    }
    val zoom by animateFloatAsState(
        if (animate && isNow) LyricsPreviewActivity.ZOOM else 1f,
        if (near && !dragging) MaterialTheme.motionScheme.defaultSpatialSpec() else snap(),
        label = "zoom",
    )
    // Tamanho fixo de texto: a redução no editor usa escala na GPU sem refazer quebras de linha (zero flick)
    val baseSp = 22f
    val style = MaterialTheme.typography.headlineSmall.copy(fontSize = baseSp.sp, fontWeight = FontWeight.Bold, lineHeight = 1.3.em)
    // A animação altera medidas e camadas, sem recompor cada palavra a cada quadro.
    val showTag by remember(editProgress) { derivedStateOf { editProgress.value > 0f } }
    val tagGap = Modifier.layout { measurable, constraints ->
        val child = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout((8.dp.toPx() * editProgress.value).roundToInt(), 0) { child.place(0, 0) }
    }
    val fullBodyMaxPx = with(density) { rowInnerW.roundToPx() }

    @Composable
    fun SecondaryLines(side: LyricsTimeline.Side) {
        for (extra in m.extras) {
            Text(
                extra.text, modifier = Modifier.fillMaxWidth(), textAlign = side.align(),
                style = style.copy(fontSize = (baseSp * 0.7f).sp),
                color = colors.onSurfaceVariant.copy(alpha = 0.85f),
            )
        }
    }

    // Mesma árvore estável dentro e fora do Voice editor (sem trocar ramos = sem flick!)
    @Composable
    fun PartRow(
        lineTarget: LineTarget,
        selected: Boolean,
        side: LyricsTimeline.Side,
        tag: LyricsVoiceEdit.VoiceTag,
        vPad: androidx.compose.ui.unit.Dp,
        body: @Composable (Modifier, Boolean) -> Unit,
    ) {
        val selAlpha by animateFloatAsState(
            if (selected) 1f else 0f,
            tween(110),
            label = "line sel alpha",
        )
        // Constante dentro e fora do Voice editor: evita salto em linhas gp (CENTER)
        val fillWidth = m.useFullWidth(side)
        // Toque simples na linha sempre faz seek (inclusive dentro do editor); seleção é por toque longo ou na bolinha da tag
        val clickMod = if (l.startMs != null) {
            Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                seekToLine(l)
            }
        } else Modifier

        // Fundo de seleção se estende 8dp além das pills (LazyColumn=8dp + padding interno=8dp => pills a 16dp da tela)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    if (voiceEditorOpen) {
                        val top = coords.positionInRoot().y
                        onReportBounds(lineTarget, top, top + coords.size.height)
                    }
                }
                .clip(RoundedCornerShape(16.dp))
                .drawWithContent {
                    if (selAlpha > 0.001f) drawRect(surfaces.selection.copy(alpha = selAlpha))
                    drawContent()
                }
                .then(clickMod)
                .padding(horizontal = 8.dp)
                .layout { measurable, constraints ->
                    val pad = if (vPad == 8.dp) vPad.roundToPx()
                        else lerp(vPad, 8.dp, editProgress.value).roundToPx()
                    val child = measurable.measure(constraints)
                    val inset = m.verticalPadding(pad, child.height, if (animate) LyricsPreviewActivity.ZOOM else 1f)
                    layout(child.width, child.height + 2 * inset) { child.place(0, inset) }
                },
            horizontalArrangement = if (side == LyricsTimeline.Side.CENTER) Arrangement.Center else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable
            fun TagSlot() {
                if (showTag) {
                    Box(
                        Modifier
                            .layout { measurable, constraints ->
                                val child = measurable.measure(constraints)
                                val size = (26.dp.toPx() * editProgress.value).roundToInt()
                                layout(size, size) { child.place((size - child.width) / 2, (size - child.height) / 2) }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        VoiceTagCircle(
                            tag,
                            originalId = l.identity?.id,
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                toggleSelectTarget(lineTarget)
                            },
                            enabled = voiceEditorOpen && !editBusy,
                            modifier = Modifier
                                .requiredSize(26.dp)
                                .graphicsLayer {
                                    scaleX = editProgress.value
                                    scaleY = editProgress.value
                                    alpha = editProgress.value
                                },
                        )
                    }
                }
            }
            val partPivot = when (side) { LyricsTimeline.Side.RIGHT -> 1f; LyricsTimeline.Side.CENTER -> 0.5f; else -> 0f }
            val partRoom = when (side) {
                LyricsTimeline.Side.LEFT -> PaddingValues(end = zoomRoom)
                LyricsTimeline.Side.RIGHT -> PaddingValues(start = zoomRoom)
                LyricsTimeline.Side.CENTER -> PaddingValues(start = zoomRoom / 2, end = zoomRoom / 2)
            }
            val scaledMod = Modifier
                .layout { measurable, constraints ->
                    val minW = if (fillWidth) fullBodyMaxPx else 0
                    val p = measurable.measure(
                        constraints.copy(minWidth = minW, maxWidth = fullBodyMaxPx),
                    )
                    val editorScale = (1f - 34f * editProgress.value / rowInnerW.value).coerceIn(0.75f, 1f)
                    val scaledW = (p.width * editorScale).roundToInt().coerceAtMost(constraints.maxWidth)
                    val scaledH = (p.height * editorScale).roundToInt()
                    layout(scaledW, scaledH) {
                        val dx = ((scaledW - p.width) * partPivot).roundToInt()
                        val dy = ((scaledH - p.height) / 2f).roundToInt()
                        p.placeWithLayer(dx, dy) {
                            scaleX = editorScale * zoom
                            scaleY = editorScale * zoom
                            transformOrigin = TransformOrigin(partPivot, 0.5f)
                        }
                    }
                }
                .padding(partRoom)
            when (side) {
                LyricsTimeline.Side.RIGHT -> {
                    body(scaledMod, fillWidth)
                    if (showTag) Spacer(tagGap)
                    TagSlot()
                }
                LyricsTimeline.Side.CENTER, LyricsTimeline.Side.LEFT -> {
                    TagSlot()
                    if (showTag) Spacer(tagGap)
                    body(scaledMod, fillWidth)
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        val mainPart = m.main
        val bgPart = m.bg
        if (mainPart != null) {
            val mainStyle = if (m.mainIsBg) style.copy(fontSize = (baseSp * 0.78f).sp) else style
            PartRow(
                lineTarget = LineTarget(i, bg = false),
                selected = isMainSelected,
                side = mainPart.side,
                tag = mainTag,
                vPad = 8.dp,
            ) { mod, fillW ->
                Column(mod) {
                    KaraokeText(i, mainPart, mainStyle, base, if (fillNow) colors.primary else null, dim = m.mainIsBg, fillWidth = fillW)
                    SecondaryLines(mainPart.side)
                }
            }
        }
        if (mainPart != null && bgPart != null) {
            // No Voice editor, mantém entre vocal principal e bg o mesmo respiro (4dp) que há entre linhas separadas (v1/v2)
            Spacer(Modifier.layout { measurable, constraints ->
                val child = measurable.measure(constraints)
                layout(0, (4.dp.toPx() * editProgress.value).roundToInt()) { child.place(0, 0) }
            })
        }
        if (bgPart != null) {
            val standaloneBg = mainPart == null
            val targetBg = LineTarget(i, bg = !standaloneBg)
            val bgIsPromoted = !standaloneBg && bgTag != LyricsVoiceEdit.VoiceTag.BG
            val rowTag = if (standaloneBg) mainTag else bgTag
            val rowSelected = if (standaloneBg) isMainSelected else isBgSelected
            val bgStyle = if (bgIsPromoted) style else style.copy(fontSize = (baseSp * 0.78f).sp)
            PartRow(
                lineTarget = targetBg,
                selected = rowSelected,
                side = bgPart.side,
                tag = rowTag,
                vPad = 6.dp,
            ) { mod, fillW ->
                Column(mod) {
                    KaraokeText(i, bgPart, bgStyle, base, if (fillNow) colors.primary else null, dim = !bgIsPromoted, fillWidth = fillW)
                    if (standaloneBg) SecondaryLines(bgPart.side)
                }
            }
        }
    }
}
