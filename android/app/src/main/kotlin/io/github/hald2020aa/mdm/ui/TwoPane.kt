package io.github.hald2020aa.mdm.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.core.AppState
import io.github.hald2020aa.mdm.core.Category
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Format
import io.github.hald2020aa.mdm.core.Status

private data class KindTab(
    val icon: ImageVector,
    val label: String,
    val filter: Filter,
    val category: Category? = null,
    val others: Boolean = false,
)

@Composable
private fun CategoryTabs(state: AppState, ui: UiState) {
    val p = LocalPalette.current
    val tabs = listOf(
        KindTab(Icons.Rounded.Home, tr("All", "الكل"), Filter.ALL),
        KindTab(Icons.Rounded.FileDownload, tr("Active", "النشطة"), Filter.ACTIVE),
        KindTab(Icons.Rounded.PauseCircleOutline, tr("Stopped", "المتوقفة"), Filter.STOPPED),
        KindTab(Icons.Rounded.CheckCircleOutline, tr("Done", "المكتملة"), Filter.COMPLETED),
        KindTab(Icons.Rounded.SmartDisplay, tr("Video", "الفيديو"), Filter.ALL, Category.VIDEO),
        KindTab(Icons.Rounded.MusicNote, tr("Music", "الموسيقى"), Filter.ALL, Category.AUDIO),
        KindTab(Icons.Rounded.FolderZip, tr("Zipped", "المضغوطة"), Filter.ALL, Category.ARCHIVE),
        KindTab(Icons.Rounded.GridView, tr("Other", "أخرى"), Filter.ALL, others = true),
    )
    KeepLeftToRight {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).neon().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            tabs.forEachIndexed { i, tab ->
                val chosen = ui.filter == tab.filter && ui.category == tab.category && ui.others == tab.others
                val count = state.downloads.count { d ->
                    tab.filter.accepts(d) && (tab.category == null || d.category == tab.category) && (!tab.others || UiState.isOther(d))
                }
                Box(
                    Modifier.weight(1f).height(66.dp)
                        .then(if (chosen) Modifier.neon(lit = true) else Modifier)
                        .clickable { ui.pick(tab.filter, tab.category, tab.others) },
                ) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        val tint = when {
                            chosen || i == 1 || i == 3 -> p.cyan
                            i == 2 -> p.red
                            else -> p.purple
                        }
                        Icon(tab.icon, null, Modifier.size(24.dp), tint = tint)
                        Spacer(Modifier.height(2.dp))
                        Text(tab.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (i > 0) Box(Modifier.align(Alignment.TopEnd).padding(2.dp)) { CountDot(count) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListItem(d: Download, selected: Boolean, narrow: Boolean, controller: Controller, ui: UiState, actions: Actions) {
    val p = LocalPalette.current
    var menu by remember { mutableStateOf(false) }
    KeepLeftToRight {
        Box {
            Row(
                Modifier.fillMaxWidth().neon(lit = selected, radius = 14.dp)
                    .combinedClickable(onClick = { ui.selected = d.id }, onLongClick = { menu = true }).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FileThumb(d.fileName, d.filePath, d.status == Status.COMPLETED, if (narrow) 36.dp else 52.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(d.fileName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(d.totalBytes?.let(Format::bytes) ?: Format.bytes(d.downloadedBytes), fontSize = 11.sp, color = p.dim)
                    if (d.status == Status.COMPLETED) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.status.label(), color = p.green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Rounded.CheckCircleOutline, null, Modifier.size(15.dp), tint = p.green)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProgressLine(d.progress, StatusColor(d), Modifier.weight(1f))
                            Spacer(Modifier.width(4.dp))
                            Text(Format.percent(d.progress), fontSize = 10.sp, maxLines = 1)
                        }
                        if (d.status != Status.ACTIVE) Text(d.status.label(), fontSize = 10.sp, color = StatusColor(d), maxLines = 1)
                    }
                }
                if (d.status != Status.COMPLETED) {
                    Spacer(Modifier.width(6.dp))
                    val running = d.status.isRunningOrPending || d.status == Status.SCHEDULED
                    SquareButton(
                        if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (running) tr("Pause", "إيقاف مؤقت") else tr("Resume", "استئناف"),
                        size = if (narrow) 30.dp else 36.dp,
                    ) { actions.toggle(d) }
                }
            }
            DownloadMenu(menu, { menu = false }, d, controller, ui, actions)
        }
    }
}

@Composable
private fun ListPane(shown: List<Download>, selected: String?, width: Dp, state: AppState, controller: Controller, ui: UiState, actions: Actions) {
    val narrow = width < 270.dp
    Column(Modifier.width(width).fillMaxHeight().neon().padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        KeepLeftToRight {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { controller.updateSettings { it.copy(compactList = !it.compactList) } }) {
                    Icon(Icons.Rounded.FormatListBulleted, tr("Change list view", "تغيير عرض القائمة"))
                }
                Text(
                    tr("Downloads", "قائمة التنزيلات") + " (${shown.size})",
                    Modifier.weight(1f).padding(end = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (shown.isEmpty()) {
            Empty(
                Icons.Rounded.CloudDownload,
                if (state.downloads.isEmpty()) tr("No downloads yet. Press + to add a link.", "لا توجد تنزيلات بعد. اضغط + لإضافة رابط.")
                else tr("Nothing matches this filter.", "لا شيء يطابق هذا التصنيف."),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(2.dp)) {
            items(shown, key = { it.id }) { d ->
                ListItem(d, d.id == selected, narrow || state.settings.compactList, controller, ui, actions)
            }
        }
    }
}

/**
 * The unfolded design: category tabs, the list on the left, the selected file's details on the
 * right, and its limits and actions across the bottom.
 */
@Composable
fun TwoPane(state: AppState, controller: Controller, ui: UiState, actions: Actions, listWidth: Dp, height: Dp) {
    val p = LocalPalette.current
    var wideDetails by remember { mutableStateOf(false) }
    val shown = ui.filtered(state.downloads)
    val selected = state.downloads.firstOrNull { it.id == ui.selected } ?: shown.firstOrNull()
    // On a short window the controls scroll with the details instead of squeezing them.
    val short = height < 560.dp
    Column(Modifier.fillMaxSize()) {
        CategoryTabs(state, ui)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KeepLeftToRight {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Inside the panes the language's own direction applies again.
                    val direction = if (Lang.arabic) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides direction) {
                        if (!wideDetails) ListPane(shown, selected?.id, listWidth - 8.dp, state, controller, ui, actions)
                        Column(Modifier.weight(1f).fillMaxHeight().neon().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            KeepLeftToRight {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.width(40.dp))
                                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Info, null, Modifier.size(18.dp), tint = p.cyan)
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr("Download details", "تفاصيل التنزيل"), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                    IconButton(onClick = { wideDetails = !wideDetails }, Modifier.size(40.dp)) {
                                        Icon(
                                            if (wideDetails) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                                            tr("Expand details", "توسيع التفاصيل"), Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                            if (selected == null) {
                                Empty(Icons.Rounded.TouchApp, tr("Select a download to see its details.", "اختر تنزيلاً لعرض تفاصيله."))
                            } else key(selected.id) {
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BoxWithConstraints(Modifier.weight(1f)) {
                                        DetailsBody(selected, state.live[selected.id], wide = maxWidth >= 420.dp, Modifier.fillMaxSize())
                                    }
                                    if (short) DetailsControls(selected, controller, ui, actions)
                                }
                            }
                        }
                    }
                }
            }
            if (!short && selected != null) DetailsControls(selected, controller, ui, actions)
        }
    }
}
