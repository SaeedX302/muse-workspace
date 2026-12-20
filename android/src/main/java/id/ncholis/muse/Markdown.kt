package id.ncholis.muse

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

fun markdown(rows: List<Pair<String, String>>) = buildString {
    appendLine("# Muse Workspace")
    appendLine()
    appendLine("Salinan ${rows.size} pesan yang dimuat. Riwayat dapat terpotong. Lampiran tidak disertakan.")
    for ((author, body) in rows) {
        appendLine()
        appendLine("## " + author.replace('\n', ' '))
        appendLine()
        appendLine(body)
    }
}

@Composable
fun rememberExport(): (List<Pair<String, String>>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    val launcher = rememberLauncherForActivityResult(CreateDocument("text/markdown")) { uri ->
        val rows = snapshot
        snapshot = emptyList()
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val status = try {
                withContext(Dispatchers.IO) {
                    require(rows.isNotEmpty() && uri.scheme == "content")
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                        it.write(markdown(rows))
                    }
                }
                "${rows.size} pesan tersimpan."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { "Ekspor gagal. Coba lagi." }
            Toast.makeText(context, status, Toast.LENGTH_LONG).show()
        }
    }
    return {
        snapshot = it
        launcher.launch("Obrolan-Muse.md")
    }
}
