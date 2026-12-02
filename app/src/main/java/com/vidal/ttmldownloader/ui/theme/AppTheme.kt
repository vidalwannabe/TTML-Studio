package com.vidal.ttmldownloader.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext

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
    var scheme = when {
        appearance.dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkFixed
        else -> LightFixed
    }
    if (dark && appearance.black) scheme = scheme.pureBlack()
    val surfaces = when {
        !dark -> AppSurfaces(
            screen = scheme.surfaceContainerHigh,
            card = scheme.surfaceContainerLowest,
            inset = scheme.surfaceContainerHighest,
            dock = scheme.surfaceContainerLow,
            cardChild = scheme.surfaceContainerLow,
        )
        appearance.black -> AppSurfaces(
            screen = Color.Black,
            card = scheme.surfaceContainerHigh,
            inset = scheme.surfaceContainerHighest,
            dock = scheme.surfaceContainer,
            cardChild = scheme.surfaceContainerLow,
        )
        else -> AppSurfaces(
            screen = scheme.surface,
            card = scheme.surfaceContainerHigh,
            inset = scheme.surfaceContainerHighest,
            dock = scheme.surfaceContainer,
            cardChild = scheme.surfaceContainer,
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
data class AppSurfaces(val screen: Color, val card: Color, val inset: Color, val dock: Color = card, val cardChild: Color = card)

val LocalAppSurfaces = staticCompositionLocalOf { AppSurfaces(Color.Unspecified, Color.Unspecified, Color.Unspecified) }

/** Tons fixos de status (sincronia, aviso, instrumental). */
data class AppTones(
    val success: Color,
    val successContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val pink: Color,
    val pinkContainer: Color,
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
)

val LocalAppTones = staticCompositionLocalOf { LightTones }

/** Pure black: o fundo e as superfícies mais baixas viram preto; os cartões continuam destacados. */
private fun ColorScheme.pureBlack() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
)

// Esquema fixo gerado da cor do ícone (violeta #4F3BD6, magenta #B24ACB como terceiro tom)
// com Dynamic colors desligado

private val LightFixed = lightColorScheme(
    primary = Color(0xFF5B48C9),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE4DFFF),
    onPrimaryContainer = Color(0xFF170065),
    secondaryContainer = Color(0xFFE4DFF9),
    onSecondaryContainer = Color(0xFF1C192C),
    tertiaryContainer = Color(0xFFFFD6FA),
    onTertiaryContainer = Color(0xFF36003F),
    background = Color(0xFFFCF8FF),
    surface = Color(0xFFFCF8FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F3FD),
    surfaceContainer = Color(0xFFF3EEF8),
    surfaceContainerHigh = Color(0xFFECE7F2),
    surfaceContainerHighest = Color(0xFFE6E1EC),
    onSurface = Color(0xFF1C1B20),
    onSurfaceVariant = Color(0xFF48454F),
    outline = Color(0xFF79757F),
    outlineVariant = Color(0xFFC9C4D0),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
)

private val DarkFixed = darkColorScheme(
    primary = Color(0xFFC6BFFF),
    onPrimary = Color(0xFF26008F),
    primaryContainer = Color(0xFF3F2BAE),
    onPrimaryContainer = Color(0xFFE4DFFF),
    secondaryContainer = Color(0xFF47445A),
    onSecondaryContainer = Color(0xFFE4DFF9),
    tertiaryContainer = Color(0xFF6F2A7E),
    onTertiaryContainer = Color(0xFFFFD6FA),
    background = Color(0xFF131218),
    surface = Color(0xFF131218),
    surfaceContainerLowest = Color(0xFF0E0D13),
    surfaceContainerLow = Color(0xFF1C1B21),
    surfaceContainer = Color(0xFF201F25),
    surfaceContainerHigh = Color(0xFF2A2830),
    surfaceContainerHighest = Color(0xFF35333B),
    onSurface = Color(0xFFE5E1E9),
    onSurfaceVariant = Color(0xFFC9C4D0),
    outline = Color(0xFF938F99),
    outlineVariant = Color(0xFF48454F),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF5C1716),
)
