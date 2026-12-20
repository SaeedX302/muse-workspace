package id.ncholis.muse

import org.junit.Assert.*
import org.junit.Test

class PolicyTest {
    @Test fun tautanProduk() {
        assertTrue(validProduct("https://lynk.id/nrcois/produk-1"))
        for (url in listOf("http://lynk.id/nrcois/a", "https://lynk.id.example/nrcois/a",
            "https://lynk.id/nrcois/../lain", "https://lynk.id@contoh.com/nrcois/a",
            "https://lynk.id/lain/a", "javascript:void(0)")) assertFalse(validProduct(url))
    }

    @Test fun konteksGrup() {
        assertEquals("Tanya", groupPrompt("Tanya", emptyList(), false))
        val review = groupPrompt("Tanya", listOf("A\nB", "C"), true)
        assertTrue(review.contains("Tinjau"))
        assertTrue(review.endsWith("> A\n> B\n\n> C"))
        assertTrue(groupPrompt("Tanya", listOf("A"), false).contains("Lanjutkan"))
    }
    @Test fun bacaSkill() {
        val skill = parseSkill("\uFEFF---\r\nname: 'uji'\r\ndescription: >\n  satu\n  dua\n---\nTeks")
        assertEquals("uji", skill.name)
        assertEquals("satu dua", skill.description)
        assertEquals("Teks\n\n---\n\nPesan", skill.insert("Pesan"))
        assertEquals("Awal\nAkhir", Entry(false, "uji", "Akhir").insert("Awal"))
        assertTrue(runCatching { parseSkill("---\ndescription: x\n---\ny") }.isFailure)
        assertTrue(runCatching { parseSkill("name: salah") }.isFailure)
    }

    @Test fun batasiKonteks() {
        val chat = (1..13).map { Message(it % 2 == 1, "pesan-$it.", it.toString()) }
        val preview = contextDraft(chat)
        assertFalse(preview.contains("pesan-1."))
        assertTrue(preview.contains("Muse: pesan-2."))
        assertTrue(preview.endsWith("Saya: pesan-13."))
        val long = contextDraft(listOf(Message(true, "😀".repeat(9000), "a")))
        assertEquals(8000, long.codePointCount(0, long.length))
        assertEquals("", contextDraft(emptyList()))
    }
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
