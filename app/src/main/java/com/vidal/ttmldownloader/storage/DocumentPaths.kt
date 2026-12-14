package com.vidal.ttmldownloader.storage

/** [child] fica dentro de [parent] (ids como "primary:Music/Albums/50 Cent"). */
internal fun inside(child: String, parent: String): Boolean {
    if (child == parent) return false
    val prefix = if (parent.endsWith(":") || parent.endsWith("/")) parent else "$parent/"
    return child.startsWith(prefix)
}
