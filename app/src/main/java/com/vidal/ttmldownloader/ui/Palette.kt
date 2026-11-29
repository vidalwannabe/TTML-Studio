package com.vidal.ttmldownloader.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Build

/**
 * Cores do app. No Android 12 ou mais novo, usa as cores do papel de parede (Material You);
 * nos mais antigos, uma paleta própria em roxo. Tem versão clara e escura.
 */
class Palette(ctx: Context) {
    val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val dynamic = Build.VERSION.SDK_INT >= 31

    private fun pick(light: Int, dark: Int) = if (this.dark) dark else light
    private val sys = { id: Int -> ctx.getColor(id) }

    /** Tweak "Pure black": no modo escuro, fundo preto puro (telas AMOLED). */
    private val black = dark && ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean("black", false)

    // Fundo do tema claro um tom mais escuro que os cartões (brancos), para os blocos se destacarem
    val bg = if (black) 0xFF000000.toInt()
        else if (dynamic) sys(pick(android.R.color.system_neutral2_100, android.R.color.system_neutral1_900)) else pick(0xFFE6E4EF.toInt(), 0xFF121218.toInt())
    // Com o preto puro, os cartões ficam um pouco mais claros que o fundo para continuarem visíveis
    val surface = if (black) (if (dynamic) sys(android.R.color.system_neutral1_900) else 0xFF17161D.toInt())
        else if (dynamic) pick(0xFFFFFFFF.toInt(), sys(android.R.color.system_neutral1_800)) else pick(0xFFFFFFFF.toInt(), 0xFF1D1C25.toInt())
    val surfaceVariant = if (dynamic) sys(pick(android.R.color.system_neutral2_50, android.R.color.system_neutral2_700)) else pick(0xFFEEECF6.toInt(), 0xFF2B2A35.toInt())
    val onSurface = if (dynamic) sys(pick(android.R.color.system_neutral1_900, android.R.color.system_neutral1_50)) else pick(0xFF1B1A22.toInt(), 0xFFE6E4EF.toInt())
    val onSurfaceVariant = if (dynamic) sys(pick(android.R.color.system_neutral2_600, android.R.color.system_neutral2_200)) else pick(0xFF5F5D6C.toInt(), 0xFFAAA8B8.toInt())
    val outline = if (dynamic) sys(pick(android.R.color.system_neutral2_200, android.R.color.system_neutral2_600)) else pick(0xFFDAD8E4.toInt(), 0xFF3B3A47.toInt())
    val primary = if (dynamic) sys(pick(android.R.color.system_accent1_600, android.R.color.system_accent1_200)) else pick(0xFF5B47DB.toInt(), 0xFFC5BCFF.toInt())
    val onPrimary = if (dynamic) sys(pick(android.R.color.system_accent1_0, android.R.color.system_accent1_800)) else pick(0xFFFFFFFF.toInt(), 0xFF2A1E84.toInt())
    val primaryContainer = if (dynamic) sys(pick(android.R.color.system_accent1_100, android.R.color.system_accent1_700)) else pick(0xFFE5DFFF.toInt(), 0xFF3E31A6.toInt())
    /** Fundo do chip escolhido: um tom acima do primaryContainer, para destacar dos chips brancos. */
    val chipSelected = if (dynamic) sys(pick(android.R.color.system_accent1_200, android.R.color.system_accent1_600)) else pick(0xFFCFC6FF.toInt(), 0xFF4F42BD.toInt())
    val onPrimaryContainer = if (dynamic) sys(pick(android.R.color.system_accent1_900, android.R.color.system_accent1_100)) else pick(0xFF1C1263.toInt(), 0xFFE5DFFF.toInt())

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
}
