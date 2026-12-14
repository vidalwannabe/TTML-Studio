@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.preview

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.*
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.ui.download.*
import com.vidal.ttmldownloader.ui.download.CopyAction
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import com.vidal.ttmldownloader.ui.theme.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Barra de cima: voltar (círculo tonal), Download (baixar de novo) e apagar a letra (tonal
 * vermelho). Baixando, o botão some e a caixa dele cresce até o voltar, com a barra de progresso
 * ondulada; o espaço do apagar encolhe junto (o apagar some com fade na primeira metade do
 * caminho). No fim (sem letra nova), a caixa encolhe e o botão volta perto do fim.
 *
 * Tudo sai de um valor só ([grow], 0 = botão, 1 = até o voltar), com a mola do M3 Expressive
 * limitada entre 0 e 1: a mola passa um pouco do alvo, e sem o limite a caixa passava por cima do
 * voltar e cortava o apagar (como na 4.0, que também limitava).
 */
@Composable
internal fun LyricsPreviewActivity.TopBar(landscape: Boolean = false) {
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val working = downloading || saving
    val workProgress = if (downloading) dlProgress else saveProgress
    val workWaving = if (downloading) dlWaving else saveWaving
    val grow = animateFloatAsState(if (working) 1f else 0f, motion.slowSpatialSpec(), label = "top progress grow").value.coerceIn(0f, 1f)
    // Botão e barra trocam com fade: começando, o botão sai e a barra entra logo depois; no fim,
    // a barra sai e o botão só volta perto do fim, quando a caixa já está quase do tamanho dele
    val buttonAlpha = remember { Animatable(if (working) 0f else 1f) }
    val barAlpha = remember { Animatable(if (working) 1f else 0f) }
    val fastFx = motion.fastEffectsSpec<Float>()
    val fx = motion.defaultEffectsSpec<Float>()
    LaunchedEffect(working) {
        if (working) {
            launch { buttonAlpha.animateTo(0f, fastFx) }
            delay(80)
            barAlpha.animateTo(1f, fx)
        } else {
            launch { barAlpha.animateTo(0f, fastFx) }
            delay(260)
            buttonAlpha.animateTo(1f, fx)
        }
    }
    /** Larguras medidas separadamente para Download e Save (evita salto horizontal ao encolher a barra ondulada). */
    var dlBtnPx by remember { mutableIntStateOf(0) }
    var saveBtnPx by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, top = if (landscape) 6.dp else 14.dp, end = 16.dp, bottom = if (landscape) 0.dp else 6.dp)) {
        // Até o voltar: a linha toda menos o voltar e a folga de 8 dp
        val full = maxWidth - 48.dp - 8.dp
        val showSave = hasPendingEdits && shiftName != null
        val copyWidth = if (copyContentEnabled && !showSave) 50.dp else 0.dp
        val deleteWidth = if (hasFileNow) 56.dp else 0.dp
        val label = with(density) { (if (showSave) 44.sp else 78.sp).toDp() }
        val iconOnly = landscape && full < deleteWidth + copyWidth + 60.dp + label
        val targetPx = if (showSave) saveBtnPx else dlBtnPx
        val fallback = if (showSave) 96.dp else if (copyContentEnabled) 174.dp else 124.dp
        val button = if (targetPx > 0) with(density) { targetPx.toDp() } else fallback
        val scroll = if (landscape && maxWidth < 104.dp + copyWidth + deleteWidth)
            Modifier.horizontalScroll(rememberScrollState()) else Modifier
        Row(Modifier.fillMaxWidth().then(scroll), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = { handleBack(landscape) }, shapes = IconButtonDefaults.shapes(shape = CircleShape), modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
            }
            Spacer(Modifier.weight(1f))
            AnimatedVisibility(
                visible = hasLyricsNow && !dockReport,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(120)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // A caixa vai do tamanho do botão até o voltar; o botão fica encostado à direita, e a
                    // caixa cresce para a esquerda. No editor sem edições, Download (+ Smart) some com escala+fade.
                    val showPrimary = working || showSave || !voiceEditorOpen
                    val primaryVis by animateFloatAsState(
                        if (showPrimary) 1f else 0f,
                        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
                        label = "top primary vis",
                    )
                    val pVis = primaryVis.coerceIn(0f, 1f)
                    val delGap = 8.dp * pVis
                    if (pVis > 0.01f) {
                        Box(
                            Modifier
                                .height(48.dp)
                                .then(if (grow > 0f) Modifier.width(button + (maxOf(full, button) - button) * grow) else Modifier)
                                .graphicsLayer {
                                    alpha = pVis
                                    scaleX = 0.85f + 0.15f * pVis
                                    scaleY = 0.85f + 0.15f * pVis
                                    transformOrigin = TransformOrigin(1f, 0.5f)
                                },
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            if (barAlpha.value > 0f) {
                                Surface(
                                    shape = CircleShape, color = colors.primaryContainer,
                                    modifier = Modifier.fillMaxSize().alpha(barAlpha.value).semantics {
                                        contentDescription = if (saving) "Saving lyrics" else "Downloading lyrics"
                                    },
                                ) {
                                    Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                        val progress by animateFloatAsState(workProgress, motion.slowSpatialSpec(), label = "top progress")
                                        LinearWavyProgressIndicator(
                                            progress = { progress.coerceIn(0f, 1f) },
                                            color = colors.primary,
                                            trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                                            amplitude = { if (workWaving) 1f else 0f },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                            if (buttonAlpha.value > 0f) {
                                val showCopyTop = copyContentEnabled && !showSave && !working
                                val topTrailingRadius by animateDpAsState(if (showCopyTop) 8.dp else 24.dp, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "top dl trailing radius")
                                val leadingConnected = ButtonGroupDefaults.connectedLeadingButtonShapes()
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .onSizeChanged {
                                            if (it.width > 0 && grow == 0f && buttonAlpha.value > 0.9f) {
                                                if (showSave) saveBtnPx = it.width else dlBtnPx = it.width
                                            }
                                        }
                                        .alpha(buttonAlpha.value),
                                ) {
                                    Button(
                                        // Baixando ou salvando, o botão some com fade sem ficar cinza (não desativa): só ignora o toque
                                        onClick = {
                                            if (editorLocked || !showPrimary) Unit
                                            else if (showSave) saveChanges()
                                            else if (Job.running) toast("Wait until the download finishes, or tap Stop.")
                                            else requestDownload()
                                        },
                                        shapes = ButtonDefaults.shapes(
                                            shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = topTrailingRadius, bottomEnd = topTrailingRadius),
                                            pressedShape = leadingConnected.pressedShape,
                                        ),
                                        contentPadding = if (iconOnly) PaddingValues(0.dp) else PaddingValues(start = 14.dp, end = 16.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .then(if (iconOnly) Modifier.width(48.dp) else Modifier)
                                            .semantics {
                                                contentDescription = if (showSave) "Save lyrics changes"
                                                else "Download lyrics"
                                            },
                                    ) {
                                        AnimatedContent(
                                            targetState = showSave,
                                            transitionSpec = {
                                                (fadeIn(tween(140, delayMillis = 60)) togetherWith fadeOut(tween(70)))
                                                    .using(SizeTransform(clip = false) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                                            },
                                            contentAlignment = Alignment.Center,
                                            label = "top action",
                                        ) { save ->
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    painterResource(if (save) R.drawable.ic_check else R.drawable.ic_download),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                                if (!iconOnly) {
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(if (save) "Save" else "Download", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), maxLines = 1)
                                                }
                                            }
                                        }
                                    }
                                    CopyAction(showCopyTop, compact = true) {
                                        if (!editorLocked && showPrimary) requestDownload(copy = true)
                                    }
                                }
                            }
                        }
                    }
                    // Folga + apagar, num espaço que encolhe enquanto a caixa cresce (o apagar fica encostado
                    // à direita e some com fade antes de o espaço acabar)
                    AnimatedVisibility(
                        visible = hasFileNow,
                        enter = expandHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.End, clip = true) + fadeIn(tween(160)),
                        exit = shrinkHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.End, clip = true) + fadeOut(tween(100)),
                    ) {
                        Box(Modifier.width((48.dp + delGap) * (1f - grow)).height(48.dp).clipToBounds(), contentAlignment = Alignment.CenterEnd) {
                            FilledTonalIconButton(
                                onClick = { if (editorLocked) Unit else if (Job.running) toast("Wait until the download finishes, or tap Stop.") else askDelete = true },
                                shapes = IconButtonDefaults.shapes(shape = CircleShape),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = colors.errorContainer, contentColor = colors.error),
                                modifier = Modifier.requiredSize(48.dp).alpha((1f - grow * 2f).coerceIn(0f, 1f)),
                            ) { Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete lyrics") }
                        }
                    }
                }
            }
        }
    }
}

