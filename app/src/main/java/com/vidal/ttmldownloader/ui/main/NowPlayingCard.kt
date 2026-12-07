package com.vidal.ttmldownloader.ui.main

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.nowplaying.NowPlayingTrack
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import com.vidal.ttmldownloader.ui.theme.rememberLastWhile
import com.vidal.ttmldownloader.ui.theme.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal class NowPlayingCardState(
    val visible: Boolean,
    val np: NowPlayingTrack?,
    val track: Track?,
    val dismiss: (String) -> Unit,
)

@Composable
internal fun rememberNowPlayingCardState(
    nowPlaying: NowPlayingTrack?,
    tracks: List<Track>,
    renderTick: Long,
): NowPlayingCardState {
    var dismissedKey by remember { mutableStateOf<String?>(null) }
    var lastMatchedKey by remember { mutableStateOf<String?>(null) }
    var lastMatchedTracks by remember { mutableStateOf<List<Track>?>(null) }
    val matched by produceState<Track?>(initialValue = null, nowPlaying?.key, tracks, renderTick) {
        val np = nowPlaying
        if (np == null || tracks.isEmpty()) {
            lastMatchedKey = null
            lastMatchedTracks = null
            value = null
            return@produceState
        }
        if (value != null && lastMatchedKey == np.key && lastMatchedTracks === tracks) {
            return@produceState
        }
        val found = withContext(Dispatchers.Default) { NowPlaying.match(np, tracks) }
        lastMatchedKey = np.key
        lastMatchedTracks = tracks
        value = found
    }
    LaunchedEffect(nowPlaying?.key) {
        if (nowPlaying != null && nowPlaying.key != dismissedKey) dismissedKey = null
    }
    val m = matched
    val wantShow = nowPlaying != null && nowPlaying.key != dismissedKey && m != null
    val activePair = rememberLastWhile(
        visible = wantShow,
        value = if (wantShow) nowPlaying to m else null,
        clear = nowPlaying != null && m == null,
    )
    val activeNp = activePair?.first
    val activeMatch = activePair?.second
    var nullExpired by remember(nowPlaying?.key) { mutableStateOf(false) }
    // Espera 1,5 s antes de esconder quando o player passa um instante sem faixa
    LaunchedEffect(nowPlaying == null) {
        if (nowPlaying == null) {
            delay(1500)
            nullExpired = true
        } else {
            nullExpired = false
        }
    }
    val visible = wantShow || (nowPlaying == null && !nullExpired && activeNp != null && activeMatch != null && dismissedKey != activeNp.key)
    return NowPlayingCardState(visible, activeNp, activeMatch) { dismissedKey = it }
}

