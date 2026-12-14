@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.vidal.ttmldownloader.lyrics.ExtraFormat
import com.vidal.ttmldownloader.preferences.*

@Composable
internal fun SettingsActivity.DownloadsPage() {
    fun save(value: DownloadPreferences) { downloads = value; commit() }
    val options = downloads.extras
    Header("Sources")
    Group {
        item { SwitchRow("lrc.red", downloads.lrcred, it) { v -> save(downloads.copy(lrcred = v)) } }
        item { SwitchRow("Apple Music (Zarz)", downloads.zarz, it) { v -> save(downloads.copy(zarz = v)) } }
        item { SwitchRow("LRCLIB", downloads.lrclib, it) { v -> save(downloads.copy(lrclib = v)) } }
    }

    Header("Format")
    Group {
        val syncValues = listOf("word", "line", "plain")
        item {
            ChoiceRow("Sync preference", null, listOf("Word sync", "Line sync", "Plain lyrics"), syncValues.indexOf(downloads.sync).coerceAtLeast(0), it) { i ->
                save(downloads.copy(sync = syncValues[i]))
            }
        }
        val typeValues = listOf("both", "ttml", "lrc")
        item {
            ChoiceRow("Lyrics type", "In both, TTML is preferred.", listOf("Both", "TTML", "LRC"), typeValues.indexOf(downloads.type).coerceAtLeast(0), it) { i ->
                save(downloads.copy(type = typeValues[i]))
            }
        }
        item {
            SwitchRow(
                "TTML lyrics in Apple Music format",
                downloads.apple,
                it,
                buildAnnotatedString {
                    append("Some music players don't support standard TTML, like ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Symfonium") }
                    append(". Turn this on if your synced lyrics show up at the wrong time.")
                },
            ) { v -> save(downloads.copy(apple = v)) }
        }
    }

    val tr = options.translation
    val ro = options.romanization
    var languageOpen by remember { mutableStateOf(false) }
    Header("Translation")
    Group {
        item { SwitchRow("Download translations", tr.enabled, it) { v ->
            save(downloads.copy(extras = options.copy(translation = tr.copy(enabled = v))))
        } }
        if (tr.enabled) {
            item {
                val label = if (tr.language == DEFAULT_TRANSLATION_LANGUAGE) "English" else languageLabel(tr.language)
                ExtraRow("Language", label, it) { languageOpen = true }
            }
            item {
                ChoiceRow("Tag format", null, ExtraFormat.entries.map { it.label(true) }, tr.format.ordinal, it, labelMaxLines = 2) { index ->
                    save(downloads.copy(extras = options.copy(translation = tr.copy(format = ExtraFormat.entries[index]))))
                }
            }
        }
    }
    Header("Romanization")
    Group {
        item { SwitchRow("Download romanization", ro.enabled, it) { v ->
            save(downloads.copy(extras = options.copy(romanization = ro.copy(enabled = v))))
        } }
        if (ro.enabled) item {
            ChoiceRow("Tag format", null, ExtraFormat.entries.map { it.label(false) }, ro.format.ordinal, it) { index ->
                save(downloads.copy(extras = options.copy(romanization = ro.copy(format = ExtraFormat.entries[index]))))
            }
        }
    }
    if (languageOpen) LanguagePicker(tr.language, { languageOpen = false }) {
        save(downloads.copy(extras = options.copy(translation = tr.copy(language = it)))); languageOpen = false
    }

    Header("Downloads")
    Group {
        item { SwitchRow("Replace", downloads.replace, it,
            AnnotatedString("Replace existing lyrics instead of skipping them.")) { v -> save(downloads.copy(replace = v)) } }
        item { SwitchRow("Smart merge", downloads.smart, it,
            AnnotatedString("Download and merge lyrics from all available sources to add or preserve voices, uncensored words, translations, and romanization.")) { v -> save(downloads.copy(smart = v)) } }
        item { SwitchRow("Copy content", downloads.copyContent, it,
            AnnotatedString("Download and copy lyrics to clipboard instead of saving them.")) { v -> save(downloads.copy(copyContent = v)) } }
        item { SwitchRow("Save elsewhere", downloads.saveElsewhere, it,
            AnnotatedString("Ask where to save lyrics before each download.")) { v -> save(downloads.copy(saveElsewhere = v)) } }
    }
}
