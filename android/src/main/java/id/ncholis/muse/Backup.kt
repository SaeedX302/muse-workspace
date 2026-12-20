package id.ncholis.muse

import android.content.SharedPreferences
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import java.util.UUID

internal fun SharedPreferences.snapshot(): Archive {
    val ids = getStringSet("ids", emptySet()).orEmpty()
    val accounts = ids.associateWith { account(it) }
    val groups = all.mapNotNull { (key, raw) ->
        if (!key.startsWith("group-") || raw !is String) return@mapNotNull null
        val row = JSONArray(raw)
        SavedGroup(row.getString(0), (1 until row.length()).map { accounts.getValue(row.getString(it)).name })
    }
    return Archive(accounts.values.map { SavedAccount(it.name, it.tags, it.pinned) }, groups, entries())
}

internal fun SharedPreferences.merge(data: Archive): Archive {
    val current = snapshot()
    val additions = data.additions(current.accounts.map { it.name }, current.groups.map { it.name }, current.entries)
    val ids = getStringSet("ids", emptySet()).orEmpty()
    val editor = edit()
    val fresh = additions.accounts.associate { account ->
        val id = UUID.randomUUID().toString()
        editor.putString(id, account.name).putString("tags-$id", account.tags)
            .putBoolean("pin-$id", account.pinned).putString("quota-$id", "Perlu masuk")
        account.name to id
    }
    editor.putStringSet("ids", ids + fresh.values)
    additions.groups.forEach { group ->
        val row = JSONArray(listOf(group.name) + group.members.map(fresh::getValue))
        editor.putString("group-" + UUID.randomUUID(), row.toString())
    }
    additions.entries.forEach {
        editor.putString("entry-" + UUID.randomUUID(), JSONArray(listOf(it.skill, it.name, it.body, it.description)).toString())
    }
    check(editor.commit())
    return additions
}

@Composable
fun Backup(prefs: SharedPreferences, refreshed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf<Boolean?>(null) }
    var target by remember { mutableStateOf<Uri?>(null) }
    var preview by remember { mutableStateOf<Archive?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        target = uri
        if (uri != null) exporting = true
    }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        target = uri
        if (uri != null) exporting = false
    }
    fun process(operation: suspend () -> String) {
        busy = true
        scope.launch {
            try {
                status = operation()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                status = "Proses gagal. Periksa kata sandi, format cadangan Android, dan ruang penyimpanan."
            } finally { busy = false }
        }
    }
    Text("Cadangan lokal", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
    Text("Nama akun, tag, sematan, grup, skill dan prompt. Tanpa sesi login, riwayat, atau draf.",
        style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ save.launch("Muse-Android.mwb") }, enabled = !busy) { Text("Cadangkan") }
        TextButton({ pick.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Pulihkan") }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (status.isNotEmpty()) Text(status, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium)
    exporting?.let { write ->
        var password by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        AlertDialog({ exporting = null }, title = { Text(if (write) "Enkripsi cadangan" else "Buka cadangan") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(if (write) "Minimal 10 karakter. Simpan kata sandi sendiri karena tidak bisa direset."
                        else "Periksa ringkasan sebelum menambahkan data.")
                    val options = KeyboardOptions(keyboardType = KeyboardType.Password)
                    OutlinedTextField(password, { password = it }, singleLine = true, keyboardOptions = options,
                        visualTransformation = PasswordVisualTransformation(), label = { Text("Kata sandi") })
                    if (write) OutlinedTextField(confirm, { confirm = it }, singleLine = true, keyboardOptions = options,
                        visualTransformation = PasswordVisualTransformation(), label = { Text("Ulangi kata sandi") })
                }
            }, dismissButton = { TextButton({ exporting = null }) { Text("Batal") } },
            confirmButton = { Button({
                val key = password.toCharArray()
                val uri = requireNotNull(target)
                exporting = null
                process {
                    try {
                        require(uri.scheme == "content")
                        if (write) {
                            val summary = withContext(Dispatchers.IO) {
                                val archive = prefs.snapshot()
                                val bytes = archive.seal(key)
                                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                                archive.summary()
                            }
                            "Cadangan tersimpan. $summary."
                        } else {
                            preview = withContext(Dispatchers.IO) {
                                requireNotNull(context.contentResolver.openInputStream(uri)).use { openArchive(it, key) }
                            }
                            ""
                        }
                    } finally { key.fill(' ') }
                }
            }, enabled = password.length >= 10 && (!write || password == confirm)) {
                Text(if (write) "Simpan" else "Periksa")
            } })
    }
    preview?.let { data ->
        val delta = remember(data) {
            val now = prefs.snapshot()
            data.additions(now.accounts.map { it.name }, now.groups.map { it.name }, now.entries)
        }
        AlertDialog({ preview = null }, title = { Text("Pulihkan data?") }, text = {
            Text("Isi berkas\n${data.summary()}\n\nAkan ditambahkan\n${delta.summary()}\n\nNama yang sama dilewati. Grup hanya dipulihkan jika semua anggotanya baru. Masuk lagi untuk akun baru.")
        }, dismissButton = { TextButton({ preview = null }) { Text("Batal") } },
            confirmButton = { Button({
                preview = null
                process {
                    val restored = withContext(Dispatchers.IO) { prefs.merge(data) }
                    refreshed()
                    "Ditambahkan ${restored.summary()}."
                }
            }, enabled = delta.accounts.isEmpty() || profilesAvailable()) { Text("Tambahkan") } })
    }
}
