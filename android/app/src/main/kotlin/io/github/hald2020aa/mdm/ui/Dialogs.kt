package io.github.hald2020aa.mdm.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.documentfile.provider.DocumentFile
import io.github.hald2020aa.mdm.BuildConfig
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.NativeEngine
import io.github.hald2020aa.mdm.core.AddResult
import io.github.hald2020aa.mdm.core.AppState
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Format
import io.github.hald2020aa.mdm.core.Links
import io.github.hald2020aa.mdm.core.NewDownload
import io.github.hald2020aa.mdm.core.Priority
import io.github.hald2020aa.mdm.core.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Calendar

fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

fun clipboardText(context: Context): String =
    context.getSystemService(ClipboardManager::class.java).primaryClip
        ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()

fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", text))
    context.toast(tr("Copied", "تم النسخ"))
}

/** The next time the clock shows hour:minute. */
fun nextTime(hour: Int, minute: Int, now: Long = System.currentTimeMillis()): Long =
    Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis

private fun report(context: Context, ui: UiState, result: AddResult) {
    when (result) {
        is AddResult.Added -> {
            ui.pick(Filter.ALL)
            ui.selected = result.id
            ui.tab = Tab.DOWNLOADS
        }
        is AddResult.Duplicate -> {
            context.toast(tr("This link is already in the list", "هذا الرابط موجود في القائمة"))
            ui.pick(Filter.ALL)
            ui.selected = result.id
            ui.tab = Tab.DOWNLOADS
        }
        is AddResult.Invalid -> context.toast(tr("This address is not supported", "هذا الرابط غير مدعوم"))
    }
}

/** Copies a .torrent into the app and adds it. The same file twice is one download. */
suspend fun addTorrentFile(context: Context, controller: Controller, ui: UiState, uri: Uri) {
    val added = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri).use { input ->
                checkNotNull(input)
                val data = input.readNBytesCompat(MAX_TORRENT + 1)
                check(data.size <= MAX_TORRENT && data.firstOrNull() == 'd'.code.toByte())
                data
            }
            val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
            val folder = File(context.filesDir, "torrent-in").apply { mkdirs() }
            val copy = File(folder, "$hash.torrent").apply { writeBytes(bytes) }
            val name = runCatching { DocumentFile.fromSingleUri(context, uri)?.name }.getOrNull() ?: uri.lastPathSegment ?: "torrent"
            NewDownload(url = copy.path, fileName = name.removeSuffix(".torrent"), torrent = true)
        }
    }
    added.onSuccess { request -> controller.add(request) { report(context, ui, it) } }
        .onFailure { context.toast(tr("This is not a readable torrent file", "هذا ليس ملف تورنت صالحاً")) }
}

private const val MAX_TORRENT = 10 * 1024 * 1024

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(1 shl 16)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

/** Every dialog of the app: the same card, border and buttons as the screens. */
@Composable
fun NeonDialog(
    title: String,
    icon: ImageVector,
    onDismiss: () -> Unit,
    confirm: String? = null,
    confirmEnabled: Boolean = true,
    danger: Boolean = false,
    onConfirm: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.Transparent, contentColor = p.text, modifier = Modifier.padding(16.dp).widthIn(max = 520.dp)) {
            Column(Modifier.fillMaxWidth().neon(accent = if (danger) p.red else p.cyan, radius = 20.dp).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = if (danger) p.red else p.cyan)
                    Spacer(Modifier.width(8.dp))
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    NeonButton(if (confirm == null) tr("Close", "إغلاق") else tr("Cancel", "تراجع"), onClick = onDismiss)
                    if (confirm != null) {
                        NeonButton(confirm, accent = if (danger) p.red else p.cyan, enabled = confirmEnabled, onClick = onConfirm)
                    }
                }
            }
        }
    }
}

