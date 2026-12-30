package `in`.juet.studentportal

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.core.content.edit
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

private const val SYNC_INTERVAL_MS = 60_000L
private suspend fun <T> attempt(block: suspend () -> T): T? = try { block() }
catch (e: CancellationException) { throw e }
catch (_: Exception) { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UniversityUpdatesScreen() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = remember(context) { context.getSharedPreferences("juet_public_updates", android.content.Context.MODE_PRIVATE) }
    var updates by remember(prefs) { mutableStateOf(decodeUpdates(prefs.getString("updates_v2", null))) }
    var lastSync by remember(prefs) { mutableLongStateOf(prefs.getLong("updated_at_v2", 0)) }
    var status by remember { mutableStateOf("Checking official sources…") }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<UpdateCategory?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle, refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val began = SystemClock.elapsedRealtime()
                loading = true
                try {
                    val (live, mirror) = withContext(Dispatchers.IO) {
                        val live = coroutineScope {
                            UpdateSource.entries.associateWith { source ->
                                async { attempt { extractUniversityUpdates(getUniversityPage(source), source).takeIf { it.isNotEmpty() } } }
                            }.mapValues { it.value.await() }
                        }
                        val mirror = if (live.values.any { it.isNullOrEmpty() }) attempt { fetchMirror() } else null
                        live to mirror
                    }
                    val merged = mergeUpdates(live, mirror, updates)
                    val checked = live.values.count { !it.isNullOrEmpty() }
                    val full = checked == UpdateSource.entries.size
                    updates = merged
                    if (full) lastSync = System.currentTimeMillis()
                    if (updates.isNotEmpty()) prefs.edit {
                        putString("updates_v2", encodeUpdates(updates))
                        putLong("updated_at_v2", lastSync)
                    }
                    status = when {
                        full -> "All official sources checked just now."
                        checked > 0 -> "$checked of ${UpdateSource.entries.size} sources checked. Other entries are from ${if (mirror != null) "the GitHub snapshot" else "saved data"}."
                        mirror != null -> "Official site unavailable. Showing GitHub snapshot."
                        else -> "Official site unavailable. Showing saved updates, if any."
                    }
                    if (mirror != null) status += " Snapshot: ${DateFormat.getDateTimeInstance().format(Date(mirror.publishedAt.toEpochMilli()))}."
                    error = if (full) null else "Some sources could not be refreshed. Links may be outdated."
                } finally { loading = false }
                delay((SYNC_INTERVAL_MS - (SystemClock.elapsedRealtime() - began)).coerceAtLeast(1_000L))
            }
        }
    }
    val visible = visibleUpdates(updates, selected, search)
    fun open(url: String) {
        if (!officialUrl(url)) return
        try { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
        catch (_: ActivityNotFoundException) { error = "No browser is available to open the source." }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("updates-list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("University updates", style = MaterialTheme.typography.headlineMedium)
            Text("Announcements, events and academic calendar · Public JUET sources",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                    if (lastSync > 0) Text("Last full live check: ${DateFormat.getDateTimeInstance().format(Date(lastSync))}", style = MaterialTheme.typography.bodySmall)
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { refresh++ }, enabled = !loading) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(4.dp)); Text("Refresh") }
                        TextButton(onClick = { open(JUET_HOME) }) { Text("Official site"); Spacer(Modifier.width(4.dp)); Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)) }
                        TextButton(onClick = { open(JUET_CALENDAR) }) { Text("Calendar") }
                    }
                    Text("Checks every minute while this screen is open.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            OutlinedTextField(value = search, onValueChange = { search = it.take(150) }, label = { Text("Search updates") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected == null, { selected = null }, label = { Text("All") })
                UpdateCategory.entries.forEach { c -> FilterChip(selected == c, { selected = c }, label = { Text(c.label) }) }
            }
            Text("${visible.size} listed updates", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
        if (visible.isEmpty() && !loading) item {
            Text(if (updates.isEmpty()) "No official updates are available yet. Try Refresh or open the official website."
                else "No updates match the selected filter and search.")
        }
        items(visible, key = { "${it.source.key}:${it.title}:${it.link}" }) { row ->
            Card(onClick = { open(row.link) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(row.category.label + " · " + row.source.label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        Text(row.title, style = MaterialTheme.typography.titleMedium)
                    }
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open official source", Modifier.size(20.dp))
                }
            }
        }
    }
}
