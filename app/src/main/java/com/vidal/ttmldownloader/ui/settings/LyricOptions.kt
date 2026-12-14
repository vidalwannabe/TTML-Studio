package com.vidal.ttmldownloader.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vidal.ttmldownloader.lyrics.*
import java.util.Locale

internal fun languageLabel(tag: String) =
    Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)

@Composable
internal fun LanguagePicker(current: String, dismiss: () -> Unit, pick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val languages = remember {
        val tags = Locale.getAvailableLocales().filter { it.language.length == 2 && it.variant.isEmpty() }
            .map { it.stripExtensions().toLanguageTag() } + listOf("pt-BR", "pt-PT", "en-US", "zh-Hans", "zh-Hant", current)
        tags.distinct().sortedBy(::languageLabel)
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Translation language") }, text = {
        Column {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search languages") })
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(languages.filter {
                    it.contains(query.trim(), true) || languageLabel(it).contains(query.trim(), true) ||
                        Locale.forLanguageTag(it).displayName.contains(query.trim(), true)
                }) { tag ->
                    Text((if (tag == current) "✓ " else "") + languageLabel(tag),
                        Modifier.fillMaxWidth().clickable { pick(tag) }.padding(vertical = 14.dp))
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

internal fun ExtraFormat.label(translation: Boolean) = when (this) {
    ExtraFormat.ORIGINAL -> "Original"
    ExtraFormat.INLINE -> if (translation) "Inline (AMLL) (Symfonium)" else "Inline (AMLL)"
    ExtraFormat.APPLE -> "Apple Music"
}