/** A text field; addresses and codes are always written left to right. */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    technical: Boolean = false,
    password: Boolean = false,
    number: Boolean = false,
    lines: Int = 1,
    placeholder: String? = null,
) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        singleLine = lines == 1,
        minLines = lines,
        maxLines = if (lines == 1) 1 else lines + 4,
        textStyle = LocalTextStyle.current.copy(textDirection = if (technical) TextDirection.Ltr else TextDirection.Content, fontSize = 13.sp),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                password -> KeyboardType.Password
                number -> KeyboardType.Number
                technical -> KeyboardType.Uri
                else -> KeyboardType.Text
            },
        ),
    )
}

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = onChange)
        Text(label, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    val p = LocalPalette.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option -> Chip(text(option), null, p.dim, option == selected) { onSelect(option) } }
    }
}

private enum class Start { NOW, LATER, AT, SCHEDULER }

private fun checksumLooksRight(text: String): Boolean {
    val value = text.trim().substringAfter(':').substringAfter('=').trim()
    return text.isBlank() || (value.length in setOf(8, 32, 40, 64, 128) && value.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddLinkDialog(sheet: Sheet.AddLink, state: AppState, controller: Controller, ui: UiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val close = { ui.sheet = null }
    fun header(name: String) = sheet.headers.entries.firstOrNull { it.key.equals(name, true) }?.value.orEmpty()

    var url by rememberSaveable { mutableStateOf(sheet.url) }
    var name by rememberSaveable { mutableStateOf(sheet.name) }
    var connections by rememberSaveable { mutableStateOf(state.settings.connections) }
    var priority by rememberSaveable { mutableStateOf(state.settings.defaultPriority) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var referer by rememberSaveable { mutableStateOf(header("Referer")) }
    var cookie by rememberSaveable { mutableStateOf(header("Cookie")) }
    var agent by rememberSaveable { mutableStateOf(header("User-Agent")) }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var checksum by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf(Start.NOW) }
    val time = rememberTimePickerState(is24Hour = true)
    var probing by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    fun headers(): Map<String, String> = buildMap {
        putAll(sheet.headers.filterKeys { k -> listOf("Referer", "Cookie", "User-Agent").none { k.equals(it, true) } })
        if (referer.isNotBlank()) put("Referer", referer.trim())
        if (cookie.isNotBlank()) put("Cookie", cookie.trim())
        if (agent.isNotBlank()) put("User-Agent", agent.trim())
        if (user.isNotBlank()) {
            put("Authorization", "Basic " + Base64.encodeToString("$user:$password".toByteArray(), Base64.NO_WRAP))
        }
    }

    val address = url.trim()
    val valid = Links.isSupported(address)

    NeonDialog(
        tr("Add link", "إضافة رابط"), Icons.Rounded.AddLink, close,
        confirm = tr("Add", "إضافة"),
        confirmEnabled = valid && checksumLooksRight(checksum),
        onConfirm = {
            val request = NewDownload(
                url = address,
                fileName = name.trim().ifEmpty { null },
                headers = headers(),
                checksum = checksum.trim(),
                connections = connections,
                priority = priority,
                startNow = start != Start.LATER,
                startAt = if (start == Start.AT) nextTime(time.hour, time.minute) else null,
                useScheduler = start == Start.SCHEDULER,
            )
            controller.add(request) { report(context, ui, it) }
            close()
        },
    ) {
        Field(url, { url = it; found = null }, tr("Address (HTTP, HTTPS, FTP or magnet)", "الرابط (HTTP أو HTTPS أو FTP أو magnet)"), technical = true)
        if (address.isNotEmpty() && !valid) Text(tr("This address is not supported", "هذا الرابط غير مدعوم"), color = p.red, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonButton(tr("Paste", "لصق"), Modifier.weight(1f), Icons.Rounded.ContentPaste) {
                val text = clipboardText(context)
                url = Links.extract(text).firstOrNull() ?: text.trim()
                found = null
            }
            NeonButton(
                if (probing) tr("Checking…", "جاري الفحص…") else tr("Check link", "فحص الرابط"),
                Modifier.weight(1f), Icons.Rounded.TravelExplore,
                enabled = valid && !probing && !Links.isMagnet(address),
            ) {
                probing = true
                val asked = address
                val sent = headers()
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { NativeEngine.probe(asked, sent, controller.settings) } }
                    probing = false
                    if (asked != url.trim()) return@launch
                    found = result.fold(
                        { probe ->
                            val size = probe.size?.let(Format::bytes) ?: tr("unknown size", "الحجم غير معروف")
                            val page = if (probe.webPage) "\n" + tr("This is a web page, not a file.", "هذا الرابط صفحة ويب وليس ملفاً.") else ""
                            "${probe.fileName}\n$size$page" to probe.webPage
                        },
                        { (it.message ?: tr("The server didn't answer", "لم يستجب الخادم")) to true },
                    )
                }
            }
        }
        found?.let { (text, warn) ->
            Text(text, Modifier.fillMaxWidth().neon(accent = if (warn) p.yellow else p.green).padding(8.dp), fontSize = 12.sp)
        }
        Field(name, { name = it }, tr("File name (optional)", "اسم الملف (اختياري)"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonDropdown(tr("Connections", "الاتصالات"), Icons.Rounded.Tune, connections, connectionChoices, { it.toString() }, Modifier.weight(1f)) { connections = it }
            NeonDropdown(tr("Priority", "الأولوية"), Icons.Rounded.Layers, priority, Priority.values().reversed(), { it.label() }, Modifier.weight(1f)) { priority = it }
        }
        Text(tr("Start", "البدء"), fontSize = 12.sp, color = p.cyan)
        Choices(Start.values().toList(), start, {
            when (it) {
                Start.NOW -> tr("Now", "الآن")
                Start.LATER -> tr("Later", "لاحقاً")
                Start.AT -> tr("At a time", "في وقت محدد")
                Start.SCHEDULER -> tr("With the scheduler", "مع المجدول")
            }
        }) { start = it }
        if (start == Start.AT) TimeInput(time)
        if (start == Start.SCHEDULER && !state.settings.scheduleEnabled) {
            Text(
                tr("The scheduler is off, so it will start now. Turn it on in the Scheduler tab.", "المجدول متوقف، لذا سيبدأ الآن. فعّله من تبويب الجدولة."),
                fontSize = 12.sp, color = p.yellow,
            )
        }
        CheckRow(tr("Advanced: login, cookies, checksum", "خيارات متقدمة: الدخول والكوكيز ورمز التحقق"), advanced) { advanced = it }
        if (advanced) {
            Field(referer, { referer = it }, "Referer", technical = true)
            Field(cookie, { cookie = it }, "Cookie", technical = true)
            Field(agent, { agent = it }, "User-Agent", technical = true)
            Field(user, { user = it }, tr("User name", "اسم المستخدم"), technical = true)
            Field(password, { password = it }, tr("Password", "كلمة المرور"), password = true)
            Field(checksum, { checksum = it }, tr("Checksum (MD5, SHA-1, SHA-256…)", "رمز التحقق (MD5 أو SHA-1 أو SHA-256…)"), technical = true)
            if (!checksumLooksRight(checksum)) Text(tr("That is not a checksum", "رمز التحقق غير صالح"), color = p.red, fontSize = 12.sp)
        }
    }
}

private fun batchLinks(text: String): Result<List<String>> = runCatching {
    val links = Links.extract(text).flatMap(Links::expandBatch).distinct()
    require(links.size <= Links.MAX_BATCH)
    links
}

@Composable
private fun BatchDialog(sheet: Sheet.Batch, controller: Controller, ui: UiState) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val close = { ui.sheet = null }
    var text by rememberSaveable { mutableStateOf(sheet.text) }
    var now by rememberSaveable { mutableStateOf(true) }
    var scheduled by rememberSaveable { mutableStateOf(false) }
    val links = remember(text) { batchLinks(text) }
    val list = links.getOrNull().orEmpty()
    NeonDialog(
        tr("Batch download", "تنزيل جماعي"), Icons.Rounded.Link, close,
        confirm = tr("Add ${list.size}", "إضافة (${list.size})"),
        confirmEnabled = list.isNotEmpty(),
        onConfirm = {
            var left = list.size
            var added = 0
            list.forEach { url ->
                controller.add(NewDownload(url = url, startNow = now, useScheduler = scheduled)) { result ->
                    if (result is AddResult.Added) added++
                    if (--left == 0) context.toast(tr("Added $added of ${list.size}", "أضيف $added من ${list.size}"))
                }
            }
            ui.pick(Filter.ALL)
            ui.tab = Tab.DOWNLOADS
            close()
        },
    ) {
        Text(
            tr("One link per line. Patterns work: file[1-20].zip, img[001-100].jpg, part[a-f].bin", "رابط في كل سطر. تعمل الأنماط: file[1-20].zip و img[001-100].jpg و part[a-f].bin"),
            fontSize = 12.sp, color = p.dim,
        )
        Field(text, { text = it }, tr("Links", "الروابط"), technical = true, lines = 5)
        NeonButton(tr("Paste", "لصق"), icon = Icons.Rounded.ContentPaste) {
            text = listOf(text, clipboardText(context)).filter { it.isNotBlank() }.joinToString("\n")
        }
        if (links.isFailure) {
            Text(tr("The pattern makes more than 1000 links or runs backwards", "النمط ينتج أكثر من 1000 رابط أو ترتيبه معكوس"), color = p.red, fontSize = 12.sp)
        } else if (list.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().neon().padding(8.dp)) {
                list.take(5).forEach {
                    Text(it, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
                }
                if (list.size > 5) Text("… +${list.size - 5}", fontSize = 11.sp, color = p.dim)
            }
        }
        CheckRow(tr("Start now", "ابدأ الآن"), now) { now = it }
        CheckRow(tr("Download only inside the scheduler's hours", "التنزيل ضمن ساعات المجدول فقط"), scheduled) { scheduled = it }
    }
}

