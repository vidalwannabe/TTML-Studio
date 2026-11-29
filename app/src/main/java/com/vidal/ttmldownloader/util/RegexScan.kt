package com.vidal.ttmldownloader.util

/*
 * Busca de todas as ocorrências de uma expressão regular com um leitor (Matcher) só.
 *
 * O `findAll` e o `replace { }` do Kotlin criam um Matcher novo para cada ocorrência. No Android,
 * cada Matcher copia o texto inteiro para a memória nativa (ICU), que só é liberada quando o
 * coletor de lixo passa. Uma letra TTML tem milhares de tempos: lendo 10 letras ao mesmo tempo,
 * isso juntava gigabytes de cópias e o Android encerrava o app por falta de memória nativa
 * ("Scudo ERROR: internal map failure", visto no celular na 2.80). Aqui o texto é copiado uma vez.
 */

/** Cada ocorrência de [this] em [input], na ordem (com um Matcher só). */
fun Regex.scan(input: CharSequence): Sequence<MatchResult> = sequence {
    val m = toPattern().matcher(input)
    while (m.find()) yield(OneMatch(m.toMatchResult()))
}

/** Como `replace(input) { }` do Kotlin, mas com um Matcher só. */
fun Regex.replaceEach(input: CharSequence, transform: (MatchResult) -> CharSequence): String {
    val m = toPattern().matcher(input)
    if (!m.find()) return input.toString()
    val sb = StringBuilder(input.length + 16)
    var last = 0
    do {
        sb.append(input, last, m.start())
        sb.append(transform(OneMatch(m.toMatchResult())))
        last = m.end()
    } while (m.find())
    sb.append(input, last, input.length)
    return sb.toString()
}

/** Uma ocorrência já encontrada (cópia dos índices, sem segurar o Matcher). */
private class OneMatch(private val m: java.util.regex.MatchResult) : MatchResult {
    override val range: IntRange get() = m.start() until m.end()
    override val value: String get() = m.group()
    override val groupValues: List<String> by lazy { (0..m.groupCount()).map { m.group(it) ?: "" } }
    override val groups: MatchGroupCollection = object : MatchGroupCollection, AbstractCollection<MatchGroup?>() {
        override val size get() = m.groupCount() + 1
        override fun iterator(): Iterator<MatchGroup?> = (0 until size).map { get(it) }.iterator()
        override fun get(index: Int): MatchGroup? = m.group(index)?.let { MatchGroup(it, m.start(index) until m.end(index)) }
    }
    override fun next(): MatchResult? = null
}
