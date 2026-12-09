package io.github.hald2020aa.mdm.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Links
import io.github.hald2020aa.mdm.core.PaneLayout
import kotlinx.coroutines.launch

/** The x of a vertical fold that splits the window (half-open book posture), in dp. */
@Composable
private fun rememberHinge(): Float? {
    val context = LocalContext.current
    val activity = context as? Activity ?: return null
    val density = LocalDensity.current
    val layout by remember(activity) { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity) }.collectAsState(null)
    val fold = layout?.displayFeatures?.filterIsInstance<FoldingFeature>()
        ?.firstOrNull { it.isSeparating && it.orientation == FoldingFeature.Orientation.VERTICAL } ?: return null
    return with(density) { fold.bounds.left.toDp().value }
}

@Composable
private fun BottomBar(ui: UiState, state: io.github.hald2020aa.mdm.core.AppState) {
    val p = LocalPalette.current
    val items = listOf<Triple<Tab, ImageVector, String>>(
        Triple(Tab.HOME, Icons.Rounded.Home, tr("Home", "الرئيسية")),
        Triple(Tab.BROWSER, Icons.Rounded.Language, tr("Browser", "المتصفح")),
        Triple(Tab.DOWNLOADS, Icons.Rounded.FileDownload, tr("Downloads", "التنزيلات")),
        Triple(Tab.SCHEDULER, Icons.Rounded.EventAvailable, tr("Scheduler", "الجدولة")),
        Triple(Tab.FILES, Icons.Rounded.Folder, tr("Files", "الملفات")),
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).neon(radius = 22.dp).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { (tab, icon, label) ->
            val chosen = ui.tab == tab
            Column(
                Modifier.weight(1f).then(if (chosen) Modifier.neon(lit = true, radius = 14.dp) else Modifier.clip14())
                    .clickable { ui.tab = tab; ui.details = false }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, null, Modifier.size(24.dp), tint = if (chosen) p.cyan else p.text)
                Text(label, fontSize = 11.sp, maxLines = 1, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

private fun Modifier.clip14() = this.then(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)))

@Composable
private fun PhoneDetails(d: Download, state: io.github.hald2020aa.mdm.core.AppState, controller: Controller, ui: UiState, actions: Actions) {
    Page(tr("Download details", "تفاصيل التنزيل"), onBack = { ui.details = false }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailsBody(d, state.live[d.id], wide = false, Modifier.weight(1f))
            DetailsControls(d, controller, ui, actions)
        }
    }
}

/** Chooses between the phone design and the two-pane design from the window the app has now. */
@Composable
fun Root(controller: Controller, intent: Intent?, consume: () -> Unit) {
    val context = LocalContext.current
    val state by controller.state.collectAsState()
    val ui = rememberSaveable(saver = UiState.saver) { UiState() }
    val actions = remember(controller) { Actions(context, controller, ui) }
    val scope = rememberCoroutineScope()
    val hinge = rememberHinge()
    val p = LocalPalette.current

    // Links, magnets and torrents sent to the app.
    LaunchedEffect(intent) {
        val i = intent ?: return@LaunchedEffect
        consume()
        when {
            i.action == Intent.ACTION_SEND -> {
                val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val links = Links.extract(text)
                when {
                    links.size == 1 -> ui.sheet = Sheet.AddLink(links[0])
                    links.size > 1 -> ui.sheet = Sheet.Batch(links.joinToString("\n"))
                    else -> context.toast(tr("No link found in what was shared", "لا يوجد رابط فيما تمت مشاركته"))
                }
            }
            i.action == Intent.ACTION_VIEW && i.data?.scheme == "magnet" -> ui.sheet = Sheet.AddLink(i.dataString.orEmpty())
            i.action == Intent.ACTION_VIEW && i.data != null -> scope.launch { addTorrentFile(context, controller, ui, i.data!!) }
        }
    }
    // The selected file must exist; otherwise the details close.
    LaunchedEffect(state.downloads, ui.selected) {
        if (ui.selected != null && state.downloads.none { it.id == ui.selected }) {
            ui.selected = null
            ui.details = false
        }
    }
    BackHandler {
        if (!ui.back()) (context as? Activity)?.moveTaskToBack(true)
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(p.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val windowHeight = maxHeight
        val layout = PaneLayout.of(maxWidth.value, maxHeight.value, hinge)
        val selected = state.downloads.firstOrNull { it.id == ui.selected }
        Box(Modifier.fillMaxSize().background(
            androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(p.cyan.copy(alpha = if (p.glow) 0.07f else 0f), androidx.compose.ui.graphics.Color.Transparent),
                radius = 1200f,
            ),
        )) {
            when {
                ui.settings -> SettingsScreen(state, controller, ui)
                !layout.twoPane && ui.details && selected != null -> PhoneDetails(selected, state, controller, ui, actions)
                else -> Column(Modifier.fillMaxSize()) {
                    val inner = ui.tab
                    if (inner == Tab.BROWSER) {
                        Box(Modifier.weight(1f)) { BrowserScreen(state.settings, ui, onBack = { ui.tab = Tab.DOWNLOADS }) }
                    } else {
                        Header(ui, controller, wide = layout.twoPane)
                        Box(Modifier.weight(1f)) {
                            when (inner) {
                                Tab.HOME -> HomeScreen(state, ui)
                                Tab.SCHEDULER -> SchedulerScreen(state, controller, ui)
                                Tab.FILES -> FilesScreen(state, ui, controller)
                                else -> if (layout.twoPane) TwoPane(state, controller, ui, actions, layout.listWidthDp.dp, windowHeight)
                                else DownloadsTab(state, controller, ui, actions)
                            }
                        }
                    }
                    if (!layout.twoPane) BottomBar(ui, state)
                }
            }
        }
    }
    Sheets(state, controller, ui)
}
