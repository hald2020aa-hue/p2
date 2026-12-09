package io.github.hald2020aa.mdm.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.hald2020aa.mdm.core.Links
import io.github.hald2020aa.mdm.core.SearchEngine
import io.github.hald2020aa.mdm.core.Settings

/** One browser tab. The WebView is made when the tab is first shown. */
class BrowserTab(initial: String) {
    var url by mutableStateOf(initial)
    var title by mutableStateOf("")
    var progress by mutableIntStateOf(100)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var view: WebView? = null
}

class Browser(addresses: List<String>, current: Int) {
    val tabs = mutableStateListOf<BrowserTab>().apply { addAll(addresses.ifEmpty { listOf("") }.map(::BrowserTab)) }
    var current by mutableIntStateOf(current.coerceIn(0, (addresses.size - 1).coerceAtLeast(0)))
    val tab get() = tabs[current.coerceIn(0, tabs.lastIndex)]

    fun addresses() = tabs.map { it.url }

    fun open(url: String = "") {
        tabs.add(BrowserTab(url))
        current = tabs.lastIndex
    }

    fun close(index: Int) {
        tabs[index].view?.destroyNow()
        tabs.removeAt(index)
        if (tabs.isEmpty()) tabs.add(BrowserTab(""))
        if (current >= index && current > 0) current--
        current = current.coerceIn(0, tabs.lastIndex)
    }

    fun load(url: String) {
        tab.url = url
        tab.view?.loadUrl(url)
    }

    fun home() {
        val t = tab
        t.view?.destroyNow()
        t.view = null
        t.url = ""
        t.title = ""
        t.canBack = false
        t.canForward = false
        t.progress = 100
    }

    fun destroy() {
        tabs.forEach { it.view?.destroyNow(); it.view = null }
    }
}

private fun WebView.destroyNow() {
    (parent as? ViewGroup)?.removeView(this)
    stopLoading()
    destroy()
}

/** Cookies, site storage and cache. */
fun clearBrowsingData(context: Context) {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
    WebView(context).apply { clearCache(true); destroy() }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configure(view: WebView, settings: Settings) {
    view.settings.javaScriptEnabled = settings.javaScript
    view.settings.userAgentString = settings.userAgent.ifEmpty { WebSettings.getDefaultUserAgent(view.context) }
    CookieManager.getInstance().setAcceptThirdPartyCookies(view, settings.thirdPartyCookies)
}

/** What the engine must send to get what the page got. */
private fun headersFor(url: String, agent: String?, referer: String?): Map<String, String> = buildMap {
    CookieManager.getInstance().getCookie(url)?.let { put("Cookie", it) }
    if (!agent.isNullOrEmpty()) put("User-Agent", agent)
    if (!referer.isNullOrEmpty() && referer.startsWith("http")) put("Referer", referer)
}

private fun makeView(context: Context, tab: BrowserTab, ui: UiState, settings: Settings): WebView = WebView(context).apply {
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    setBackgroundColor(android.graphics.Color.WHITE)
    this.settings.domStorageEnabled = true
    this.settings.allowFileAccess = false
    this.settings.allowContentAccess = false
    this.settings.useWideViewPort = true
    this.settings.loadWithOverviewMode = true
    this.settings.builtInZoomControls = true
    this.settings.displayZoomControls = false
    configure(this, settings)
    val main = Handler(Looper.getMainLooper())

    fun sync(view: WebView) {
        view.url?.let { tab.url = it }
        tab.canBack = view.canGoBack()
        tab.canForward = view.canGoForward()
    }

    webViewClient = object : WebViewClient() {
        // The page's address as last seen on the main thread, for the loader's thread.
        @Volatile private var page = ""

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            return when {
                url.startsWith("http://") || url.startsWith("https://") -> false
                Links.isMagnet(url) -> { ui.sheet = Sheet.AddLink(url); true }
                else -> {
                    view.context.toast(tr("This kind of link can't be opened here", "لا يمكن فتح هذا النوع من الروابط هنا"))
                    true
                }
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            page = url
            sync(view)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            page = url
            sync(view)
        }

        override fun onPageFinished(view: WebView, url: String) = sync(view)

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (request.method == "GET" && Links.isDirectMedia(url)) {
                val from = page
                val agent = request.requestHeaders["User-Agent"]
                val referer = request.requestHeaders["Referer"] ?: from
                main.post {
                    if (ui.media.none { it.url == url }) {
                        ui.media.add(0, Media(url, from, headersFor(url, agent, referer)))
                        while (ui.media.size > 50) ui.media.removeAt(ui.media.lastIndex)
                    }
                }
            }
            // The page loads it as usual.
            return null
        }
        // Certificate errors are left to WebView, which refuses the page.
    }

    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tab.progress = newProgress
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            tab.title = title.orEmpty()
        }
    }

    setDownloadListener { url, userAgent, _, _, _ ->
        if (url.startsWith("http://") || url.startsWith("https://")) {
            ui.sheet = Sheet.AddLink(url, headers = headersFor(url, userAgent, this.url))
        } else {
            context.toast(tr("This file is made inside the page and can't be sent to the manager", "هذا الملف يُنشأ داخل الصفحة ولا يمكن إرساله للمدير"))
        }
    }

    setOnLongClickListener {
        val hit = hitTestResult
        val link = hit.extra
        val kind = hit.type
        if (link != null && link.startsWith("http") &&
            (kind == WebView.HitTestResult.SRC_ANCHOR_TYPE || kind == WebView.HitTestResult.IMAGE_TYPE ||
                kind == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
        ) {
            ui.sheet = Sheet.AddLink(link, headers = headersFor(link, this.settings.userAgentString, this.url))
            true
        } else false
    }
}

