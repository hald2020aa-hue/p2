package io.github.hald2020aa.mdm.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.Storage
import io.github.hald2020aa.mdm.core.AppState
import io.github.hald2020aa.mdm.core.Language
import io.github.hald2020aa.mdm.core.Priority
import io.github.hald2020aa.mdm.core.SearchEngine
import io.github.hald2020aa.mdm.core.Settings
import io.github.hald2020aa.mdm.core.ThemeStyle

@Composable
private fun Group(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().neon().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = p.cyan)
            Spacer(Modifier.width(8.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        content()
    }
}

@Composable
private fun SwitchRow(label: String, hint: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp)
            if (hint != null) Text(hint, fontSize = 11.sp, color = LocalPalette.current.dim)
        }
        Switch(checked, onChange)
    }
}

/** A text setting saved when the field loses the change (every keystroke is validated by the caller). */
@Composable
private fun TextSetting(label: String, value: String, placeholder: String? = null, check: (String) -> Boolean = { true }, onSave: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    val valid = check(text)
    Field(text, { text = it; if (check(it)) onSave(it.trim()) }, label, technical = true, placeholder = placeholder)
    if (!valid) Text(tr("Not valid", "غير صالح"), color = LocalPalette.current.red, fontSize = 11.sp)
}

private fun proxyOk(text: String): Boolean {
    if (text.isBlank()) return true
    val uri = runCatching { Uri.parse(text.trim()) }.getOrNull() ?: return false
    return uri.scheme in setOf("http", "https", "socks5") && !uri.host.isNullOrEmpty()
}

private val concurrentChoices = (1..10).toList()
private val retryChoices = listOf(0, 1, 3, 5, 10, 20)
private val timeoutChoices = listOf(10, 20, 30, 60, 120)
private val globalLimits = listOf(0L, 256L shl 10, 1L shl 20, 2L shl 20, 5L shl 20, 10L shl 20, 20L shl 20)