@Composable
private fun TorrentDialog(controller: Controller, ui: UiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val close = { ui.sheet = null }
    var magnet by rememberSaveable { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            addTorrentFile(context, controller, ui, uri)
            close()
        }
    }
    NeonDialog(
        tr("Torrent", "تورنت"), Icons.Rounded.Hub, close,
        confirm = tr("Add magnet", "إضافة magnet"),
        confirmEnabled = Links.isMagnet(magnet) && Links.isSupported(magnet),
        onConfirm = {
            controller.add(NewDownload(url = magnet.trim())) { report(context, ui, it) }
            close()
        },
    ) {
        Field(magnet, { magnet = it }, tr("Magnet link", "رابط magnet"), technical = true)
        NeonButton(tr("Paste", "لصق"), icon = Icons.Rounded.ContentPaste) { magnet = clipboardText(context).trim() }
        NeonButton(tr("Choose a .torrent file", "اختيار ملف ‎.torrent"), Modifier.fillMaxWidth(), Icons.Rounded.FileOpen, accent = p.purple) {
            pick.launch(arrayOf("application/x-bittorrent", "application/octet-stream"))
        }
        Text(
            tr("A torrent stops when it is complete; this app does not seed.", "يتوقف التورنت عند اكتماله؛ هذا التطبيق لا يقوم بالمشاركة (seeding)."),
            fontSize = 12.sp, color = p.dim,
        )
    }
}