@Composable
private fun StartPage(settings: Settings, onGo: (String) -> Unit) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Logo(72.dp)
        Text(tr("MDM Browser", "متصفح MDM"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        val go = { if (query.isNotBlank()) onGo(Links.address(query, settings.searchEngine)) }
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().widthIn(max = 520.dp), singleLine = true,
            placeholder = { Text(tr("Search or type an address", "ابحث أو اكتب عنواناً")) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = p.cyan) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }),
        )
        NeonButton(tr("Go", "انتقال"), accent = p.cyan, enabled = query.isNotBlank(), onClick = go)
        Text(
            tr(
                "Downloads you tap are sent to the manager with the site's cookies. Long-press a link to download it.",
                "التنزيلات التي تضغطها تُرسل للمدير مع كوكيز الموقع. اضغط مطولاً على أي رابط لتنزيله.",
            ),
            fontSize = 12.sp, color = p.dim, textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun BrowserScreen(settings: Settings, ui: UiState, onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val p = LocalPalette.current
    val browser = ui.browser
    val tab = browser.tab
    var typed by remember { mutableStateOf(tab.url) }
    var editing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var tabsMenu by remember { mutableStateOf(false) }

    LaunchedEffect(tab, tab.url, editing) { if (!editing) typed = tab.url }
    LaunchedEffect(settings.javaScript, settings.userAgent, settings.thirdPartyCookies) {
        browser.tabs.forEach { t -> t.view?.let { configure(it, settings) } }
    }
    // A new tab opens the home page, when one is set.
    LaunchedEffect(tab) {
        if (tab.url.isEmpty() && settings.homePage.isNotBlank()) tab.url = Links.address(settings.homePage, settings.searchEngine)
    }
    BackHandler(enabled = tab.canBack && ui.sheet == null) { tab.view?.goBack() }

    fun go() {
        if (typed.isBlank()) return
        browser.load(Links.address(typed, settings.searchEngine))
        editing = false
        focus.clearFocus()
    }

    Column(Modifier.fillMaxSize()) {
        KeepLeftToRight {
            Row(Modifier.fillMaxWidth().padding(6.dp).neon().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack, Modifier.size(40.dp)) { Icon(Icons.Rounded.Close, tr("Close browser", "إغلاق المتصفح"), tint = p.purple) }
                }
                IconButton(onClick = { tab.view?.goBack() }, Modifier.size(40.dp), enabled = tab.canBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Back", "رجوع"))
                }
                IconButton(onClick = { tab.view?.goForward() }, Modifier.size(40.dp), enabled = tab.canForward) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, tr("Forward", "تقدم"))
                }
                val loading = tab.progress < 100
                IconButton(
                    onClick = { if (loading) { tab.view?.stopLoading(); tab.progress = 100 } else tab.view?.reload() },
                    Modifier.size(40.dp), enabled = tab.view != null,
                ) { Icon(if (loading) Icons.Rounded.Close else Icons.Rounded.Refresh, tr("Reload", "إعادة تحميل"), tint = p.cyan) }
                Spacer(Modifier.weight(1f))
                BadgedBox(badge = { if (ui.media.isNotEmpty()) androidx.compose.material3.Badge { Text(ui.media.size.toString()) } }) {
                    IconButton(onClick = { ui.sheet = Sheet.Video }, Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.VideoLibrary, tr("Media found", "الوسائط المكتشفة"), tint = p.purple)
                    }
                }
                Box {
                    TextButton(onClick = { tabsMenu = true }) {
                        Text("${browser.tabs.size}", Modifier.neon(radius = 6.dp).padding(horizontal = 8.dp, vertical = 2.dp), color = p.text)
                    }
                    DropdownMenu(expanded = tabsMenu, onDismissRequest = { tabsMenu = false }) {
                        browser.tabs.forEachIndexed { i, t ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        t.title.ifEmpty { t.url.ifEmpty { tr("New tab", "تبويب جديد") } },
                                        Modifier.widthIn(max = 220.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = if (i == browser.current) p.cyan else p.text,
                                    )
                                },
                                onClick = { browser.current = i; editing = false; tabsMenu = false },
                                trailingIcon = {
                                    IconButton(onClick = { browser.close(i); tabsMenu = false }) { Icon(Icons.Rounded.Close, tr("Close tab", "إغلاق التبويب")) }
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(tr("New tab", "تبويب جديد")) },
                            leadingIcon = { Icon(Icons.Rounded.Add, null) },
                            onClick = { browser.open(); editing = false; tabsMenu = false },
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }, Modifier.size(40.dp)) { Icon(Icons.Rounded.MoreVert, tr("More", "المزيد")) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        @Composable
                        fun item(label: String, enabled: Boolean = true, action: () -> Unit) =
                            DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = { menu = false; action() })
                        val web = tab.url.startsWith("http")
                        item(tr("Home", "الصفحة الرئيسية")) {
                            if (settings.homePage.isBlank()) browser.home() else browser.load(Links.address(settings.homePage, settings.searchEngine))
                        }
                        item(tr("Download this address", "تنزيل هذا العنوان"), web) {
                            ui.sheet = Sheet.AddLink(tab.url, headers = headersFor(tab.url, tab.view?.settings?.userAgentString, null))
                        }
                        item(tr("Copy address", "نسخ العنوان"), web) { copyText(context, tab.url) }
                    }
                }
            }
        }
        OutlinedTextField(
            typed, { typed = it },
            Modifier.fillMaxWidth().padding(horizontal = 6.dp).onFocusChanged { editing = it.isFocused },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 13.sp),
            placeholder = { Text(tr("Search or type an address", "ابحث أو اكتب عنواناً")) },
            leadingIcon = { Icon(if (tab.url.startsWith("https://")) Icons.Rounded.Lock else Icons.Rounded.Public, null, tint = p.cyan) },
            trailingIcon = {
                if (editing && typed.isNotEmpty()) IconButton(onClick = { typed = "" }) { Icon(Icons.Rounded.Close, tr("Clear", "مسح")) }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }),
        )
        Box(Modifier.fillMaxWidth().height(6.dp).padding(top = 3.dp)) {
            if (tab.progress < 100) LinearProgressIndicator(progress = { tab.progress / 100f }, Modifier.fillMaxSize())
        }
        if (tab.url.isEmpty()) {
            StartPage(settings) { browser.load(it) }
        } else key(tab) {
            AndroidView(
                factory = { viewContext ->
                    FrameLayout(viewContext).apply {
                        val view = tab.view ?: makeView(context, tab, ui, settings).also { tab.view = it; it.loadUrl(tab.url) }
                        (view.parent as? ViewGroup)?.removeView(view)
                        addView(view)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

/** The search engines' names, for the settings. */
fun SearchEngine.label() = when (this) {
    SearchEngine.GOOGLE -> "Google"
    SearchEngine.DUCKDUCKGO -> "DuckDuckGo"
    SearchEngine.BING -> "Bing"
}
