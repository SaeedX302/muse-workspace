package id.ncholis.muse

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup.LayoutParams
import android.webkit.*
import androidx.core.view.doOnLayout
import androidx.compose.runtime.*
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

data class Message(val user: Boolean, val text: String)

@SuppressLint("SetJavaScriptEnabled")
class Session(private val context: Context, private val profile: String, private var openChat: Boolean, val saveQuota: (String) -> Unit) {
    private val scripts = listOf("quota", "read_chat", "send", "submit").associateWith {
        context.assets.open("$it.js").bufferedReader().use { reader -> reader.readText() }
    }
    var messages by mutableStateOf(emptyList<Message>())
    var status by mutableStateOf("Menghubungkan…")
    var ready by mutableStateOf(false)
    var sending by mutableStateOf(false)
    var original by mutableStateOf(true)
    var error by mutableStateOf("")
    var loading by mutableStateOf(true)
    var needsLogin by mutableStateOf(false)
    private var generation = 0
    private var loaded = false

    val page = WebView(context).apply {
        if (profile != "default") WebViewCompat.setProfile(this, profile)
        // WebView dengan tinggi WRAP_CONTENT dapat menghitung 100dvh sebagai nol.
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame || allowed(request.url.toString())) return false
                error = "Alamat di luar Muse dan penyedia login diblokir."
                return true
            }

            override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) {
                generation++
                loading = true
                needsLogin = false
                loaded = false
                ready = false
                messages = emptyList()
                status = "Memuat…"
                error = ""
                if (!allowed(url)) {
                    view.stopLoading()
                    error = "Alamat tidak diizinkan."
                }
                if (!allowed(url, true)) original = true
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (url != view.url) return
                loading = false
                loaded = allowed(url, true)
                if (!loaded) status = "Masuk ke Muse"
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                if (request.isForMainFrame) {
                    loading = false
                    error = "Gagal membuka Muse. Periksa koneksi lalu muat ulang."
                }
            }
        }
        doOnLayout { loadUrl("https://muse.ai/") }
    }

    // Periksa lagi di dokumen tujuan jika navigasi terjadi saat perintah mengantre.
    private suspend fun runScript(js: String): JSONObject? {
        if (!loaded || !allowed(page.url, true)) return null
        val start = generation
        val value = withTimeoutOrNull(5000) {
            suspendCancellableCoroutine<String?> { c ->
                page.evaluateJavascript("location.origin === 'https://muse.ai' ? ($js) : null") {
                    if (c.isActive) c.resume(it)
                }
            }
        } ?: return null
        if (start != generation) return null
        return runCatching { JSONObject(JSONTokener(value).nextValue() as String) }.getOrNull()
    }

    suspend fun observe(onlyQuota: Boolean = false) {
        var lastPage = -1
        var nextQuota = 0L
        val read = scripts.getValue("read_chat").replace("__LIMIT__", "80")
        while (true) {
            delay(1500)
            if (!loaded) continue
            if (lastPage != generation) {
                lastPage = generation
                nextQuota = 0
            }
            val chat = if (onlyQuota) null else runScript(read)
            if (generation != lastPage) continue
            needsLogin = chat?.optBoolean("loggedIn", true) == false
            if (needsLogin) {
                openChat = false
                original = true
                messages = emptyList()
            }
            ready = chat != null && (chat.optBoolean("ok") || chat.optBoolean("emptyStart"))
            if (ready && chat != null) {
                if (openChat) {
                    original = false
                    openChat = false
                }
                val rows = chat.optJSONArray("messages")
                messages = (0 until (rows?.length() ?: 0)).mapNotNull {
                    val m = rows?.optJSONObject(it) ?: return@mapNotNull null
                    Message(m.optString("role") == "user", m.optString("text"))
                }
                if (chat.optBoolean("working") || chat.optBoolean("pendingApproval")) ready = false
                status = when {
                    chat.optBoolean("pendingApproval") -> "Periksa izin di halaman Muse"
                    chat.optBoolean("working") -> "Muse sedang menulis…"
                    else -> "Terhubung"
                }
            } else {
                status = if (needsLogin) "Masuk ke Muse" else "Pilih obrolan di Muse"
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (now >= nextQuota) {
                val quota = runScript(scripts.getValue("quota")) ?: continue
                if (quota.optBoolean("pending")) continue
                val login = quota.optBoolean("loggedIn")
                val prefs = context.getSharedPreferences("workspace", Context.MODE_PRIVATE)
                if (quota.optBoolean("ok")) prefs.edit()
                    .putString("reset-$profile", quota.optString("resetText", ""))
                    .putInt("extra-$profile", quota.optInt("extraUsedPercent", -1)).apply()
                saveQuota(when {
                    !quota.optBoolean("ok") -> "Kuota belum terbaca"
                    !login -> "Perlu masuk"
                    quota.optString("planValue") == "Tanpa batas" -> "Tanpa batas"
                    else -> remaining(quota.optInt("planUsedPercent", -1))
                })
                if (onlyQuota) return
                nextQuota = now + if (login) 60000 else 8000
            }
        }
    }

    suspend fun send(text: String): Boolean {
        if (!ready || sending || text.isBlank()) return false
        sending = true
        val start = generation
        return try {
            val fill = scripts.getValue("send").replace("__APPEND__", "false")
                .replace("__TEXT__", JSONObject.quote(text))
            if (runScript(fill)?.optBoolean("ok") != true) return false
            delay(400)
            generation == start && ready && runScript(scripts.getValue("submit"))?.optBoolean("ok") == true
        } finally {
            sending = false
        }
    }
}

fun profilesAvailable() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
