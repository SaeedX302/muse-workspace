package id.ncholis.muse

import org.junit.Assert.*
import org.junit.Test

class PolicyTest {
    @Test fun pisahkanDraf() {
        val drafts = Drafts()
        drafts.write("a", "utama", "satu")
        drafts.write("b", "utama", "dua")
        drafts.write("a", "lain", "tiga")
        assertEquals("satu", drafts.read("a", "utama"))
        assertEquals("dua", drafts.read("b", "utama"))
        drafts.write("a", "utama", "")
        assertEquals("", drafts.read("a", "utama"))
        assertEquals("tiga", drafts.read("a", "lain"))
    }
    @Test fun pilihAkun() {
        val a = Account("a", "A", "", false, "Sisa 0%", 20, "", 0)
        val b = a.copy(id = "b", quota = "Sisa 5%", extra = -1)
        val c = a.copy(id = "c", quota = "Perlu masuk")
        assertEquals(b, bestAccount(listOf(a, b, c)))
        assertEquals(a, bestAccount(listOf(a, c)))
        assertNull(bestAccount(listOf(c, a.copy(extra = 100))))
    }
    @Test fun batasHalaman() {
        assertTrue(allowed("https://muse.ai/chat", true))
        assertTrue(allowed("https://auth.meta.com/login"))
        assertFalse(allowed("https://auth.meta.com/login", true))
        assertFalse(allowed("https://sub.muse.ai/", true))
        listOf(null, "http://muse.ai/", "https://muse.ai.example/", "https://evilmuse.ai",
            "https://user@muse.ai", "https://muse.ai:8080", "javascript:void(0)").forEach {
            assertFalse(allowed(it))
        }
    }

    @Test fun sisaKuota() {
        assertEquals("Sisa 75%", remaining(25))
        assertEquals("Sisa 0%", remaining(100))
        assertEquals("Kuota belum terbaca", remaining(-1))
    }
}
