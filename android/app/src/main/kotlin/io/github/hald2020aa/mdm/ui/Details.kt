package io.github.hald2020aa.mdm.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.core.Cell
import io.github.hald2020aa.mdm.core.Connection
import io.github.hald2020aa.mdm.core.ConnectionState
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Format
import io.github.hald2020aa.mdm.core.Kind
import io.github.hald2020aa.mdm.core.Live
import io.github.hald2020aa.mdm.core.Priority
import io.github.hald2020aa.mdm.core.SegmentMap
import io.github.hald2020aa.mdm.core.Status
import java.text.DateFormat
import java.util.Date

private enum class Section { STATUS, PARTS, CONNECTIONS, INFO }

val speedLimits = listOf(0L, 128L shl 10, 512L shl 10, 1L shl 20, 2L shl 20, 5L shl 20, 10L shl 20)
val connectionChoices = listOf(1, 2, 4, 8, 16, 24, 32)

fun limitLabel(bytes: Long) = if (bytes <= 0) tr("Unlimited", "غير محدود") else Format.speed(bytes)

/** A round top for the chart's axis: five equal steps of 1, 2, 4 … 512 KB or MB. */
private fun chartTop(max: Long): Long {
    var step = 1024L
    while (step * 5 < max) step *= 2
    return step * 5
}

private fun axisLabel(bytes: Long): String = when {
    bytes == 0L -> "0"
    bytes >= 1L shl 20 -> "${"%.0f".format(java.util.Locale.US, bytes / 1048576.0)} MB/s"
    else -> "${bytes shr 10} KB/s"
}

