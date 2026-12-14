package com.vidal.ttmldownloader.ui.download

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.download.JobState
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import java.text.NumberFormat
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProgressPanel(jobState: JobState, nf: NumberFormat) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val done = jobState.done
    val total = jobState.total
    val progressTarget = if (total == 0) 0f else done / total.toFloat()
    val progressState = animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "dock progress",
    )
    val pct = if (total == 0) "0%" else "${(progressState.value * 100f).roundToInt().coerceIn(0, 100)}%"
    val title = when {
        jobState.stop -> "Stopping after this song…"
        jobState.paused -> "Paused"
        jobState.fixing -> "Fixing censored words…"
        else -> "Downloading lyrics…"
    }
    val detail = "${nf.format(done)} of ${nf.format(total)}" + (jobState.current?.let { "  ·  ${it.shownTitle}" } ?: "")

    Column(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, end = 6.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pct,
                style = MaterialTheme.typography.displaySmallEmphasized.copy(
                    fontFamily = LocalAppFonts.current.numbers,
                    fontSize = 36.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.onPrimaryContainer,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = title,
                    transitionSpec = { (fadeIn(tween(120)) togetherWith fadeOut(tween(80))).using(null) },
                    modifier = Modifier.fillMaxWidth(),
                    label = "progress title",
                ) { t ->
                    Text(
                        t,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        AnimatedContent(
            targetState = done == 0 && !jobState.paused,
            transitionSpec = { (fadeIn(tween(150)) togetherWith fadeOut(tween(120))).using(null) },
            label = "dock progress mode",
        ) { indeterminate ->
            if (indeterminate) {
                LinearWavyProgressIndicator(
                    color = colors.primary,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearWavyProgressIndicator(
                    progress = { progressState.value.coerceIn(0f, 1f) },
                    color = colors.primary,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                    amplitude = { if (!jobState.paused) 1f else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
