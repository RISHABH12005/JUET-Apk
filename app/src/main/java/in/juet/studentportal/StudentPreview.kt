package `in`.juet.studentportal

import androidx.compose.foundation.layout.*
import android.content.Intent
import androidx.core.net.toUri
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val previews = linkedMapOf(
    "Attendance" to listOf("Computer Networks · 21 / 24 classes", "Software Engineering · 23 / 25 classes"),
    "Results" to listOf("Computer Networks · A", "Software Engineering · B+"),
    "Timetable" to listOf("Monday · 09:00 · Computer Networks", "Monday · 11:00 · Software Engineering"),
    "Exams" to listOf("Computer Networks · Sample exam at 10:00", "Software Engineering · Sample exam at 14:00"),
    "Profile" to listOf("Demo Student", "B.Tech · Computer Science"),
)

@Composable
internal fun StudentPreviewScreen() {
    val context = LocalContext.current
    var showPreview by rememberSaveable { mutableStateOf(false) }
    var linkError by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf("Attendance") }
    var showSampleData by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showPreview) {
        if (showSampleData) showSampleData = false else showPreview = false
    }
    if (!showPreview) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Student services", style = MaterialTheme.typography.headlineMedium)
                Text("The private student portal is not connected to this app. Official services may be unavailable.")
            }
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Official student portal", style = MaterialTheme.typography.titleLarge)
                        Text("Use the official university website to sign in when available. This app does not collect your portal credentials.")
                        Button(onClick = {
                            linkError = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://studentportal.juet.ac.in/studentportal/#/".toUri())) }.isFailure
                        }, modifier = Modifier.fillMaxWidth()) { Text("Open official portal") }
                        if (linkError) Text("No browser is available.", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            item {
                OutlinedButton(onClick = { showPreview = true }, modifier = Modifier.fillMaxWidth()) { Text("Explore demo design") }
                Text("Demo data is fictional. Use Updates for public university notices.")
            }
        }
        return
    }
    if (!showSampleData) {
        NativeLoginDesignPreview(onPreviewComplete = { showSampleData = true }, onExit = { showPreview = false })
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Student", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = { showSampleData = false }) { Text("Back to login design preview") }
        }
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Preview · Sample data", style = MaterialTheme.typography.titleLarge)
                    Text("Explore the app without signing in. Nothing here is pulled from your JUET account.")
                }
            }
        }
        item {
            previews.keys.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { screen ->
                        FilterChip(selected = selected == screen, onClick = { selected = screen }, label = { Text(screen) })
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(selected, style = MaterialTheme.typography.titleLarge)
                    previews.getValue(selected).forEach { line -> Text(line) }
                }
            }
        }
    }
}


// Visual-only mock: no editable credentials, authentication, or network requests.
@Composable
private fun NativeLoginDesignPreview(onPreviewComplete: () -> Unit, onExit: () -> Unit) {
    var passwordStage by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TextButton(onClick = onExit) { Text("Back to student services") }
            Text("Student login", style = MaterialTheme.typography.headlineMedium)
            Text("Design preview · Demo only", style = MaterialTheme.typography.labelLarge)
            Text("No account sign-in. All displayed values are fictional and stay on this screen.")
        }
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Step ${if (passwordStage) "2 of 2" else "1 of 2"}",
                        style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        value = "DEMO-STUDENT",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("User ID (sample)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (passwordStage) {
                        OutlinedTextField(
                            value = "••••••••",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Password (sample)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = onPreviewComplete, modifier = Modifier.fillMaxWidth()) {
                            Text("Preview student dashboard")
                        }
                        TextButton(onClick = { passwordStage = false }) { Text("Back") }
                    } else {
                        Text("CAPTCHA placeholder — visual sample only",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = "DEMO-CODE",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("CAPTCHA (sample)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { passwordStage = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Preview password screen") }
                    }
                }
            }
        }
        item {
            OutlinedButton(onClick = onPreviewComplete, modifier = Modifier.fillMaxWidth()) {
                Text("Explore sample dashboard")
            }
        }
    }
}
