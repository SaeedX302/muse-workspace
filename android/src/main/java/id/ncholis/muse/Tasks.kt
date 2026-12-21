package id.ncholis.muse

import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

data class Scheduled(val title: String, val next: String, val repeat: String, val paused: Boolean)

// Panel jadwal Muse hanya tersedia pada tata letak desktop.
@Composable
fun SessionPage(session: Session, desktop: Boolean = false, visible: Boolean = false) {
    val size = if (desktop) Modifier.requiredSize(1360.dp, 880.dp) else Modifier.fillMaxSize()
    AndroidView({ session.page }, size,
        onRelease = { it.stopLoading(); it.destroy() }, update = {
            it.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            if (!visible) it.clearFocus()
        })
}

@Composable
fun ColumnScope.Tasks(accounts: List<Account>, open: (String) -> Unit) {
    val context = LocalContext.current
    val results = remember { mutableStateMapOf<String, List<Scheduled>?>() }
    var queue by remember { mutableStateOf(accounts) }
    val current = queue.firstOrNull()
    Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Tugas terjadwal", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton({ queue = if (current == null) accounts else emptyList() }, enabled = accounts.isNotEmpty()) {
            Text(if (current == null) "Perbarui" else "Hentikan")
        }
    }
    if (current != null) LinearProgressIndicator(Modifier.fillMaxWidth())
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (current != null) key(current.id) {
            val session = remember { Session(context, current.id) {} }
            SessionPage(session, desktop = true)
            LaunchedEffect(session) {
                results[current.id] = session.tasks()
                queue = queue.drop(1)
            }
        }
        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (accounts.isEmpty()) item { Text("Masuk ke akun Muse untuk melihat jadwal.") }
            items(accounts, key = { it.id }) { a ->
                Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(a.name, style = MaterialTheme.typography.titleMedium)
                        val rows = results[a.id]
                        when {
                            current == a -> Text("Membaca jadwal…")
                            a in queue -> Text("Menunggu giliran…")
                            !results.containsKey(a.id) -> Text("Belum diperiksa.")
                            rows == null -> Text("Jadwal belum terbaca. Periksa halaman Muse.")
                            rows.isEmpty() -> Text("Tidak ada tugas terjadwal.")
                            else -> rows.forEach { row ->
                                HorizontalDivider()
                                Text(row.title)
                                Text(if (row.paused) "Dijeda" else listOf(row.next, row.repeat)
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton({ open(a.id) }) { Text("Buka Muse") }
                    }
                }
            }
        }
    }
}
