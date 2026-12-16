package `in`.juet.studentportal

import androidx.compose.foundation.layout.*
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
    var selected by rememberSaveable { mutableStateOf("Attendance") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Student", style = MaterialTheme.typography.headlineMedium) }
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
