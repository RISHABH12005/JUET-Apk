package `in`.juet.studentportal

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.edit
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JobAlertsScreen(sharedText: String?, onHandled: () -> Unit, suggestions: List<MailRow> = emptyList()) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("juet_saved_jobs", android.content.Context.MODE_PRIVATE) }
    var posts by remember(prefs) {
        mutableStateOf(runCatching {
            val saved = JSONArray(prefs.getString("posts", "[]"))
            (0 until minOf(saved.length(), 100)).mapNotNull { i -> saved.optString(i).takeIf(String::isNotBlank) }
        }.getOrDefault(emptyList()))
    }
    var draft by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(sharedText) { if (sharedText != null) draft = sharedText.take(6000) }
    var status by remember { mutableStateOf<String?>(null) }
    fun update(next: List<String>) {
        posts = next.take(100)
        prefs.edit { putString("posts", JSONArray(posts).toString()) }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("job-alerts-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Job Alerts", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Share a job post from WhatsApp or Gmail to JUET, or paste it below. Nothing is read from your inbox or chats automatically.")
        }
        item {
            OutlinedTextField(value = draft, onValueChange = { draft = it.take(6000); status = null },
                label = { Text("Job post") }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth().testTag("job-post-input"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = draft.isNotBlank(), onClick = {
                    val cleaned = draft.trim()
                    if (!posts.contains(cleaned)) {
                        update(listOf(cleaned) + posts)
                        status = "Saved on this phone."
                    } else status = "This post is already saved."
                    draft = ""
                    onHandled()
                }) { Text("Save job alert") }
                TextButton(onClick = { draft = ""; status = null; onHandled() }) { Text("Clear") }
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
        if (suggestions.any { looksLikeJob(it.subject) }) {
            item { Text("Possible job posts from Gmail", style = MaterialTheme.typography.titleLarge) }
            itemsIndexed(suggestions.filter { looksLikeJob(it.subject) }.distinctBy { it.subject to it.from }.take(20)) { _, result ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(result.subject)
                        Text(result.from, style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = "${result.subject}\n${result.from}" !in posts, onClick = {
                            val entry = "${result.subject}\n${result.from}"
                            if (entry !in posts) update(listOf(entry) + posts)
                        }) { Text(if ("${result.subject}\n${result.from}" in posts) "Saved" else "Save alert") }
                    }
                }
            }
        }
        item { Text("Saved job posts", style = MaterialTheme.typography.titleLarge) }
        if (posts.isEmpty()) item { Text("No job posts saved yet.") }
        itemsIndexed(posts) { i, job ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(job)
                    TextButton(onClick = { update(posts.filterIndexed { index, _ -> index != i }) }) {
                        Text("Remove")
                    }
                }
            }
        }
    }
}
