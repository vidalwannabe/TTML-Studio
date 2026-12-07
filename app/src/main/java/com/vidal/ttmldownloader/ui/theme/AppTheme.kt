package com.vidal.ttmldownloader.ui.theme

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Build
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.NumberFormat

/**
 * Tema das telas em Compose (Material 3 Expressive). Componentes, formas, movimento e tipografia
 * são os do M3 Expressive, com a Roboto Flex nos títulos e números ([AppFonts]). As cores vêm
 * das preferências em Settings › Appearance (`theme`, `dynamic`, `black`):
 * - Dynamic colors ligado (Android 12+): as cores do papel de parede;
 * - desligado: o esquema fixo da cor do ícone;
 * - Pure black: no modo escuro, fundo preto puro (telas AMOLED).
 */
data class Appearance(val theme: String, val dynamic: Boolean, val black: Boolean) {
    companion object {
        /** Preferência do tema: "system" (padrão), "light" ou "dark". */
        const val THEME = "theme"

        fun load(ctx: Context): Appearance {
            val p = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
            return Appearance(p.getString(THEME, "system") ?: "system", p.getBoolean("dynamic", false), p.getBoolean("black", false))
        }
    }
}

/** Modo escuro: o escolhido em Settings › Appearance (Light, Dark) ou o do sistema (Follow system). */
@Composable
fun Appearance.isDark(): Boolean = when (theme) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

/** Modo escuro síncrono fora da composição (usado no `onCreate` antes de `setContent`). */
fun Appearance.isDarkSync(ctx: Context): Boolean = when (theme) {
    "light" -> false
    "dark" -> true
    else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

private fun resolveTheme(ctx: Context, appearance: Appearance, dark: Boolean): Pair<ColorScheme, AppSurfaces> {
    val isDynamic = appearance.dynamic && Build.VERSION.SDK_INT >= 31
    var scheme = when {
        isDynamic -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkFixed
        else -> LightFixed
    }
    if (dark && appearance.black) scheme = scheme.pureBlack()
    val selBg = when {
        !dark && !isDynamic -> Color(0xFFB8B8C2)
        !dark -> lerp(scheme.primaryContainer, scheme.primary, 0.22f)
        !isDynamic -> Color(0xFF4A4A54)
        else -> lerp(scheme.primaryContainer, scheme.primary, 0.14f)
    }
    val selFg = when {
        !dark && !isDynamic -> Color(0xFF0E0E10)
        dark && !isDynamic -> Color(0xFFF6F6F8)
        else -> scheme.onPrimaryContainer
    }
    val surfaces = when {
        !dark -> AppSurfaces(
            screen = scheme.surfaceContainerHigh,
            card = scheme.surfaceContainerLowest,
            inset = scheme.surfaceContainerHighest,
            dock = scheme.surfaceContainerLow,
            cardChild = scheme.surfaceContainerLow,
            selection = selBg,
            onSelection = selFg,
        )
        appearance.black -> AppSurfaces(
            screen = Color.Black,
            card = scheme.surfaceContainerHigh,
            inset = scheme.surfaceContainerHighest,
            dock = scheme.surfaceContainer,
            cardChild = scheme.surfaceContainerLow,
            selection = selBg,
            onSelection = selFg,
        )
        else -> AppSurfaces(
            screen = scheme.surface,
            card = scheme.surfaceContainerHigh,
            inset = scheme.surfaceContainerHighest,
            dock = scheme.surfaceContainer,
            cardChild = scheme.surfaceContainer,
            selection = selBg,
            onSelection = selFg,
        )
    }
    return scheme to surfaces
}

/**
 * Configura barras transparentes e cor de fundo da janela antes do primeiro frame (`setContent`),
 * evitando que a nova tela pinte o fundo padrão ou mude as barras durante a transição.
 */
fun prepareWindow(activity: ComponentActivity, appearance: Appearance) {
    val dark = appearance.isDarkSync(activity)
    val style = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark }
    activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    val (_, surfaces) = resolveTheme(activity, appearance, dark)
    activity.window.decorView.setBackgroundColor(surfaces.screen.toArgb())
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val dark = appearance.isDark()
    val ctx = LocalContext.current
    val (scheme, surfaces) = remember(ctx, appearance, dark) { resolveTheme(ctx, appearance, dark) }
    // Barras do sistema transparentes, com os ícones claros ou escuros conforme o tema do app (que
    // pode ser diferente do tema do sistema)
    val activity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(activity, dark, surfaces.screen) {
        val style = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark }
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        activity?.window?.decorView?.setBackgroundColor(surfaces.screen.toArgb())
    }
    val tones = if (dark) DarkTones else LightTones
    val fonts = remember(ctx) { AppFonts.load(ctx.applicationContext.assets) }
    MaterialExpressiveTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalAppSurfaces provides surfaces, LocalAppTones provides tones, LocalAppFonts provides fonts, content = content)
    }
}

