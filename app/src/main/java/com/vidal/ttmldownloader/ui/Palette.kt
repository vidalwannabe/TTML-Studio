package com.vidal.ttmldownloader.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Build

/**
 * Cores do app, nos papéis do Material 3 (Expressive).
 *
 * Com "Dynamic colors" ligado (Settings › Appearance; desligado numa instalação nova) e a paleta de cores do sistema ligada
 * (no Samsung: Papel de parede e estilo › Paleta de cores), elas vêm do papel de parede:
 * - Android 14 ou mais novo: os papéis prontos do sistema (system_primary_light e afins);
 * - Android 12 e 13: os tons equivalentes das paletas do sistema (system_accent1_600 e afins).
 * Com "Dynamic colors" desligado, ou no Android 11 e mais antigos: o esquema fixo gerado da cor do
 * ícone do app (violeta #4F3BD6, com o magenta #B24ACB do degradê como terceiro tom).
 * Tem versão clara, escura e com o fundo preto puro (Pure black).
 */
class Palette(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    /** Modo escuro: o escolhido em Settings › Appearance (Light, Dark) ou o do sistema (Follow system). */
    val dark = when (prefs.getString(THEME, "system")) {
        "light" -> false
        "dark" -> true
        else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    private val dynamic = Build.VERSION.SDK_INT >= 31 && prefs.getBoolean("dynamic", false)
    private val roles = dynamic && Build.VERSION.SDK_INT >= 34

    private fun pick(light: Int, dark: Int) = if (this.dark) dark else light
    private val sys = { id: Int -> ctx.getColor(id) }

    /**
     * Uma cor em cada caso: o papel do sistema (Android 14+, claro e escuro), o tom equivalente
     * (Android 12 e 13) e a cor fixa do ícone (cores dinâmicas desligadas ou Android antigo).
     */
    private fun role(light34: Int, dark34: Int, light31: Int, dark31: Int, lightFixed: Long, darkFixed: Long): Int = when {
        roles -> sys(pick(light34, dark34))
        dynamic -> sys(pick(light31, dark31))
        else -> pick(lightFixed.toInt(), darkFixed.toInt())
    }

    /** Tweak "Pure black": no modo escuro, fundo preto puro (telas AMOLED). */
    private val black = dark && prefs.getBoolean("black", false)

    // ---------------------------------------------------------------- fundos

    /** Fundo das telas (surface container no claro; surface no escuro), por trás dos cartões. */
    val bg = if (black) 0xFF000000.toInt() else role(
        android.R.color.system_surface_container_light, android.R.color.system_surface_dark,
        android.R.color.system_neutral2_50, android.R.color.system_neutral1_900,
        0xFFF3EEF8, 0xFF131218)

    /** Cartões (surface container lowest no claro, high no escuro): destacam do fundo. */
    val surface = role(
        android.R.color.system_surface_container_lowest_light,
        if (black) android.R.color.system_surface_container_dark else android.R.color.system_surface_container_high_dark,
        android.R.color.system_neutral1_10, if (black) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_800,
        0xFFFFFFFF, if (black) 0xFF201F25 else 0xFF2A2830)

    /** Preenchimentos discretos dentro dos cartões (campo de busca, etiquetas neutras). */
    val surfaceVariant = role(
        android.R.color.system_surface_container_high_light, android.R.color.system_surface_container_highest_dark,
        android.R.color.system_neutral2_100, android.R.color.system_neutral2_700,
        0xFFECE7F2, 0xFF35333B)

    /** Cartão flutuante (surface container low): um tom entre o fundo e os cartões. */
    val surfaceLow = role(
        android.R.color.system_surface_container_low_light,
        if (black) android.R.color.system_surface_container_low_dark else android.R.color.system_surface_container_dark,
        android.R.color.system_neutral1_50, android.R.color.system_neutral1_800,
        0xFFF8F3FD, if (black) 0xFF1C1B21 else 0xFF201F25)

    // ---------------------------------------------------------------- textos e contornos

    val onSurface = role(
        android.R.color.system_on_surface_light, android.R.color.system_on_surface_dark,
        android.R.color.system_neutral1_900, android.R.color.system_neutral1_50,
        0xFF1C1B20, 0xFFE5E1E9)
    val onSurfaceVariant = role(
        android.R.color.system_on_surface_variant_light, android.R.color.system_on_surface_variant_dark,
        android.R.color.system_neutral2_700, android.R.color.system_neutral2_200,
        0xFF48454F, 0xFFC9C4D0)
    /** Contorno discreto (divisões, bordas finas). */
    val outline = role(
        android.R.color.system_outline_variant_light, android.R.color.system_outline_variant_dark,
        android.R.color.system_neutral2_200, android.R.color.system_neutral2_700,
        0xFFC9C4D0, 0xFF48454F)
    /** Contorno forte (chips não escolhidos, chave desligada). */
    val outlineStrong = role(
        android.R.color.system_outline_light, android.R.color.system_outline_dark,
        android.R.color.system_neutral2_500, android.R.color.system_neutral2_400,
        0xFF79757F, 0xFF938F99)

    // ---------------------------------------------------------------- destaque

    val primary = role(
        android.R.color.system_primary_light, android.R.color.system_primary_dark,
        android.R.color.system_accent1_600, android.R.color.system_accent1_200,
        0xFF5B48C9, 0xFFC6BFFF)
    val onPrimary = role(
        android.R.color.system_on_primary_light, android.R.color.system_on_primary_dark,
        android.R.color.system_accent1_0, android.R.color.system_accent1_800,
        0xFFFFFFFF, 0xFF26008F)
    val primaryContainer = role(
        android.R.color.system_primary_container_light, android.R.color.system_primary_container_dark,
        android.R.color.system_accent1_100, android.R.color.system_accent1_700,
        0xFFE4DFFF, 0xFF3F2BAE)
    val onPrimaryContainer = role(
        android.R.color.system_on_primary_container_light, android.R.color.system_on_primary_container_dark,
        android.R.color.system_accent1_900, android.R.color.system_accent1_100,
        0xFF170065, 0xFFE4DFFF)
    /** Botões tonais (Rescan, ordem, Add folders) e o chip escolhido. */
    val secondaryContainer = role(
        android.R.color.system_secondary_container_light, android.R.color.system_secondary_container_dark,
        android.R.color.system_accent2_100, android.R.color.system_accent2_700,
        0xFFE4DFF9, 0xFF47445A)
    val onSecondaryContainer = role(
        android.R.color.system_on_secondary_container_light, android.R.color.system_on_secondary_container_dark,
        android.R.color.system_accent2_900, android.R.color.system_accent2_100,
        0xFF1C192C, 0xFFE4DFF9)
    /** Terceiro tom (do papel de parede, ou o magenta do ícone): botão Settings da tela inicial. */
    val tertiaryContainer = role(
        android.R.color.system_tertiary_container_light, android.R.color.system_tertiary_container_dark,
        android.R.color.system_accent3_100, android.R.color.system_accent3_700,
        0xFFFFD6FA, 0xFF6F2A7E)
    val onTertiaryContainer = role(
        android.R.color.system_on_tertiary_container_light, android.R.color.system_on_tertiary_container_dark,
        android.R.color.system_accent3_900, android.R.color.system_accent3_100,
        0xFF36003F, 0xFFFFD6FA)
    /** Fundo do chip escolhido (o secondary container do M3). */
    val chipSelected get() = secondaryContainer

    // Cores dos status: fixas, para "deu certo", "aviso" e "erro" sempre quererem dizer a mesma coisa.
    val success = pick(0xFF1B7F4E.toInt(), 0xFF7BD9A6.toInt())
    val successContainer = pick(0xFFD9F3E4.toInt(), 0xFF133B2A.toInt())
    val info = pick(0xFF0A6F8C.toInt(), 0xFF84D4EA.toInt())
    val infoContainer = pick(0xFFD5EFF7.toInt(), 0xFF0F3542.toInt())
    val warning = pick(0xFF9A5B00.toInt(), 0xFFF4C077.toInt())
    val warningContainer = pick(0xFFFBEBD3.toInt(), 0xFF3F2C0C.toInt())
    val error = pick(0xFFBA1A1A.toInt(), 0xFFFFB4AB.toInt())
    val errorContainer = pick(0xFFFFDAD6.toInt(), 0xFF5C1716.toInt())
    /** Instrumental (rosa). */
    val pink = pick(0xFFA3376E.toInt(), 0xFFFFB0D3.toInt())
    val pinkContainer = pick(0xFFFFD9E8.toInt(), 0xFF5A1D3D.toInt())

    companion object {
        /** Preferência do tema: "system" (padrão), "light" ou "dark". */
        const val THEME = "theme"
    }
}
