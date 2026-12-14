@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.nowplaying.NowPlaying
import com.vidal.ttmldownloader.preferences.*
import com.vidal.ttmldownloader.ui.theme.Appearance
import com.vidal.ttmldownloader.ui.theme.LocalAppFonts
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces

@Composable
internal fun SettingsActivity.AppearancePage() {
    Header("Appearance")
    Group {
        val themeValues = listOf("system", "light", "dark")
        item {
            ChoiceRow("Theme", null, listOf("Follow system", "Light", "Dark"), themeValues.indexOf(theme).coerceAtLeast(0), it) { i ->
                theme = themeValues[i]; commit()
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            item { SwitchRow("Dynamic colors", dynamic, it, AnnotatedString("Use colors from your wallpaper.")) { v -> dynamic = v; commit() } }
        }
        item { SwitchRow("Pure black", black, it, AnnotatedString("Black background in dark mode, for AMOLED screens.")) { v -> black = v; commit() } }
    }

    Header("Behavior")
    Group {
        item {
            SwitchRow("Now playing", nowPlaying, it, AnnotatedString("Show the song playing in other apps at the top of the list. Needs notification access.")) { on ->
                if (on && !NowPlaying.isGranted(this@AppearancePage)) askingNotificationAccess = true
                else switchNowPlaying(on)
            }
        }
        item {
            SwitchRow("Auto scroll", autoScroll, it, AnnotatedString("Scroll the expanded artist or album to the top of the list.")) { v ->
                autoScroll = v; commit()
            }
        }
        item { TimingRangeRow(it) }
    }
}


/**
 * Alcance do slider de ajuste de tempo da prévia: −, o número e + num [ButtonGroup] de botões
 * ligados (formatos do M3 Expressive: pontas redondas, cantos pequenos entre os botões; o botão
 * apertado cresce e muda de formato), de 5 em 5 segundos. O número "pula" quando muda.
 */
@Composable
private fun SettingsActivity.TimingRangeRow(shapes: ListItemShapes) {
    val surfaces = LocalAppSurfaces.current
    val pulse = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(shiftRange) }
    val bounce = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(shiftRange) {
        if (shiftRange == shown) return@LaunchedEffect
        shown = shiftRange
        pulse.snapTo(0.88f)
        pulse.animateTo(1f, bounce)
    }
    fun step(by: Int) { shiftRange = (shiftRange + by).coerceIn(5, 240); commit() }
    val leading = ButtonGroupDefaults.connectedLeadingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
    val trailing = ButtonGroupDefaults.connectedTrailingButtonShapes().let { IconButtonShapes(it.shape, it.pressedShape) }
    val middle = ButtonGroupDefaults.connectedMiddleButtonShapes().shape
    val less = remember { MutableInteractionSource() }
    val more = remember { MutableInteractionSource() }
    SegmentedListItem(
        shapes = shapes,
        colors = rowColors,
        contentPadding = PaddingValues(start = 20.dp, top = 14.dp, end = 12.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        supportingContent = { Text("How far the timing slider in the lyrics preview goes.", style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = {
            ButtonGroup(
                overflowIndicator = { menu -> ButtonGroupDefaults.OverflowIndicator(menu) },
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                customItem(
                    buttonGroupContent = {
                        FilledTonalIconButton(onClick = { step(-5) }, shapes = leading, interactionSource = less, modifier = Modifier.animateWidth(less).height(44.dp).widthIn(min = 44.dp)) {
                            Icon(painterResource(R.drawable.ic_remove), contentDescription = "Smaller range, 5 seconds less")
                        }
                    },
                    menuContent = {},
                )
                customItem(
                    buttonGroupContent = {
                        Surface(
                            shape = middle,
                            color = surfaces.inset,
                            modifier = Modifier.height(44.dp).widthIn(min = 64.dp).semantics { contentDescription = "Timing range, $shiftRange seconds" },
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                Text(
                                    "$shiftRange s",
                                    style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFamily = LocalAppFonts.current.numbers, fontSize = 18.sp, fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.scale(pulse.value),
                                )
                            }
                        }
                    },
                    menuContent = {},
                )
                customItem(
                    buttonGroupContent = {
                        FilledTonalIconButton(onClick = { step(5) }, shapes = trailing, interactionSource = more, modifier = Modifier.animateWidth(more).height(44.dp).widthIn(min = 44.dp)) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = "Larger range, 5 seconds more")
                        }
                    },
                    menuContent = {},
                )
            }
        },
    ) { Text("Timing range", style = titleStyle, color = MaterialTheme.colorScheme.onSurface) }
}


/**
 * Explica o acesso a notificações e abre a página do Android. Num APK instalado fora da Play
 * Store, o Android 13+ marca a opção como restrita: o botão App info leva para onde liberar.
 */
@Composable
internal fun SettingsActivity.NotificationAccessDialog() {
    fun close() { askingNotificationAccess = false }
    AlertDialog(
        onDismissRequest = { close(); switchNowPlaying(false) },
        title = { Text("Allow notification access") },
        text = {
            Text("Android only shares what other apps are playing with apps that have notification access. TTML Studio doesn't read your notifications.")
        },
        confirmButton = {
            TextButton(onClick = { close(); npPending = true; NowPlaying.openSettings(this) }, shapes = ButtonDefaults.shapes()) { Text("Open settings") }
        },
        dismissButton = {
            TextButton(onClick = { close(); switchNowPlaying(false) }, shapes = ButtonDefaults.shapes()) { Text("Cancel") }
        },
    )
}
