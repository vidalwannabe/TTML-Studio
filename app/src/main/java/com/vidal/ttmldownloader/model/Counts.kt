package com.vidal.ttmldownloader.model

/** Contagem do que aconteceu na rodada, para o resumo no fim. */
class Counts {
    var ttml = 0; var lrcSynced = 0; var lrcPlain = 0; var none = 0; var hasLrc = 0
    var errors = 0; var keptLrc = 0; var uncensored = 0
    /** Instrumentais no LRCLIB (inclusive as que só tinham uma letra falsa). */
    var instrumental = 0
    /** Fix censored words: letras corrigidas e as que ficaram como estavam ("couldn't fix"). */
    var fixed = 0; var notFixed = 0
}
