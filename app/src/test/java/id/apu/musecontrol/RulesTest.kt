package id.apu.musecontrol

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun vaultRoundTrip() {
        val sealed = Vault.seal("halo".toByteArray(), "rahasia-panjang".toCharArray())
        assertEquals("halo", String(Vault.open(sealed, "rahasia-panjang".toCharArray())))
        assertThrows(Exception::class.java) { Vault.open(sealed, "salah".toCharArray()) }
    }

    @Test fun proxyParsing() {
        assertEquals("none", parseProxy("")!!.type)
        assertEquals(1080, parseProxy("socks5://u:p@host:1080")!!.port)
        assertNull(parseProxy("host:1080"))
        assertNull(parseProxy("http://host:70000"))
    }

    @Test fun cookieParsing() {
        val good = "#HttpOnly_.muse.ai\tTRUE\t/\tTRUE\t0\tsid\tabc"
        val bad = "evil.com\tFALSE\t/\tTRUE\t0\ta\tb\nrusak"
        val (ok, skipped) = parseCookies(good + "\n" + bad, 1000)
        assertEquals(1, ok.size)
        assertEquals(2, skipped)
        assertTrue(ok[0].second.contains("HttpOnly"))
    }

    @Test fun logRedaction() {
        for (secret in listOf("password=rahasia", "Cookie: sid=abc", "otp 123456",
                "socks5://u:rahasia@host:1", "a".repeat(40))) {
            val out = redact(secret)
            assertTrue(out, out.contains("***"))
            assertFalse(out, out.contains("rahasia") || out.contains("123456") || out.contains("abc"))
        }
        assertEquals("HTTP 401", redact("HTTP 401"))
    }

    @Test fun proxyEditing() {
        val a = Account("id", "x", "socks5", "h", 1, "u", "p")
        assertEquals(a, editProxy(a, " "))
        assertEquals("none", editProxy(a, "-")!!.type)
        val b = editProxy(a, "http://other:8080")!!
        assertEquals("id", b.id)
        assertEquals("", b.pass)
        assertNull(editProxy(a, "salah"))
    }

    @Test fun denyWords() {
        val deny = Regex(DENY, RegexOption.IGNORE_CASE)
        assertTrue(deny.containsMatchIn("Run shell command"))
        assertTrue(deny.containsMatchIn("Hapus file"))
    }
}
