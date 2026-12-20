package id.ncholis.muse

import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*

// Dialog sistem memberikan akses hanya untuk berkas yang dipilih pengguna.
@Composable
fun AttachmentPicker(session: Session) {
    var pending by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var document by remember { mutableIntStateOf(-1) }
    fun finish(files: List<Uri>) {
        val callback = pending ?: return
        pending = null
        val valid = files.isNotEmpty() && files.all { it.scheme == "content" && !it.authority.isNullOrBlank() }
        val same = session.samePage(document) && session.original
        callback.onReceiveValue(if (valid && same) files.toTypedArray() else null)
        if (files.isNotEmpty() && (!valid || !same)) session.error = "Pilih kembali berkas di obrolan yang aktif."
    }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { finish(listOfNotNull(it)) }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { finish(it) }
    DisposableEffect(session) {
        session.page.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams): Boolean {
                if (pending != null || !session.original || !session.samePage(session.generation) ||
                    params.mode !in listOf(FileChooserParams.MODE_OPEN, FileChooserParams.MODE_OPEN_MULTIPLE)) {
                    callback.onReceiveValue(null)
                    return true
                }
                pending = callback
                document = session.generation
                val types = params.acceptTypes.flatMap { it.split(',') }.map { it.trim() }
                    .filter { '/' in it }.ifEmpty { listOf("*/*") }.toTypedArray()
                try {
                    if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) many.launch(types)
                    else one.launch(types)
                } catch (_: android.content.ActivityNotFoundException) {
                    finish(emptyList())
                    session.error = "Pemilih berkas Android tidak tersedia."
                }
                return true
            }
        }
        onDispose {
            session.page.webChromeClient = null
            finish(emptyList())
        }
    }
}
