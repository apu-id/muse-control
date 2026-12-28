package id.apu.musecontrol

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun quotaParser() {
        val en = parseQuotaText("Usage 42% used. Plan: Pro. Resets at Jan 5, 2026 09:00")!!
        assertEquals(42, en.percentUsed); assertEquals(58, en.percentLeft)
        assertEquals("Pro", en.tier); assertTrue(en.reset.contains("Jan 5"))
        val id = parseQuotaText("Penggunaan kuota 75% terpakai. Paket: Gratis. Reset pada 5 Jan 2026")!!
        assertEquals(75, id.percentUsed); assertEquals("Gratis", id.tier)
        assertTrue(id.reset.contains("5 Jan"))
        assertEquals(30, parseQuotaText("Quota: 70% remaining")!!.percentUsed)
        assertEquals(30, parseQuotaText("Kuota tersisa 70%")!!.percentUsed)
        assertNull(parseQuotaText("diskon 42% hari ini"))
        assertNull(parseQuotaText("Usage tanpa persen"))
    }

    @Test fun versionCompare() {
        assertTrue(compareVersions("0.6.4-beta", "0.6.3-beta") > 0)
        assertTrue(compareVersions("v1.0.0", "0.9.9") > 0)
        assertEquals(0, compareVersions("0.6.4", "v0.6.4-beta"))
        assertTrue(compareVersions("0.6.3", "0.6.4") < 0)
        assertTrue(compareVersions("0.7.0.0.1-beta", "0.7.0-beta") > 0)
    }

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
        val w = parseProxy("wss://jp.example/ws?k=dummy")!!
        assertEquals("wss", w.type); assertEquals(443, w.port); assertEquals("/ws", w.path); assertEquals("dummy", w.pass)
        assertEquals("dummy", parseProxy("wss://dummy@jp.example")!!.pass)
        assertEquals(8443, parseProxy("wss://jp.example:8443/tunnel?k=dummy")!!.port)
        assertNull(parseProxy("wss://"))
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

    @Test fun failover() {
        val switches = mutableListOf<Int>()
        fun dead() = Failover(2) { switches.add(it) }
        // Healthy proxy, broken target: no switch.
        assertThrows(Exception::class.java) { dead().run<Int>({ true }) { error("target") } }
        assertTrue(switches.isEmpty())
        // Dead primary: switch once, then stay on the backup.
        val f = dead()
        repeat(2) { assertEquals(1, f.run({ false }) { n -> if (n == 0) error("dead") else n }) }
        assertEquals(listOf(1), switches)
        // Both dead: fail closed.
        assertThrows(Exception::class.java) { dead().run<Int>({ false }) { error("dead") } }
    }

    @Test fun backupEditing() {
        val a = Account("id", "x", "socks5", "h", 1)
        val b = editBackup(a, "http://u:p@other:8080")!!
        assertEquals(a.host, b.host)
        assertEquals("", editBackup(b, "-")!!.backup)
        assertEquals("", editProxy(b, "-")!!.backup)
        assertNull(editBackup(Account("id", "x"), "http://other:8080"))
    }

    @Test fun denyWords() {
        val deny = Regex(DENY, RegexOption.IGNORE_CASE)
        assertTrue(deny.containsMatchIn("Run shell command"))
        assertTrue(deny.containsMatchIn("Hapus file"))
    }

    @Test fun unlockExitResmi() {
        assertTrue(officialExit("JP / Tokyo"))
        assertTrue(officialExit("US / New York"))
        assertFalse(officialExit("ID / Jakarta"))
        assertFalse(officialExit("proxy gagal"))
        assertFalse(officialExit(null))
        assertEquals("Video bisa", unlockLabel("bisa"))
        assertEquals(3, UnlockQueue.MAX)
    }

    @Test fun proxyPasteWrap() {
        val p = parseProxy("wss://jp.example/ws?k=abc\n def")!!
        assertEquals("abcdef", p.pass)
        assertEquals("/ws", p.path)
    }

    @Test fun proxyPasteKotorUtuh() {
        val tok = "a".repeat(64)
        // Prompt terminal, kutip, wrap, tanda baca nempel, skema kapital.
        for (raw in listOf(
            "$ cat ~/proxy-wss.txt\nWSS://JP.Example/ws?k=$tok\n$",
            "\"wss://jp.example/ws?k=${tok.take(32)}\n${tok.drop(32)}.\"",
            "(wss://jp.example/ws?k=$tok)",
            "wss://jp.example/ws?k=$tok&x=1")) {
            val p = parseProxy(raw)!!
            assertEquals(raw, tok, p.pass)
            assertEquals("jp.example", p.host); assertEquals("/ws", p.path); assertEquals(443, p.port)
        }
        assertEquals("a+b", parseProxy("wss://jp.example/ws?k=a%2Bb")!!.pass)
        assertEquals("a%2Bb", percentEncode("a+b"))
        // Summary aman: panjang saja.
        val sum = proxySummary(parseProxy("wss://jp.example/ws?k=$tok")!!)
        assertEquals("wss jp.example:443/ws tokenLen=64", sum)
        assertFalse(sum.contains(tok))
        assertEquals(sum, redact("mengecek proxy $sum").removePrefix("mengecek proxy "))
        assertEquals("token=***", redact("token=$tok"))
        // Backup disimpan kanonis, parse ulang token utuh.
        val a = Account("id", "x", "wss", "jp.example", 443, "", tok)
        val b = editBackup(a, " wss://jp.example/ws?k=$tok. ")!!
        assertEquals(tok, parseProxy(b.backup)!!.pass)
    }
}