@Composable
private fun VideoDialog(ui: UiState) {
    val p = LocalPalette.current
    val close = { ui.sheet = null }
    NeonDialog(tr("Video and audio", "الفيديو والصوت"), Icons.Rounded.SmartDisplay, close) {
        Text(
            tr(
                "Play a video in the built-in browser; whole video and audio files it loads appear here. Streaming sites such as YouTube are not supported.",
                "شغّل الفيديو في المتصفح المدمج، وستظهر هنا ملفات الفيديو والصوت الكاملة التي يحمّلها. مواقع البث مثل YouTube غير مدعومة.",
            ),
            fontSize = 12.sp, color = p.dim,
        )
        NeonButton(tr("Open the browser", "فتح المتصفح"), Modifier.fillMaxWidth(), Icons.Rounded.Language, accent = p.cyan) {
            close()
            ui.details = false
            ui.tab = Tab.BROWSER
        }
        if (ui.media.isEmpty()) Empty(Icons.Rounded.VideoLibrary, tr("Nothing found yet", "لم يُعثر على شيء بعد"))
        ui.media.forEach { media ->
            Row(Modifier.fillMaxWidth().neon().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Links.fileName(media.url), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(media.page, fontSize = 10.sp, color = p.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SquareButton(Icons.Rounded.FileDownload, tr("Download", "تنزيل"), tint = p.cyan) {
                    ui.sheet = Sheet.AddLink(media.url, headers = media.headers)
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(d: Download, controller: Controller, ui: UiState) {
    val context = LocalContext.current
    val close = { ui.sheet = null }
    var name by rememberSaveable { mutableStateOf(d.fileName) }
    NeonDialog(
        tr("Rename", "إعادة تسمية"), Icons.Rounded.DriveFileRenameOutline, close,
        confirm = tr("Rename", "تسمية"),
        confirmEnabled = Links.clean(name).isNotEmpty() && name != d.fileName,
        onConfirm = {
            controller.rename(d, name) { ok -> if (!ok) context.toast(tr("The file couldn't be renamed", "تعذرت إعادة التسمية")) }
            close()
        },
    ) { Field(name, { name = it }, tr("New name", "الاسم الجديد")) }
}

@Composable
private fun DeleteDialog(d: Download, controller: Controller, ui: UiState) {
    val close = { ui.sheet = null }
    var file by rememberSaveable { mutableStateOf(false) }
    val done = d.status == Status.COMPLETED
    NeonDialog(
        tr("Delete download", "حذف التنزيل"), Icons.Rounded.Delete, close,
        confirm = tr("Delete", "حذف"), danger = true,
        onConfirm = {
            controller.delete(d, file)
            if (ui.selected == d.id) ui.selected = null
            ui.details = false
            close()
        },
    ) {
        Text(d.fileName, fontSize = 13.sp)
        if (done) CheckRow(tr("Also delete the downloaded file", "حذف الملف المنزَّل أيضاً"), file) { file = it }
        else Text(tr("The partly downloaded data will be deleted.", "سيتم حذف البيانات المنزلة جزئياً."), fontSize = 12.sp, color = LocalPalette.current.dim)
    }
}

@Composable
private fun CancelDialog(d: Download, controller: Controller, ui: UiState) {
    val close = { ui.sheet = null }
    NeonDialog(
        tr("Cancel download", "إلغاء التنزيل"), Icons.Rounded.Close, close,
        confirm = tr("Cancel download", "إلغاء التنزيل"), danger = true,
        onConfirm = {
            controller.run { cancel(d.id) }
            close()
        },
    ) {
        Text(
            tr("The partly downloaded data of “${d.fileName}” will be deleted.", "سيتم حذف البيانات المنزلة جزئياً من «${d.fileName}»."),
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun AddressDialog(d: Download, controller: Controller, ui: UiState) {
    val close = { ui.sheet = null }
    var url by rememberSaveable { mutableStateOf(d.url) }
    NeonDialog(
        tr("Change address", "تغيير الرابط"), Icons.Rounded.Link, close,
        confirm = tr("Save and resume", "حفظ واستئناف"),
        confirmEnabled = Links.isSupported(url.trim()) && !Links.isMagnet(url),
        onConfirm = {
            val next = url.trim()
            controller.run { if (setAddress(d.id, next)) resume(d.id) }
            close()
        },
    ) {
        Text(
            tr("For an expired link. The downloaded part is kept if the new link gives the same file.", "للرابط المنتهي. يبقى الجزء المنزَّل إذا كان الرابط الجديد للملف نفسه."),
            fontSize = 12.sp, color = LocalPalette.current.dim,
        )
        Field(url, { url = it }, tr("New address", "الرابط الجديد"), technical = true, lines = 3)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDialog(d: Download, controller: Controller, ui: UiState) {
    val close = { ui.sheet = null }
    val time = rememberTimePickerState(is24Hour = true)
    NeonDialog(
        tr("Schedule start", "جدولة البدء"), Icons.Rounded.Schedule, close,
        confirm = tr("Schedule", "جدولة"),
        onConfirm = {
            val at = nextTime(time.hour, time.minute)
            controller.run { schedule(d.id, at) }
            close()
        },
    ) {
        Text(d.fileName, fontSize = 13.sp)
        Text(tr("Start at (today, or tomorrow if that time has passed)", "يبدأ عند (اليوم، أو غداً إن مضى الوقت)"), fontSize = 12.sp, color = LocalPalette.current.dim)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimeInput(time) }
    }
}

@Composable
private fun AboutDialog(ui: UiState) {
    val context = LocalContext.current
    val p = LocalPalette.current
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    val text by produceState("", shown) {
        val asset = shown
        value = if (asset == null) "" else withContext(Dispatchers.IO) {
            runCatching { context.assets.open(asset).bufferedReader().use { it.readText() } }.getOrDefault("")
        }
    }
    NeonDialog(tr("About", "حول التطبيق"), Icons.Rounded.Info, { ui.sheet = null }) {
        KeepLeftToRight {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo()
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Mister Download Manager", fontWeight = FontWeight.Bold)
                    Text("${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = p.dim)
                }
            }
        }
        Text(
            tr(
                "A native Android app built on the download engines of the open-source Mister Download Manager by Ahmed Nefzaoui and contributors. Free software under the GPL, version 3 or later.",
                "تطبيق Android أصلي مبني على محركات التنزيل في مشروع Mister Download Manager مفتوح المصدر لأحمد النفزاوي والمساهمين. برنامج حر برخصة GPL الإصدار 3 أو أحدث.",
            ),
            fontSize = 13.sp,
        )
        Text(
            "https://github.com/anefzaoui/misterdownloadmanager\nhttps://github.com/hald2020aa-hue/p2",
            fontSize = 12.sp, color = p.cyan, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonButton(tr("License", "الرخصة"), Modifier.weight(1f)) { shown = if (shown == "LICENSE") null else "LICENSE" }
            NeonButton(tr("Credits", "الإسناد"), Modifier.weight(1f)) {
                shown = if (shown == "ATTRIBUTION-UPSTREAM.md") null else "ATTRIBUTION-UPSTREAM.md"
            }
        }
        if (text.isNotEmpty()) Text(text, fontSize = 10.sp, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
    }
}

/** Draws whichever dialog is open. */
@Composable
fun Sheets(state: AppState, controller: Controller, ui: UiState) {
    val sheet = ui.sheet ?: return
    fun find(id: String) = state.downloads.firstOrNull { it.id == id }
    key(sheet) {
        when (sheet) {
            is Sheet.AddLink -> AddLinkDialog(sheet, state, controller, ui)
            is Sheet.Batch -> BatchDialog(sheet, controller, ui)
            Sheet.Torrent -> TorrentDialog(controller, ui)
            Sheet.Video -> VideoDialog(ui)
            Sheet.About -> AboutDialog(ui)
            is Sheet.Properties -> find(sheet.id)?.let { d ->
                val context = LocalContext.current
                NeonDialog(tr("Properties", "خصائص"), Icons.Rounded.Description, { ui.sheet = null }) {
                    Facts(d)
                    NeonButton(tr("Copy address", "نسخ الرابط"), icon = Icons.Rounded.ContentCopy) { copyText(context, d.url) }
                }
            }
            is Sheet.Rename -> find(sheet.id)?.let { RenameDialog(it, controller, ui) }
            is Sheet.Delete -> find(sheet.id)?.let { DeleteDialog(it, controller, ui) }
            is Sheet.Cancel -> find(sheet.id)?.let { CancelDialog(it, controller, ui) }
            is Sheet.Address -> find(sheet.id)?.let { AddressDialog(it, controller, ui) }
            is Sheet.Schedule -> find(sheet.id)?.let { ScheduleDialog(it, controller, ui) }
        }
    }
}
