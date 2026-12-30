package `in`.juet.studentportal

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

private const val PORTAL_HOST = "studentportal.juet.ac.in"
private const val PORTAL_URL = "https://studentportal.juet.ac.in/studentportal/#/"

internal enum class JuetPortalPage(val title: String, val fragment: String?) {
    Portal("Live JUET Portal", null),
    Attendance("Attendance", "/student/myclassattendance"),
    Results("Results", "/student/studentresult")
}

internal class OfficialPortalSession(private val context: Context) {
    var progress by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var pending by mutableStateOf<JuetPortalPage?>(null)
        private set

    var inStudentArea by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var loadAttempt by mutableIntStateOf(0)
        private set
    private var started = false

    private val viewHolder = lazy(LazyThreadSafetyMode.NONE) { makeView() }
    val view get() = viewHolder.value

    fun show(page: JuetPortalPage) {
        val web = view
        pending = page.takeIf { it.fragment != null }
        if (started) followPending(web, web.url)
    }

    fun startIfNeeded() {
        if (started) return
        started = true
        beginLoad()
        view.loadUrl(PORTAL_URL)
    }

    fun reload() {
        started = true
        val currentUrl = view.url
        beginLoad()
        view.stopLoading()
        if (readyToReload(currentUrl)) view.reload() else view.loadUrl(PORTAL_URL)
    }

    private fun readyToReload(url: String?): Boolean = url?.let { isPortal(it.toUri()) } == true

    private fun beginLoad() {
        ready = false
        error = null
        progress = 0
        loadAttempt++
    }

    // Look only for a rendered page, not credentials, records, or session data.
    fun checkVisiblePage() {
        val web = view
        val url = web.url ?: return
        if (!readyToReload(url) || error != null || progress < 100) return
        web.evaluateJavascript(
            "(function(){return !!(document.body && document.body.getBoundingClientRect().height > 0 && document.body.innerText.trim().length > 20)})()"
        ) { result ->
            if (result == "true" && web.url == url && error == null) {
                ready = true
                observeLocation(web, url)
            }
        }
    }

    fun timeoutIfBlank(attempt: Int) {
        if (!ready && error == null && attempt == loadAttempt) {
            error = "JUET didn’t display a page. Tap Retry to load it here, or choose Open in browser."
        }
    }

    private fun observeLocation(web: WebView, url: String?) {
        val uri = url?.let(Uri::parse) ?: return
        val fragment = uri.fragment.orEmpty().substringBefore('?')
        if (!isPortal(uri) || fragment == "/pwdlogin" || fragment == "/" || fragment.isEmpty()) {
            inStudentArea = false
        } else if (ready && (fragment == "/student" || fragment.startsWith("/student/"))) {
            inStudentArea = true
            followPending(web, url)
        }
    }

    fun openInBrowser() {
        openExternal(PORTAL_URL.toUri())
    }

    fun close() {
        if (!viewHolder.isInitialized()) return
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.destroy()
    }

    private fun isPortal(uri: Uri): Boolean =
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(PORTAL_HOST, ignoreCase = true) &&
            uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
            (uri.path == "/studentportal" || uri.path.orEmpty().startsWith("/studentportal/"))

    private fun followPending(web: WebView, url: String?) {
        val target = pending?.fragment ?: return
        val uri = url?.let(Uri::parse) ?: return
        if (!isPortal(uri)) return
        val fragment = uri.fragment.orEmpty().substringBefore('?')
        if (fragment != "/student" && !fragment.startsWith("/student/")) return
        pending = null
        if (fragment != target) web.post { web.loadUrl(PORTAL_URL + target.removePrefix("/")) }
    }

    private fun openExternal(uri: Uri) {
        if (uri.scheme !in setOf("https", "mailto")) return
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: android.content.ActivityNotFoundException) {
            error = "No app is available to open that link."
        }
    }

    @Suppress("SetJavaScriptEnabled")
    private fun makeView() = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                this@OfficialPortalSession.progress = newProgress
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val uri = request.url
                if (isPortal(uri)) {
                    error = null
                    return false
                }
                error = "JUET linked to a page outside the in-app portal. Use Open in browser to continue."
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                observeLocation(view, url)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                beginLoad()
                observeLocation(view, url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                observeLocation(view, url)
                checkVisiblePage()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                if (request.isForMainFrame) error = "JUET didn’t load (WebView code ${failure.errorCode}). Check your connection, then retry."
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) error = "JUET returned an error (${response.statusCode}). Try again."
            }
        }
    }
}

@Composable
internal fun OfficialPortalScreen(session: OfficialPortalSession, page: JuetPortalPage, onBack: () -> Unit) {
    LaunchedEffect(session, page) { session.show(page) }
    val attempt = session.loadAttempt
    LaunchedEffect(session, attempt) {
        if (attempt == 0) return@LaunchedEffect
        repeat(22) {
            if (session.ready || session.error != null) return@LaunchedEffect
            session.checkVisiblePage()
            delay(800)
        }
        session.timeoutIfBlank(attempt)
    }
    BackHandler {
        if (session.view.canGoBack()) session.view.goBack() else onBack()
    }
    Column(Modifier.fillMaxSize()) {
        Text(if (session.inStudentArea) page.title else "Sign in to JUET", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (session.view.canGoBack()) session.view.goBack() else onBack() }) { Text("Back") }
            TextButton(onClick = session::reload) { Text(if (session.error == null) "Reload" else "Retry") }
            TextButton(onClick = session::openInBrowser) { Text("Open in browser") }
        }
        if (session.progress in 1..99) {
            LinearProgressIndicator(progress = { session.progress / 100f }, modifier = Modifier.fillMaxWidth())
        }
         if (session.ready && session.pending != null && session.error == null) {
            Text("Sign in on the JUET page below to open ${page.title.lowercase()}.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            AndroidView(
                factory = {
                    session.view.also {
                        (it.parent as? ViewGroup)?.removeView(it)
                        session.startIfNeeded()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (!session.ready || session.error != null) {
                Surface(modifier = Modifier.matchParentSize(), color = MaterialTheme.colorScheme.surface) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            val failure = session.error
                            if (failure == null) {
                                CircularProgressIndicator()
                                Text("Loading official JUET sign-in")
                                Text("Your sign-in details stay on JUET’s website.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text(failure, color = MaterialTheme.colorScheme.error)
                                Button(onClick = session::reload) { Text("Retry in app") }
                                TextButton(onClick = session::openInBrowser) { Text("Open official portal in browser") }
                            }
                        }
                    }
                }
            }
        }
    }
}
