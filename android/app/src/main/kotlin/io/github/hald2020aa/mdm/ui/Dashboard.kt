package io.github.hald2020aa.mdm.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hald2020aa.mdm.BuildConfig
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.core.AppState
import io.github.hald2020aa.mdm.core.Category
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Format
import io.github.hald2020aa.mdm.core.Live
import io.github.hald2020aa.mdm.core.Priority
import io.github.hald2020aa.mdm.core.Status

@Composable
private fun HeaderIcon(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) { Icon(icon, label, tint = tint) }
}

/** The logo, name, version, and the search / settings / more buttons. `wide` adds browser and add. */
@Composable
fun Header(ui: UiState, controller: Controller, wide: Boolean) {
    val p = LocalPalette.current
    var more by remember { mutableStateOf(false) }
    Column {
        KeepLeftToRight {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Logo()
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Mister Download Manager", fontWeight = FontWeight.Bold, fontSize = if (wide) 19.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("Advanced download manager", "مدير التحميل المتقدم"), fontSize = 11.sp, color = p.dim, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Badge("MDM ${BuildConfig.VERSION_NAME}", p.purple)
                        Badge("Neon Pro", p.cyan)
                    }
                }
                if (wide) HeaderIcon(Icons.Rounded.AddCircleOutline, tr("Add link", "إضافة رابط"), p.cyan) { ui.sheet = Sheet.AddLink() }
                HeaderIcon(Icons.Rounded.Search, tr("Search", "بحث"), p.text) {
                    ui.search = if (ui.search == null) "" else null
                    ui.tab = Tab.DOWNLOADS
                }
                if (wide) HeaderIcon(Icons.Rounded.Language, tr("Browser", "المتصفح"), p.cyan) { ui.tab = Tab.BROWSER }
                HeaderIcon(Icons.Rounded.Settings, tr("Settings", "الإعدادات"), if (wide) p.purple else p.text) { ui.settings = true }
                Box {
                    HeaderIcon(Icons.Rounded.MoreVert, tr("More", "المزيد"), p.text) { more = true }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        fun close(then: () -> Unit): () -> Unit = { more = false; then() }
                        val items = buildList<Pair<String, () -> Unit>> {
                            add(tr("Pause all", "إيقاف الكل") to { controller.run { pauseAll() } })
                            add(tr("Resume all", "استئناف الكل") to { controller.run { resumeAll() } })
                            add(tr("Clear completed from list", "إزالة المكتملة من القائمة") to { controller.run { clearCompleted() } })
                            if (wide) {
                                add(tr("Batch download", "تنزيل جماعي") to { ui.sheet = Sheet.Batch() })
                                add(tr("Torrent", "تورنت") to { ui.sheet = Sheet.Torrent })
                                add(tr("Video", "فيديو") to { ui.sheet = Sheet.Video })
                                add(tr("Downloads", "التنزيلات") to { ui.tab = Tab.DOWNLOADS })
                                add(tr("Home", "الرئيسية") to { ui.tab = Tab.HOME })
                                add(tr("Scheduler and queue", "الجدولة والقائمة") to { ui.tab = Tab.SCHEDULER })
                                add(tr("Files", "الملفات") to { ui.tab = Tab.FILES })
                            }
                            add(tr("About", "حول التطبيق") to { ui.sheet = Sheet.About })
                        }
                        items.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = close(action)) }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.cyan.copy(alpha = 0.45f)))
        ui.search?.let { query ->
            OutlinedTextField(
                query, { ui.search = it },
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                singleLine = true,
                placeholder = { Text(tr("Search by name or address", "ابحث بالاسم أو الرابط")) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { IconButton(onClick = { ui.search = null }) { Icon(Icons.Rounded.Close, tr("Close", "إغلاق")) } },
            )
        }
    }
}

/** Overall progress of everything not cancelled whose size is known. */
fun overallProgress(downloads: List<Download>): Float {
    val known = downloads.filter { it.status != Status.CANCELLED && (it.totalBytes ?: 0L) > 0L }
    val total = known.sumOf { it.totalBytes ?: 0L }
    return if (total == 0L) 0f else (known.sumOf { it.downloadedBytes }.toDouble() / total).toFloat()
}

@Composable
private fun CountRow(icon: ImageVector, color: Color, label: String, count: Int, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(32.dp).clip(RoundedCornerShape(8.dp)).background(p.track.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Text(count.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, Modifier.weight(1f).padding(horizontal = 4.dp), fontSize = 10.sp, textAlign = TextAlign.End, maxLines = 1)
        Icon(icon, null, Modifier.size(16.dp), tint = color)
    }
}

