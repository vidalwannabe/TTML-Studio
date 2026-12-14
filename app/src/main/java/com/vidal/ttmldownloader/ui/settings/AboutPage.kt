@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.vidal.ttmldownloader.BuildConfig
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.preferences.*
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.appVersionName

@Composable
internal fun SettingsActivity.AboutPage() {
    if (BuildConfig.UPDATES) {
        val linkColor = MaterialTheme.colorScheme.primary
        val releasesLink = remember(linkColor) {
            buildAnnotatedString {
                withLink(
                    LinkAnnotation.Url(
                        "https://github.com/vidalwannabe/TTML-Studio/releases",
                        TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.Bold)),
                    ),
                ) { append("GitHub release page") }
            }
        }
        Header("Updates")
        Group {
            item { SwitchRow("Auto update", autoUpdate, it, releasesLink) { v -> autoUpdate = v; commit() } }
        }
        Header("About")
    } else {
        Spacer(Modifier.height(8.dp))
    }
    AboutCard()
    Header("Credits")
    val handler = LocalUriHandler.current
    Group {
        for ((name, url) in listOf(
            "lrc.red" to "https://lrc.red",
            "Apple Music (Zarz)" to "https://api.zarz.moe/apple-music/docs",
            "LRCLIB" to "https://lrclib.net",
        )) item { shapes ->
            SegmentedListItem(
                onClick = { runCatching { handler.openUri(url) } },
                shapes = shapes, colors = rowColors,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                trailingContent = { Icon(painterResource(R.drawable.ic_open_in_new), "Open website",
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) },
            ) { Text(name, style = titleStyle) }
        }
    }
}


// ---------------------------------------------------------------- About e avisos

@Composable
private fun SettingsActivity.AboutCard() {
    val version = remember { appVersionName() }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = LocalAppSurfaces.current.card),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Row(Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 18.dp), verticalAlignment = Alignment.Top) {
            Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.padding(top = 4.dp).size(40.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text("${getString(R.string.app_name)} $version", style = titleStyle, color = MaterialTheme.colorScheme.onSurface)
                Text(credits(MaterialTheme.colorScheme.primary), style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun SettingsActivity.credits(color: Color): AnnotatedString = buildAnnotatedString {
    val style = TextLinkStyles(SpanStyle(color = color, fontWeight = FontWeight.Bold))
    fun link(label: String, url: String) = withLink(LinkAnnotation.Url(url, style)) { append(label) }
    append("Designed by ")
    link("vidalwannabe", "https://github.com/vidalwannabe")
    append("\nMade with Opus 5.5 and Neon 4")
}