@Composable
fun SettingsScreen(state: AppState, controller: Controller, ui: UiState) {
    val context = LocalContext.current
    val p = LocalPalette.current
    val s = state.settings
    fun change(f: (Settings) -> Settings) = controller.updateSettings(f)

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }.onFailure { context.toast(tr("The folder can't be kept", "تعذر الاحتفاظ بصلاحية المجلد")) }
                .onSuccess { change { it.copy(treeUri = uri.toString()) } }
        }
    }
    val folderName = if (s.treeUri.isEmpty()) "Download/MisterDownloadManager"
    else runCatching { DocumentFile.fromTreeUri(context, Uri.parse(s.treeUri))?.name }.getOrNull() ?: s.treeUri
    var cleared by remember { mutableStateOf(false) }

    Page(tr("Settings", "الإعدادات"), onBack = { ui.settings = false }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Group(Icons.Rounded.Folder, tr("Storage", "التخزين")) {
                Text(tr("Download folder", "مجلد التنزيل"), fontSize = 12.sp, color = p.cyan)
                Text(folderName, fontSize = 13.sp, style = LocalTextStyle.current.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton(tr("Choose folder", "اختيار مجلد"), Modifier.weight(1f), Icons.Rounded.FolderOpen) { pickFolder.launch(null) }
                    if (s.treeUri.isNotEmpty()) NeonButton(tr("Use default", "الافتراضي"), Modifier.weight(1f), Icons.Rounded.Restore) { change { it.copy(treeUri = "") } }
                }
                Text(
                    tr(
                        "Applies to new downloads. A chosen folder is filled when a download completes.",
                        "ينطبق على التنزيلات الجديدة. يُنقل الملف إلى المجلد المختار عند اكتمال التنزيل.",
                    ),
                    fontSize = 11.sp, color = p.dim,
                )
            }
            Group(Icons.Rounded.Speed, tr("Downloads", "التنزيل")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonDropdown(tr("At the same time", "تنزيلات متزامنة"), Icons.Rounded.Layers, s.maxConcurrent, concurrentChoices, { it.toString() }, Modifier.weight(1f)) { v -> change { it.copy(maxConcurrent = v) } }
                    NeonDropdown(tr("Connections each", "اتصالات لكل ملف"), Icons.Rounded.Tune, s.connections, connectionChoices, { it.toString() }, Modifier.weight(1f)) { v -> change { it.copy(connections = v) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonDropdown(tr("Total speed limit", "حد السرعة الكلي"), Icons.Rounded.Speed, s.globalSpeedLimit, (globalLimits + s.globalSpeedLimit).distinct().sorted(), ::limitLabel, Modifier.weight(1f)) { v -> change { it.copy(globalSpeedLimit = v) } }
                    NeonDropdown(tr("Default priority", "الأولوية الافتراضية"), Icons.Rounded.Layers, s.defaultPriority, Priority.values().reversed(), { it.label() }, Modifier.weight(1f)) { v -> change { it.copy(defaultPriority = v) } }
                }
                NeonDropdown(tr("Connection timeout (seconds)", "مهلة الاتصال (ثوانٍ)"), Icons.Rounded.Timer, s.connectTimeoutSeconds, (timeoutChoices + s.connectTimeoutSeconds).distinct().sorted(), { it.toString() }, Modifier.fillMaxWidth()) { v -> change { it.copy(connectTimeoutSeconds = v) } }
                SwitchRow(tr("Resume after restart", "الاستئناف بعد إعادة التشغيل"), tr("Unfinished downloads start again when the app opens", "تبدأ التنزيلات غير المكتملة عند فتح التطبيق"), s.autoResume) { v -> change { it.copy(autoResume = v) } }
                SwitchRow(tr("Retry automatically", "إعادة المحاولة تلقائياً"), tr("After network or server errors, with growing delays", "بعد أخطاء الشبكة والخادم، بفواصل متزايدة"), s.autoRetry) { v -> change { it.copy(autoRetry = v) } }
                if (s.autoRetry) {
                    NeonDropdown(tr("Retries", "عدد المحاولات"), Icons.Rounded.Refresh, s.maxRetries, (retryChoices + s.maxRetries).distinct().sorted(), { it.toString() }, Modifier.fillMaxWidth()) { v -> change { it.copy(maxRetries = v) } }
                }
            }
            Group(Icons.Rounded.SignalCellularAlt, tr("Network", "الشبكة")) {
                SwitchRow(tr("Download on Wi‑Fi", "التنزيل عبر Wi‑Fi"), checked = s.allowWifi) { v -> change { it.copy(allowWifi = v) } }
                SwitchRow(tr("Download on mobile data", "التنزيل عبر بيانات الجوال"), tr("Off = downloads wait for Wi‑Fi", "إيقاف = تنتظر التنزيلات شبكة Wi‑Fi"), s.allowMobile) { v -> change { it.copy(allowMobile = v) } }
                if (!s.allowWifi && !s.allowMobile) Text(tr("Both are off: nothing will download.", "كلاهما متوقف: لن يتم تنزيل شيء."), color = p.yellow, fontSize = 12.sp)
                TextSetting(tr("Proxy (http://host:port or socks5://host:port)", "الوكيل (http://host:port أو socks5://host:port)"), s.proxy, "http://127.0.0.1:8080", ::proxyOk) { v -> change { it.copy(proxy = v) } }
                TextSetting(tr("User-Agent (empty = automatic)", "User-Agent (فارغ = تلقائي)"), s.userAgent) { v -> change { it.copy(userAgent = v) } }
            }
            Group(Icons.Rounded.Notifications, tr("Notifications", "الإشعارات")) {
                SwitchRow(tr("Show notifications", "إظهار الإشعارات"), tr("Progress with pause and cancel, and results", "التقدم مع الإيقاف والإلغاء، والنتائج"), s.notifications) { v -> change { it.copy(notifications = v) } }
                NeonButton(tr("System notification settings", "إعدادات إشعارات النظام"), Modifier.fillMaxWidth(), Icons.Rounded.Settings) {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            Group(Icons.Rounded.Palette, tr("Appearance", "المظهر")) {
                Text(tr("Language", "اللغة"), fontSize = 12.sp, color = p.cyan)
                Choices(Language.values().toList(), s.language, {
                    when (it) {
                        Language.SYSTEM -> tr("System", "لغة النظام")
                        Language.ARABIC -> "العربية"
                        Language.ENGLISH -> "English"
                    }
                }) { v -> change { it.copy(language = v) } }
                Text(tr("Theme", "الثيم"), fontSize = 12.sp, color = p.cyan)
                Choices(ThemeStyle.values().toList(), s.theme, { if (it == ThemeStyle.NEON) tr("Neon", "نيون") else tr("Pure black (AMOLED)", "أسود نقي (AMOLED)") }) { v -> change { it.copy(theme = v) } }
                SwitchRow(tr("Neon glow", "توهج النيون"), checked = s.glow) { v -> change { it.copy(glow = v) } }
                SwitchRow(tr("Compact download list", "قائمة تنزيلات مضغوطة"), checked = s.compactList) { v -> change { it.copy(compactList = v) } }
            }
            Group(Icons.Rounded.Language, tr("Browser", "المتصفح")) {
                Text(tr("Search engine", "محرك البحث"), fontSize = 12.sp, color = p.cyan)
                Choices(SearchEngine.values().toList(), s.searchEngine, { it.label() }) { v -> change { it.copy(searchEngine = v) } }
                TextSetting(tr("Home page (empty = start page)", "الصفحة الرئيسية (فارغ = صفحة البداية)"), s.homePage, "https://") { v -> change { it.copy(homePage = v) } }
                SwitchRow("JavaScript", checked = s.javaScript) { v -> change { it.copy(javaScript = v) } }
                SwitchRow(tr("Third-party cookies", "كوكيز الأطراف الثالثة"), checked = s.thirdPartyCookies) { v -> change { it.copy(thirdPartyCookies = v) } }
                NeonButton(if (cleared) tr("Cleared", "تم المسح") else tr("Clear cookies and site data", "مسح الكوكيز وبيانات المواقع"), Modifier.fillMaxWidth(), Icons.Rounded.DeleteSweep, accent = p.red) {
                    clearBrowsingData(context)
                    cleared = true
                }
            }
            Group(Icons.Rounded.Info, tr("About", "حول")) {
                NeonButton(tr("About, license and credits", "حول التطبيق والرخصة والإسناد"), Modifier.fillMaxWidth(), Icons.Rounded.Info) { ui.sheet = Sheet.About }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