/**
 * Fundos das telas do app: [screen] (por trás dos cartões), [card] (cartões e linhas dos grupos,
 * destacados do fundo), [inset] (preenchimentos dentro dos cartões, como as linhas das pastas) e
 * [dock] (cartão flutuante).
 */
data class AppSurfaces(
    val screen: Color,
    val card: Color,
    val inset: Color,
    val dock: Color = card,
    val cardChild: Color = card,
    val selection: Color = card,
    val onSelection: Color = Color.Unspecified,
)

val LocalAppSurfaces = staticCompositionLocalOf { AppSurfaces(Color.Unspecified, Color.Unspecified, Color.Unspecified) }

/** Tons fixos de status (sincronia, aviso, instrumental, palavras censuradas trocadas). */
data class AppTones(
    val success: Color,
    val successContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val pink: Color,
    val pinkContainer: Color,
    val purple: Color,
    val purpleContainer: Color,
)

private val LightTones = AppTones(
    success = Color(0xFF1B7F4E),
    successContainer = Color(0xFFD9F3E4),
    info = Color(0xFF0A6F8C),
    infoContainer = Color(0xFFD5EFF7),
    warning = Color(0xFF9A5B00),
    warningContainer = Color(0xFFFBEBD3),
    pink = Color(0xFFA3376E),
    pinkContainer = Color(0xFFFFD9E8),
    purple = Color(0xFF6B4FA8),
    purpleContainer = Color(0xFFEADDFF),
)

private val DarkTones = AppTones(
    success = Color(0xFF7BD9A6),
    successContainer = Color(0xFF133B2A),
    info = Color(0xFF84D4EA),
    infoContainer = Color(0xFF0F3542),
    warning = Color(0xFFF4C077),
    warningContainer = Color(0xFF3F2C0C),
    pink = Color(0xFFFFB0D3),
    pinkContainer = Color(0xFF5A1D3D),
    purple = Color(0xFFD0BCFF),
    purpleContainer = Color(0xFF3B2A63),
)

val LocalAppTones = staticCompositionLocalOf { LightTones }

/** Pure black: o fundo e as superfícies mais baixas viram preto; os cartões continuam destacados. */
private fun ColorScheme.pureBlack() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
)

// Esquema fixo monocromático preto/cinza combinando com o ícone
// com Dynamic colors desligado

private val LightFixed = lightColorScheme(
    primary = Color(0xFF1A1A1C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC4C4CE),
    onPrimaryContainer = Color(0xFF111113),
    secondary = Color(0xFF525258),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD0D0D8),
    onSecondaryContainer = Color(0xFF141417),
    tertiary = Color(0xFF343438),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF28282C),
    onTertiaryContainer = Color(0xFFF5F5F7),
    background = Color(0xFFF9F9FB),
    surface = Color(0xFFF9F9FB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F4F6),
    surfaceContainer = Color(0xFFEEEEF1),
    surfaceContainerHigh = Color(0xFFE8E8EC),
    surfaceContainerHighest = Color(0xFFE0E0E5),
    onSurface = Color(0xFF18181B),
    onSurfaceVariant = Color(0xFF52525B),
    outline = Color(0xFF787880),
    outlineVariant = Color(0xFFC8C8CE),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
)

