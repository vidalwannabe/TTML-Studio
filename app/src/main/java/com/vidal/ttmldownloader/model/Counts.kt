package com.vidal.ttmldownloader.model

/** Contagem do que aconteceu na rodada, para o resumo no fim. */
data class Counts(
    var ttml: Int = 0,
    var lrcSynced: Int = 0,
    var lrcPlain: Int = 0,
    var none: Int = 0,
    var hasLrc: Int = 0,
    var errors: Int = 0,
    var keptLrc: Int = 0,
    var uncensored: Int = 0,
    /** Instrumentais no LRCLIB (inclusive as que só tinham uma letra falsa). */
    var instrumental: Int = 0,
    /** Fix censored words: letras corrigidas e as que ficaram como estavam ("couldn't fix"). */
    var fixed: Int = 0,
    var notFixed: Int = 0,
)
