package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.util.scan

/** Palavras censuradas com asteriscos ("n****", "****", "mother*****"). "M*A*S*H" não conta. */
object Censor {
    val TOKEN = Regex("""[A-Za-z']*\*{2,}[A-Za-z']*""")
    fun count(text: String) = TOKEN.scan(text).count()
}
