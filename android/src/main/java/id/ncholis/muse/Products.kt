package id.ncholis.muse

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection

private const val STORE = "https://lynk.id/nrcois"
private const val SOURCE = "https://raw.githubusercontent.com/ncholis/muse-workspace/main/produk.json"
private data class Product(val name: String, val kind: String, val details: String, val url: String, val added: LocalDate?) {
    val fresh = added != null && added in LocalDate.now().minusDays(13)..LocalDate.now()
}

fun validProduct(url: String) = Regex("https://lynk[.]id/nrcois/[a-zA-Z0-9_-]+/?").matches(url)

private fun catalog(text: String): List<Product> {
    val items = JSONArray(text)
    return (0 until items.length()).mapNotNull { i ->
        val p = items.optJSONObject(i) ?: return@mapNotNull null
        val url = p.optString("url")
        val title = p.optString("name").trim()
        if (!validProduct(url) || title.isEmpty()) return@mapNotNull null
        val date = runCatching { LocalDate.parse(p.optString("added")) }.getOrNull()
        Product(title, p.optString("type", "Produk"), p.optString("description"), url,
            date)
    }.sortedByDescending { it.fresh }
}

@Composable
fun Products() {
    val context = LocalContext.current
    val cache = remember { context.getSharedPreferences("catalog", 0) }
    var products by remember {
        mutableStateOf(cache.getString("data", null)?.let { catalog(it) }
            ?: context.assets.open("produk.json").bufferedReader().use { catalog(it.readText()) })
    }
    var retry by remember { mutableIntStateOf(0) }
    var offline by remember { mutableStateOf(false) }
    LaunchedEffect(retry, MuseVpn.blocked) {
        if (!MuseVpn.allowed()) return@LaunchedEffect
        val age = System.currentTimeMillis() - cache.getLong("at", 0)
        if (retry == 0 && age in 0L until 21600000L) return@LaunchedEffect
        offline = false
        try {
            products = withContext(Dispatchers.IO) {
                val connection = URL(SOURCE).openConnection() as HttpsURLConnection
                try {
                    connection.connectTimeout = 6000
                    connection.readTimeout = 6000
                    connection.instanceFollowRedirects = false
                    check(connection.responseCode == 200)
                    val text = connection.inputStream.bufferedReader().use { reader ->
                        val out = StringBuilder()
                        val buf = CharArray(4096)
                        while (true) {
                            val n = reader.read(buf)
                            if (n < 0) break
                            check(out.length + n <= 524288)
                            out.append(buf, 0, n)
                        }
                        out.toString()
                    }
                    val list = catalog(text)
                    check(list.isNotEmpty() || JSONArray(text).length() == 0)
                    cache.edit().putString("data", text).putLong("at", System.currentTimeMillis()).apply()
                    list
                } finally { connection.disconnect() }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { offline = true }
    }
    fun visit(url: String) {
        if (url != STORE && !validProduct(url)) return
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "Browser tidak tersedia.", Toast.LENGTH_SHORT).show()
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item { Text("Produk premium", style = MaterialTheme.typography.titleMedium) }
        items(products) { p ->
            val dark = MaterialTheme.colorScheme.background.luminance() < .5f
            val muted = if (p.fresh) Color(0xFFFFE6D6) else if (dark) Color(0xFFA7ADA5) else Color(0xFF676B64)
            Surface(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                color = if (p.fresh) Color(0xFFA83A16) else if (dark) Color(0xFF2B2E2B) else Color(0xFFEFEFEB),
                contentColor = if (p.fresh) Color.White else MaterialTheme.colorScheme.onSurface) {
                BoxWithConstraints {
                    val flame = p.fresh && maxWidth >= 280.dp
                    if (flame) Image(painterResource(R.drawable.flame), null,
                        Modifier.align(Alignment.BottomEnd).offset((-14).dp, 6.dp).height(124.dp))
                    Column(Modifier.padding(22.dp)) {
                        Text(p.name, style = if (p.fresh) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold)
                        if (p.details.isNotBlank()) Text(p.details, Modifier.padding(top = 8.dp, end = if (flame) 92.dp else 0.dp), color = muted)
                        Column(Modifier.padding(end = if (flame) 90.dp else 0.dp)) {
                            val date = p.added?.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.forLanguageTag("id")))
                            Text(if (p.fresh) "${p.kind} baru, masuk $date" else p.kind,
                                Modifier.padding(top = 8.dp, bottom = 20.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                            if (p.fresh) Button({ visit(p.url) }, shape = RoundedCornerShape(9.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF7D270B))) {
                                Text("Lihat & beli")
                            } else OutlinedButton({ visit(p.url) }) { Text("Lihat & beli") }
                        }
                    }
                }
            }
        }
        item {
            if (products.isEmpty()) Text("Belum ada produk.")
            if (offline) {
                Text("Katalog tersimpan ditampilkan.", style = MaterialTheme.typography.bodySmall)
                TextButton({ retry++ }) { Text("Coba lagi") }
            }
            Text("Harga dan pembayaran tersedia di Lynk.", style = MaterialTheme.typography.bodySmall)
            TextButton({ visit(STORE) }) { Text("Lihat semua produk") }
        }
    }
}
