package id.ncholis.muse

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection

private const val STORE = "https://lynk.id/nrcois"
private const val SOURCE = "https://raw.githubusercontent.com/ncholis/muse-workspace/main/produk.json"
private data class Product(val name: String, val kind: String, val details: String, val url: String, val fresh: Boolean)

fun validProduct(url: String) = Regex("https://lynk[.]id/nrcois/[a-zA-Z0-9_-]+/?").matches(url)

private fun catalog(text: String): List<Product> {
    val items = JSONArray(text)
    val today = LocalDate.now()
    return (0 until items.length()).mapNotNull { i ->
        val p = items.optJSONObject(i) ?: return@mapNotNull null
        val url = p.optString("url")
        val title = p.optString("name").trim()
        if (!validProduct(url) || title.isEmpty()) return@mapNotNull null
        val date = runCatching { LocalDate.parse(p.optString("added")) }.getOrNull()
        Product(title, p.optString("type", "Produk"), p.optString("description"), url,
            date != null && date in today.minusDays(13)..today)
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
    LaunchedEffect(retry) {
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
            Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.kind + if (p.fresh) "  ·  Baru" else "", color = MaterialTheme.colorScheme.primary)
                    Text(p.name, style = MaterialTheme.typography.titleLarge)
                    if (p.details.isNotBlank()) Text(p.details)
                    Button({ visit(p.url) }) { Text("Lihat & beli") }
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
