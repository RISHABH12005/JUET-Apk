package `in`.juet.studentportal

import android.content.Context
import android.content.Intent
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

    private val viewHolder = lazy(LazyThreadSafetyMode.NONE) { makeView() }
    val view get() = viewHolder.value

    fun show(page: JuetPortalPage) {
        val web = view
        pending = page.takeIf { it.fragment != null }
        if (web.url == null) {
            web.loadUrl(PORTAL_URL)
        } else {
            followPending(web, web.url)
        }
    }

    fun reload() {
        error = null
        if (view.url == null) view.loadUrl(PORTAL_URL) else view.reload()
    }

    fun openInBrowser() {
        openExternal(Uri.parse(PORTAL_URL))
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
                if (request.hasGesture()) openExternal(uri)
                else error = "This sign-in step needs a browser. Use Open in browser to continue."
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                followPending(view, url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                followPending(view, url)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                if (request.isForMainFrame) error = "Couldn’t load the JUET portal. Try again or open it in your browser."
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
    BackHandler {
        if (session.view.canGoBack()) session.view.goBack() else onBack()
    }
    Column(Modifier.fillMaxSize()) {
        Text(page.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (session.view.canGoBack()) session.view.goBack() else onBack() }) { Text("Back") }
            TextButton(onClick = session::reload) { Text("Reload") }
            TextButton(onClick = session::openInBrowser) { Text("Open in browser") }
        }
        if (session.progress in 1..99) {
            LinearProgressIndicator(progress = { session.progress / 100f }, modifier = Modifier.fillMaxWidth())
        }
        if (session.pending != null && session.error == null) {
            Text("Sign in on the JUET page below to open ${page.title.lowercase()}.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        session.error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        AndroidView(
            factory = {
                session.view.also { (it.parent as? ViewGroup)?.removeView(it) }
            },
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }
}
