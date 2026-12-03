package com.vidal.ttmldownloader.ui.theme

import android.content.res.AssetManager
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/**
 * Roboto Flex embutida (assets/fonts/RobotoFlex.ttf), nos mesmos papéis e eixos da 4.0: títulos
 * grandes largos e bem grossos, números em destaque grossos. O resto do texto fica na fonte do
 * sistema, como na 4.0.
 */
class AppFonts(
    /** Títulos grandes ("Songs", "Settings", título da música): 'wght' 800, 'wdth' 125. */
    val display: FontFamily,
    /** Título principal da home ("Libretto Studio"): 'wght' 800, 'wdth' 120, 'slnt' -10. */
    val displayItalic: FontFamily,
    /** Números em destaque (porcentagem do download, contagens, ajuste de tempo): 'wght' 750, 'wdth' 100. */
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
