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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray

@Composable
internal fun GmailSetupScreen() {
    val context = LocalContext.current
    var error by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Gmail", style = MaterialTheme.typography.headlineMedium)
        Text("JUET and personal Gmail", style = MaterialTheme.typography.titleLarge)
        Text("Automatic Gmail sync is not connected in this build. It needs Google authorization configured for this app and your consent for each mailbox. No account addresses are built into the app.")
        Button(onClick = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mail.google.com/mail/")))
                error = false
            } catch (_: ActivityNotFoundException) {
                error = true
            }
        }) { Text("Open Gmail") }
        if (error) Text("No browser or Gmail app was found.", color = MaterialTheme.colorScheme.error)
        Text("Open Gmail to sign in with your own account. This app does not receive your Google password or mailbox data.")
    }
}

@Composable
internal fun JobAlertsScreen(sharedText: String?, onHandled: () -> Unit) {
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
        prefs.edit().putString("posts", JSONArray(posts).toString()).apply()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Job Alerts", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Share a job post from WhatsApp or Gmail to JUET, or paste it below. Nothing is read from your inbox or chats automatically.")
        }
        item {
            OutlinedTextField(value = draft, onValueChange = { draft = it.take(6000); status = null },
                label = { Text("Job post") }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