private val DarkFixed = darkColorScheme(
    primary = Color(0xFFF2F2F5),
    onPrimary = Color(0xFF141416),
    primaryContainer = Color(0xFF42424A),
    onPrimaryContainer = Color(0xFFF4F4F6),
    secondary = Color(0xFFC8C8CE),
    onSecondary = Color(0xFF1C1C1F),
    secondaryContainer = Color(0xFF3A3A42),
    onSecondaryContainer = Color(0xFFEAEAEF),
    tertiary = Color(0xFFE4E4E8),
    onTertiary = Color(0xFF1A1A1D),
    tertiaryContainer = Color(0xFF52525A),
    onTertiaryContainer = Color(0xFFFFFFFF),
    background = Color(0xFF121214),
    surface = Color(0xFF121214),
    surfaceContainerLowest = Color(0xFF0C0C0E),
    surfaceContainerLow = Color(0xFF1B1B1E),
    surfaceContainer = Color(0xFF1F1F23),
    surfaceContainerHigh = Color(0xFF28282D),
    surfaceContainerHighest = Color(0xFF333339),
    onSurface = Color(0xFFE6E6EA),
    onSurfaceVariant = Color(0xFFB4B4BC),
    outline = Color(0xFF8C8C94),
    outlineVariant = Color(0xFF44444B),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF5C1716),
)

// ---------------------------------------------------------------- grupos segmentados

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun groupItemShapes(index: Int, count: Int, big: Dp = 24.dp, small: Dp = 6.dp): ListItemShapes {
    val top = if (index == 0) big else small
    val bottom = if (index == count - 1) big else small
    val rest = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    val m3 = ListItemDefaults.segmentedShapes(index, count)
    return ListItemShapes(
        shape = rest,
        selectedShape = rest,
        pressedShape = m3.pressedShape,
        focusedShape = m3.focusedShape,
        hoveredShape = m3.hoveredShape,
        draggedShape = m3.draggedShape,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun groupItemColors(container: Color): ListItemColors =
    ListItemDefaults.segmentedColors(containerColor = container, disabledContainerColor = container, selectedContainerColor = container)

// ---------------------------------------------------------------- fontes (Roboto Flex)

class AppFonts(
    val display: FontFamily,
    val displayItalic: FontFamily,
    val numbers: FontFamily,
) {
    companion object {
        private const val FILE = "fonts/RobotoFlex.ttf"
        @Volatile private var cached: AppFonts? = null

        @OptIn(ExperimentalTextApi::class)
        private fun flex(assets: AssetManager, weight: Int, width: Float, slant: Float = 0f): FontFamily {
            val settings = if (slant != 0f) {
                FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width), FontVariation.slant(slant))
            } else {
                FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width))
            }
            return FontFamily(Font(FILE, assets, FontWeight(weight), variationSettings = settings))
        }

        fun load(assets: AssetManager): AppFonts =
            cached ?: AppFonts(
                display = flex(assets, 800, 125f),
                displayItalic = flex(assets, 800, 120f, -10f),
                numbers = flex(assets, 750, 100f),
            ).also { cached = it }
    }
}

val LocalAppFonts = staticCompositionLocalOf<AppFonts> { error("AppFonts fora do AppTheme") }

// ---------------------------------------------------------------- helpers compartilhados

fun Context.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

fun Context.appVersionName(): String =
    try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

fun NumberFormat.plural(n: Int, one: String, many: String): String =
    format(n) + " " + if (n == 1) one else many

@Composable
fun <T> rememberLastWhile(visible: Boolean, value: T, clear: Boolean = false): T {
    var last by remember { mutableStateOf(value) }
    SideEffect { if (clear) last = value else if (visible && value != null) last = value }
    return if (visible || clear) value else last
}
