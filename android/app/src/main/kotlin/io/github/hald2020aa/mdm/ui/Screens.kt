package io.github.hald2020aa.mdm.ui

import android.os.StatFs
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.Entry
import io.github.hald2020aa.mdm.Storage
import io.github.hald2020aa.mdm.core.AppState
import io.github.hald2020aa.mdm.core.Category
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Format
import io.github.hald2020aa.mdm.core.Priority
import io.github.hald2020aa.mdm.core.Schedule
import io.github.hald2020aa.mdm.core.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

private fun freeSpace(): Long = runCatching {
    val dir = generateSequence(Storage.publicFolder()) { it.parentFile }.firstOrNull { it.exists() } ?: return 0L
    StatFs(dir.path).availableBytes
}.getOrDefault(0L)

/** Totals, the kinds of file, and free space. */
@Composable
fun HomeScreen(state: AppState, ui: UiState) {
    val p = LocalPalette.current
    val free by produceState(0L, state.downloads.size) { value = withContext(Dispatchers.IO) { freeSpace() } }
    val received = state.downloads.sumOf { it.downloadedBytes }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            KeepLeftToRight {
                Row(Modifier.fillMaxWidth().neon().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    val progress = overallProgress(state.downloads)
                    Ring(progress, 96.dp) { Text("${(progress * 100).toInt()}%", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("Current speed", "سرعة التنزيل الحالية"), fontSize = 12.sp, color = p.dim)
                        Text(Format.speed(state.totalSpeed), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        Text(tr("Received: ", "المستلم: ") + Format.bytes(received), fontSize = 12.sp)
                        Text(tr("Free space: ", "المساحة الحرة: ") + Format.bytes(free), fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            Text(tr("Kinds of files", "أنواع الملفات"), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        }
        items(Category.values().toList()) { category ->
            val own = state.downloads.filter { it.category == category }
            val size = own.sumOf { it.downloadedBytes }
            KeepLeftToRight {
                Row(
                    Modifier.fillMaxWidth().neon().clickable { ui.pick(Filter.ALL, category); ui.tab = Tab.DOWNLOADS }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(categoryIcon(category), null, tint = categoryColor(category))
                    Spacer(Modifier.width(10.dp))
                    Text(category.label(), Modifier.weight(1f), fontSize = 14.sp)
                    Text("${own.size} • ${Format.bytes(size)}", fontSize = 12.sp, color = p.dim)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
/** The download folder: open, share, rename, delete. */
@Composable
fun FilesScreen(state: AppState, ui: UiState, controller: Controller) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val tree = state.settings.treeUri
    var stack by remember {
        mutableStateOf(ui.folder?.let { File(it) }?.takeIf { it.isDirectory }?.let { listOf(Entry(it.name, 0, 0, true, file = it)) } ?: emptyList())
    }
    var category by remember { mutableStateOf<Category?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var rename by remember { mutableStateOf<Entry?>(null) }
    var remove by remember { mutableStateOf<Entry?>(null) }
    var menu by remember { mutableStateOf<Entry?>(null) }
    // Reloaded when a download finishes or the folder changes.
    val finished = state.downloads.count { it.status == Status.COMPLETED }
    val entries by produceState<List<Entry>?>(null, stack, version, tree, finished) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { Storage.list(context, tree, stack.lastOrNull()) }.getOrDefault(emptyList()) }
    }
    val shown = entries?.filter { category == null || it.isFolder || Category.of(it.name) == category }

    Column(Modifier.fillMaxSize()) {
        KeepLeftToRight {
            Row(Modifier.fillMaxWidth().padding(8.dp).neon().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (stack.isNotEmpty()) {
                    IconButton(onClick = { stack = stack.dropLast(1) }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Back", "رجوع"), tint = p.cyan) }
                }
                Icon(Icons.Rounded.FolderOpen, null, tint = p.purple)
                Spacer(Modifier.width(8.dp))
                Text(
                    stack.lastOrNull()?.name ?: tr("Downloads", "التنزيلات"),
                    Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(tr("All types", "كل الأنواع"), null, p.dim, category == null) { category = null }
            Category.values().forEach { c -> Chip(c.label(), categoryIcon(c), categoryColor(c), category == c) { category = c } }
        }
        Spacer(Modifier.height(6.dp))
        when {
            shown == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            shown.isEmpty() -> Empty(Icons.Rounded.FolderOff, tr("No files here", "لا توجد ملفات هنا"))
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(shown, key = { it.uri?.toString() ?: it.file?.path ?: it.name }) { entry ->
                    KeepLeftToRight {
                        Box {
                            Row(
                                Modifier.fillMaxWidth().neon(radius = 14.dp)
                                    .combinedClickable(
                                        onClick = { if (entry.isFolder) stack = stack + entry else Storage.open(context, entry, tr("The file can't be opened", "تعذر فتح الملف")) },
                                        onLongClick = { menu = entry },
                                    ).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (entry.isFolder) {
                                    Icon(Icons.Rounded.Folder, null, Modifier.size(44.dp), tint = p.yellow)
                                } else FileThumb(entry.name, entry.file?.path, true, 44.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                    Text(
                                        (if (entry.isFolder) "" else Format.bytes(entry.size) + " • ") +
                                            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(entry.modified)),
                                        fontSize = 11.sp, color = p.dim,
                                    )
                                }
                                IconButton(onClick = { menu = entry }) { Icon(Icons.Rounded.MoreVert, tr("More", "المزيد")) }
                            }
                            DropdownMenu(expanded = menu == entry, onDismissRequest = { menu = null }) {
                                if (!entry.isFolder) {
                                    DropdownMenuItem(text = { Text(tr("Open", "فتح")) }, onClick = {
                                        menu = null; Storage.open(context, entry, tr("The file can't be opened", "تعذر فتح الملف"))
                                    })
                                    DropdownMenuItem(text = { Text(tr("Share", "مشاركة")) }, onClick = {
                                        menu = null; Storage.share(context, entry, tr("The file can't be shared", "تعذرت المشاركة"))
                                    })
                                }
                                DropdownMenuItem(text = { Text(tr("Rename", "إعادة تسمية")) }, onClick = { rename = entry; menu = null })
                                DropdownMenuItem(text = { Text(tr("Delete", "حذف")) }, onClick = { remove = entry; menu = null })
                            }
                        }
                    }
                }
            }
        }
    }

    rename?.let { entry ->
        var name by remember(entry) { mutableStateOf(entry.name) }
        NeonDialog(
            tr("Rename", "إعادة تسمية"), Icons.Rounded.DriveFileRenameOutline, { rename = null },
            confirm = tr("Rename", "تسمية"), confirmEnabled = name.isNotBlank() && name != entry.name,
            onConfirm = {
                val target = entry
                rename = null
                // A download that points at this file follows it.
                val owner = state.downloads.firstOrNull { it.filePath == target.file?.path || (it.contentUri != null && it.contentUri == target.uri?.toString()) }
                if (owner != null) controller.rename(owner, name) { ok -> if (ok) version++ else context.toast(tr("The file couldn't be renamed", "تعذرت إعادة التسمية")) }
                else Thread {
                    val ok = runCatching { Storage.rename(context, target, name) }.isSuccess
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (ok) version++ else context.toast(tr("The file couldn't be renamed", "تعذرت إعادة التسمية"))
                    }
                }.start()
            },
        ) { Field(name, { name = it }, tr("New name", "الاسم الجديد")) }
    }
    remove?.let { entry ->
        NeonDialog(
            tr("Delete", "حذف"), Icons.Rounded.Delete, { remove = null },
            confirm = tr("Delete", "حذف"), danger = true,
            onConfirm = {
                remove = null
                val owner = state.downloads.firstOrNull { it.status == Status.COMPLETED && (it.filePath == entry.file?.path || (it.contentUri != null && it.contentUri == entry.uri?.toString())) }
                if (owner != null) controller.delete(owner, true)
                Thread {
                    if (owner == null) Storage.delete(context, entry)
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ version++ }, 400)
                }.start()
            },
        ) {
            Text(entry.name, fontSize = 13.sp)
            if (entry.isFolder) Text(tr("The folder and everything in it will be deleted.", "سيتم حذف المجلد وكل ما فيه."), fontSize = 12.sp, color = p.dim)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(title: String, minutes: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val time = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = true)
    NeonDialog(title, Icons.Rounded.Schedule, onDismiss, confirm = tr("Set", "تعيين"), onConfirm = { onPick(time.hour * 60 + time.minute); onDismiss() }) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) { TimeInput(time) }
    }
}

private fun dayName(day: Int): String = java.text.DateFormatSymbols(java.util.Locale(if (Lang.arabic) "ar" else "en")).shortWeekdays[day]

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SchedulerScreen(state: AppState, controller: Controller, ui: UiState) {
    val p = LocalPalette.current
    val s = state.settings
    var picking by remember { mutableStateOf<Boolean?>(null) }
    val open = Schedule.isOpen(s, System.currentTimeMillis())
    // Start order: oldest first within a priority, as the coordinator starts them.
    val queue = state.downloads.asReversed().filter { it.status != Status.COMPLETED && it.status != Status.CANCELLED }
        .sortedByDescending { it.priority.ordinal }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(Modifier.fillMaxWidth().neon().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.EventAvailable, null, tint = p.purple)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Scheduler", "المجدول"), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Switch(s.scheduleEnabled, { on -> controller.updateSettings { it.copy(scheduleEnabled = on) } })
                }
                Text(
                    tr(
                        "Downloads marked “scheduler” run only inside these hours.",
                        "التنزيلات المعلَّمة «بالمجدول» تعمل فقط داخل هذه الساعات.",
                    ),
                    fontSize = 12.sp, color = p.dim,
                )
                if (s.scheduleEnabled) {
                    Text(
                        if (open) tr("The window is open now", "النافذة مفتوحة الآن") else tr("The window is closed now", "النافذة مغلقة الآن"),
                        fontSize = 12.sp, color = if (open) p.green else p.yellow,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton(tr("From ", "من ") + Format.minuteOfDay(s.scheduleStart), Modifier.weight(1f), Icons.Rounded.Schedule) { picking = true }
                    NeonButton(tr("To ", "إلى ") + Format.minuteOfDay(s.scheduleStop), Modifier.weight(1f), Icons.Rounded.Schedule) { picking = false }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..7).forEach { day ->
                        Chip(dayName(day), null, p.dim, day in s.scheduleDays) {
                            controller.updateSettings { it.copy(scheduleDays = if (day in it.scheduleDays) it.scheduleDays - day else it.scheduleDays + day) }
                        }
                    }
                }
            }
        }
        item { Heading(Icons.Rounded.Layers, tr("Queue order", "ترتيب القائمة")) }
        if (queue.isEmpty()) item { Empty(Icons.Rounded.Inbox, tr("No pending downloads", "لا توجد تنزيلات معلقة")) }
        items(queue, key = { it.id }) { d ->
            KeepLeftToRight {
                Column(Modifier.fillMaxWidth().neon().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.fileName, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            val extra = d.startAt?.let { " • " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }.orEmpty()
                            Text(d.status.label() + " • " + d.priority.label() + extra, fontSize = 11.sp, color = StatusColor(d))
                        }
                        // Earlier in the start order is "up".
                        IconButton(onClick = { controller.run { move(d.id, up = false) } }) { Icon(Icons.Rounded.KeyboardArrowUp, tr("Start earlier", "تقديم")) }
                        IconButton(onClick = { controller.run { move(d.id, up = true) } }) { Icon(Icons.Rounded.KeyboardArrowDown, tr("Start later", "تأخير")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Priority.values().reversed().forEach { pr -> Chip(pr.label(), null, p.dim, d.priority == pr) { controller.run { setPriority(d.id, pr) } } }
                        Spacer(Modifier.weight(1f))
                        Text(tr("Scheduler", "المجدول"), fontSize = 11.sp)
                        Switch(d.useScheduler, { on -> controller.run { setUseScheduler(d.id, on) } }, Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
    }
    picking?.let { start ->
        TimeDialog(
            if (start) tr("Start time", "وقت البدء") else tr("End time", "وقت الانتهاء"),
            if (start) s.scheduleStart else s.scheduleStop, { picking = null },
        ) { m -> controller.updateSettings { if (start) it.copy(scheduleStart = m) else it.copy(scheduleStop = m) } }
    }
}
