package com.vidal.ttmldownloader.ui.main

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.ui.CoverLoader
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import kotlinx.coroutines.delay

/**
 * Cartão do Now playing no topo da lista (Settings › Tweaks › Now playing): capa em quadrado de
 * cantos arredondados, título, artista/álbum, player e estado da letra (ou botão Download). Tocar
 * abre a tela de letra seguindo o player; fora da biblioteca, o cartão fica oculto.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun NowPlayingCard(
    nowPlaying: NowPlayingTrack?,
    tracks: List<Track>,
    byTags: Boolean,
    renderTick: Long,
    covers: CoverLoader,
    onOpenLyrics: (Track) -> Unit,
    onDownloadOne: (Track) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val view = LocalView.current

    var dismissedKey by remember { mutableStateOf<String?>(null) }
    val matched = remember(nowPlaying?.key, tracks.size, renderTick) {
        nowPlaying?.let { NowPlaying.match(it, tracks) }
    }
    LaunchedEffect(nowPlaying?.key) {
        if (nowPlaying != null && nowPlaying.key != dismissedKey) dismissedKey = null
    }

    val wantShow = nowPlaying != null && nowPlaying.key != dismissedKey && matched != null
    var visible by remember { mutableStateOf(wantShow) }
    // Espera 1,5 s antes de esconder quando o player passa um instante sem faixa
    LaunchedEffect(wantShow, nowPlaying?.key) {
        if (wantShow) {
            visible = true
        } else if (nowPlaying == null) {
            delay(1500)
            visible = false
        } else {
            visible = false
        }
    }

    // Mantém os últimos dados válidos visíveis durante o encolhimento de saída
    var lastNp by remember { mutableStateOf<NowPlayingTrack?>(null) }
    var lastMatch by remember { mutableStateOf<Track?>(null) }
    SideEffect {
        if (nowPlaying != null && matched != null) {
            lastNp = nowPlaying
            lastMatch = matched
        }
    }
    val shownNp = nowPlaying ?: lastNp
    val shownMatch = matched ?: lastMatch

    AnimatedVisibility(
        visible = visible && shownNp != null && shownMatch != null,
        enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
        exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) + fadeOut(tween(160)),
    ) {
        val np = shownNp ?: return@AnimatedVisibility
        val track = shownMatch ?: return@AnimatedVisibility
        val desc = "Now playing: ${np.title}" + (np.artist?.let { ", $it" } ?: "") + when {
            track.hasLyrics -> ". Tap to see the lyrics"
            else -> ". No lyrics yet"
        }
        val slidePx = with(LocalDensity.current) { 12.dp.roundToPx() }
        Box(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            Card(
                onClick = { if (track.hasLyrics) onOpenLyrics(track) },
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                    .semantics { contentDescription = desc },
            ) {
                AnimatedContent(
                    targetState = np,
                    transitionSpec = {
                        ((slideInHorizontally(motion.defaultSpatialSpec()) { slidePx } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                            (slideOutHorizontally(motion.fastEffectsSpec()) { -slidePx } + fadeOut(motion.fastEffectsSpec())))
                            .using(SizeTransform(clip = false))
                    },
                    contentKey = { it.key },
                    label = "now playing track",
                ) { activeNp ->
                    val currentTrack = remember(activeNp.key, tracks.size, renderTick) {
                        NowPlaying.match(activeNp, tracks) ?: track
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NowPlayingCover(activeNp, currentTrack, byTags, covers)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                activeNp.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                                color = colors.onSecondaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = listOfNotNull(activeNp.artist, activeNp.album).joinToString("  ·  ")
                            if (sub.isNotEmpty()) {
                                Text(
                                    sub,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                    color = colors.onSecondaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                "Playing on " + (activeNp.appLabel ?: "another app"),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                color = colors.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f)) {
                                    NowPlayingStatus(currentTrack, renderTick) { onDownloadOne(currentTrack) }
                                }
                                Spacer(Modifier.width(8.dp))
                                val ctrl = activeNp.controller
                                if (ctrl != null) {
                                    val lead = ButtonGroupDefaults.connectedLeadingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
                                    val trail = ButtonGroupDefaults.connectedTrailingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
                                    val iSkip = remember { MutableInteractionSource() }
                                    val iClose = remember { MutableInteractionSource() }
                                    ButtonGroup(
                                        overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        customItem(
                                            buttonGroupContent = {
                                                FilledTonalIconButton(
                                                    onClick = {
                                                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                                        ctrl.transportControls.skipToNext()
                                                    },
                                                    shapes = lead,
                                                    interactionSource = iSkip,
                                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                        containerColor = colors.onSecondaryContainer.copy(alpha = 0.14f),
                                                        contentColor = colors.onSecondaryContainer,
                                                    ),
                                                    modifier = Modifier.animateWidth(iSkip).height(40.dp).widthIn(min = 42.dp),
                                                ) {
                                                    Icon(painterResource(R.drawable.ic_skip), contentDescription = "Next song")
                                                }
                                            },
                                            menuContent = {},
                                        )
                                        customItem(
                                            buttonGroupContent = {
                                                FilledTonalIconButton(
                                                    onClick = {
                                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                        dismissedKey = activeNp.key
                                                    },
                                                    shapes = trail,
                                                    interactionSource = iClose,
                                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                        containerColor = colors.onSecondaryContainer.copy(alpha = 0.1f),
                                                        contentColor = colors.onSecondaryContainer,
                                                    ),
                                                    modifier = Modifier.animateWidth(iClose).height(40.dp).widthIn(min = 42.dp),
                                                ) {
                                                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Close Now playing")
                                                }
                                            },
                                            menuContent = {},
                                        )
                                    }
                                } else {
                                    FilledTonalIconButton(
                                        onClick = {
                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                            dismissedKey = activeNp.key
                                        },
                                        shapes = IconButtonDefaults.shapes(shape = CircleShape),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = colors.onSecondaryContainer.copy(alpha = 0.1f),
                                            contentColor = colors.onSecondaryContainer,
                                        ),
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(painterResource(R.drawable.ic_close), contentDescription = "Close Now playing")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingCover(np: NowPlayingTrack, track: Track, byTags: Boolean, covers: CoverLoader) {
    val surfaces = LocalAppSurfaces.current
    val colors = MaterialTheme.colorScheme
    val bitmap by produceState<Bitmap?>(initialValue = np.artwork ?: covers.cached(track.albumKey, track.coverId), np.key, np.artwork != null, track.key, byTags) {
        if (np.artwork != null) {
            value = np.artwork
            return@produceState
        }
        covers.cached(track.albumKey, track.coverId)?.let {
            value = it
            return@produceState
        }
        covers.loadBitmap(track.albumKey, track.tree, track.coverId, track.docId, mediaId = track.media?.id?.takeIf { byTags }) {
            value = it
        }
    }
    // Capa sempre em quadrado com cantos arredondados
    Box(
        Modifier.size(96.dp).clip(RoundedCornerShape(14.dp)).background(surfaces.inset),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(painterResource(R.drawable.ic_music), contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlayingStatus(track: Track, renderTick: Long, onDownload: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tones = LocalAppTones.current
    val surfaces = LocalAppSurfaces.current
    val sKey = remember(track.key, renderTick) {
        when {
            track.hasLyrics -> listOf(
                track.ttmlId != null, track.ttmlName, track.ttmlFacts?.sync, track.ttmlFacts?.unknown, track.ttmlFacts?.converted,
                track.lrcId != null, track.lrcName, track.lrcFacts?.sync, track.lrcFacts?.unknown, track.lrcFacts?.converted,
            ).joinToString("|")
            track.instrumental || track.state == State.INSTRUMENTAL -> "instr"
            else -> "dl"
        }
    }
    AnimatedContent(
        targetState = sKey,
        transitionSpec = { (fadeIn(tween(150)) togetherWith fadeOut(tween(120))).using(SizeTransform(clip = false)) },
        label = "np status",
    ) { key ->
        when {
            key == "instr" -> {
                StatusPill("Instrumental", tones.pinkContainer, tones.pink)
            }
            key == "dl" -> {
                Button(
                    onClick = onDownload,
                    shapes = ButtonDefaults.shapes(shape = CircleShape),
                    contentPadding = PaddingValues(start = 14.dp, end = 16.dp),
                    modifier = Modifier.height(40.dp).semantics { contentDescription = "Download lyrics for this song" },
                ) {
                    Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
                }
            }
            else -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (track.ttmlId != null) {
                        val fmt = formatLabel(track.ttmlName, "TTML")
                        val (bg, fg) = syncColors(track.ttmlFacts, colors.onSurfaceVariant, surfaces.inset)
                        val sync = syncLabel(track.ttmlFacts, "TTML")
                        LyricPillBadge(fmt, sync, bg, fg)
                    }
                    if (track.lrcId != null) {
                        val fmt = formatLabel(track.lrcName, "LRC")
                        val (bg, fg) = syncColors(track.lrcFacts, colors.onSurfaceVariant, surfaces.inset)
                        val sync = syncLabel(track.lrcFacts, "LRC")
                        LyricPillBadge(fmt, sync, bg, fg)
                    }
                }
            }
        }
    }
}

internal fun formatLabel(fileName: String?, default: String): String {
    val ext = fileName?.substringAfterLast('.', "")?.uppercase()
    return when (ext) {
        null, "", "XML", "TTML" -> default
        else -> ext
    }
}

@Composable
internal fun syncColors(facts: Track.Facts?, neutralFg: Color, neutralBg: Color): Pair<Color, Color> {
    val tones = LocalAppTones.current
    if (facts == null || facts.unknown) return neutralBg to neutralFg
    return when (facts.sync) {
        Sync.WORD -> tones.successContainer to tones.success
        Sync.LINE -> tones.infoContainer to tones.info
        Sync.NONE -> tones.warningContainer to tones.warning
    }
}

internal fun syncLabel(facts: Track.Facts?, kind: String): String? = when {
    facts == null -> null
    facts.unknown -> "Unknown format"
    else -> {
        val base = when (facts.sync) {
            Sync.WORD -> "Word synced"
            Sync.LINE -> "Line synced"
            Sync.NONE -> "Plain lyrics"
        }
        if (facts.converted) "$base  ·  Converted to $kind" else base
    }
}

@Composable
internal fun StatusPill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Surface(shape = CircleShape, color = container, modifier = modifier) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            color = content,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun LyricPillBadge(format: String, sync: String?, container: Color, content: Color) {
    val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp)
    Surface(shape = CircleShape, color = container) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(format, style = pillText.copy(fontWeight = FontWeight.Bold), color = content)
            if (sync != null) {
                Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 5.dp))
                Text(sync, style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.88f))
            }
        }
    }
}
