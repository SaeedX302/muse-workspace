package id.ncholis.muse

import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("workspace", MODE_PRIVATE)
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(
                primary = Color(0xFF83DDC1), background = Color(0xFF111715), surface = Color(0xFF111715)
            ) else lightColorScheme(
                primary = Color(0xFF00634F), background = Color(0xFFFAFBF8), surface = Color(0xFFFAFBF8)
            )
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().imePadding()) { Workspace(prefs) }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Workspace(prefs: SharedPreferences) {
    val multi = remember { profilesAvailable() }
    var active by remember { mutableStateOf<String?>(null) }
    val ids = remember(active) { prefs.getStringSet("ids", emptySet()).orEmpty().sortedBy { prefs.getString(it, "") } }
    var adding by remember { mutableStateOf(false) }
    val current = active
    if (current != null) {
        key(current) {
            Room(current, prefs) { active = null }
        }
        return
    }
    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Text("Muse Workspace", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
    Text("Akun", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineLarge)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp)) {
        if (ids.isEmpty()) item {
            Text("Masuk ke Muse untuk membuka obrolan dan melihat sisa kuota langsung di HP.")
        }
        items(ids, key = { it }) { id ->
            val enabled = multi || id == "default"
            ListItem(
                headlineContent = { Text(prefs.getString(id, "").orEmpty(), fontWeight = FontWeight.SemiBold) },
                supportingContent = {
                    Text(if (enabled) prefs.getString("quota-$id", "Belum diperiksa").orEmpty()
                        else "Perbarui Android System WebView")
                },
                trailingContent = { if (enabled) Text("Buka", color = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.clickable(enabled) { active = id }
            )
            HorizontalDivider()
        }
        if (ids.isNotEmpty()) item {
            Text("Kuota terakhir diperbarui saat akun dibuka.", Modifier.padding(top = 14.dp),
                style = MaterialTheme.typography.bodySmall)
        }
    }
    if (multi || ids.isEmpty()) {
        Button({ adding = true }, Modifier.padding(20.dp).fillMaxWidth().heightIn(min = 52.dp)) {
            Text("Tambah akun")
        }
    } else Text("Perangkat ini belum mendukung beberapa sesi.", Modifier.padding(20.dp))

    if (adding) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { adding = false }, title = { Text("Tambah akun") },
            text = {
                OutlinedTextField(name, { name = it.take(48) }, singleLine = true,
                    label = { Text("Nama di perangkat ini") })
            },
            dismissButton = { TextButton({ adding = false }) { Text("Batal") } },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && ids.none { prefs.getString(it, "").equals(name.trim(), true) },
                    onClick = {
                        val id = if (multi) UUID.randomUUID().toString() else "default"
                        prefs.edit().putString(id, name.trim()).putStringSet("ids", ids.toSet() + id).apply()
                        adding = false
                        active = id
                    }) { Text("Lanjut masuk") }
            })
    }
}

@Composable
private fun ColumnScope.Room(id: String, prefs: SharedPreferences, close: () -> Unit) {
    val context = LocalContext.current
    var quota by remember { mutableStateOf("Memeriksa kuota…") }
    val session = remember {
        Session(context, id) {
            quota = it
            prefs.edit().putString("quota-$id", it).apply()
        }
    }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = close)
    LaunchedEffect(session) { session.observe() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = close) { Text("Akun") }
        Column(Modifier.weight(1f)) {
            Text(prefs.getString(id, "").orEmpty(), fontWeight = FontWeight.Bold, maxLines = 1)
            Text(quota, style = MaterialTheme.typography.bodySmall)
        }
        TextButton({ session.page.reload() }, enabled = !session.sending) { Text("Muat ulang") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(session.status, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.bodySmall)
        TextButton({ session.original = !session.original },
            enabled = !session.sending && (!session.original || session.ready || session.messages.isNotEmpty())) {
            Text(if (session.original) "Buka chat" else "Halaman Muse")
        }
    }
    if (session.error.isNotEmpty()) Text(session.error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
    var draft by remember { mutableStateOf("") }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        AndroidView(factory = { session.page }, modifier = Modifier.fillMaxSize(),
            onRelease = { it.stopLoading(); it.destroy() },
            update = {
                it.visibility = if (session.original) android.view.View.VISIBLE else android.view.View.INVISIBLE
                if (!session.original) it.clearFocus()
            })
        if (!session.original) {
            val state = rememberLazyListState()
            val rows = session.messages
            LaunchedEffect(rows.size) {
                if (rows.isNotEmpty()) state.scrollToItem(rows.lastIndex)
            }
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, contentPadding = PaddingValues(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (rows.isEmpty()) item { Text("Mulai percakapan dengan Muse.") }
                    items(rows) { message ->
                        Column {
                            Text(if (message.user) "Anda" else "Muse", fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                            SelectionContainer { Text(message.text) }
                        }
                    }
                }
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), maxLines = 5,
                        enabled = !session.sending, placeholder = { Text("Tulis pesan") })
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = draft.isNotBlank() && session.ready && !session.sending,
                        onClick = {
                            scope.launch {
                                session.error = ""
                                if (session.send(draft)) draft = ""
                                else session.error = "Pengiriman belum pasti. Periksa halaman Muse sebelum mencoba lagi."
                            }
                        }) { Text("Kirim") }
                }
            }
        }
    }
}
