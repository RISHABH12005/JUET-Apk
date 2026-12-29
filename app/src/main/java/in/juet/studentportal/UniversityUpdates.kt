package `in`.juet.studentportal

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val JUET_HOME = "https://www.juet.ac.in/"
private const val JUET_ANNOUNCEMENTS = "https://www.juet.ac.in/jaypee/Announcement"
private const val SYNC_INTERVAL_MS = 60_000L

private enum class UpdateCategory(val label: String) {
    Announcements("Announcements"), Events("Events"), Important("Important")
}

private data class UniversityUpdate(val title: String, val link: String, val category: UpdateCategory)

private fun officialUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null &&
        (uri.port == -1 || uri.port == 443) &&
        uri.host?.lowercase(Locale.ROOT) in setOf("www.juet.ac.in", "juet.ac.in")
}.getOrDefault(false)

private fun getUniversityPage(url: String): Document {
    var target = url
    repeat(3) {
        check(officialUrl(target))
        val c = (URL(target).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = false
        }
        try {
            if (c.responseCode in 300..399) {
                target = URI(target).resolve(c.getHeaderField("Location") ?: error("Invalid redirect")).toString()
            } else {
                check(c.responseCode == 200) { "Portal returned HTTP ${c.responseCode}" }
                val content = c.inputStream.use { stream ->
                    val result = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var count = stream.read(buffer)
                    while (count != -1) {
                        check(result.size() + count <= 4 * 1024 * 1024) { "Page too large" }
                        result.write(buffer, 0, count)
                        count = stream.read(buffer)
                    }
                    result.toString(Charsets.UTF_8.name())
                }
                return Jsoup.parse(content, target)
            }
        } finally { c.disconnect() }
    }
    error("Too many redirects")
}

private fun extractUniversityUpdates(doc: Document, includeNews: Boolean): List<UniversityUpdate> {
    val important = Regex("fee|registration|semester|exam|result|calendar|deadline|allotment|recruitment|placement", RegexOption.IGNORE_CASE)
    val event = Regex("workshop|training program|seminar|hackathon|conference|fest|event|competition|mission", RegexOption.IGNORE_CASE)
    fun category(title: String) = when {
        important.containsMatchIn(title) -> UpdateCategory.Important
        event.containsMatchIn(title) -> UpdateCategory.Events
        else -> UpdateCategory.Announcements
    }
    val results = mutableListOf<UniversityUpdate>()
    for (a in doc.select("a[href]")) {
        val link = a.absUrl("href")
        if (!officialUrl(link)) continue
        val label = a.text().trim()
        if (label.equals("View File", ignoreCase = true)) {
            val ancestors = generateSequence(a.parent()) { it.parent() }.take(4)
            val title = ancestors.map { it.text().substringBeforeLast(label).trim().trimStart('›', '»', '•', ' ') }
                .firstOrNull { it.length in 6..240 && !it.contains("View File", ignoreCase = true) }
            if (title != null) results += UniversityUpdate(title, link, category(title))
        } else if (includeNews && label.length in 18..200 &&
            label.contains("Recruitment", ignoreCase = true) && label.contains("Advertisement", ignoreCase = true)) {
            results += UniversityUpdate(label, link, UpdateCategory.Important)
        }
    }
    if (includeNews) {
        var news = false
        for (heading in doc.select("h1,h2,h3,h4,h5,h6")) {
            val title = heading.text().trim()
            if (title.equals("News & Views", ignoreCase = true)) { news = true; continue }
            if (news && title.equals("Latest", ignoreCase = true)) break
            if (news && title.length in 16..240) {
                val link = heading.closest("a")?.absUrl("href")?.takeIf(::officialUrl) ?: JUET_HOME
                results += UniversityUpdate(title, link,
                    if (event.containsMatchIn(title)) UpdateCategory.Events else UpdateCategory.Important)
            }
        }
    }
    return results
}

private fun decodeUpdates(json: String?): List<UniversityUpdate> = runCatching {
    val items = JSONArray(json)
    (0 until minOf(items.length(), 80)).mapNotNull { index ->
        val item = items.getJSONObject(index)
        val url = item.getString("url")
        if (!officialUrl(url)) null else UniversityUpdate(item.getString("title"), url, UpdateCategory.valueOf(item.getString("category")))
    }
}.getOrDefault(emptyList())

private fun encodeUpdates(list: List<UniversityUpdate>): String = JSONArray(list.map {
    JSONObject().put("title", it.title).put("url", it.link).put("category", it.category.name)
}).toString()

@Composable
internal fun UniversityUpdatesScreen() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = remember(context) { context.getSharedPreferences("juet_public_updates", android.content.Context.MODE_PRIVATE) }
    var updates by remember(prefs) { mutableStateOf(decodeUpdates(prefs.getString("updates", null))) }
    var lastSync by remember(prefs) { mutableLongStateOf(prefs.getLong("updated_at", 0)) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<UpdateCategory?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle, refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val began = SystemClock.elapsedRealtime()
                loading = true
                val (home, notices) = withContext(Dispatchers.IO) {
                    coroutineScope {
                        val home = async { runCatching { extractUniversityUpdates(getUniversityPage(JUET_HOME), true) }.getOrNull() }
                        val notices = async { runCatching { extractUniversityUpdates(getUniversityPage(JUET_ANNOUNCEMENTS), false) }.getOrNull() }
                        home.await() to notices.await()
                    }
                }
                val incoming = (home.orEmpty() + notices.orEmpty()).distinctBy { it.title.lowercase(Locale.ROOT) }
                if (incoming.isNotEmpty()) {
                    updates = if (home == null || notices == null)
                        (incoming + updates).distinctBy { it.title.lowercase(Locale.ROOT) }.take(80)
                    else incoming.take(80)
                    if (home != null && notices != null) lastSync = System.currentTimeMillis()
                    prefs.edit().putString("updates", encodeUpdates(updates)).putLong("updated_at", lastSync).apply()
                }
                error = when {
                    incoming.isEmpty() -> "No new list could be loaded. Showing any saved updates."
                    home == null || notices == null -> "One official page is unavailable. Showing available and saved updates."
                    else -> null
                }
                loading = false
                delay((SYNC_INTERVAL_MS - (SystemClock.elapsedRealtime() - began)).coerceAtLeast(1000L))
            }
        }
    }
    val visible = updates.filter { selected == null || selected == it.category }
    fun open(url: String) {
        if (!officialUrl(url)) return
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: ActivityNotFoundException) { error = "No browser is available to open the source." }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("JUET Portal", style = MaterialTheme.typography.headlineMedium)
            Text("Official university updates. Refreshes every minute while this tab is open.")
            if (lastSync > 0) Text("Last full sync: ${DateFormat.getDateTimeInstance().format(Date(lastSync))}")
            Row {
                TextButton(onClick = { refresh++ }, enabled = !loading) { Text("Refresh now") }
                TextButton(onClick = { open(JUET_HOME) }) { Text("Official website") }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                FilterChip(selected == null, { selected = null }, label = { Text("All") })
                UpdateCategory.entries.forEach { c ->
                    FilterChip(selected == c, { selected = c }, label = { Text(c.label) })
                }
            }
        }
        if (visible.isEmpty() && !loading) item { Text("No updates in this category.") }
        items(visible) { row ->
            Card(onClick = { open(row.link) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(13.dp)) {
                    Text(row.category.label, color = MaterialTheme.colorScheme.primary)
                    Text(row.title, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
