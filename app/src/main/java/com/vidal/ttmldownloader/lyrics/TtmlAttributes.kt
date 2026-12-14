package com.vidal.ttmldownloader.lyrics

internal fun attrVal(m: MatchResult?): String? =
    m?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }?.takeIf { it.isNotEmpty() }

internal val TTML_BEGIN = Regex("""\s+begin\s*=\s*(?:"([^"]+)"|'([^']+)')""")
internal val TTML_END = Regex("""\s+end\s*=\s*(?:"([^"]+)"|'([^']+)')""")