// Cada coluna revela seu cabeçalho na mesma mola que move as etiquetas e o cartão de edição.
@Composable
internal fun LyricsPreviewActivity.LandscapeTitle(progress: Float, editing: Boolean, width: Dp, available: Dp = Dp.Infinity, compact: Boolean = true) {
    val fraction = if (editing) progress else 1f - progress
    if (fraction <= 0f) return
    val scroll = if (editing) Modifier.heightIn(max = available).verticalScroll(rememberScrollState()) else Modifier
    Box(Modifier.fillMaxWidth().revealHeight(fraction, if (editing) 1f else -1f).then(scroll)) {
        TitleBlock(if (compact) 1f else 0f, width)
    }
}

/**
 * Capa e textos lado a lado. A capa (quadrado de cantos arredondados) fica à esquerda, alinhada
 * em cima com o título; o lado dela é a altura dos textos até a base da pill de formato como se
 * o título tivesse 2 linhas (entre 72 dp e 45% da largura). O título vai de 26 a 20 sp em até 2
 * linhas e termina em "…" se ainda não couber (segurar mostra o título inteiro).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LyricsPreviewActivity.TitleBlock(editProgress: Float, panelWidth: Dp? = null) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val view = LocalView.current
    val width = (panelWidth ?: LocalConfiguration.current.screenWidthDp.dp) - 32.dp
    val fullSide = LyricsPreviewActivity.COVER_DP.dp.coerceAtMost(maxOf(72.dp, width * 0.45f))
    val compactSide = (if (panelWidth == null) 78.dp else minOf(78.dp, width * 0.28f)).coerceAtMost(fullSide)
    val side = lerp(fullSide, compactSide, editProgress)
    val corner = lerp(16.dp, 12.dp, editProgress)
    val info = loaded
    val compactText = editProgress > 0.15f || (panelWidth == null && voiceEditorOpen)
    val titleMaxSp = (26f - 4f * editProgress).sp
    val album = intent.getStringExtra("album") ?: ""
    PreviewHeader(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = lerp(6.dp, 2.dp, editProgress), end = 16.dp, bottom = 10.dp),
        cover = {
            if (!voiceEditorOpen) Box(Modifier.size(side).clip(RoundedCornerShape(corner)), contentAlignment = Alignment.Center) {
                Crossfade(cover, animationSpec = if (shown) tween(180) else snap(), label = "cover") { bmp ->
                    if (bmp != null) {
                        Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else if (coverMissing) {
                        Box(Modifier.fillMaxSize().background(surfaces.inset), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_music), contentDescription = null, tint = colors.onSurfaceVariant)
                        }
                    } else Box(Modifier.fillMaxSize())
                }
            }
        },
        title = {
            Crossfade(title, animationSpec = if (shown) tween(180) else snap(), label = "title") { t ->
                BasicText(
                    t,
                    style = MaterialTheme.typography.headlineMediumEmphasized.copy(
                        color = colors.onSurface,
                        fontFamily = LocalAppFonts.current.display,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.01).em,
                        lineHeight = 1.05.em,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = if (compactText) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = titleMaxSp, stepSize = 0.5.sp),
                    modifier = Modifier.combinedClickable(
                        interactionSource = null, indication = null,
                        onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); showTitle = true },
                        onClick = {},
                    ),
                )
            }
        },
        album = {
            if (album.isNotEmpty()) Text(
                album,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                color = colors.onSurfaceVariant,
                maxLines = if (compactText) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        pills = { if (!voiceEditorOpen && info?.text != null) Pills(info) },
    )
}

/**
 * Formato e sincronia e, ao lado, "by app" quando a letra foi baixada por este app (desce para a
 * linha de baixo quando as duas não cabem).
 */
