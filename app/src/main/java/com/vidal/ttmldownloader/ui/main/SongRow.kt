package com.vidal.ttmldownloader.ui.main

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import com.vidal.ttmldownloader.ui.theme.groupItemShapes

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun SongRow(
    track: Track,
    depth: Int,
    segIdx: Int,
    segCount: Int,
    topGap: Dp,
    isSelected: Boolean,
    selecting: Boolean,
    canSelect: Boolean,
    renderTick: Long,
    onToggleSong: () -> Unit,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val tones = LocalAppTones.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current
    val t = track

    @Suppress("UNUSED_EXPRESSION")
    renderTick

    val (iconRes, badgeBg, badgeFg, statusDesc) = songLook(t)
    val instrumental = !t.hasLyrics && !t.hasEmbedded && (t.instrumental || t.state == State.INSTRUMENTAL)
    val desc = "${t.shownTitle}, $statusDesc" + (if (isSelected) ", selected" else "") + ". Tap to open lyrics. Long press to select"

    val selFg = remember(surfaces.selection, surfaces.onSelection) { contrastOn(surfaces.selection, surfaces.onSelection) }
    val baseBg = if (depth > 0) surfaces.cardChild else surfaces.card
    val selT by animateFloatAsState(if (isSelected) 1f else 0f, motion.fastEffectsSpec(), label = "song sel")
    val cardBg = lerp(baseBg, surfaces.selection, selT)
    val titleColor = lerp(colors.onSurface, selFg, selT)
    val unSelStatusFg = if (t.state == State.PENDING) colors.onSurfaceVariant else badgeFg
    val selStatusFg = if (t.state == State.PENDING) selFg.copy(alpha = 0.8f) else contrastOn(surfaces.selection, badgeFg)
    val statusColor = lerp(unSelStatusFg, selStatusFg, selT)
    val formattedTitle = remember(t.key, t.shownTitle, t.media?.number) { songTitle(t) }

    Box(modifier.fillMaxWidth().padding(start = (10 * depth).dp, top = topGap.coerceAtLeast(0.dp))) {
        SegmentedListItem(
            onClick = { if (selecting) onToggleSong() else onOpenLyrics() },
            onLongClick = if (canSelect) {
                {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onToggleSong()
                }
            } else null,
            shapes = groupItemShapes(segIdx, segCount, big = 18.dp, small = 6.dp),
            colors = groupItemColors(cardBg),
            contentPadding = PaddingValues(start = 10.dp, top = 6.dp, end = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = {
                val bg = lerp(badgeBg, colors.primary, selT)
                val fg = lerp(badgeFg, colors.onPrimary, selT)
                val badgeState = if (isSelected) "sel" else t.state.name
                Box(
                    Modifier
                        .size(30.dp)
                        .background(bg, CircleShape)
                        .semantics { contentDescription = statusDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = badgeState,
                        transitionSpec = { (scaleIn(motion.defaultSpatialSpec(), 0.6f) + fadeIn(motion.fastEffectsSpec())) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "song badge",
                    ) { st ->
                        when {
                            st == "sel" -> Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                            st == State.WORKING.name -> LoadingIndicator(modifier = Modifier.size(18.dp), color = fg)
                            else -> Icon(painterResource(iconRes), contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            },
            supportingContent = null,
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = desc },
        ) {
            Column {
                Text(
                    formattedTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (t.status.isNotEmpty()) {
                    AnimatedContent(
                        targetState = t.status,
                        transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "song status",
                    ) { st ->
                        Text(
                            st,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
                            color = statusColor,
                            maxLines = 3,
                        )
                    }
                }
                if (t.hasLyrics || t.hasEmbedded || instrumental) {
                    FlowRow(
                        modifier = Modifier.padding(top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (t.hasEmbedded) {
                            SongLyricPill("Embedded", "Embedded", t.embeddedFacts)
                        }
                        if (t.ttmlId != null) {
                            SongLyricPill(formatLabel(t.ttmlName, "TTML"), "TTML", t.ttmlFacts)
                        }
                        if (t.lrcId != null) {
                            SongLyricPill(formatLabel(t.lrcName, "LRC"), "LRC", t.lrcFacts)
                        }
                        if (instrumental) {
                            StatusPill("Instrumental", tones.pinkContainer, tones.pink, compact = true)
                        }
                        if (t.byApp || t.voicesEdited) {
                            val markBg = colors.primary.copy(alpha = 0.12f)
                            val markFg = contrastOn(cardBg, colors.primary)
                            if (t.byApp) {
                                StatusPill(
                                    "by app",
                                    markBg,
                                    markFg,
                                    modifier = Modifier.semantics { contentDescription = "Downloaded by TTML Studio" },
                                    compact = true,
                                )
                            }
                            if (t.voicesEdited) {
                                EditedPill(markBg, markFg, compact = true)
                            }
                        }
                        if (t.wordsFixed) {
                            UncensoredPill(compact = true)
                        }
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SongLyricPill(format: String, kind: String, facts: Track.Facts?) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val (targetBg, targetFg) = syncColors(facts, colors.onSurfaceVariant, surfaces.inset)
    val sync = syncLabel(facts, kind)
    val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp)
    val initiallyLoaded = remember { facts != null }

    if (initiallyLoaded && sync != null) {
        LyricPillBadge(format, sync, targetBg, targetFg, compact = true)
        return
    }

    val bg by animateColorAsState(targetBg, motion.fastEffectsSpec(), label = "lyric pill bg")
    val fg by animateColorAsState(targetFg, motion.fastEffectsSpec(), label = "lyric pill fg")

    Surface(shape = CircleShape, color = bg, modifier = Modifier.height(pillHeight(compact = true))) {
        Row(
            Modifier
                .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(format, style = pillText.copy(fontWeight = FontWeight.Bold), color = fg)
            Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = fg.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 3.dp))
            AnimatedContent(
                targetState = sync,
                transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                label = "lyric pill sync",
            ) { s ->
                if (s != null) {
                    Text(s, style = pillText.copy(fontWeight = FontWeight.Normal), color = fg.copy(alpha = 0.88f))
                } else {
                    val pulse = rememberInfiniteTransition(label = "facts pulse")
                    val alphaState = pulse.animateFloat(
                        initialValue = 0.35f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                        label = "facts alpha",
                    )
                    Box(Modifier.width(58.dp).height(8.dp).graphicsLayer { alpha = alphaState.value }.background(fg.copy(alpha = 0.3f), CircleShape))
                }
            }
        }
    }
}

private data class SongLook(val icon: Int, val bg: Color, val fg: Color, val label: String)

@Composable
private fun songLook(t: Track): SongLook {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val tones = LocalAppTones.current
    val effectiveSync = t.lyricSync ?: t.embeddedFacts?.sync
    val effectiveUnknown = if (t.hasLyrics) t.unknownFormat else t.embeddedFacts?.unknown == true
    val (lyricBg, lyricFg) = if (effectiveUnknown) surfaces.inset to colors.onSurfaceVariant else syncColors(
        effectiveSync?.let { Track.Facts(it, false) },
        colors.onSurfaceVariant,
        surfaces.inset,
    )
    return when (t.state) {
        State.PENDING -> when {
            t.ttmlId != null -> SongLook(R.drawable.ic_check, lyricBg, lyricFg, "has TTML")
            t.lrcId != null -> SongLook(R.drawable.ic_lyrics, lyricBg, lyricFg, "has LRC")
            t.hasEmbedded -> SongLook(R.drawable.ic_lyrics, lyricBg, lyricFg, "has embedded lyrics")
            t.instrumental -> SongLook(R.drawable.ic_music, tones.pinkContainer, tones.pink, "instrumental")
            else -> SongLook(R.drawable.ic_music, surfaces.inset, colors.onSurfaceVariant, "no lyrics")
        }
        State.WORKING -> SongLook(R.drawable.ic_hourglass, colors.primaryContainer, colors.onPrimaryContainer, "downloading")
        State.TTML -> SongLook(R.drawable.ic_check, lyricBg, lyricFg, "has TTML")
        State.LRC, State.HAS_LRC -> SongLook(R.drawable.ic_lyrics, lyricBg, lyricFg, "has lyrics")
        State.NONE -> SongLook(R.drawable.ic_remove, tones.warningContainer, tones.warning, "no lyrics found")
        State.NOT_FIXED -> SongLook(R.drawable.ic_lyrics, tones.warningContainer, tones.warning, "couldn't fix censored words")
        State.INSTRUMENTAL -> SongLook(R.drawable.ic_music, tones.pinkContainer, tones.pink, "instrumental")
        State.ERROR -> SongLook(R.drawable.ic_error, colors.errorContainer, colors.error, "error")
    }
}

private fun songTitle(t: Track): AnnotatedString {
    val s = t.shownTitle
    val dot = s.indexOf(" • ")
    if (dot <= 0 || t.media?.number == null) return AnnotatedString(s)
    return buildAnnotatedString {
        append(s.substring(0, dot + 1))
        withStyle(SpanStyle(fontSize = 0.6.em)) { append("•") }
        append(s.substring(dot + 2))
    }
}

@Composable
internal fun TrackCover(t: Track, byTags: Boolean, covers: CoverLoader, size: Dp, corner: Dp, coverVersion: Long = 0L) {
    val colors = MaterialTheme.colorScheme
    val surfaces = LocalAppSurfaces.current
    val key = t.albumKey
    val coverId = t.coverId
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val cached = remember(key, coverId, coverVersion) { covers.cached(key, coverId) }
    if (cached != null) {
        val img = remember(cached) { cached.asImageBitmap() }
        Box(
            Modifier.size(size).clip(shape).background(surfaces.inset),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }
    val bitmap by produceState<Bitmap?>(initialValue = null, key, coverId, t.docId, byTags, coverVersion) {
        value = null
        var active = true
        covers.loadBitmap(key, t.tree, coverId, t.docId, mediaId = t.media?.id?.takeIf { byTags }) {
            if (active) value = it
        }
        awaitDispose { active = false }
    }
    // Capa sempre em quadrado com cantos arredondados
    Box(
        Modifier.size(size).clip(shape).background(surfaces.inset),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        val alpha by animateFloatAsState(if (bmp != null) 1f else 0f, tween(180), label = "cover fade")
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_music),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(if (size >= 48.dp) 24.dp else 20.dp),
            )
            if (bmp != null) {
                Image(
                    bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
                )
            }
        }
    }
}
