@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.vidal.ttmldownloader.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.vidal.ttmldownloader.R
import com.vidal.ttmldownloader.download.Job
import com.vidal.ttmldownloader.model.MusicFolder
import com.vidal.ttmldownloader.preferences.*
import com.vidal.ttmldownloader.scan.TagIndex
import com.vidal.ttmldownloader.ui.theme.LocalAppSurfaces
import com.vidal.ttmldownloader.ui.theme.groupItemColors
import com.vidal.ttmldownloader.ui.theme.groupItemShapes
import com.vidal.ttmldownloader.ui.theme.plural

@Composable
internal fun SettingsActivity.LibraryPage() {
    Header("Music folders")
    FoldersCard()
}


/**
 * Cartão das pastas: uma linha por pasta (com o número de músicas, contado na última procura
 * da tela inicial, e um botão para tirar), o botão Add folders e "Group using tags". Com mais
 * de 2 pastas, mostra um resumo que abre e fecha.
 */
@Composable
private fun SettingsActivity.FoldersCard() {
    val counts = Job.folderCounts
    val surfaces = LocalAppSurfaces.current
    val motion = MaterialTheme.motionScheme
    val insetColors = groupItemColors(surfaces.inset)
    Group {
        item { shapes ->
            Card(
                shape = shapes.shape,
                colors = CardDefaults.cardColors(containerColor = surfaces.card),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 18.dp)) {
                    if (folders.isEmpty()) {
                        Text(
                            "Choose where your music is. The app looks for .flac, .mp3, .m4a, .opus and .ogg files there and in every folder inside.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 14.dp),
                        )
                    }
                    val collapsible = folders.size > 2
                    if (collapsible) {
                        val total = folders.sumOf { counts[it.docId] ?: 0 }
                        val angle by animateFloatAsState(if (foldersExpanded) 270f else 90f, motion.defaultSpatialSpec(), label = "chevron")
                        SegmentedListItem(
                            onClick = { foldersExpanded = !foldersExpanded },
                            shapes = groupItemShapes(0, 1, 18.dp, 18.dp),
                            colors = insetColors,
                            contentPadding = PaddingValues(start = 14.dp, top = 12.dp, end = 10.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (foldersExpanded) "Hide" else "Show", style = titleStyle.copy(fontSize = 14.sp), color = MaterialTheme.colorScheme.primary)
                                    Icon(
                                        painterResource(R.drawable.ic_chevron_right), contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp).rotate(angle),
                                    )
                                }
                            },
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .semantics { contentDescription = "Music folders, " + if (foldersExpanded) "expanded" else "collapsed" },
                        ) {
                            Text(
                                nf.plural(folders.size, "folder", "folders") + if (total > 0) "  ·  " + nf.plural(total, "song", "songs") else "",
                                style = titleStyle.copy(fontSize = 14.5.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    // As pastas formam um grupo (cantos de 18 dp nas pontas, 4 dp entre as linhas)
                    AnimatedVisibility(
                        visible = !collapsible || foldersExpanded,
                        enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), expandFrom = Alignment.Top) + fadeIn(tween(160)),
                        exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            folders.forEachIndexed { i, f ->
                                key(f.docId) { FolderRow(f, counts[f.docId], groupItemShapes(i, folders.size, 18.dp, 4.dp), insetColors) }
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = { pickFolders() },
                        shapes = pillShapes,
                        contentPadding = PaddingValues(horizontal = 22.dp),
                        modifier = Modifier.padding(top = 10.dp).heightIn(min = 48.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Add folders", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
                    }
                }
            }
        }
        // Agrupar pelas tags de artista e álbum (MediaStore); pede a permissão de músicas ao ligar.
        // Cartão próprio no mesmo grupo das pastas (como lrc.red e LRCLIB em Sources)
        item { shapes ->
            SwitchRow(
                "Organize with MediaStore",
                byTags,
                shapes,
                AnnotatedString("Group the list by artist and album tags. Off: one group per folder."),
            ) { on ->
                if (on && !TagIndex.granted(this@FoldersCard)) tagsPermission.launch(TagIndex.permission())
                else { byTags = on; commit() }
            }
        }
    }
}

@Composable
private fun SettingsActivity.FolderRow(f: MusicFolder, songs: Int?, shapes: ListItemShapes, colors: ListItemColors) {
    SegmentedListItem(
        shapes = shapes,
        colors = colors,
        contentPadding = PaddingValues(start = 14.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) },
        supportingContent = {
            Text(
                f.path + if (songs == null) "" else "  ·  " + nf.plural(songs, "song", "songs"),
                style = subtitleStyle.copy(fontSize = 12.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
            )
        },
        trailingContent = {
            IconButton(onClick = { removeFolder(f) }, shapes = IconButtonDefaults.shapes()) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove folder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    ) {
        Text(f.name, style = titleStyle.copy(fontSize = 15.sp), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