@Composable
private fun LyricsPreviewActivity.Pills(info: Loaded) {
    if (info.text == null) return
    val tones = LocalAppTones.current
    val colors = MaterialTheme.colorScheme
    val (container, content) = when {
        info.unreadable -> LocalAppSurfaces.current.inset to colors.onSurfaceVariant
        info.words -> tones.successContainer to tones.success
        info.synced -> tones.infoContainer to tones.info
        else -> tones.warningContainer to tones.warning
    }
    // Convertida do outro formato (Settings › Lyrics type): a própria etiqueta diz
    val converted = info.converted
    val byApp = info.byApp
    val edited = info.edited
    val wordsFixed = info.wordsFixed
    val sync = info.kind + if (converted) "  ·  Converted to ${info.format}" else ""
    val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp)
    val pillHeight = with(LocalDensity.current) { pillText.lineHeight.toDp() } + 8.dp
    val playerIcon = if (follow) followed?.appIcon else null
    if (playerIcon != null) {
        Surface(shape = CircleShape, color = LocalAppSurfaces.current.inset, modifier = Modifier.size(pillHeight)) {
            Image(
                playerIcon.asImageBitmap(),
                contentDescription = followed?.appLabel?.let { "Playing on $it" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    Surface(shape = CircleShape, color = container, modifier = Modifier.height(pillHeight).semantics { contentDescription = "${info.format}, $sync" }) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(info.format, style = pillText.copy(fontWeight = FontWeight.Bold), color = content, maxLines = 1)
            Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 3.dp))
            Text(sync, style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    val extras = remember(info.lines) {
        listOfNotNull(
            info.lines.firstOrNull { it.translation != null }?.let { it.translationLanguage ?: "Translation" },
            info.lines.firstOrNull { it.roman != null }?.let { it.romanLanguage ?: "Romanization" }
        )
    }
    for (label in extras) {
        Surface(shape = CircleShape, color = colors.secondaryContainer, modifier = Modifier.height(pillHeight)) {
            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(label, style = pillText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (byApp) Surface(shape = CircleShape, color = colors.primary.copy(alpha = 0.12f), modifier = Modifier.height(pillHeight).semantics { contentDescription = "Downloaded by TTML Studio" }) {
        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("by app", style = pillText.copy(fontWeight = FontWeight.Medium), color = colors.primary, maxLines = 1)
        }
    }
    if (edited) Surface(
        shape = CircleShape,
        color = colors.primary.copy(alpha = 0.12f),
        modifier = Modifier.size(pillHeight).semantics { contentDescription = "Lyrics edited" },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_edit), contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
        }
    }
    if (wordsFixed) Surface(shape = CircleShape, color = tones.purpleContainer, modifier = Modifier.height(pillHeight).semantics { contentDescription = "Censored words fixed" }) {
        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("Uncensored", style = pillText.copy(fontWeight = FontWeight.Medium), color = tones.purple, maxLines = 1)
        }
    }
}