@Composable
fun Heading(icon: ImageVector, text: String) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = p.cyan)
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Summary(d: Download, wide: Boolean) {
    val p = LocalPalette.current
    KeepLeftToRight {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FileThumb(d.fileName, d.filePath, d.status == Status.COMPLETED, if (wide) 110.dp else 72.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(d.fileName, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (d.extension.isNotEmpty()) Badge(d.extension.uppercase(), p.purple)
                @Composable
                fun line(label: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(value, fontSize = 12.sp, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    Text("$label:", fontSize = 12.sp, color = p.dim, maxLines = 1)
                }
                val total = d.totalBytes
                line(tr("Total size", "الحجم الكلي"), total?.let(Format::bytes) ?: "—")
                line(tr("Downloaded", "تم التحميل"), Format.bytes(d.downloadedBytes))
                line(tr("Remaining", "المتبقي"), total?.let { Format.bytes(it - d.downloadedBytes) } ?: "—")
            }
            Spacer(Modifier.width(8.dp))
            val color = StatusColor(d)
            Ring(d.progress ?: 0f, if (wide) 116.dp else 88.dp) {
                Text(Format.percent(d.progress), fontSize = if (wide) 20.sp else 15.sp, fontWeight = FontWeight.Bold)
                Text(d.status.label(), fontSize = if (wide) 10.sp else 8.sp, color = color, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Sections(section: Section, connections: Int, onSelect: (Section) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val items = listOf(
            Triple(Section.STATUS, Icons.Rounded.MonitorHeart, tr("Status", "الحالة")),
            Triple(Section.PARTS, Icons.Rounded.Layers, tr("Parts", "أجزاء الملف")),
            Triple(Section.CONNECTIONS, Icons.Rounded.GridView, tr("Links", "الاتصالات") + " ($connections)"),
            Triple(Section.INFO, Icons.Rounded.Info, tr("Info", "معلومات")),
        )
        items.forEach { (value, icon, label) ->
            val chosen = value == section
            Row(
                Modifier.weight(1f).neon(lit = chosen, radius = 12.dp).clickable { onSelect(value) }.padding(horizontal = 4.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(15.dp), tint = if (chosen) p.cyan else p.text)
                Spacer(Modifier.width(4.dp))
                Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SpeedPanel(d: Download, live: Live?) {
    val p = LocalPalette.current
    val current = if (d.status == Status.ACTIVE) live?.speed ?: 0L else 0L
    val average = live?.averageSpeed?.takeIf { it > 0 }
        ?: if (d.status == Status.COMPLETED && d.activeMillis > 0) d.downloadedBytes * 1000 / d.activeMillis else 0L
    val history = live?.history.orEmpty()
    val top = chartTop(history.maxOrNull() ?: 0L)
    Column(Modifier.fillMaxWidth().neon().padding(10.dp)) {
        Heading(Icons.Rounded.BarChart, tr("Live speed", "مخطط السرعة اللحظية"))
        Spacer(Modifier.height(8.dp))
        KeepLeftToRight {
            Row(Modifier.fillMaxWidth().height(128.dp)) {
                Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                    for (i in 5 downTo 0) Text(axisLabel(top / 5 * i), fontSize = 9.sp, lineHeight = 10.sp, color = p.dim)
                }
                Spacer(Modifier.width(6.dp))
                SpeedChart(history, Modifier.weight(1f).fillMaxHeight().padding(vertical = 5.dp), top = top, grid = true)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.width(108.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    @Composable
                    fun ColumnScope.box(label: String, value: Long, color: Color) = Column(
                        Modifier.fillMaxWidth().weight(1f).neon(radius = 12.dp).padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(label, fontSize = 10.sp, maxLines = 1)
                        Text(Format.speed(value), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
                    }
                    box(tr("Current", "السرعة الحالية"), current, p.cyan)
                    box(tr("Average", "السرعة المتوسطة"), average, p.text)
                }
            }
        }
    }
}

@Composable
private fun Figures(d: Download, live: Live?) {
    val p = LocalPalette.current
    val speed = if (d.status == Status.ACTIVE) live?.speed ?: 0L else 0L
    Row(Modifier.fillMaxWidth().neon().padding(vertical = 8.dp)) {
        listOf(
            Triple(Icons.Rounded.Layers, tr("Total size", "الحجم الكلي"), d.totalBytes?.let(Format::bytes) ?: "—"),
            Triple(Icons.Rounded.SwapVert, tr("Downloaded", "حجم المحمل"), Format.bytes(d.downloadedBytes)),
            Triple(Icons.Rounded.HourglassBottom, tr("Elapsed", "الوقت المنقضي"), Format.duration(d.activeMillis / 1000)),
            Triple(Icons.Rounded.Timer, tr("Time left", "الوقت المتبقي"), Format.duration(Format.etaSeconds(d.totalBytes, d.downloadedBytes, speed))),
        ).forEach { (icon, label, value) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, Modifier.size(18.dp), tint = p.cyan)
                Text(label, fontSize = 10.sp, maxLines = 1)
                Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

private fun ConnectionState.label() = when (this) {
    ConnectionState.CONNECTING -> tr("Connecting", "يتصل")
    ConnectionState.RECEIVING -> tr("Active", "نشط")
    ConnectionState.RETRYING -> tr("Retrying", "يعيد")
    ConnectionState.FINISHED -> tr("Done", "انتهى")
    ConnectionState.FAILED -> tr("Failed", "فشل")
}

@Composable
private fun ConnectionTable(connections: List<Connection>, total: Long, limit: Int, peers: Int?) {
    val p = LocalPalette.current
    val weights = floatArrayOf(0.4f, 1.1f, 1.2f, 1.1f, 1.4f)
    Column(Modifier.fillMaxWidth().neon().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Heading(Icons.Rounded.Link, tr("Connections", "الاتصالات") + " (${connections.size})")
        if (peers != null) Text(tr("Connected peers: ", "الأقران المتصلون: ") + peers, fontSize = 12.sp)
        if (connections.isEmpty()) {
            Text(tr("Connections appear while the file is downloading.", "تظهر الاتصالات أثناء التنزيل."), fontSize = 12.sp, color = p.dim)
            return@Column
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(p.track.copy(alpha = 0.55f)).padding(6.dp)) {
            listOf("#", tr("State", "الحالة"), tr("Speed", "السرعة"), tr("Received", "المستلم"), tr("Share", "الحصة")).forEachIndexed { i, title ->
                Text(title, Modifier.weight(weights[i]), fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
        connections.take(limit).forEach { c ->
            val color = when (c.state) {
                ConnectionState.RECEIVING, ConnectionState.FINISHED -> p.green
                ConnectionState.FAILED -> p.red
                else -> p.yellow
            }
            val share = if (total > 0) (c.downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${c.id + 1}", Modifier.weight(weights[0]), fontSize = 11.sp, textAlign = TextAlign.Center)
                Row(Modifier.weight(weights[1]), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                    Spacer(Modifier.width(4.dp))
                    Text(c.state.label(), fontSize = 11.sp, color = color, maxLines = 1)
                }
                Text(Format.speed(c.speed), Modifier.weight(weights[2]), fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
                Text(Format.bytes(c.downloaded), Modifier.weight(weights[3]), fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
                Row(Modifier.weight(weights[4]), verticalAlignment = Alignment.CenterVertically) {
                    ProgressLine(share, p.cyan, Modifier.weight(1f))
                    Spacer(Modifier.width(4.dp))
                    Text(Format.percent(share), fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Parts(d: Download, live: Live?, rows: Int) {
    val p = LocalPalette.current
    val completed = d.status == Status.COMPLETED
    val segments = live?.snapshot?.segments.orEmpty()
    Column(Modifier.fillMaxWidth().neon().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading(Icons.Rounded.Link, tr("File parts", "أجزاء الملف"))
        if (!completed && (segments.isEmpty() || d.totalBytes == null)) {
            Text(
                if (d.kind == Kind.TORRENT) tr("The part map is not available for torrents.", "خريطة الأجزاء غير متاحة للتورنت.")
                else tr("The part map appears while the file is downloading.", "تظهر خريطة الأجزاء أثناء التنزيل."),
                fontSize = 12.sp, color = p.dim,
            )
            return@Column
        }
        KeepLeftToRight {
            Canvas(Modifier.fillMaxWidth().height((rows * 13).dp)) {
                val cell = 10.dp.toPx()
                val gap = 3.dp.toPx()
                val columns = ((size.width + gap) / (cell + gap)).toInt().coerceAtLeast(1)
                val width = (size.width - gap * (columns - 1)) / columns
                SegmentMap.cells(columns * rows, d.totalBytes, segments, completed).forEachIndexed { i, state ->
                    drawRoundRect(
                        color = when (state) {
                            Cell.DONE -> p.green
                            Cell.ACTIVE -> p.cyan
                            Cell.EMPTY -> p.track
                        },
                        topLeft = Offset((i % columns) * (width + gap), (i / columns) * (cell + gap)),
                        size = Size(width, cell),
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(p.green to tr("Completed", "مكتمل"), p.cyan to tr("Downloading", "جاري التنزيل"), p.track to tr("Not downloaded", "غير محمل"))
                .forEach { (color, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(color))
                        Spacer(Modifier.width(5.dp))
                        Text(label, fontSize = 11.sp)
                    }
                }
        }
    }
}

/** Every stored fact about a download; also the body of the Properties dialog. */
@Composable
fun Facts(d: Download) {
    val p = LocalPalette.current
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    val facts = buildList {
        add(tr("Name", "الاسم") to d.fileName)
        add(tr("Address", "الرابط") to d.url)
        add(tr("Saved to", "مكان الحفظ") to (d.contentUri ?: d.filePath ?: d.folder))
        add(tr("Type", "النوع") to d.category.label())
        add(tr("Size", "الحجم") to (d.totalBytes?.let { "${Format.bytes(it)} ($it B)" } ?: "—"))
        add(tr("Status", "الحالة") to d.status.label())
        add(tr("Priority", "الأولوية") to d.priority.label())
        add(
            tr("Can be resumed", "يدعم الاستئناف") to when (d.resumable) {
                true -> tr("Yes", "نعم")
                false -> tr("No: a stopped download starts over", "لا: عند الإيقاف يبدأ من جديد")
                null -> tr("Not known yet", "لم يُعرف بعد")
            },
        )
        add(tr("Added", "أضيف في") to date.format(Date(d.createdAt)))
        d.completedAt?.let { add(tr("Completed", "اكتمل في") to date.format(Date(it))) }
        d.startAt?.let { add(tr("Starts at", "يبدأ في") to date.format(Date(it))) }
        if (d.headers.isNotEmpty()) add(tr("Extra request headers", "ترويسات الطلب الإضافية") to d.headers.keys.joinToString())
        if (d.checksum.isNotEmpty()) add(tr("Checksum", "رمز التحقق") to d.checksum)
        d.warning?.let { add(tr("Warning", "تنبيه") to it) }
        d.error?.let { add(tr("Last error", "آخر خطأ") to it) }
    }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            facts.forEach { (label, value) ->
                Column {
                    Text(label, fontSize = 11.sp, color = p.cyan)
                    Text(value, fontSize = 12.sp, style = LocalTextStyle.current.copy(textDirection = TextDirection.Content))
                }
            }
        }
    }
}

/** The thumbnail, figures, chart, connections and part map of one download; scrolls. */
@Composable
fun DetailsBody(d: Download, live: Live?, wide: Boolean, modifier: Modifier = Modifier) {
    var section by remember { mutableStateOf(Section.STATUS) }
    val snapshot = live?.snapshot
    val connections = if (d.status == Status.ACTIVE) snapshot?.connections.orEmpty() else emptyList()
    val p = LocalPalette.current
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Summary(d, wide)
        d.error?.takeIf { d.status != Status.COMPLETED }?.let {
            Text(it, Modifier.fillMaxWidth().neon(accent = p.red).padding(8.dp), fontSize = 12.sp, color = p.red)
        }
        d.warning?.let { Text(it, Modifier.fillMaxWidth().neon(accent = p.yellow).padding(8.dp), fontSize = 12.sp, color = p.yellow) }
        Sections(section, connections.size) { section = it }
        when (section) {
            Section.STATUS -> {
                SpeedPanel(d, live)
                Figures(d, live)
                ConnectionTable(connections, d.downloadedBytes, 4, snapshot?.peers)
                Parts(d, live, 4)
            }
            Section.PARTS -> Parts(d, live, 14)
            Section.CONNECTIONS -> ConnectionTable(connections, d.downloadedBytes, Int.MAX_VALUE, snapshot?.peers)
            Section.INFO -> Column(Modifier.fillMaxWidth().neon().padding(12.dp)) { Facts(d) }
        }
    }
}

@Composable
private fun RowScope.ActionButton(
    icon: ImageVector,
    label: String,
    accent: Color?,
    enabled: Boolean,
    sideBySide: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val modifier = Modifier.weight(1f).height(if (sideBySide) 52.dp else 58.dp).alpha(if (enabled) 1f else 0.35f)
        .neon(accent = accent, lit = accent != null && enabled).clickable(enabled = enabled, onClick = onClick).padding(4.dp)
    val tint = accent ?: p.text
    if (sideBySide) {
        Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
            Text(label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Speed limit, connections, priority, and the five actions under the design's details. */
@Composable
fun DetailsControls(d: Download, controller: Controller, ui: UiState, actions: Actions) {
    val p = LocalPalette.current
    val done = d.status == Status.COMPLETED
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonDropdown(
                tr("Priority", "أولوية التنزيل"), Icons.Rounded.Layers, d.priority, Priority.values().reversed(),
                { it.label() }, Modifier.weight(1f), enabled = !done,
            ) { value -> controller.run { setPriority(d.id, value) } }
            NeonDropdown(
                tr("Connections", "تحديد الاتصالات"), Icons.Rounded.Tune, d.connections, connectionChoices,
                { it.toString() }, Modifier.weight(1f), enabled = !done && d.kind == Kind.FILE,
            ) { value -> controller.run { setConnections(d.id, value) } }
            NeonDropdown(
                tr("Speed limit", "حد السرعة"), Icons.Rounded.Speed, d.speedLimit, speedLimits,
                ::limitLabel, Modifier.weight(1f), enabled = !done,
            ) { value -> controller.run { setSpeedLimit(d.id, value) } }
        }
        KeepLeftToRight {
            BoxWithConstraints {
                val sideBySide = maxWidth >= 600.dp
                val running = d.status.isRunningOrPending || d.status == Status.SCHEDULED
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionButton(Icons.Rounded.Description, tr("Properties", "خصائص"), null, true, false) { ui.sheet = Sheet.Properties(d.id) }
                    ActionButton(Icons.Rounded.FolderOpen, tr("Folder", "فتح المجلد"), null, true, false) { actions.openFolder(d) }
                    ActionButton(Icons.Rounded.Close, tr("Cancel", "إلغاء"), p.red, !done && d.status != Status.CANCELLED, sideBySide) {
                        ui.sheet = Sheet.Cancel(d.id)
                    }
                    ActionButton(Icons.Rounded.Pause, tr("Pause", "إيقاف مؤقت"), p.cyan, !done && running, sideBySide) {
                        controller.run { pause(d.id) }
                    }
                    if (done) {
                        ActionButton(Icons.Rounded.PlayArrow, tr("Open", "فتح"), p.cyan, true, sideBySide) { actions.open(d) }
                    } else {
                        val resumable = d.status.isStopped || d.status == Status.SCHEDULED || d.status == Status.WAITING_RETRY
                        ActionButton(Icons.Rounded.PlayArrow, tr("Resume", "استكمال"), p.cyan, resumable, sideBySide) {
                            controller.run { resume(d.id) }
                        }
                    }
                }
            }
        }
    }
}