@Composable
private fun Stats(state: AppState, ui: UiState) {
    val p = LocalPalette.current
    KeepLeftToRight {
        Row(Modifier.fillMaxWidth().height(128.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(0.85f).fillMaxHeight().neon().padding(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Current speed", "سرعة التنزيل الحالية"), fontSize = 11.sp, maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.MonitorHeart, null, Modifier.size(16.dp), tint = p.purple)
                }
                Text(Format.speed(state.totalSpeed), Modifier.fillMaxWidth(), color = p.cyan, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
                SpeedChart(state.totalHistory, Modifier.fillMaxWidth().weight(1f))
            }
            Row(Modifier.weight(1.15f).fillMaxHeight().neon().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val progress = overallProgress(state.downloads)
                Ring(progress, 76.dp) { Text("${(progress * 100).toInt()}%", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly) {
                    fun count(f: Filter) = state.downloads.count(f::accepts)
                    fun pick(f: Filter): () -> Unit = { ui.pick(f) }
                    CountRow(Icons.Rounded.Layers, p.purple, Filter.ALL.label(), count(Filter.ALL), pick(Filter.ALL))
                    CountRow(Icons.Rounded.FileDownload, p.cyan, Filter.ACTIVE.label(), count(Filter.ACTIVE), pick(Filter.ACTIVE))
                    CountRow(Icons.Rounded.CheckCircleOutline, p.cyan, Filter.COMPLETED.label(), count(Filter.COMPLETED), pick(Filter.COMPLETED))
                    CountRow(Icons.Rounded.PauseCircleOutline, p.red, Filter.STOPPED.label(), count(Filter.STOPPED), pick(Filter.STOPPED))
                }
            }
        }
    }
}

@Composable
private fun Shortcuts(ui: UiState) {
    val p = LocalPalette.current
    val items = listOf<Triple<ImageVector, String, () -> Unit>>(
        Triple(Icons.Rounded.AddCircleOutline, tr("Add link", "إضافة رابط")) { ui.sheet = Sheet.AddLink() },
        Triple(Icons.Rounded.Link, tr("Batch", "تنزيل جماعي")) { ui.sheet = Sheet.Batch() },
        Triple(Icons.Rounded.Hub, tr("Torrent", "تورنت")) { ui.sheet = Sheet.Torrent },
        Triple(Icons.Rounded.SmartDisplay, tr("Video", "فيديو")) { ui.sheet = Sheet.Video },
        Triple(Icons.Rounded.Language, tr("Browser", "المتصفح")) { ui.tab = Tab.BROWSER },
        Triple(Icons.Rounded.EventAvailable, tr("Scheduler", "الجدولة")) { ui.tab = Tab.SCHEDULER },
    )
    KeepLeftToRight {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEachIndexed { i, (icon, label, action) ->
                Column(
                    Modifier.weight(1f).height(64.dp).neon().clickable(onClick = action).padding(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, null, Modifier.size(24.dp), tint = if (i < 2 || i == 4) p.cyan else p.purple)
                    Spacer(Modifier.height(4.dp))
                    Text(label, fontSize = 9.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun Chip(label: String, icon: ImageVector?, tint: Color, chosen: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.neon(accent = if (chosen) p.purple else null, lit = chosen, radius = 12.dp)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = if (chosen) p.text else tint)
            Spacer(Modifier.width(5.dp))
        }
        Text(label, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun Filters(state: AppState, ui: UiState, controller: Controller) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val icons = mapOf(
                    Filter.ALL to (Icons.Rounded.Layers to p.purple), Filter.ACTIVE to (Icons.Rounded.PlayArrow to p.purple),
                    Filter.COMPLETED to (Icons.Rounded.CheckCircleOutline to p.green), Filter.STOPPED to (Icons.Rounded.PauseCircleOutline to p.red),
                )
                Filter.values().forEach { f ->
                    val (icon, tint) = icons.getValue(f)
                    Chip("${f.label()} (${state.downloads.count(f::accepts)})", icon, tint, ui.filter == f) { ui.pick(f, ui.category, ui.others) }
                }
            }
            Spacer(Modifier.width(6.dp))
            val compact = state.settings.compactList
            SquareButton(
                if (compact) Icons.Rounded.ViewAgenda else Icons.Rounded.FormatListBulleted,
                tr("Change list view", "تغيير عرض القائمة"), size = 34.dp,
            ) { controller.updateSettings { it.copy(compactList = !it.compactList) } }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(tr("All types", "كل الأنواع"), null, p.dim, ui.category == null && !ui.others) { ui.pick(ui.filter) }
            Category.values().forEach { c ->
                val n = state.downloads.count { it.category == c }
                Chip("${c.label()} ($n)", categoryIcon(c), categoryColor(c), ui.category == c) { ui.pick(ui.filter, c) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadCard(
    d: Download,
    live: Live?,
    selected: Boolean,
    compact: Boolean,
    controller: Controller,
    ui: UiState,
    actions: Actions,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val color = StatusColor(d)
    var menu by remember { mutableStateOf(false) }
    val done = d.status == Status.COMPLETED
    KeepLeftToRight {
        Box {
            Row(
                Modifier.fillMaxWidth().neon(lit = selected).combinedClickable(onClick = onClick, onLongClick = { menu = true }).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FileThumb(d.fileName, d.filePath, done, if (compact) 40.dp else 58.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.fileName, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        if (d.extension.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Badge(d.extension.uppercase(), p.purple)
                        }
                    }
                    val total = d.totalBytes?.let(Format::bytes) ?: tr("unknown size", "الحجم غير معروف")
                    Text(if (done) total else "${Format.bytes(d.downloadedBytes)} / $total", fontSize = 11.sp, color = p.dim)
                    if (done) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.status.label(), color = p.green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Rounded.CheckCircleOutline, null, Modifier.size(16.dp), tint = p.green)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProgressLine(d.progress, color, Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text(Format.percent(d.progress), fontSize = 11.sp)
                        }
                        if (!compact) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (d.status == Status.ACTIVE) {
                                    val speed = live?.speed ?: 0L
                                    Icon(Icons.Rounded.ArrowCircleDown, null, Modifier.size(14.dp), tint = p.green)
                                    Spacer(Modifier.width(4.dp))
                                    Text(Format.speed(speed), fontSize = 11.sp)
                                    Spacer(Modifier.weight(1f))
                                    Text(tr("Time left: ", "الوقت المتبقي: "), fontSize = 10.sp, color = p.dim)
                                    Text(Format.duration(Format.etaSeconds(d.totalBytes, d.downloadedBytes, speed)), fontSize = 11.sp)
                                } else {
                                    Text(
                                        d.status.label() + (d.error?.let { " — $it" } ?: ""),
                                        fontSize = 11.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (done) {
                    SquareButton(Icons.Rounded.FolderOpen, tr("Open folder", "فتح المجلد"), size = 36.dp) { actions.openFolder(d) }
                    Spacer(Modifier.width(6.dp))
                    SquareButton(Icons.Rounded.PlayArrow, tr("Open file", "فتح الملف"), size = 36.dp) { actions.open(d) }
                } else {
                    val running = d.status.isRunningOrPending || d.status == Status.SCHEDULED
                    SquareButton(
                        if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (running) tr("Pause", "إيقاف مؤقت") else tr("Resume", "استئناف"),
                    ) { actions.toggle(d) }
                }
            }
            DownloadMenu(menu, { menu = false }, d, controller, ui, actions)
        }
    }
}

/** Everything that can be done to one download (long press). */
@Composable
fun DownloadMenu(open: Boolean, close: () -> Unit, d: Download, controller: Controller, ui: UiState, actions: Actions) {
    DropdownMenu(expanded = open, onDismissRequest = close) {
        @Composable
        fun item(label: String, action: () -> Unit) = DropdownMenuItem(text = { Text(label) }, onClick = { close(); action() })
        item(tr("Details", "التفاصيل")) { ui.selected = d.id; ui.details = true }
        item(tr("Properties", "خصائص")) { ui.sheet = Sheet.Properties(d.id) }
        if (d.status == Status.COMPLETED) {
            item(tr("Open", "فتح")) { actions.open(d) }
            item(tr("Share", "مشاركة")) { actions.share(d) }
            item(tr("Rename", "إعادة تسمية")) { ui.sheet = Sheet.Rename(d.id) }
        } else {
            item(tr("Schedule start", "جدولة البدء")) { ui.sheet = Sheet.Schedule(d.id) }
            if (d.kind == io.github.hald2020aa.mdm.core.Kind.FILE) item(tr("Change address", "تغيير الرابط")) { ui.sheet = Sheet.Address(d.id) }
            Priority.values().filter { it != d.priority }.forEach { priority ->
                item(tr("Priority: ", "الأولوية: ") + priority.label()) { controller.run { setPriority(d.id, priority) } }
            }
        }
        item(tr("Download again", "إعادة التنزيل")) { controller.run { restart(d.id) } }
        item(tr("Delete", "حذف")) { ui.sheet = Sheet.Delete(d.id) }
    }
}

/** The single-screen design's main tab: statistics, shortcuts, filters and the list. */
@Composable
fun DownloadsTab(state: AppState, controller: Controller, ui: UiState, actions: Actions) {
    val shown = ui.filtered(state.downloads)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Stats(state, ui) }
        item { Shortcuts(ui) }
        item { Filters(state, ui, controller) }
        if (shown.isEmpty()) {
            item {
                Empty(
                    Icons.Rounded.CloudDownload,
                    if (state.downloads.isEmpty()) tr("No downloads yet. Add a link to start.", "لا توجد تنزيلات بعد. أضف رابطاً للبدء.")
                    else tr("Nothing matches this filter.", "لا شيء يطابق هذا التصنيف."),
                )
            }
        }
        items(shown, key = { it.id }) { d ->
            DownloadCard(d, state.live[d.id], ui.selected == d.id, state.settings.compactList, controller, ui, actions) {
                ui.selected = d.id
                ui.details = true
            }
        }
    }
}
