package com.vidal.ttmldownloader.ui.theme

import android.content.Context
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.vidal.ttmldownloader.ui.Palette

/**
 * Tema das telas em Compose (port para o Material 3 Expressive). Componentes, formas, movimento e
 * tipografia são os do M3 Expressive como vêm. As cores saem das mesmas preferências que o
 * [Palette] das telas em Views usa (Settings › Appearance), para as duas partes combinarem
 * durante a transição:
 * - Dynamic colors ligado (Android 12+): as cores do papel de parede;
 * - desligado: o esquema fixo da cor do ícone, com os mesmos valores do [Palette];
 * - Pure black: no modo escuro, fundo preto puro (telas AMOLED).
 */
data class Appearance(val theme: String, val dynamic: Boolean, val black: Boolean) {
    companion object {
        fun load(ctx: Context): Appearance {
            val p = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
            return Appearance(p.getString(Palette.THEME, "system") ?: "system", p.getBoolean("dynamic", false), p.getBoolean("black", false))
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val dark = appearance.isDark()
    val ctx = LocalContext.current
    var scheme = when {
        appearance.dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkFixed
        else -> LightFixed
    }
    if (dark && appearance.black) scheme = scheme.pureBlack()
    // Barras do sistema transparentes, com os ícones claros ou escuros conforme o tema do app (que
    // pode ser diferente do tema do sistema)
    val activity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(activity, dark) {
        val style = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark }
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    val surfaces = when {
        !dark -> AppSurfaces(scheme.surfaceContainer, scheme.surfaceContainerLowest, scheme.surfaceContainerHigh)
        appearance.black -> AppSurfaces(Color.Black, scheme.surfaceContainer, scheme.surfaceContainerHighest)
        else -> AppSurfaces(scheme.surface, scheme.surfaceContainerHigh, scheme.surfaceContainerHighest)
    }
    MaterialExpressiveTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalAppSurfaces provides surfaces, content = content)
    }
}

/**
 * Fundos das telas do app, os mesmos papéis que o [Palette] usa nas telas em Views: [screen] (por
 * trás dos cartões), [card] (cartões e linhas dos grupos, destacados do fundo) e [inset]
 * (preenchimentos dentro dos cartões, como as linhas das pastas).
 */
data class AppSurfaces(val screen: Color, val card: Color, val inset: Color)

val LocalAppSurfaces = staticCompositionLocalOf { AppSurfaces(Color.Unspecified, Color.Unspecified, Color.Unspecified) }

/** Pure black: o fundo e as superfícies mais baixas viram preto; os cartões continuam destacados. */
private fun ColorScheme.pureBlack() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
)

// Esquema fixo gerado da cor do ícone (violeta #4F3BD6, magenta #B24ACB como terceiro tom): os
// mesmos valores do Palette com Dynamic colors desligado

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
