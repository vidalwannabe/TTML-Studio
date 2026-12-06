package com.vidal.ttmldownloader.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.download.JobState
import com.vidal.ttmldownloader.lyrics.Sync
import com.vidal.ttmldownloader.model.State
import com.vidal.ttmldownloader.model.Track
import com.vidal.ttmldownloader.cover.CoverLoader
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.LocalAppTones
import java.text.NumberFormat

/**
 * Relatório do fim da rodada dentro do cartão flutuante (pills por formato/sincronia e categoria,
 * com a lista das músicas ao tocar) e o cartão "Fix censored words".
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun RoundReportContent(
    jobState: JobState,
    reportCat: String?,
    byTags: Boolean,
    covers: CoverLoader,
    nf: NumberFormat,
    onSelectCat: (String?) -> Unit,
    onCloseReport: () -> Unit,
    onOpenPreview: (Track) -> Unit,
    clickablePills: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val tones = LocalAppTones.current
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val view = LocalView.current
    val coverVersion by CoverLoader.version.collectAsState()

    val c = jobState.counts
    val (badgeIcon, badgeBg, badgeFg) = if (c.errors > 0) {
        Triple(R.drawable.ic_error, colors.errorContainer, colors.error)
    } else {
        Triple(R.drawable.ic_check, tones.successContainer, tones.success)
    }
    val title = when {
        jobState.stop -> "Stopped"
        jobState.fixing -> "Censored words fixed"
        else -> "Download finished"
    }
    val totalStr = nf.format(jobState.total) + " " + if (jobState.total == 1) "song" else "songs"

    data class PillData(
        val count: Int,
        val label: String,
        val bg: Color,
        val fg: Color,
        val format: String? = null,
        val syncText: String? = null,
        val always: Boolean = false,
    )

    val combos = remember(jobState.done, jobState.finished, jobState.counts) { reportCombos() }
    val pills = buildList {
        if (jobState.fixing) {
            add(PillData(c.fixed, "fully fixed", tones.successContainer, tones.success, always = true))
            add(PillData(c.uncensored, "words fixed", tones.successContainer, tones.success))
            add(PillData(c.notFixed, "couldn't fix", tones.warningContainer, tones.warning))
        } else {
            for (combo in combos) {
                val (bg, fg) = when (combo.sync) {
                    Sync.WORD -> tones.successContainer to tones.success
                    Sync.LINE -> tones.infoContainer to tones.info
                    Sync.NONE -> tones.warningContainer to tones.warning
                    null -> surfaces.inset to colors.onSurfaceVariant
                }
                add(PillData(combo.items.size, combo.key, bg, fg, format = combo.format, syncText = combo.syncText))
            }
            add(PillData(c.none, "missing", tones.warningContainer, tones.warning))
            add(PillData(c.instrumental, "instrumental", tones.pinkContainer, tones.pink))
            add(PillData(c.hasLrc + c.keptLrc, "kept existing", surfaces.inset, colors.onSurfaceVariant))
            add(PillData(c.uncensored, "words fixed", tones.successContainer, tones.success))
            add(PillData(Job.skippedHasLyrics, "skipped, had lyrics", surfaces.inset, colors.onSurfaceVariant))
        }
        add(PillData(c.errors, "errors", colors.errorContainer, colors.error))
    }.filter { it.count > 0 || it.always }

    Column(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, end = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).background(badgeBg, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(badgeIcon), contentDescription = null, tint = badgeFg, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = colors.onSurface)
                Text("${nf.format(jobState.done)} of $totalStr checked", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = colors.onSurfaceVariant)
            }
            IconButton(
                onClick = {
                    if (reportCat != null) onSelectCat(null) else onCloseReport()
                },
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(40.dp),
            ) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = "Close the summary", tint = colors.onSurfaceVariant)
            }
        }

        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
            FlowRow(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (pill in pills) {
                    key(pill.label) {
                        val open = clickablePills && reportCat == pill.label
                        val bg by animateColorAsState(if (open) pill.fg else pill.bg, motion.fastEffectsSpec(), label = "pill bg")
                        val fg by animateColorAsState(if (open) pill.bg else pill.fg, motion.fastEffectsSpec(), label = "pill fg")
                        val desc = "${pill.label}, ${nf.format(pill.count)}" + if (open) ", list open" else ""
                        val content: @Composable () -> Unit = {
                            val pillText = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp)
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (pill.format != null) {
                                    Text(pill.format, style = pillText.copy(fontWeight = FontWeight.Bold), color = fg, maxLines = 1)
                                    if (pill.syncText != null) {
                                        Text("·", style = pillText.copy(fontWeight = FontWeight.Normal), color = fg.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 5.dp))
                                        Text(pill.syncText, style = pillText.copy(fontWeight = FontWeight.Normal), color = fg.copy(alpha = 0.88f), maxLines = 1)
                                    }
                                    Text(
                                        "  ${nf.format(pill.count)}",
                                        style = pillText.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                        color = fg,
                                        maxLines = 1,
                                    )
                                } else {
                                    Text(pill.label, style = pillText.copy(fontWeight = FontWeight.Bold), color = fg, maxLines = 1)
                                    Text(
                                        "  ${nf.format(pill.count)}",
                                        style = pillText.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                                        color = fg,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (clickablePills) {
                            Surface(
                                onClick = {
                                    if (pill.count > 0) {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        onSelectCat(if (open) null else pill.label)
                                    }
                                },
                                enabled = pill.count > 0,
                                shape = CircleShape,
                                color = bg,
                                modifier = Modifier.semantics { contentDescription = desc },
                                content = content,
                            )
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = bg,
                                modifier = Modifier.semantics { contentDescription = desc },
                                content = content,
                            )
                        }
                    }
                }
            }
        }

        var lastCat by remember { mutableStateOf<String?>(null) }
        SideEffect {
            if (reportCat != null) lastCat = reportCat
        }
        val maxH = (LocalConfiguration.current.screenHeightDp.dp / 2)
        AnimatedVisibility(
            visible = clickablePills && reportCat != null,
            enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Top) + fadeIn(tween(150, delayMillis = 50)),
            exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Top) + fadeOut(tween(110)),
        ) {
            val activeCat = reportCat ?: lastCat ?: return@AnimatedVisibility
            AnimatedContent(
                targetState = activeCat,
                transitionSpec = {
                    (fadeIn(tween(140, delayMillis = 70)) togetherWith fadeOut(tween(70)))
                        .using(SizeTransform(clip = true) { _, _ -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium) })
                },
                label = "report category",
            ) { cat ->
                if (cat == "words fixed") {
                    val changes = remember(jobState.done, jobState.finished, jobState.counts) { wordFixSummary() }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(max = maxH),
                        contentPadding = PaddingValues(bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (changes.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    "No words fixed.",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                                )
                            }
                        } else {
                            items(changes, key = { "${it.from}->${it.to}@${it.source}" }) { ch ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = surfaces.inset,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "${nf.format(ch.count)}x",
                                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                            color = tones.success,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            ch.from,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            " to ",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                                        )
                                        Text(
                                            ch.to,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "from ${ch.source}",
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                            color = colors.onSurfaceVariant.copy(alpha = 0.75f),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val items = remember(cat, combos) { categoryTracks(cat, combos) }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(max = maxH),
                        contentPadding = PaddingValues(bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (items.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    "No songs here.",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                                )
                            }
                        } else {
                            items(items, key = { it.key }) { t ->
                                Surface(
                                    onClick = { onOpenPreview(t) },
                                    enabled = t.hasLyrics || t.hasEmbedded,
                                    shape = RoundedCornerShape(16.dp),
                                    color = surfaces.inset,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        TrackCover(t, byTags, covers, size = 36.dp, corner = 8.dp, coverVersion = coverVersion)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                t.shownTitle,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                                color = colors.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                t.folder,
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                                color = colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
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
}

private data class WordFixItem(
    val from: String,
    val to: String,
    val source: String,
    val count: Int,
)

private fun wordFixSummary(): List<WordFixItem> {
    val snapshot = synchronized(Job.uncensoredPairs) { Job.uncensoredPairs.toList() }
    if (snapshot.isEmpty()) return emptyList()
    fun clean(s: String) = s.trim { !it.isLetterOrDigit() && it != '*' && it != '\'' }.lowercase()
    val counts = LinkedHashMap<Triple<String, String, String>, Int>()
    for (rec in snapshot) {
        val from = clean(rec.from).ifEmpty { rec.from.lowercase() }
        val to = clean(rec.to).ifEmpty { rec.to.lowercase() }
        val key = Triple(from, to, rec.source)
        counts[key] = (counts[key] ?: 0) + 1
    }
    return counts.entries
        .map { (k, n) -> WordFixItem(k.first, k.second, k.third, n) }
        .sortedWith(compareByDescending<WordFixItem> { it.count }.thenBy { it.from }.thenBy { it.to }.thenBy { it.source })
}

private data class ReportCombo(
    val key: String,
    val format: String,
    val syncText: String?,
    val sync: Sync?,
    val items: List<Track>,
)

private fun reportCombos(): List<ReportCombo> {
    val syncs = listOf(
        Sync.WORD to "Word",
        Sync.LINE to "Line",
        Sync.NONE to "Plain",
        null to null,
    )
    val out = ArrayList<ReportCombo>()
    val round = Job.roundTracks
    for ((state, format) in listOf(State.TTML to "TTML", State.LRC to "LRC")) {
        fun syncOf(t: Track) = (if (state == State.TTML) t.ttmlFacts else t.lrcFacts)?.takeIf { !it.unknown }?.sync
        val matching = round.filter { it.state == state }
        for ((sync, name) in syncs) {
            val items = matching.filter { syncOf(it) == sync }
            if (items.isNotEmpty()) {
                val key = if (name != null) "$format  ·  $name" else format
                out += ReportCombo(key, format, name, sync, items)
            }
        }
    }
    return out
}

private fun categoryTracks(cat: String, combos: List<ReportCombo>): List<Track> {
    val round = Job.roundTracks
    return when (cat) {
        "fully fixed" -> round.filter { it.state == State.TTML }
        "missing" -> round.filter { it.state == State.NONE }
        "instrumental" -> round.filter { it.state == State.INSTRUMENTAL }
        "kept existing" -> round.filter { it.state == State.HAS_LRC }
        "words fixed" -> round.filter { it in Job.uncensoredTracks }
        "couldn't fix" -> round.filter { it.state == State.NOT_FIXED }
        "skipped, had lyrics" -> Job.skippedTracks
        "errors" -> round.filter { it.state == State.ERROR }
        else -> combos.firstOrNull { it.key == cat }?.items ?: emptyList()
    }
}

@Composable
internal fun FixCensoredCard(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    Surface(
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        },
        shape = RoundedCornerShape(20.dp),
        color = colors.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, top = 4.dp, end = 6.dp, bottom = 12.dp)
            .semantics { contentDescription = "Fix censored words, TTML lyrics only" },
    ) {
        Row(Modifier.padding(start = 14.dp, top = 10.dp, end = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_lyrics), contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Fix censored words", style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), color = colors.onPrimaryContainer)
                Text("TTML lyrics only", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = colors.onPrimaryContainer.copy(alpha = 0.75f))
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(20.dp))
        }
    }
}
