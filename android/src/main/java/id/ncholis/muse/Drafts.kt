package id.ncholis.muse

import androidx.lifecycle.ViewModel
import androidx.compose.runtime.*

// Draf tidak ditulis ke disk dan hilang saat proses aplikasi berakhir.
class Drafts : ViewModel() {
    var pending by mutableStateOf<Pair<String, String>?>(null)
    private val values = mutableMapOf<Pair<String, String>, String>()

    fun read(account: String, thread: String) = values[account to thread].orEmpty()

    fun forget(account: String) {
        values.keys.removeAll { it.first == account }
        if (pending?.first == account) pending = null
    }

    fun write(account: String, thread: String, text: String) {
        if (thread.isEmpty()) return
        if (text.isEmpty()) values.remove(account to thread)
        else values[account to thread] = text
    }
}
