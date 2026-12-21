package id.ncholis.muse

import android.app.Activity
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wireguard.config.Config
import kotlinx.coroutines.*

@Composable
fun VpnSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Config?>(null) }
    var warning by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var disable by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var guide by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(StartActivityForResult()) {
        val config = pending
        pending = null
        if (it.resultCode == Activity.RESULT_OK && config != null) MuseVpn.start(config)
        else warning = "VPN belum tersambung. Pilih lagi berkas untuk mencoba kembali."
    }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            warning = ""
            try {
                pending = withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { parseTunnel(it, context.packageName) }
                }
                confirm = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                warning = "Periksa konfigurasi WireGuard. Gunakan satu peer, DNS, Endpoint dan rute penuh tanpa daftar aplikasi."
            } finally { reading = false }
        }
    }
    Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("VPN khusus Muse", style = MaterialTheme.typography.titleMedium)
        Text(if (MuseVpn.busy) MuseVpn.label else MuseVpn.message.ifEmpty {
            if (MuseVpn.blocked) "Akses Muse dijeda sampai VPN tersambung."
            else "Pilih berkas WireGuard (.conf) khusus HP. Kunci tidak disimpan oleh Muse. Pilih lagi berkas setelah aplikasi ditutup sepenuhnya."
        }, style = MaterialTheme.typography.bodySmall)
        if (warning.isNotEmpty()) Text(warning, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (MuseVpn.busy || reading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (MuseVpn.active) OutlinedButton({ MuseVpn.stop() }) { Text("Putuskan dan jeda Muse") }
        else {
            OutlinedButton({ pick.launch(arrayOf("*/*")) }) { Text("Pilih berkas WireGuard") }
            if (MuseVpn.blocked) TextButton({ disable = true }) { Text("Gunakan jaringan biasa") }
        }
        TextButton({ guide = !guide }) { Text(if (guide) "Tutup panduan WireGuard" else "Cara pakai WireGuard") }
        if (guide) {
            val style = MaterialTheme.typography.bodySmall
            Text("1. Siapkan berkas .conf khusus HP dari penyedia VPN. Gunakan satu peer, Endpoint, DNS, dan rute penuh IPv4. Jika memakai IPv6, sertakan rute penuh IPv6.", style = style)
            Text("2. Ketuk Pilih berkas WireGuard, pilih file tadi, lalu ketuk Sambungkan dan setujui permintaan Android. VPN lain di HP bisa terputus.", style = style)
            Text("3. Tunggu pesan WireGuard tersambung sebelum membuka chat. Jika koneksi gagal atau aplikasi ditutup sepenuhnya, pilih lagi berkas yang sama untuk menyambung.", style = style)
            Text("Untuk kembali ke internet biasa, ketuk Putuskan dan jeda Muse, lalu pilih Gunakan jaringan biasa.", style = style)
        }
    }
    fun cancel() { confirm = false; pending = null }
    if (confirm) AlertDialog({ cancel() }, title = { Text("Sambungkan VPN Muse?") },
        text = { Text("VPN lain di HP bisa terputus. Hanya Muse Workspace yang memakai jalur ini. Jika koneksi gagal, akses Muse dijeda sampai Anda menyambung ulang atau memilih jaringan biasa.") },
        dismissButton = { TextButton({ cancel() }) { Text("Batal") } },
        confirmButton = { Button({
            confirm = false
            try {
                val intent = VpnService.prepare(context)
                if (intent == null) { pending?.let { MuseVpn.start(it) }; pending = null }
                else permission.launch(intent)
            } catch (_: Exception) { cancel(); warning = "Android tidak mengizinkan VPN." }
        }) { Text("Sambungkan") } })
    if (disable) AlertDialog({ disable = false }, title = { Text("Gunakan jaringan biasa?") },
        text = { Text("Muse dapat terhubung tanpa VPN khusus di semua akun.") },
        dismissButton = { TextButton({ disable = false }) { Text("Batal") } },
        confirmButton = { Button({ disable = false; MuseVpn.disable() }) { Text("Lanjutkan") } })
}
