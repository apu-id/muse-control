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
        assertTrue(compareVersions("0.7.0.0.2-beta", "0.7.0.0.1-beta") > 0)
        assertTrue(compareVersions("0.7.0.0.3-beta", "0.7.0.0.2-beta") > 0)
        assertTrue(compareVersions("0.7.0.0.4-beta", "0.7.0.0.3-beta") > 0)
        assertTrue(compareVersions("0.7.0.0.5-beta", "0.7.0.0.4-beta") > 0)
    }

    @Test fun updaterAntiDowngradeDanSha() {
        assertTrue(isNewerRelease("0.7.0.0.2-beta", "0.7.0.0.1-beta"))
        assertFalse(isNewerRelease("0.7.0.0.1-beta", "0.7.0.0.1-beta"))
        assertFalse(isNewerRelease("0.7.0-beta", "0.7.0.0.1-beta"))
        assertFalse(isNewerRelease("0.6.9-beta", "0.7.0.0.2-beta"))
        val hex = sha256Hex("abc".toByteArray())
        assertEquals(64, hex.length)
        assertEquals(hex, parseSha256("$hex  muse-control.apk"))
        assertEquals(hex, parseSha256(hex.uppercase()))
        assertNull(parseSha256("bukan-hash"))
        assertNull(parseSha256(""))
        assertNull(parseSha256("abcd  muse-control.apk"))
    }

    @Test fun transferFormat() {
        // Parse JSON-nya sendiri tidak dites di sini (org.json tidak ada di
        // unit test lokal); yang dites logika murni allowlist-nya.
        assertEquals(2, Transfer.FORMAT)
        assertTrue(Transfer.avatarExtAllowed("webp"))
        assertTrue(Transfer.avatarExtAllowed("MP4"))
        assertFalse(Transfer.avatarExtAllowed("exe"))
        assertFalse(Transfer.avatarExtAllowed("../png"))
        assertTrue(Transfer.unlockCodeAllowed("locked-403"))
        assertFalse(Transfer.unlockCodeAllowed("jalan"))
        assertFalse(Transfer.unlockCodeAllowed("isi-chat"))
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

    @Test fun staleQueueDanAvatarBergerak() {
        assertEquals(listOf("a", "b"), staleQueueIds(listOf("a", "b", "a"), 16 * 60_000L))
        assertTrue(staleQueueIds(listOf("a"), 60_000L).isEmpty())
        assertTrue(Avatars.isMoving("mp4-video", false))
        assertTrue(Avatars.isMoving("webp-animasi", true))
        assertFalse(Avatars.isMoving("webp-statis", false))
        assertTrue(Avatars.keepExistingMoving(true, false))
        assertFalse(Avatars.keepExistingMoving(true, true))
        assertFalse(Avatars.keepExistingMoving(false, false))
    }

    @Test fun healthDanTesJalur() {
        assertEquals("JP / Tokyo", parseExitJson("{\"city\":\"Tokyo\",\"country\":\"JP\"}"))
        assertEquals("JP", parseExitJson("{\"country\":\"JP\"}"))
        assertNull(parseExitJson("{\"city\":\"Tokyo\"}"))
        assertNull(parseExitJson("bukan json"))
        val h = healthSummary(listOf("muse0", "muse1", "muse5"),
            listOf("Hidup", "Mati", "Captcha"), listOf(58, null, 12),
            listOf("12-28 18:27" to "locked-403"))
        assertEquals(1, h.alive); assertEquals(1, h.dead); assertEquals(1, h.captcha)
        assertEquals(12, h.lowestQuotaLeft); assertEquals("muse5", h.lowestQuotaLabel)
        assertTrue(h.line().contains("Masih locked"))
        assertFalse(tapAllowed(1000, 1500)); assertTrue(tapAllowed(1000, 2000))
        val ui = UiListState("muse", "Utama", "Hidup", true)
        assertEquals(ui, UiListState.decode(ui.encode()))
        assertEquals(UiListState(query = "x"), UiListState.decode("x\tNgawur\tNgawur\t9"))
    }

    @Test fun probeHealthDanAlasanKuota() {
        // Probe health harus baca data balik: baris status HTTP valid saja.
        assertTrue(probeResponseOk("HTTP/1.1 200 OK"))
        assertTrue(probeResponseOk("HTTP/1.0 301 Moved Permanently"))
        assertFalse(probeResponseOk(""))
        assertFalse(probeResponseOk("bukan http"))
        assertFalse(probeResponseOk("HTTP/2 200"))
        // Kode internal kuota tidak tampil ke user.
        assertFalse(quotaReasonLabel("belum-buka-usage").contains("belum-buka"))
        assertFalse(quotaReasonLabel("label-tidak-ketemu").contains("label-tidak"))
        assertFalse(quotaReasonLabel("host-salah-contoh").contains("host-salah"))
        assertTrue(quotaReasonLabel("belum-buka-usage").contains("Usage"))
    }

    @Test fun statusTeksOnlineTanpaDot() {
        // Tampil teks Online/Offline/Captcha, nilai internal tetap lama.
        assertEquals("Online", statusLabel("Hidup"))
        assertEquals("Offline", statusLabel("Mati"))
        assertEquals("Captcha", statusLabel("Captcha"))
        assertEquals("Belum dicek", statusLabel(null))
        assertEquals("Belum dicek", statusLabel("Belum dicek"))
        val h = healthSummary(listOf("a", "b"), listOf("Hidup", "Mati"),
            listOf(null, null), emptyList())
        assertTrue(h.compactLine().startsWith("Online 1 · Offline 1"))
        assertTrue(h.line().startsWith("Online 1 · Offline 1"))
    }

    @Test fun sectionPengaturanCollapse() {
        // Accordion satu terbuka: default keamanan, buka satu tutup lain.
        assertEquals(setOf("keamanan"), SettingsSections.decode(null))
        assertEquals(emptySet<String>(), SettingsSections.decode(""))
        var open = SettingsSections.defaultOpen
        open = SettingsSections.toggle(open, "backup")
        assertEquals(setOf("backup"), open)
        open = SettingsSections.toggle(open, "backup")
        assertEquals(emptySet<String>(), open)
        assertEquals(open, SettingsSections.toggle(open, "asing"))
        // State lama multi-open migrasi ke satu, encode satu id.
        assertEquals(setOf("keamanan"), SettingsSections.decode("keamanan,privasi"))
        assertEquals("update", SettingsSections.encode(setOf("update")))
        assertEquals(setOf("update"), SettingsSections.decode("update,asing"))
        // Error auto-buka section-nya.
        assertEquals(setOf("update"), SettingsSections.openForError("update"))
        assertEquals(SettingsSections.defaultOpen,
            SettingsSections.openForError("asing"))
    }

    @Test fun kartuRingkasDanAvatarIdleWaking() {
        // Screenshot 0.7.0.0.5: persen kuota + jam kepotong ellipsis.
        assertEquals("JP Nishio · Kuota 81%",
            cardExitQuotaLine("JP / Nishio", "Hidup", "Kuota 81%"))
        assertEquals("JP Nishio · Kuota —",
            cardExitQuotaLine("JP / Nishio", "Hidup", "Kuota —"))
        // Offline: exit stale dilabeli terakhir, bukan kayak aktif.
        assertEquals("Terakhir JP Nishio · Kuota —",
            cardExitQuotaLine("JP / Nishio", "Mati", "Kuota —"))
        assertEquals("Tanpa proxy · Kuota —",
            cardExitQuotaLine(null, "Mati", "Kuota —", noProxy = true))
        assertEquals("Video bisa", unlockCardLabel("bisa"))
        assertEquals(null, unlockCardLabel("perlu-login"))
        // State resmi avatar Muse (7 persis), bukan thinking/talking.
        assertEquals(listOf("idle", "connecting", "waking", "working",
            "waiting_for_subagents", "making_something", "milestone_level_up"),
            AVATAR_STATES)
        assertEquals("idle", avatarStateOf("avatar-idle.mp4"))
        assertEquals("connecting", avatarStateOf("muse-connecting"))
        assertEquals("waking", avatarStateOf("muse waking-up video"))
        assertEquals("working", avatarStateOf("avatar_working.mp4"))
        assertEquals("waiting_for_subagents",
            avatarStateOf("waiting-for-subagents"))
        assertEquals("making_something", avatarStateOf("making something"))
        assertEquals("milestone_level_up", avatarStateOf("milestone-level-up"))
        assertEquals(null, avatarStateOf("avatar-talk-thinking-listening"))
        assertEquals("biasa", avatarCandidateKind("profile-photo"))
        // Label kartu: idle tanpa label, 6 state lain ringkas.
        assertEquals(null, avatarStateLabel("idle"))
        assertEquals("waking", avatarStateLabel("waking"))
        assertEquals("working", avatarStateLabel("working"))
        assertEquals("making", avatarStateLabel("making_something"))
        assertEquals("waiting", avatarStateLabel("waiting_for_subagents"))
        assertEquals("connecting", avatarStateLabel("connecting"))
        assertEquals("milestone", avatarStateLabel("milestone_level_up"))
        assertEquals(true, avatarStateTransient("waking"))
        assertEquals(true, avatarStateTransient("connecting"))
        assertEquals(true, avatarStateTransient("milestone_level_up"))
        assertEquals(false, avatarStateTransient("working"))
        // Keputusan ganti: waking ikut sinkron seperti state lain, sama
        // diam, cache ganti penunjuk, beda hash capture, refresh paksa.
        assertEquals("simpan", avatarStateDecision("working", "waking", false, false, false))
        assertEquals("ganti-cache",
            avatarStateDecision("idle", "waking", true, true, false))
        assertEquals("sama",
            avatarStateDecision("waking", "waking", true, true, false))
        assertEquals("lewati", avatarStateDecision("idle", null, false, false, false))
        assertEquals("sama", avatarStateDecision("working", "working", true, true, false))
        assertEquals("ganti-cache",
            avatarStateDecision("idle", "working", true, true, false))
        assertEquals("simpan",
            avatarStateDecision("idle", "making_something", false, false, false))
        assertEquals("simpan",
            avatarStateDecision("working", "working", true, false, false))
        assertEquals("simpan",
            avatarStateDecision("working", "working", true, true, true))
        // Probe berkala terbatas: 15 dtk, maks 40x.
        assertEquals(true, avatarProbeAllowed(0, 0L, 20_000L))
        assertEquals(false, avatarProbeAllowed(1, 10_000L, 20_000L))
        assertEquals(false, avatarProbeAllowed(40, 0L, 999_999L))
    }

    @Test fun layoutAntiScroll() {
        // Chrome idle 118dp, banner masalah 164dp.
        assertEquals(118, AntiScrollLayout.chromeDp(false))
        assertEquals(164, AntiScrollLayout.chromeDp(true))
        assertEquals(88, AntiScrollLayout.CARD_DP)
        // 360x740-800dp: 6-7 akun utuh idle, tetap 6 saat banner.
        assertEquals(6, AntiScrollLayout.visibleCards(740))
        assertEquals(7, AntiScrollLayout.visibleCards(800))
        assertEquals(6, AntiScrollLayout.visibleCards(740, bannerProblem = true))
        // Font 1.3 kartu tumbuh, masih 5 akun di 740dp.
        assertEquals(104, AntiScrollLayout.cardDp(1.3f))
        assertEquals(5, AntiScrollLayout.visibleCards(740, fontScale = 1.3f))
        // Layar 320dp: kolom teks kartu masih 92dp, sentuh tetap 48.
        assertEquals(92, AntiScrollLayout.cardTextWidthDp(320))
        assertEquals(48, AntiScrollLayout.TOUCH_DP)
        // Kuota satu baris ringkas kartu padat.
        val q = parseQuotaText(
            "Usage 19% used Resets Jan 4 Additional tokens Never expires")!!
        assertEquals("Kuota 81%", q.shortLabel())
    }

    @Test fun kuotaIndonesiaDanHeaderRingkas() {
        // Bukti video v0.7.0.0.3: "19% used Additional tokens Never
        // expires" + reset Jan 4 harus tampil Indonesia penuh.
        val q = parseQuotaText(
            "Usage 19% used Resets Jan 4 Additional tokens Never expires")!!
        assertEquals(19, q.percentUsed); assertEquals(81, q.percentLeft)
        assertEquals("token tambahan tidak kedaluwarsa", q.additional)
        assertFalse(q.reset.contains("Additional"))
        val label = q.label()
        assertTrue(label.contains("Kuota terpakai 19%"))
        assertTrue(label.contains("sisa 81%"))
        assertTrue(label.contains("reset 4 Jan"))
        assertTrue(label.contains("token tambahan tidak kedaluwarsa"))
        for (en in listOf("used", "Additional", "Never", "expires"))
            assertFalse(label, label.contains(en))
        assertEquals("5 Mei 2026", normalizeQuotaReset("May 5, 2026"))
        assertEquals("4 Jan", normalizeQuotaReset("Jan 4"))
        assertEquals("Gratis", normalizeQuotaTier("Free"))
        // Ringkasan header maks 2 baris, Belum dicek tidak disembunyikan.
        val h = healthSummary(listOf("muse0", "muse1"),
            listOf(null, "Hidup"), listOf(81, null), emptyList())
        assertEquals(1, h.unchecked)
        assertTrue(h.compactLine().lines().size <= 2)
        assertTrue(h.compactLine().contains("Belum dicek 1"))
        // Filter status Belum dicek persisten.
        val ui = UiListState("", "Semua", "Belum dicek", false)
        assertEquals(ui, UiListState.decode(ui.encode()))
    }

    @Test fun logRedactionFixtureRahasia() {
        val fake = listOf(
            "email palsu@example.com login",
            "Authorization: Bearer abcdefghijklmnopqrstuvwxyz0123456789",
            "Cookie: sessionKey=rahasia-palsu; sid=xyz",
            "https://contoh.test/cb?code=rahasia123&state=xyz",
            "api_key=rahasia-palsu-123456",
            "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturepalsu",
            "wss://host.example/ws?k=" + "a".repeat(64))
        for (raw in fake) {
            val out = redact(raw)
            assertTrue(raw, out.contains("***"))
            for (leak in listOf("palsu@example", "rahasia", "abcdefghijklmnopqrstuvwxyz0123456789",
                    "signaturepalsu", "a".repeat(64)))
                assertFalse("$raw -> $out", out.contains(leak))
        }
        // Yang aman tetap terbaca.
        assertEquals("exit JP / Tokyo", redact("exit JP / Tokyo"))
        assertEquals("tokenLen=64", redact("tokenLen=64"))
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

    @Test fun retryAvatarQuotaProxyDanLogDetail() {
        // Avatar: backoff naik, streak 3 berhenti.
        assertEquals(8_000L, avatarRetryDelayMs(0))
        assertTrue(avatarRetryDelayMs(2) > avatarRetryDelayMs(1))
        assertTrue(avatarRetryDelayMs(3) < 0)
        assertEquals("host-salah", avatarFailKey("host-salah-"))
        assertEquals("kandidat-0", avatarFailKey("kandidat-0-img0-vid0"))
        // Quota nav maks 6 percobaan.
        assertTrue(usageNavDelayMs(0) > 0); assertTrue(usageNavDelayMs(6) < 0)
        assertTrue(quotaReasonLabel("settings-tidak-ketemu").contains("manual"))
        // Proxy DNS/SSL retryable + label jujur tanpa IP.
        assertTrue(proxyRetryable("UnknownHostException"))
        assertTrue(proxyRetryable("SSLHandshakeException"))
        assertFalse(proxyRetryable("IllegalArgumentException"))
        assertTrue(proxyErrorLabel("UnknownHostException").contains("DNS"))
        // Log detail: ringkas sembunyikan DEBUG, filter kategori/cari/akun.
        val dbg = LogLine("2026-12-28 21:35:53.123", "DEBUG", "avatar", "abc", "gagal kandidat")
        val wrn = LogLine("2026-12-28 21:35:53.123", "WARN", "quota", "abc", "settings tidak ketemu")
        assertFalse(logMatches(dbg, "Semua", "Semua", "", "", detail = false))
        assertTrue(logMatches(dbg, "DEBUG", "avatar", "abc", "kandidat", detail = true))
        assertFalse(logMatches(wrn, "Semua", "avatar", "", "", detail = true))
        assertTrue(logMatches(wrn, "WARN", "quota", "", "settings", detail = false))
        assertTrue(LOG_CATEGORIES.containsAll(listOf("slot","proxy","avatar","quota","unlock","halaman","sesi")))
        // Redaksi detail: IP, email, token, cookie tidak lolos.
        val r = redact("gagal 10.0.0.5:443 user@mail.com token=rahasia123456 Cookie: session=abc")
        assertFalse(r.contains("10.0.0.5")); assertFalse(r.contains("user@mail.com"))
        assertFalse(r.contains("rahasia")); assertFalse(r.contains("session=abc"))
    }
}
