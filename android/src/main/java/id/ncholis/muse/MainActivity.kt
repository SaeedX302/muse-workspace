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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }
            val colors = if (dark) darkColorScheme(
                primary = Color(0xFF83DDC1), onPrimary = Color(0xFF00382E),
                primaryContainer = Color(0xFF243D35), onPrimaryContainer = Color(0xFFBDF4E2),
                background = Color(0xFF161817), surface = Color(0xFF202321),
                surfaceContainerHigh = Color(0xFF22302C), outlineVariant = Color(0xFF35403C)
            ) else lightColorScheme(
                primary = Color(0xFF00634F), primaryContainer = Color(0xFFDDF2E9),
                onPrimaryContainer = Color(0xFF005341), background = Color(0xFFF4F6F3),
                surface = Color.White, surfaceContainerHigh = Color.White, outlineVariant = Color(0xFFDEE5E0)
            )
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize(), color = colors.background) {
                    Column(Modifier.safeDrawingPadding().imePadding()) { Workspace(prefs, dark) {
                        dark = !dark
                        prefs.edit().putBoolean("dark", dark).apply()
                    } }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Workspace(prefs: SharedPreferences, dark: Boolean, toggle: () -> Unit) {
    val multi = remember { profilesAvailable() }
    var active by rememberSaveable { mutableStateOf<String?>(null) }
    val ids = remember(active) { prefs.getStringSet("ids", emptySet()).orEmpty().sortedBy { prefs.getString(it, "") } }
    var adding by rememberSaveable { mutableStateOf(false) }
    var chat by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val current = active
    if (current != null) {
        key(current) {
            Room(current, prefs, chat) { active = null }
        }
        return
    }
    Dashboard(ids, prefs, multi, dark, toggle, settings, { settings = it }, { adding = true }) { id, text ->
        prefs.edit().putString("last", id).apply()
        chat = text
        active = id
    }
    if (adding) {
        var name by rememberSaveable { mutableStateOf("") }
        val duplicate = ids.any { prefs.getString(it, "").equals(name.trim(), true) }
        val valid = name.isNotBlank() && !duplicate
        fun create() {
            if (!valid) return
            val id = if (multi) UUID.randomUUID().toString() else "default"
            prefs.edit().putString(id, name.trim()).putStringSet("ids", ids.toSet() + id).apply()
            adding = false
            chat = false
            active = id
        }
        AlertDialog(onDismissRequest = { adding = false }, title = { Text("Tambah akun") },
            text = {
                OutlinedTextField(name, { name = it.take(48) }, singleLine = true,
                    isError = duplicate, label = { Text("Nama akun") },
                    placeholder = { Text("Misalnya, Pribadi") },
                    supportingText = { Text(if (duplicate) "Nama ini sudah dipakai." else "Nama ini hanya tampil di HP ini.") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { create() }))
            },
            dismissButton = { TextButton({ adding = false }) { Text("Batal") } },
            confirmButton = { Button(enabled = valid, onClick = { create() }) { Text("Lanjut masuk") } })
    }
}

@Composable
private fun ColumnScope.Room(id: String, prefs: SharedPreferences, chat: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    var quota by remember { mutableStateOf("Memeriksa kuota…") }
    val session = remember {
        Session(context, id, chat) {
            quota = it
            prefs.edit().putString("quota-$id", it).putLong("time-$id", System.currentTimeMillis()).apply()
        }
    }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = close)
    LaunchedEffect(session) { session.observe() }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali ke akun") }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(prefs.getString(id, "").orEmpty(), style = type.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when {
                    session.loading -> "Menghubungkan…"
                    session.needsLogin -> "Masuk ke Muse"
                    session.status == "Terhubung" -> quota
                    else -> session.status
                }, style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            if (!session.original || session.ready || session.messages.isNotEmpty()) {
                TextButton({ session.original = !session.original }, enabled = !session.sending) {
                    Text(if (session.original) "Buka chat" else "Lihat Muse")
                }
            }
            IconButton({ session.page.reload() }, enabled = !session.sending) {
                Icon(Icons.Default.Refresh, "Muat ulang")
            }
        }
    }
    if (session.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
    if (session.error.isNotEmpty()) Text(session.error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
    var draft by remember { mutableStateOf("") }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        AndroidView(factory = { session.page }, modifier = Modifier.fillMaxSize(),
            onRelease = { it.stopLoading(); it.destroy() },
            update = {
                it.visibility = if (session.original) android.view.View.VISIBLE else android.view.View.INVISIBLE
                if (!session.original) it.clearFocus()
            })
        if (session.loading && session.error.isEmpty()) {
            Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.Center) {
                Text("Membuka Muse…", color = colors.onSurfaceVariant)
            }
        }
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement =
                            if (message.user) Arrangement.End else Arrangement.Start) {
                            if (message.user) {
                                Surface(Modifier.widthIn(max = 294.dp), shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                                    color = colors.primaryContainer) {
                                    SelectionContainer { Text(message.text, Modifier.padding(14.dp, 10.dp)) }
                                }
                            } else {
                                Column {
                                    Text("Muse", style = type.labelLarge, color = colors.primary)
                                    SelectionContainer { Text(message.text, Modifier.padding(top = 5.dp)) }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), maxLines = 5,
                        enabled = !session.sending, placeholder = { Text("Tulis pesan") })
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(enabled = draft.isNotBlank() && session.ready && !session.sending,
                        onClick = {
                            scope.launch {
                                session.error = ""
                                if (session.send(draft)) draft = ""
                                else session.error = "Pengiriman belum pasti. Periksa halaman Muse sebelum mencoba lagi."
                            }
                        }) { Icon(Icons.AutoMirrored.Filled.Send, "Kirim") }
                }
            }
        }
    }
}