/**
 * Cartão do Now playing no topo da lista (Settings › Tweaks › Now playing): capa em quadrado de
 * cantos arredondados, título, artista/álbum, player e estado da letra (ou botão Download). Tocar
 * abre a tela de letra seguindo o player; fora da biblioteca, o cartão fica oculto.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun NowPlayingCard(
    np: NowPlayingTrack,
    track: Track,
    tracks: List<Track>,
    byTags: Boolean,
    renderTick: Long,
    covers: CoverLoader,
    onDismiss: (String) -> Unit,
    onOpenLyrics: (Track) -> Unit,
    onQuickSearch: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current

    val desc = "Now playing: ${np.title}" + (np.artist?.let { ", $it" } ?: "") + when {
        track.hasLyrics || track.hasEmbedded -> ". Tap to see the lyrics"
        else -> ". No lyrics yet. Tap to open"
    } + ". Swipe sideways to dismiss"
    val slidePx = with(LocalDensity.current) { 12.dp.roundToPx() }
    val currentKey by rememberUpdatedState(np.key)
    val dismissState = rememberSwipeToDismissBoxState()
    LaunchedEffect(np.key) {
        if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
            dismissState.reset()
        }
    }
    Box(modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        SwipeToDismissBox(
            state = dismissState,
            onDismiss = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onDismiss(currentKey)
            },
            backgroundContent = {},
        ) {
            Column(Modifier.fillMaxWidth()) {
                Card(
                    onClick = { onOpenLyrics(track) },
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = desc },
                ) {
                    AnimatedContent(
                        targetState = np to track,
                        transitionSpec = {
                            ((slideInHorizontally(motion.defaultSpatialSpec()) { slidePx } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                                (slideOutHorizontally(motion.fastEffectsSpec()) { -slidePx } + fadeOut(motion.fastEffectsSpec())))
                                .using(SizeTransform(clip = true) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                        },
                        contentKey = { it.first.key },
                        label = "now playing track",
                    ) { (activeNp, currentTrack) ->
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            NowPlayingCover(activeNp, currentTrack, byTags, covers)
                            Spacer(Modifier.width(13.dp))
                            val sub = listOfNotNull(activeNp.artist, activeNp.album).joinToString("  ·  ")
                            CoverAlignedTextLayout(
                                height = 110.dp,
                                gap = 2.dp,
                                modifier = Modifier.weight(1f),
                                title = {
                                    BasicText(
                                        activeNp.title,
                                        style = MaterialTheme.typography.headlineMediumEmphasized.copy(
                                            color = colors.onSecondaryContainer,
                                            fontFamily = LocalAppFonts.current.display,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = (-0.01).em,
                                            lineHeight = 1.05.em,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 24.sp, stepSize = 0.5.sp),
                                    )
                                },
                                subtitle = {
                                    if (sub.isNotEmpty()) {
                                        Text(
                                            sub,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 11.5.sp,
                                                lineHeight = 14.sp,
                                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                            ),
                                            color = colors.onSecondaryContainer.copy(alpha = 0.8f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                pills = {
                                    NowPlayingStatus(activeNp, currentTrack, renderTick)
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                NowPlayingActions(np, track, byTags, onQuickSearch)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NowPlayingActions(
    np: NowPlayingTrack,
    track: Track,
    byTags: Boolean,
    onQuickSearch: (String, Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val context = LocalContext.current
    val btnColors = ButtonDefaults.filledTonalButtonColors(
        containerColor = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    )
    val pressedShape = RoundedCornerShape(12.dp)
    val openDesc = np.appLabel?.let { "Open $it" } ?: "Open player"
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (byTags) {
            val artistQuery = track.artistName.ifBlank { np.artist.orEmpty() }.trim()
            val albumQuery = track.albumName.ifBlank { np.album.orEmpty() }.trim()
            FilledTonalButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onQuickSearch(artistQuery, true)
                },
                enabled = artistQuery.isNotEmpty(),
                shapes = ButtonDefaults.shapes(
                    shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 24.dp, bottomEnd = 6.dp),
                    pressedShape = pressedShape,
                ),
                colors = btnColors,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(painterResource(R.drawable.ic_person), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Go to artist", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onQuickSearch(albumQuery, false)
                },
                enabled = albumQuery.isNotEmpty(),
                shapes = ButtonDefaults.shapes(
                    shape = RoundedCornerShape(6.dp),
                    pressedShape = pressedShape,
                ),
                colors = btnColors,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(painterResource(R.drawable.ic_album), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Go to album", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            val folderQuery = track.folder.substringAfterLast("  ·  ").ifBlank { track.folder }.trim()
            FilledTonalButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onQuickSearch(folderQuery, false)
                },
                enabled = folderQuery.isNotEmpty(),
                shapes = ButtonDefaults.shapes(
                    shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 24.dp, bottomEnd = 6.dp),
                    pressedShape = pressedShape,
                ),
                colors = btnColors,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Go to folder", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        FilledTonalIconButton(
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (!NowPlaying.openPlayer(context, np)) {
                    context.toast("Couldn't open player.")
                }
            },
            shapes = IconButtonDefaults.shapes(
                shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 6.dp, bottomEnd = 24.dp),
                pressedShape = pressedShape,
            ),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
            ),
            modifier = Modifier.width(48.dp).height(44.dp),
        ) {
            Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = openDesc, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun CoverAlignedTextLayout(
    height: Dp,
    gap: Dp,
    modifier: Modifier = Modifier,
    title: @Composable () -> Unit,
    subtitle: @Composable () -> Unit,
    pills: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(title, subtitle, pills),
        modifier = modifier,
    ) { (titleMeasurables, subMeasurables, pillMeasurables), constraints ->
        val heightPx = height.roundToPx()
        val gapPx = gap.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val pillPlaceables = pillMeasurables.map { it.measure(loose.copy(maxHeight = heightPx)) }
        val pillsH = pillPlaceables.sumOf { it.height }
        val subMaxH = (heightPx - pillsH - if (pillsH > 0) gapPx else 0).coerceAtLeast(0)
        val subPlaceables = subMeasurables.map { it.measure(loose.copy(maxHeight = subMaxH)) }
        val subH = subPlaceables.sumOf { it.height }
        val usedBySub = if (subH > 0) gapPx + subH else 0
        val usedByPills = if (pillsH > 0) gapPx + pillsH else 0
        val titleMaxH = (heightPx - usedBySub - usedByPills).coerceAtLeast(0)
        val titlePlaceables = titleMeasurables.map { it.measure(loose.copy(maxHeight = titleMaxH)) }
        val titleH = titlePlaceables.sumOf { it.height }
        val layoutH = maxOf(heightPx, titleH + usedBySub + usedByPills)
        val layoutW = constraints.maxWidth
        layout(layoutW, layoutH) {
            var y = 0
            for (p in titlePlaceables) {
                p.placeRelative(0, y)
                y += p.height
            }
            if (subH > 0) {
                var sy = titleH + gapPx
                for (p in subPlaceables) {
                    p.placeRelative(0, sy)
                    sy += p.height
                }
            }
            if (pillsH > 0) {
                var py = layoutH - pillsH
                for (p in pillPlaceables) {
                    p.placeRelative(0, py)
                    py += p.height
                }
            }
        }
    }
}

@Composable
private fun NowPlayingCover(np: NowPlayingTrack, track: Track, byTags: Boolean, covers: CoverLoader) {
    val surfaces = LocalAppSurfaces.current
    val colors = MaterialTheme.colorScheme
    val coverVersion by CoverLoader.version.collectAsState()
    val initial = np.artwork ?: remember(track.albumKey, track.coverId, coverVersion) { covers.cached(track.albumKey, track.coverId) }
    val bitmap by produceState<Bitmap?>(initialValue = initial, np.key, np.artwork != null, track.key, track.albumKey, track.coverId, track.media?.id, byTags, coverVersion) {
        if (np.artwork != null) {
            value = np.artwork
            return@produceState
        }
        val cached = covers.cached(track.albumKey, track.coverId)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = null
        var active = true
        covers.loadBitmap(track.albumKey, track.tree, track.coverId, track.docId, mediaId = track.media?.id?.takeIf { byTags }) {
            if (active) value = it
        }
        awaitDispose { active = false }
    }
    // Capa sempre em quadrado com cantos arredondados
    Box(
        Modifier.size(110.dp).clip(RoundedCornerShape(16.dp)).background(surfaces.inset),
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
private fun NowPlayingStatus(np: NowPlayingTrack, track: Track, renderTick: Long) {
    val colors = MaterialTheme.colorScheme
    val tones = LocalAppTones.current
    val surfaces = LocalAppSurfaces.current
    val sKey = remember(track.key, renderTick) {
        when {
            track.hasLyrics || track.hasEmbedded -> listOf(
                track.hasEmbedded, track.embeddedFacts?.sync, track.embeddedFacts?.unknown, track.embeddedFacts?.voicesEdited,
                track.ttmlId != null, track.ttmlName, track.ttmlFacts?.sync, track.ttmlFacts?.unknown, track.ttmlFacts?.converted,
                track.lrcId != null, track.lrcName, track.lrcFacts?.sync, track.lrcFacts?.unknown, track.lrcFacts?.converted,
                track.byApp, track.voicesEdited, track.wordsFixed,
            ).joinToString("|")
            track.instrumental || track.state == State.INSTRUMENTAL -> "instr"
            else -> "none"
        }
    }
    AnimatedContent(
        targetState = sKey,
        transitionSpec = { (fadeIn(tween(150)) togetherWith fadeOut(tween(120))).using(SizeTransform(clip = false)) },
        label = "np status",
    ) { key ->
        val playerIcon = np.appIcon
        val iconDesc = np.appLabel?.let { "Playing on $it" }
        val pillH = pillHeight()
        when {
            key == "instr" -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (playerIcon != null) PlayerIconPill(playerIcon, iconDesc, pillH)
                    StatusPill("Instrumental", tones.pinkContainer, tones.pink)
                }
            }
            key == "none" -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (playerIcon != null) PlayerIconPill(playerIcon, iconDesc, pillH)
                    StatusPill("No lyrics", surfaces.inset, colors.onSurfaceVariant)
                }
            }
            else -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (playerIcon != null) PlayerIconPill(playerIcon, iconDesc, pillH)
                    if (track.hasEmbedded) {
                        val (bg, fg) = syncColors(track.embeddedFacts, colors.onSurfaceVariant, surfaces.inset)
                        val sync = syncLabel(track.embeddedFacts, "Embedded")
                        LyricPillBadge("Embedded", sync, bg, fg)
                    }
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
                    if (track.byApp) {
                        StatusPill(
                            "by app",
                            colors.primary.copy(alpha = 0.14f),
                            colors.primary,
                            modifier = Modifier.semantics { contentDescription = "Downloaded by TTML Studio" },
                        )
                    }
                    if (track.voicesEdited) {
                        EditedPill(colors.primary.copy(alpha = 0.14f), colors.primary)
                    }
                    if (track.wordsFixed) {
                        UncensoredPill()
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
            Sync.WORD -> "Word"
            Sync.LINE -> "Line"
            Sync.NONE -> "Plain"
        }
        if (facts.converted) "$base  ·  Converted to $kind" else base
    }
}

@Composable
internal fun pillHeight(compact: Boolean = false): Dp = with(LocalDensity.current) {
    (if (compact) 16.sp else MaterialTheme.typography.labelMedium.lineHeight).toDp()
} + if (compact) 4.dp else 8.dp

@Composable
private fun PlayerIconPill(icon: Bitmap, contentDescription: String?, size: Dp) {
    Surface(shape = CircleShape, color = LocalAppSurfaces.current.inset, modifier = Modifier.size(size)) {
        Image(
            icon.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun StatusPill(text: String, container: Color, content: Color, modifier: Modifier = Modifier, compact: Boolean = false) {
    Surface(shape = CircleShape, color = container, modifier = modifier.height(pillHeight(compact))) {
        Box(Modifier.padding(horizontal = if (compact) 7.dp else 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = if (compact) 11.5.sp else 12.5.sp, fontWeight = FontWeight.Medium),
                color = content,
                maxLines = 1,
            )
        }
    }
}

/** Pill roxa "Uncensored": o app trocou palavras censuradas da letra ([com.vidal.ttmldownloader.lyrics.AppMark.TTML_WORDS_FIXED]). */
@Composable
internal fun UncensoredPill(compact: Boolean = false) {
    val tones = LocalAppTones.current
    StatusPill(
        "Uncensored",
        tones.purpleContainer,
        tones.purple,
        modifier = Modifier.semantics { contentDescription = "Censored words fixed" },
        compact = compact,
    )
}

@Composable
internal fun EditedPill(container: Color, content: Color, modifier: Modifier = Modifier, compact: Boolean = false) {
    Surface(
        shape = CircleShape,
        color = container,
        modifier = modifier.size(pillHeight(compact)).semantics { contentDescription = "Lyrics edited" },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_edit), contentDescription = null, tint = content, modifier = Modifier.size(if (compact) 12.dp else 13.dp))
        }
    }
}

@Composable
internal fun LyricPillBadge(format: String, sync: String?, container: Color, content: Color, compact: Boolean = false) {
    val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = if (compact) 11.5.sp else 12.5.sp)
    Surface(shape = CircleShape, color = container, modifier = Modifier.height(pillHeight(compact))) {
        Row(Modifier.padding(horizontal = if (compact) 7.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(format, style = pillText.copy(fontWeight = FontWeight.Bold), color = content, maxLines = 1)
            if (sync != null) {
                Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 3.dp))
                Text(sync, style = pillText.copy(fontWeight = FontWeight.Normal), color = content.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
