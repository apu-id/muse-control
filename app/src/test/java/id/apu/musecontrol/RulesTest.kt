package id.apu.musecontrol

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun sesiPersisten17() {
        assertEquals("pasang", dataSuffixDecision("", "a1"))
        assertEquals("sudah", dataSuffixDecision("a1", "a1"))
        assertEquals("restart", dataSuffixDecision("a1", "a2"))
        assertFalse(debugLogSendAllowed(true, 10))
        assertTrue(validDebugLogEndpoint(DEFAULT_LOG_ENDPOINT))
        assertTrue(debugLogSendAllowed(true, 10, DEFAULT_LOG_ENDPOINT))
        assertTrue(debugLogSendAllowed(true, 10, "https://example.com/log"))
        assertFalse(debugLogSendAllowed(false, 10, "https://example.com/log"))
        assertFalse(debugLogSendAllowed(true, 0, "https://example.com/log"))
        assertFalse(validDebugLogEndpoint("http://example.com/log"))
        assertFalse(validDebugLogEndpoint(""))
        assertFalse(validDebugLogEndpoint("https://user:pass@example.com/log"))
    }
    @Test fun swarm19Batch() {
        // Endpoint/CONNECT privat + .local ditolak, publik 443 lolos.
        for (bad in listOf("https://127.0.0.1/log", "https://10.0.0.5/log",
                "https://192.168.1.1/log", "https://100.64.0.1/log",
                "https://[::1]/log", "https://[fe80::1]/log",
                "https://nas.local/log", "https://intranet/log",
                "https://example.com:8443/log"))
            assertFalse(bad, validDebugLogEndpoint(bad))
        assertTrue(validDebugLogEndpoint("https://example.com/log"))
        assertTrue(connectTargetAllowed("muse.ai", 443))
        assertFalse(connectTargetAllowed("muse.ai", 80))
        assertFalse(connectTargetAllowed("192.168.1.1", 443))
        assertFalse(connectTargetAllowed("printer.local", 443))
        assertTrue(plainWsAllowed("100.79.89.70"))
        assertTrue(plainWsAllowed("nas.local"))
        assertFalse(plainWsAllowed("jp.example.com"))
        // Redaksi host/label/IPv6/path.
        val r = redact("gagal jp.apu.web.id:443 [2001:db8::1] fe80::1 " +
            "/data/user/0/id.apu/files/cookies_a https://x.example.com/p?k=abc")
        for (leak in listOf("apu.web", "2001:db8", "fe80", "/data/user", "x.example"))
            assertFalse("$leak di $r", r.contains(leak))
        assertEquals("akun *** gagal ***",
            redactKnownLabels("akun Regsi Wahyu gagal regsi wahyu",
                listOf("Regsi Wahyu")))
        // Updater allowlist + cap.
        assertTrue(updaterUrlAllowed(
            "https://api.github.com/repos/apu-id/muse-control/releases/latest"))
        assertTrue(updaterUrlAllowed(
            "https://release-assets.githubusercontent.com/x.apk"))
        assertFalse(updaterUrlAllowed("https://evil.example.com/x.apk"))
        assertFalse(updaterUrlAllowed("http://github.com/x.apk"))
        assertTrue(UPDATER_MAX_APK_BYTES in 50_000_000..200_000_000)
        // Initials nyata.
        assertEquals("M1", accountInitials("MUSE-1"))
        assertEquals("RW", accountInitials("Regsi Wahyu"))
        assertEquals("MU", accountInitials("Muse"))
    }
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
        assertFalse(deny.containsMatchIn("Run shell command"))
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
        assertEquals("Keluar", statusLabel("Mati"))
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
        assertEquals("Jalur JP Nishio · Kuota 81%",
            cardExitQuotaLine("JP / Nishio", "Hidup", "Kuota 81%"))
        assertEquals("Jalur JP Nishio · Kuota —",
            cardExitQuotaLine("JP / Nishio", "Hidup", "Kuota —"))
        // Offline: exit stale dilabeli terakhir, bukan kayak aktif.
        assertEquals("Terakhir Jalur JP Nishio · Kuota —",
            cardExitQuotaLine("JP / Nishio", "Mati", "Kuota —"))
        assertEquals("Jalur langsung · Kuota —",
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
        assertEquals("wss ***:443 tokenLen=64", sum)
        assertFalse(sum.contains("jp.example"))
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

    @Test fun cacheWebViewLruDanTanpaRefresh() {
        // LRU maks 2: buka akun ketiga usir paling lama, sekarang aman.
        // Slider langkah 1 default 6, max dinamis jumlah akun (min 6).
        assertEquals(6, slotCacheSliderMax(0))
        assertEquals(6, slotCacheSliderMax(6))
        assertEquals(9, slotCacheSliderMax(9))
        assertEquals(3, slotCacheMax(null))
        assertEquals(1, slotCacheMax("1"))
        assertEquals(2, slotCacheMax("2")) // nilai lama tetap valid
        // Cap RAM loop1 menang: RAM tak terbaca konservatif 3,
        // RAM cukup baru clamp jumlah akun yang menentukan.
        assertEquals(3, slotCacheMax("6"))
        assertEquals(6, slotCacheMax("6", 6, 12.0))
        assertEquals(6, slotCacheMax("9", 6, 12.0)) // clamp ke max 6 akun
        assertEquals(8, slotCacheMax("9", 9, 16.0)) // clamp cap RAM 8
        assertEquals(8, slotCacheMax("99", 9, 16.0)) // clamp ke max baru
        assertEquals(1, slotCacheMax("0", 9))
        assertEquals(3, slotCacheMax("abc", 9))
        assertEquals("1 siap tanpa muat ulang · 5 dimuat lagi saat dibuka · paling ringan", slotCacheLabel(1, 6))
        assertEquals("3 siap tanpa muat ulang · 6 dimuat lagi saat dibuka", slotCacheLabel(3, 9))
        assertEquals("9 siap tanpa muat ulang · 0 dimuat lagi saat dibuka · semua", slotCacheLabel(9, 9))
        assertTrue(slotCacheDesc(1, 9).contains("Paling ringan"))
        assertTrue(slotCacheDesc(6, 9).contains("default"))
        assertTrue(slotCacheDesc(9, 9).contains("OOM"))
        assertTrue(slotCacheDesc(30, 30).contains("efektif maks 24"))
        // Cap RAM + konfirmasi turun + label jujur.
        assertEquals(1, slotCacheRamCap(2.0)); assertEquals(3, slotCacheRamCap(6.0))
        assertEquals(4, slotCacheEffectiveMax(9, 8.0))
        assertEquals(4, slotCacheMax("9", 9, 8.0))
        assertTrue(slotCacheDesc(6, 9).contains("belum terukur"))
        assertTrue(slotCacheDesc(3, 9).contains("Ditangguhkan"))
        assertTrue(slotCacheNeedsConfirm(3, 1, 3))
        assertEquals(listOf("a"),
            slotEvictIds(listOf("a", "b", "c"), "c", max = 2))
        assertEquals(emptyList<String>(),
            slotEvictIds(listOf("a", "b", "c"), "c", max = 6))
        // Trim memori rendah: sisa paling baru saja.
        assertEquals(listOf("a", "b"),
            slotEvictIds(listOf("a", "b", "c"), "c", max = 1))
        assertEquals(emptyList<String>(),
            slotEvictIds(listOf("a", "b"), "b"))
        // Cek video jalan dilindungi walau paling lama (cap 2 eksplisit;
        // default slider sekarang 6, tiga akun semua muat).
        assertEquals(listOf("b"),
            slotEvictIds(listOf("a", "b", "c"), "c", setOf("a"), max = 2))
        assertEquals(emptyList<String>(),
            slotEvictIds(listOf("a", "b", "c"), "c", setOf("a")))
        // Cache-hit hanya WebView hidup di Muse; selain itu cold.
        assertEquals("cache-hit", slotOpenKind(true, true, "https://muse.ai/chat"))
        assertEquals("cold", slotOpenKind(true, false, "https://muse.ai/"))
        assertEquals("cold", slotOpenKind(false, true, "https://muse.ai/"))
        assertEquals("cold", slotOpenKind(true, true, "https://example.com/"))
        // Reload hanya manual/sesi kedaluwarsa/proxy berubah.
        assertFalse(reloadAllowed(false, false, false))
        assertTrue(reloadAllowed(true, false, false))
        assertTrue(reloadAllowed(false, true, false))
        assertTrue(reloadAllowed(false, false, true))
        // Probe tunda 8 dtk sesudah halaman siap, force lewat.
        assertEquals(8_000L, probeDelayMs(1_000L, 1_000L, false))
        assertEquals(0L, probeDelayMs(1_000L, 9_000L, false))
        assertEquals(0L, probeDelayMs(1_000L, 1_000L, true))
        // Profil WebView: cache default + mixed never selalu; proxy =
        // WebRTC mati, tanpa proxy = safe browsing.
        assertTrue(webViewPerfProfile(true).containsAll(listOf(
            "cache-load-default", "mixed-content-never", "webrtc-off",
            "renderer-important-not-waived")))
        assertTrue(webViewPerfProfile(false).contains("safe-browsing"))
        assertFalse(webViewPerfProfile(true).contains("safe-browsing"))
    }
    @org.junit.Test fun loop2PssA11yRouting() {
        // Cap PSS dinamis + margin GPU/native 25%:
        // avail 2GB, 350MB/slot -> per 438 -> (2048-512)/438=3.
        assertEquals(3, slotCachePssCap(2048, 350))
        assertEquals(1, slotCachePssCap(600, 350))
        assertEquals(3, slotCachePssCap(2048, 0))
        assertTrue(slotCacheEffectiveMaxPss(9, 16.0, 2048, 350) <= 3)
        // Tangguhkan LRU deterministik, akun dibuka aman.
        assertEquals(listOf("a", "b"),
            slotSuspendOrder(listOf("a", "b", "c", "d"), "c", emptySet(), 2))
        assertEquals(listOf("b"),
            slotSuspendOrder(listOf("a", "b", "c"), "c", setOf("a"), 2))
        // Umur data + basi.
        assertEquals("baru saja", dataAgeLabel(1_000))
        assertEquals("12m lalu", dataAgeLabel(12 * 60_000L))
        assertTrue(dataStale(31 * 60_000L)); assertFalse(dataStale(60_000))
        // Baterai kualitatif + total cache.
        assertEquals("baterai ringan", batteryQualitative(1))
        assertTrue(totalCacheLabel(3, 900).contains("PSS ±900 MB"))
        assertTrue(totalCacheLabel(3, 0).contains("belum terukur"))
        // Routing terikat exit sendiri.
        assertTrue(routingFailIsolated(
            routingKey("a", "wss", "h1", 443), routingKey("b", "wss", "h2", 443)))
        assertFalse(routingFailIsolated(
            routingKey("a", "wss", "h1", 443), routingKey("a", "wss", "h1", 443)))
        // Reset kuota zona waktu + banner gantikan filter + chip tetap.
        assertTrue(quotaResetDue("2026-01-01", java.time.LocalDate.of(2026, 1, 2)))
        assertFalse(quotaResetDue("2026-01-03", java.time.LocalDate.of(2026, 1, 2)))
        assertTrue(quotaResetLabel("2026-01-03", "Asia/Jakarta")
            .contains("Asia/Jakarta"))
        assertTrue(bannerReplacesFilter(true))
        assertFalse(bannerReplacesFilter(false))
        assertEquals("✓", chipCheckSlot(true)); assertEquals(" ", chipCheckSlot(false))
    }
    @org.junit.Test fun loop3PssDiskUndoA11y() {
        // PSS diukur jarang, hit rate, disk cap per profil.
        assertTrue(pssMeasureDue(0, 1000)); assertFalse(pssMeasureDue(1000, 30_000))
        assertTrue(pssMeasureDue(1000, 61_000))
        assertEquals("cache-hit 75% (3/4)", evictionHitRateLabel(3, 1))
        assertTrue(evictionHitRateLabel(0, 0).contains("belum"))
        assertEquals(0L, diskCacheTrimBytes(10L * 1048576))
        assertEquals(36L * 1048576, diskCacheTrimBytes(100L * 1048576))
        // Background dial ditahan, resume eksplisit, suspended mati.
        assertFalse(backgroundDialAllowed(false, false, false))
        assertTrue(backgroundDialAllowed(false, true, false))
        assertTrue(backgroundDialAllowed(true, false, false))
        assertFalse(backgroundDialAllowed(true, true, true))
        // Korban berikutnya: LRU, pin/dibuka aman.
        assertEquals("a", nextSuspendVictim(listOf("a", "b", "c"), "c", emptySet(), 3))
        assertEquals("b", nextSuspendVictim(listOf("a", "b", "c"), "c", setOf("a"), 3))
        assertEquals(null, nextSuspendVictim(listOf("a", "b"), "b", emptySet(), 3))
        // Undo jujur cap saja + jendela 10 dtk.
        assertEquals(10_000L, UNDO_WINDOW_MS)
        assertTrue(undoHonestLabel(3).contains("3 akun siap"))
        assertTrue(undoHonestLabel(3).contains("tidak siap lagi otomatis"))
        assertTrue(cacheExplainOneLine().contains("tanpa refresh"))
        assertFalse(cacheExplainOneLine().contains("WebView"))
        assertEquals("3 akun siap tanpa muat ulang", sliderValueLabel(3))
        // State data kartu tenang + kosong filter + simbol grayscale.
        assertTrue(cardDataStateLabel(null, "Hidup", false, false).contains("jalur internet"))
        assertTrue(cardDataStateLabel("JP", "Mati", true, false).contains("terakhir"))
        assertTrue(cardDataStateLabel("JP", "Hidup", false, false).contains("kuota"))
        assertTrue(cardDataStateLabel("JP", "Hidup", true, true).contains("error"))
        assertTrue(emptyFilterLabel("muse", "Farm", "Mati").contains("Farm"))
        assertEquals("Tidak ada akun yang cocok", emptyFilterLabel("", "Semua", null))
        assertEquals("✓", statusSymbol("Hidup")); assertEquals("✕", statusSymbol("Mati"))
        assertEquals("!", statusSymbol("Captcha")); assertEquals("?", statusSymbol(null))
        // Switch/kuota TalkBack, polling anti spam, notif berlabel.
        assertTrue(autoApproveSwitchLabel(true, "global").contains("menyala"))
        assertTrue(autoApproveSwitchLabel(false, "muse0").contains("mati"))
        assertEquals("kuota sisa 81 persen", quotaTalkBackLabel(81))
        assertFalse(announceAllowed(false, 0, 100_000))
        assertFalse(announceAllowed(true, 90_000, 100_000))
        assertTrue(announceAllowed(true, 0, 100_000))
        assertEquals("[muse0]", backgroundNoticeLabel("muse0", false))
        assertEquals(null, backgroundNoticeLabel("muse0", true))
        assertTrue(checkpointHelpText("muse0").contains("‹ Akun"))
    }

    @org.junit.Test fun loop4PinDiskStaggerTimeout() {
        // Cap keras menang, sematan anti LRU di dalam cap.
        assertTrue(pinAllowed(1, 3, false)); assertFalse(pinAllowed(3, 3, false))
        assertTrue(pinAllowed(3, 3, true))
        assertTrue(pinCapLabel(2, 3).contains("Sematan 2/3"))
        assertTrue(pinCapLabel(3, 3).contains("penuh"))
        assertTrue(pinCapLabel(4, 3).contains("melebihi batas"))
        // Pin berlebih: pin paling lama korban, total tidak langgar cap.
        assertEquals(listOf("a"),
            slotSuspendOrder(listOf("a", "b", "c"), "c", setOf("a", "b"), 2))
        assertEquals(listOf("a"),
            slotEvictIds(listOf("a", "b", "c"), "c", setOf("a", "b"), 2))
        assertEquals("Siap", cacheStateLabel(true))
        assertEquals("Muat ulang halaman", cacheStateLabel(false))
        assertEquals("2 dari 6 akun siap tanpa muat ulang", cacheSummaryLabel(2, 6, 1, 3))
        // Disk cache murni saja, storage sesi ditolak.
        assertTrue(diskCachePathSafe("/data/app_webview_acc_x/Default/Cache/a"))
        assertTrue(diskCachePathSafe("/data/x/Code Cache/js/a"))
        assertTrue(diskCachePathSafe("/data/x/GPUCache/a"))
        assertFalse(diskCachePathSafe("/data/x/Default/Local Storage/leveldb/a"))
        assertFalse(diskCachePathSafe("/data/x/Default/IndexedDB/a"))
        assertFalse(diskCachePathSafe("/data/x/Default/Service Worker/CacheStorage/a"))
        assertFalse(diskCachePathSafe("/data/x/Default/Cookies"))
        assertFalse(diskCachePathSafe("/data/x/Default/Session Storage/a"))
        // Stagger cold beruntun, skeleton timeout, panas kualitatif.
        assertEquals(300L, staggerDelayMs(5_000, 3))
        assertEquals(300L + 700L, staggerDelayMs(100, 2))
        assertTrue(skeletonTimedOut(1_000, 31_000, false))
        assertFalse(skeletonTimedOut(1_000, 31_000, true))
        assertFalse(skeletonTimedOut(1_000, 20_000, false))
        assertEquals("panas normal", thermalLabel(0))
        assertEquals("panas berat", thermalLabel(3))
        assertTrue(thermalLabel(99).contains("tidak terbaca"))
        assertTrue(persistentStatusLabel("berhasil").contains("Status terakhir"))
        assertEquals("", persistentStatusLabel(""))
    }

    @org.junit.Test fun loop5TapPrefetchFadeIdentityTtl() {
        // Tap user batalkan stagger, bulk tetap stagger.
        assertEquals(0L, staggerDelayForTap(true, 100, 5))
        assertEquals(300L + 700L, staggerDelayForTap(false, 100, 2))
        // Prefetch mati metered/hemat baterai/background, eksplisit lewat.
        assertTrue(prefetchAllowed(true, false, false, false))
        assertFalse(prefetchAllowed(true, true, false, false))
        assertFalse(prefetchAllowed(true, false, true, false))
        assertFalse(prefetchAllowed(false, false, false, false))
        assertTrue(prefetchAllowed(false, true, true, true))
        // Decode avatar terbatas.
        assertEquals(1, avatarSampleSize(256, 256))
        assertEquals(8, avatarSampleSize(2048, 2048)) // hasil 256px, batas decode
        assertTrue(avatarDecodeAllowed(512, 512))
        assertFalse(avatarDecodeAllowed(9000, 100))
        assertFalse(avatarDecodeAllowed(8, 8))
        // Hemat baterai turunkan cap, pilihan user utuh di label.
        assertEquals(2, powerSaveEffectiveCap(6, true))
        assertEquals(1, powerSaveEffectiveCap(1, true))
        assertEquals(6, powerSaveEffectiveCap(6, false))
        assertTrue(powerSaveCapLabel(6, true).contains("pilihanmu 6"))
        assertEquals("", powerSaveCapLabel(6, false))
        // Fade 180ms, hantu tidak bisa dipencet, kurangi gerak seketika.
        assertEquals(180, cardFadeMs(false)); assertEquals(0, cardFadeMs(true))
        assertFalse(ghostCardClickable(0.5f)); assertTrue(ghostCardClickable(1f))
        // Scroll jangkar akun, ganti filter sengaja tidak pulihkan.
        assertEquals("b", scrollRestoreAnchor(false, "b", listOf("a", "b")))
        assertEquals(null, scrollRestoreAnchor(true, "b", listOf("a", "b")))
        assertEquals(null, scrollRestoreAnchor(false, "x", listOf("a", "b")))
        // Fokus ikut pindah + umumkan jumlah.
        assertEquals("a", focusAfterFilter("x", listOf("a", "b")))
        assertEquals("b", focusAfterFilter("b", listOf("a", "b")))
        assertEquals(null, focusAfterFilter("x", emptyList()))
        assertEquals("3 akun ditampilkan", filterResultLabel(3))
        // Batal pindah sebut tujuan sebelumnya.
        assertTrue(cancelMoveLabel("muse1").contains("kembali ke muse1"))
        assertTrue(cancelMoveLabel(null).contains("daftar akun"))
        // Timeout dibedakan + retry dibatasi.
        assertEquals("jaringan-mati", loadingTimeoutCause(false, true, "Hidup", true))
        assertEquals("sesi-kedaluwarsa", loadingTimeoutCause(true, true, "Mati", true))
        assertEquals("checkpoint", loadingTimeoutCause(true, true, "Captcha", true))
        assertEquals("exit-gagal", loadingTimeoutCause(true, false, null, true))
        assertEquals("halaman-lama", loadingTimeoutCause(true, true, "Hidup", true))
        assertTrue(loadingTimeoutText("muse0", "exit-gagal", "muse1")
            .contains("IP asli"))
        assertTrue(loadingTimeoutText("muse0", "sesi-kedaluwarsa", null)
            .contains("login ulang"))
        assertTrue(loadingRetryAllowed(0)); assertTrue(loadingRetryAllowed(1))
        assertFalse(loadingRetryAllowed(2))
        // Sematan melebihi cap jalan keluar.
        assertEquals("tidak-perlu", pinOverflowAction(2, 3, 6))
        assertEquals("naikkan-cap", pinOverflowAction(4, 3, 6))
        // Cap sudah di maks efektif + sematan melebihi cap: lepas.
        // Sematan pas cap bukan overflow.
        assertEquals("lepas-terlama", pinOverflowAction(7, 6, 6))
        assertEquals("tidak-perlu", pinOverflowAction(6, 6, 6))
        // Status menetap satu baris, kartu maks 112dp font <=1,3.
        assertEquals(112, cardMaxHeightDp(1f))
        assertEquals(112, cardMaxHeightDp(1.3f))
        assertEquals(Int.MAX_VALUE, cardMaxHeightDp(2f))
        assertFalse(persistentStatusOneLine("a\n  b").contains("\n"))
        // TalkBack cuma perubahan diminta, polling diam.
        assertTrue(talkBackAnnounce(true, true, 0, 100_000))
        assertFalse(talkBackAnnounce(false, true, 0, 100_000))
        assertFalse(talkBackAnnounce(true, false, 0, 100_000))
        // Identitas slot kunci akun, beda akun ditolak.
        assertEquals("cache-hit", slotIdentityDecision("aaaa1111", "aaaa1111", true))
        assertEquals("cold", slotIdentityDecision("aaaa1111", "aaaa1111", false))
        assertEquals("tolak-beda-akun", slotIdentityDecision("aaaa1111", "bbbb2222", true))
        assertEquals("tolak-kosong", slotIdentityDecision("aaaa1111", "", true))
        assertTrue(safeAccountKey("abc123_-XYZ"))
        assertFalse(safeAccountKey("../etc/passwd"))
        assertFalse(safeAccountKey("a b"))
        // Login/logout/impor cookie/hapus invalidasi cache identitas.
        assertTrue(identityChangeInvalidates("logout"))
        assertTrue(identityChangeInvalidates("login-ulang"))
        assertTrue(identityChangeInvalidates("impor-cookie"))
        assertFalse(identityChangeInvalidates("proxy-berubah"))
        // TTL basi + label umur.
        assertFalse(cacheExpired("quota", 1_000, 1_000 + 3_600_000))
        assertTrue(cacheExpired("quota", 1_000, 1_000 + QUOTA_TTL_MS + 1))
        assertTrue(cacheExpired("avatar", 0, 1_000))
        assertTrue(cacheAgeLabel("quota", 1_000, 1_000 + QUOTA_TTL_MS + 60_000)
            .contains("lewat TTL"))
        assertEquals("umur tidak diketahui", cacheAgeLabel("quota", 0, 1_000))
        // Migrasi format lama.
        assertEquals("akun-polos-lama", legacyFormatKind("[{\"id\":\"x\"}]"))
        assertEquals("json-lama", legacyFormatKind("{\"accounts\":[]}"))
        assertEquals("sealed", legacyFormatKind("aGVsbG8="))
        assertEquals("kosong", legacyFormatKind(null))
        assertEquals(0L, quotaLegacyCheckedAt("rusak"))
        assertEquals(123L, quotaLegacyCheckedAt("123"))
    }

    @org.junit.Test fun loop6HysteresisAnchorGenerationIdentity() {
        // Hemat baterai hysteresis: turun seketika, naik sesudah stabil.
        assertEquals(2, powerSaveCapHysteresis(6, true, false, 0))
        assertEquals(2, powerSaveCapHysteresis(6, false, true, 10_000))
        assertEquals(2, powerSaveCapHysteresis(6, false, true, 61_000))
        assertEquals(6, powerSaveCapHysteresis(6, false, true, 181_000))
        assertEquals(6, powerSaveCapHysteresis(6, false, false, 0))
        // Prefetch/decode antre batal identitas/exit berganti.
        assertTrue(prefetchCancelEvent("logout"))
        assertTrue(prefetchCancelEvent("hapus-akun"))
        assertTrue(prefetchCancelEvent("ganti-exit"))
        assertFalse(prefetchCancelEvent("proxy-dicek"))
        // Prioritas tap + aging antre lama tidak kelaparan.
        assertEquals(0, openPriority(true, 0))
        assertEquals(1, openPriority(false, 6_000))
        assertEquals(2, openPriority(false, 100))
        assertTrue(tapCancelsQueued(100)); assertFalse(tapCancelsQueued(6_000))
        // Budget decode avatar.
        assertEquals(256 * 256 * 4, bitmapBytes(256, 256))
        assertTrue(avatarCacheFits(0, bitmapBytes(256, 256)))
        assertFalse(avatarCacheFits(AVATAR_DECODE_BUDGET_BYTES, 4))
        // Tema/font tidak reload WebView.
        assertFalse(configChangeReloadsWebView("uiMode"))
        assertFalse(configChangeReloadsWebView("fontScale"))
        assertTrue(configChangeReloadsWebView("locale"))
        // Jangkar terhapus/filter cadangan terdekat + banner tetap.
        assertEquals("c", scrollAnchorFallback("b",
            listOf("a", "b", "c"), listOf("a", "c")))
        assertEquals("a", scrollAnchorFallback("c",
            listOf("a", "b", "c"), listOf("a")))
        assertEquals("b", bannerScrollAnchor("b",
            listOf("a", "b"), listOf("a", "b")))
        assertEquals(null, scrollAnchorFallback("b",
            listOf("a", "b"), emptyList()))
        // TalkBack filter beruntun hasil terakhir saja.
        assertFalse(filterAnnounceDue(1_000, 1_300))
        assertTrue(filterAnnounceDue(1_000, 1_700))
        // Timeout belum pasti bukan vonis, tawarkan login ulang.
        assertEquals("belum-pasti",
            loadingTimeoutCause(true, true, null, true))
        assertEquals("belum-pasti",
            loadingTimeoutCause(true, true, "Belum dicek", false))
        assertTrue(loadingTimeoutText("muse0", "belum-pasti", "muse1")
            .contains("belum pasti"))
        assertTrue(loadingTimeoutText("muse0", "belum-pasti", null)
            .contains("login ulang"))
        // Lepas sematan urungkan + label batal nama utuh 2 baris.
        assertTrue(pinReleaseUndoLabel("muse0").contains("Urungkan"))
        assertEquals(2, cancelLabelMaxLines(2f))
        assertTrue(cancelMoveLabel("Akun Nama Sangat Panjang Sekali")
            .contains("Akun Nama Sangat Panjang Sekali"))
        // Balapan respons generasi lama ditolak.
        assertTrue(responseGenerationAccepted(3, 3))
        assertFalse(responseGenerationAccepted(3, 2))
        assertFalse(responseGenerationAccepted(0, 0))
        // TTL jitter deterministik terbatas + batas refresh.
        val j = ttlJitterMs("quota", "akun-a")
        assertEquals(j, ttlJitterMs("quota", "akun-a"))
        assertTrue(j in 0..(QUOTA_TTL_MS / 10))
        assertFalse(cacheExpiredJittered("quota", "akun-a", 1_000,
            1_000 + QUOTA_TTL_MS - 1))
        assertTrue(cacheExpiredJittered("quota", "akun-a", 1_000,
            1_000 + QUOTA_TTL_MS + QUOTA_TTL_MS / 10 + 1))
        assertTrue(ttlRefreshAllowed(1)); assertFalse(ttlRefreshAllowed(2))
        // TTL monoton menang jam dinding loncat; reset tampil zona.
        assertEquals(5_000L, ttlAgeMs(1_000, 999_999_999, 10_000, 15_000))
        assertEquals(4_000L, ttlAgeMs(1_000, 5_000, 0, 0))
        assertTrue(quotaResetLabel("2026-01-04", "Asia/Jakarta")
            .contains("Asia/Jakarta"))
        // Kunci identitas hash di log/ekspor log, bukan id mentah.
        val key = identityKeyForLog("0123456789abcdef0123456789abcdef")
        assertTrue(key.startsWith("akun-"))
        assertFalse(key.contains("0123456789abcdef"))
        assertEquals(key, identityKeyForLog(
            "0123456789abcdef0123456789abcdef"))
        assertEquals("-", identityKeyForLog(""))
        assertEquals(key, logAccountDisplay(
            "0123456789abcdef0123456789abcdef"))
        assertEquals(key, logAccountDisplay(key))
        // Filter log cocok hash baru + id lama.
        val line = LogLine("t", "INFO", "slot", key, "halo")
        assertTrue(logMatches(line, "Semua", "Semua",
            "0123456789abcdef0123456789abcdef", "", true))
        assertFalse(logMatches(line, "Semua", "Semua",
            "ffffffffffffffffffffffffffffffff", "", true))
    }

    @org.junit.Test fun loop7AgingPssAvatarTalkBackTimeoutIdentity() {
        // Aging lewat TTL dibuang, bukan jalan basi.
        assertFalse(openTaskExpired(OPEN_TASK_TTL_MS))
        assertTrue(openTaskExpired(OPEN_TASK_TTL_MS + 1))
        assertEquals(1, openPriority(false, 6_000))
        assertEquals(3, openPriority(false, OPEN_TASK_TTL_MS + 1))
        assertTrue(tapCancelsQueued(OPEN_TASK_TTL_MS + 1))
        assertFalse(tapCancelsQueued(6_000))
        // PSS margin GPU/native tidak dikikis walau terukur.
        assertEquals(slotCachePssCap(2048, 350, measured = false),
            slotCachePssCap(2048, 350, measured = true))
        assertTrue(pssCalibrationLabel(true, 900)
            .contains("margin GPU/native 25% tetap"))
        assertTrue(pssCalibrationLabel(false, 0).contains("estimasi"))
        assertTrue(totalCacheLabel(3, 900, measured = true)
            .contains("terkalibrasi"))
        // Avatar animasi luar layar/background/kurangi animasi pause.
        assertTrue(avatarAnimationAllowed(true, true, true, false))
        assertFalse(avatarAnimationAllowed(true, false, true, false))
        assertFalse(avatarAnimationAllowed(true, true, false, false))
        assertFalse(avatarAnimationAllowed(true, true, true, true))
        // Log metrik sampling.
        assertFalse(metricSampleDue(1)); assertFalse(metricSampleDue(9))
        assertTrue(metricSampleDue(10)); assertTrue(metricSampleDue(20))
        // Hysteresis pulih beberapa menit.
        assertEquals(180_000L, POWER_SAVE_HYSTERESIS_MS)
        assertEquals(2, powerSaveCapHysteresis(6, false, true, 179_000))
        assertEquals(6, powerSaveCapHysteresis(6, false, true, 180_000))
        // TalkBack error penting langsung lewat debounce.
        assertTrue(importantErrorMessage("Tes proxy gagal"))
        assertTrue(importantErrorMessage("Exit diblokir"))
        assertFalse(importantErrorMessage("3 akun ditampilkan"))
        assertEquals(0L, announceDelayMs(true))
        assertEquals(FILTER_ANNOUNCE_DEBOUNCE_MS, announceDelayMs(false))
        // Timeout belum pasti satu utama satu sekunder.
        assertEquals("coba-lagi", timeoutPrimaryAction("belum-pasti"))
        assertEquals("login-ulang",
            timeoutPrimaryAction("sesi-kedaluwarsa"))
        // Hash identitas salt anti kamus, format lama tetap cocok.
        val id = "0123456789abcdef0123456789abcdef"
        val salted = identityKeyForLog(id, "salt-per-install-uji")
        assertTrue(salted.startsWith("akun-"))
        assertFalse(salted.contains(id))
        assertTrue(salted != identityKeyForLog(id))
        assertEquals(salted, identityKeyForLog(id, "salt-per-install-uji"))
        assertTrue(salted != identityKeyForLog(id, "salt-lain"))
        val line = LogLine("t", "INFO", "slot", salted, "halo")
        assertTrue(logMatches(line, "Semua", "Semua", id, "", true,
            "salt-per-install-uji"))
        assertFalse(logMatches(line, "Semua", "Semua", id, "", true,
            "salt-lain"))
        // Kegagalan ter-cache TTL pendek.
        assertTrue(failureCacheFresh(1_000, 1_000 + FAILURE_CACHE_TTL_MS))
        assertFalse(failureCacheFresh(1_000,
            1_001 + FAILURE_CACHE_TTL_MS))
        assertFalse(failureCacheFresh(0, 1_000))
        // Disk avatar batas + eviksi tertua, file penting aman.
        assertEquals(0L, avatarDiskEvictBytes(AVATAR_DISK_BUDGET_BYTES))
        assertTrue(avatarDiskEvictBytes(
            AVATAR_DISK_BUDGET_BYTES + 5) == 5L)
        assertTrue(avatarDiskFileEvictable(
            "avatar_abc_idle.mp4", "avatar_xyz_working."))
        assertFalse(avatarDiskFileEvictable(
            "avatar_xyz_working.mp4", "avatar_xyz_working."))
        assertFalse(avatarDiskFileEvictable(
            "avatar_abc.gen", "avatar_xyz_working."))
        assertFalse(avatarDiskFileEvictable(
            "avatar_abc.state", "avatar_xyz_working."))
    }

    @org.junit.Test fun loop8AssertiveTtlPssAvatarBackupRetry() {
        // Assertive cuma kritis/penghalang; rutin+timeout polite.
        assertTrue(assertiveAnnounce("Sesi kedaluwarsa, login ulang"))
        assertTrue(assertiveAnnounce("Akun muse0 dihapus"))
        assertTrue(assertiveAnnounce("Proxy mati: halaman tidak dimuat"))
        assertFalse(assertiveAnnounce("Tes proxy gagal"))
        assertFalse(assertiveAnnounce("Memuat terlalu lama, coba lagi"))
        assertFalse(assertiveAnnounce("3 akun ditampilkan"))
        assertEquals("polite", announceModeLabel("Exit diblokir"))
        // State kartu umumkan sekali per perubahan nyata.
        assertTrue(cardStateAnnounceOnce("Online", "Offline", "Online"))
        assertFalse(cardStateAnnounceOnce("Offline", "Offline", "Online"))
        assertFalse(cardStateAnnounceOnce("Online", "Offline", "Offline"))
        // TTL monotonik menang jam dinding loncat maju/mundur.
        assertFalse(ttlExpiredMonotonic("quota", 1_000, 999_999_999,
            10_000, 15_000))
        assertTrue(ttlExpiredMonotonic("quota", 1_000, 2_000,
            10_000, 10_000 + QUOTA_TTL_MS + 1))
        assertTrue(ttlExpiredMonotonic("quota", 0, 2_000, 0, 0))
        assertTrue(failureCacheFreshMonotonic(1_000, 999_999_999,
            10_000, 15_000))
        assertFalse(failureCacheFreshMonotonic(1_000, 2_000,
            10_000, 10_000 + FAILURE_CACHE_TTL_MS + 1))
        // Margin PSS tetap di semua jalur cap.
        assertEquals(3, slotCachePssCap(2048, 350, measured = true))
        assertEquals(3, slotCachePssCap(2048, 350, measured = false))
        // Eviksi avatar jangan buang state tampil akun mana pun.
        assertFalse(avatarDiskFileEvictableAny(
            "avatar_abc_working.mp4",
            listOf("avatar_abc_working.", "avatar_xyz_idle.")))
        assertTrue(avatarDiskFileEvictableAny(
            "avatar_abc_idle.mp4", listOf("avatar_abc_working.")))
        assertFalse(avatarDiskFileEvictableAny(
            "avatar_abc.gen", emptyList()))
        // Cache sensitif kecualikan Android backup semua domain.
        assertTrue(backupExcluded("file"))
        assertTrue(backupExcluded("sharedpref"))
        assertTrue(backupExcluded("database"))
        assertFalse(backupExcluded("tidak-ada"))
        // Retry gagal backoff naik berbatas.
        assertEquals(2_000L, retryBackoffMs(0))
        assertTrue(retryBackoffMs(1) > retryBackoffMs(0))
        assertTrue(retryBackoffMs(2) > retryBackoffMs(1))
        assertEquals(retryBackoffMs(2), retryBackoffMs(9))
    }

    @org.junit.Test fun loop9CoreColdAvatarAnnounceRetryCorrupt() {
        // Inti tidak ikut dibuang penyederhanaan; mekanisme murni
        // tak terpakai loop8 tetap tidak ada di daftar inti.
        assertTrue(coreMechanismKept("cap-pss"))
        assertTrue(coreMechanismKept("destroy-trim"))
        assertTrue(coreMechanismKept("destroy-logout"))
        assertTrue(coreMechanismKept("invalidate-exit"))
        assertFalse(coreMechanismKept("avatarCandidateKind"))
        assertEquals(4, CORE_MECHANISMS.size)
        // Cold start konservatif naik bertahap, slider tidak ditimpa.
        assertEquals(1, coldStartCap(6, 0, 0))
        assertEquals(2, coldStartCap(6, 1, 0))
        assertEquals(2, coldStartCap(6, 0, 30_000))
        assertEquals(3, coldStartCap(6, 2, 0))
        assertEquals(6, coldStartCap(6, 3, 0))
        assertEquals(6, coldStartCap(6, 0, 120_000))
        assertEquals(1, coldStartCap(1, 0, 0))
        assertTrue(coldStartLabel(6, 1).contains("bertahap"))
        assertEquals("", coldStartLabel(6, 6))
        // Frame avatar masuk budget.
        assertEquals(256L * 256 * 4 * 2, avatarFrameBytes(256, 256))
        assertTrue(avatarFrameFits(0, 256, 256))
        assertFalse(avatarFrameFits(0, 4096, 4096))
        assertFalse(avatarFrameFits(
            AVATAR_DECODE_BUDGET_BYTES.toLong(), 256, 256))
        assertTrue(AVATAR_FRAME_RESERVE_MB > 0)
        // Margin PSS + cadangan frame: cap tidak naik dari loop8.
        assertEquals(3, slotCachePssCap(2048, 350, measured = true))
        // Umumkan sekali per perubahan; pulih lalu gagal lagi umumkan.
        assertTrue(timeoutAnnounceOnce(null, "exit-gagal", true))
        assertFalse(timeoutAnnounceOnce("exit-gagal", "exit-gagal", false))
        assertTrue(timeoutAnnounceOnce("exit-gagal", "exit-gagal", true))
        assertTrue(timeoutAnnounceOnce("exit-gagal", "jaringan-mati", false))
        assertFalse(timeoutAnnounceOnce("exit-gagal", "", true))
        // Retry: hitung mundur, berhenti, batas, sebab tak sembuh.
        assertTrue(retryAllowedForCause("exit-gagal", 0))
        assertTrue(retryAllowedForCause("belum-pasti", 1))
        assertFalse(retryAllowedForCause("sesi-kedaluwarsa", 0))
        assertFalse(retryAllowedForCause("checkpoint", 0))
        assertFalse(retryAllowedForCause("exit-gagal", LOADING_RETRY_MAX))
        assertTrue(retryCountdownLabel(4_200, 1).contains("5 dtk"))
        assertTrue(retryCountdownLabel(4_200, 1).contains("Coba sekarang/Batal/Tunda")) // wording loop10
        assertTrue(retryStopLabel("muse 1").contains("Berhenti retry"))
        assertTrue(retryStopLabel("muse 1").contains("muse 1"))
        assertFalse(retryLocksOtherAccounts())
        // Cache korup kosong-jujur, entri rusak dilewati.
        assertTrue(corruptCacheLabel("kuota").contains("kosong"))
        assertTrue(corruptCacheLabel("kuota").contains("sesi tidak disentuh"))
        assertEquals(2, corruptEntriesSkipped(5, 3))
        assertEquals(0, corruptEntriesSkipped(3, 5))
    }

    @org.junit.Test fun loop10StableCapFrameCountdown() {
        // Cap naik nunggu stabil terukur + margin PSS positif;
        // cap turun seketika, slider/RAM inti tidak berubah.
        assertEquals(6, stableCapAllowed(-1, 6, 0, -1))
        assertEquals(3, stableCapAllowed(3, 6, CAP_STABLE_MS - 1, 500))
        assertEquals(3, stableCapAllowed(3, 6, CAP_STABLE_MS, 0))
        assertEquals(3, stableCapAllowed(3, 6, CAP_STABLE_MS, -10))
        assertEquals(6, stableCapAllowed(3, 6, CAP_STABLE_MS, 500))
        assertEquals(2, stableCapAllowed(6, 2, 0, -10))
        assertTrue(pssMarginMb(4096, 3, 350) > 0)
        assertTrue(pssMarginMb(1024, 6, 350) < 0)
        assertEquals(-1L, pssMarginMb(0, 3, 350))
        assertTrue(coreMechanismKept("cap-pss"))
        // Frame evict paling lama tak terlihat dulu, tampil/
        // foreground tidak pernah korban.
        assertEquals(listOf("a", "c"),
            frameEvictOrder(listOf("a", "b", "c", "d"),
                setOf("b"), "d"))
        assertFalse(frameEvictable("b", setOf("b"), null))
        assertFalse(frameEvictable("d", emptySet(), "d"))
        assertTrue(frameEvictable("a", setOf("b"), "d"))
        // Countdown angka lebar tetap, cuma kalau terjadwal,
        // sisa monotonik benar sesudah latar.
        assertTrue(retryCountdownLabel(12_000, 1).contains("12 dtk"))
        assertTrue(retryCountdownLabel(9_000, 1).contains("09 dtk"))
        assertEquals(retryCountdownLabel(12_000, 1).length,
            retryCountdownLabel(9_000, 1).length)
        assertTrue(retryCountdownLabel(9_000, 1)
            .contains("Coba sekarang/Batal/Tunda"))
        assertTrue(retryCountdownVisible(true, 1_000))
        assertFalse(retryCountdownVisible(false, 1_000))
        assertFalse(retryCountdownVisible(true, 0))
        assertEquals(4_000L, retryCountdownRemaining(10_000, 6_000))
        assertEquals(0L, retryCountdownRemaining(10_000, 99_000))
        // TalkBack awal+akhir (+tunda), tick diam.
        assertTrue(retryCountdownAnnounce("awal")!!
            .contains("tekanan waktu"))
        assertTrue(retryCountdownAnnounce("akhir")!!
            .contains("jalan sekarang"))
        assertTrue(retryCountdownAnnounce("tunda")!!
            .contains("ditunda"))
        assertEquals(null, retryCountdownAnnounce("tick"))
        assertEquals("Coba sekarang", retryNowLabel())
        assertEquals("Tunda retry", retryDeferLabel())
        assertFalse(retryLocksOtherAccounts())
    }
    @org.junit.Test fun v07009PutusSebabDanRecents() {
        assertTrue(webErrorCause(-8).contains("timeout"))
        assertTrue(webErrorCause(-6).contains("exit"))
        assertTrue(webErrorCause(-7).contains("putus"))
        assertTrue(webErrorCause(-99).contains("-99"))
        assertEquals("thumbnail-recents-mati", recentsPrivacyMode(33))
        assertEquals("thumbnail-recents-mati", recentsPrivacyMode(35))
        assertTrue(recentsPrivacyMode(32).contains("tanpa-jaminan"))
        assertTrue(recentsPrivacyMode(29).contains("tanpa-jaminan"))
    }
    @org.junit.Test fun loop1SwarmPutusBannerDraftHw() {
        assertEquals("offline", disconnectKind(false, true, false, 503, "Mati"))
        assertEquals("sesi", disconnectKind(true, true, false, 401))
        assertEquals("server", disconnectKind(true, true, false, 503))
        assertEquals("exit", disconnectKind(true, true, false))
        assertEquals("belum-pasti", disconnectKind(true, false, true))
        assertTrue(disconnectBanner("muse 2", "exit", "Online 03:00").contains("fail-closed"))
        assertTrue(disconnectBanner("muse 2", "offline", "").contains("Data lama"))
        assertTrue(disconnectBanner("muse 2", "server", "x").contains("Ketikanmu disimpan utuh"))
        assertEquals("tetap-nyala", hwAccelMode(0))
        assertTrue(hwAccelMode(9).startsWith("tetap-nyala"))
    }
    @org.junit.Test fun loop2Swarm403DraftFlapRenderer() {
        assertEquals("ditolak", disconnectKind(true, true, true, 403))
        assertEquals("sesi", disconnectKind(true, true, true, 403, "Mati"))
        assertTrue(disconnectBanner("muse 2", "ditolak", "x").contains("Jangan logout"))
        assertTrue(disconnectBanner("muse 2", "exit", "x").startsWith("⚠ Putus"))
        assertEquals(false, disconnectBannerChanged("a", "a"))
        assertEquals(true, disconnectBannerChanged("a", "b"))
        assertEquals(5, draftCapped("123456789", 5).length)
        assertEquals("56789", draftCapped("123456789", 5))
        assertEquals(true, rendererRecreateAllowed(3))
        assertEquals(false, rendererRecreateAllowed(4))
    }
    @org.junit.Test fun loop3SwarmExitGateSummaryDraftPickerFocus() {
        assertEquals("memverifikasi", exitGateNext("terkunci", "mulai"))
        assertEquals("terbuka", exitGateNext("memverifikasi", "lolos"))
        assertEquals("terkunci", exitGateNext("terbuka", "ganti-akun"))
        assertEquals("terkunci", exitGateNext("memverifikasi", "gagal"))
        assertEquals("terkunci", exitGateNext("terbuka", "renderer-crash"))
        assertTrue(exitGateAllowsRequest("terbuka", true, true, true, true))
        assertFalse(exitGateAllowsRequest("memverifikasi", true, true, true, true))
        assertFalse(exitGateAllowsRequest("terbuka", true, true, false, true))
        assertFalse(exitGateAllowsRequest("terbuka", true, true, true, false))
        assertTrue(exitGateBanner("muse 2").contains("tidak dialihkan ke IP asli"))
        assertEquals(null, disconnectSummary(listOf("muse 1"), listOf("Hidup")))
        val s = disconnectSummary(listOf("muse 1", "muse 2", "muse 5"),
            listOf("Hidup", "Mati", "Captcha"))!!
        assertTrue(s.startsWith("⚠ 2 akun bermasalah"))
        assertTrue(s.contains("muse 2 sesi berakhir"))
        assertTrue(s.contains("Akun lain tetap bisa dipakai"))
        assertTrue(draftBoundOk("a", "a", "chat1", "chat1"))
        assertFalse(draftBoundOk("a", "b", "chat1", "chat1"))
        assertFalse(draftBoundOk("a", "a", "chat1", "chat2"))
        assertTrue(pickerCopyAllowed(20, 50L * 1024 * 1024))
        assertFalse(pickerCopyAllowed(21, 1))
        assertFalse(pickerCopyAllowed(1, 50L * 1024 * 1024 + 1))
        assertEquals("posisi-sebelum", retryFocusAfter("berhasil"))
        assertEquals("judul-gagal", retryFocusAfter("gagal"))
        assertEquals("pemicu", retryFocusAfter("batal"))
        assertTrue(retryAnnounceAfter("muse 1", "berhasil")!!.contains("tersambung lagi"))
        assertEquals(null, retryAnnounceAfter("muse 1", "batal"))
    }
    @org.junit.Test fun loop4SwarmGateWiringPickerDraftBanner() {
        // Semua jalur ditolak terkunci/memverifikasi/generasi basi,
        // jalan hanya terbuka generasi sama; tanpa proxy non-strict
        // memang direct, jalur tak dikenal ditolak.
        for (path in listOf("load","avatar","kuota","download")) {
            assertFalse(exitGatePathAllowed(path, true, "terkunci",
                true, true, true, true))
            assertFalse(exitGatePathAllowed(path, true, "memverifikasi",
                true, true, true, true))
            assertFalse(exitGatePathAllowed(path, true, "terbuka",
                true, true, true, false))
            assertFalse(exitGatePathAllowed(path, true, "terbuka",
                true, true, false, true))
            assertTrue(exitGatePathAllowed(path, true, "terbuka",
                true, true, true, true))
            assertTrue(exitGatePathAllowed(path, false, "terkunci",
                false, false, false, false))
        }
        assertFalse(exitGatePathAllowed("lain", false, "terbuka",
            true, true, true, true))
        assertTrue(exitGatePathSilent("avatar"))
        assertTrue(exitGatePathSilent("kuota"))
        assertFalse(exitGatePathSilent("load"))
        assertFalse(exitGatePathSilent("download"))
        assertEquals(1, firstProblemIndex(listOf("Hidup","Mati","Captcha")))
        assertEquals(0, firstProblemIndex(listOf("Captcha","Mati")))
        assertEquals(-1, firstProblemIndex(listOf("Hidup", null)))
        assertTrue(pickerProgressLabel(3, 8, "muse 1")
            .contains("3 dari 8"))
        assertTrue(pickerCancelLabel(3, 8, "muse 1")
            .contains("tidak terkirim"))
        assertTrue(draftUndoOk("a","a","chat1","chat1", 10_000))
        assertFalse(draftUndoOk("a","b","chat1","chat1", 100))
        assertFalse(draftUndoOk("a","a","chat1","chat2", 100))
        assertFalse(draftUndoOk("a","a","chat1","chat1", 10_001))
        assertTrue(draftChipLabel("muse 1","21.03")
            .contains("tidak ditimpa"))
    }
    @org.junit.Test fun loop5SwarmTimeoutPickerBannerTalkBack() {
        // Cache verifikasi tidak pernah membuka gerbang sendiri.
        assertFalse(exitGateCacheOpensGate(0, true, true))
        assertFalse(exitGateCacheOpensGate(30_000, true, true))
        assertTrue(exitGateTimeoutMs() in 3_000..15_000)
        assertTrue(exitGateVerifiedAgeLabel(120_000)
            .contains("bukan izin"))
        assertTrue(exitGateSkeletonLabel("muse 1", "memverifikasi")
            .contains("tidak dialihkan"))
        assertEquals(37, pickerPercent(3, 8))
        assertEquals(0, pickerPercent(3, 0))
        assertTrue(pickerProgressLabel(3, 8, "muse 1").contains("37%"))
        assertTrue(pickerCancelLabel(3, 8, "muse 1")
            .contains("dibersihkan"))
        assertFalse(pickerProgressShouldUpdate(40, 44))
        assertTrue(pickerProgressShouldUpdate(40, 45))
        assertEquals(50, pickerMilestone(40, 55))
        assertEquals(100, pickerMilestone(90, 100))
        assertEquals(null, pickerMilestone(10, 30))
        val st = listOf("Hidup", "Mati", "Hidup", "Captcha")
        assertEquals(1, nextProblemIndex(st, -1))
        assertEquals(3, nextProblemIndex(st, 1))
        assertEquals(1, nextProblemIndex(st, 3)) // balik pertama
        assertEquals(-1, nextProblemIndex(listOf("Hidup"), -1))
        assertTrue(problemPositionLabel(2, 3).contains("2 dari 3"))
        assertFalse(retryAnnounceShouldSend("x", "x", 1_000))
        assertTrue(retryAnnounceShouldSend("x", "y", 1_000))
        assertTrue(retryAnnounceShouldSend("x", "x", 20_000))
    }
    @org.junit.Test fun loop6SwarmTimeoutBannerSkeletonPickerByte() {
        // Sukses terlambat sesudah timeout tidak membuka gerbang.
        assertFalse(exitGateLateResultOpensGate(true, true))
        assertFalse(exitGateLateResultOpensGate(false, false))
        assertTrue(exitGateLateResultOpensGate(true, false))
        assertTrue(exitGateTimeoutLabel("muse 1")
            .contains("kedaluwarsa"))
        assertTrue(exitGateTimeoutLabel("muse 1")
            .contains("tidak dialihkan ke IP asli"))
        assertTrue(exitGateFlapLabel("muse 1")
            .contains("tidak stabil"))
        assertFalse(exitGateRetryShouldStart(true, 0))
        assertTrue(exitGateRetryShouldStart(false, 2))
        assertFalse(exitGateRetryShouldStart(false, 3))
        // Banner scroll: terlihat diam, jauh/reduce-motion lompat.
        assertEquals("diam", bannerScrollMode(100, 800, false))
        assertEquals("geser", bannerScrollMode(1200, 800, false))
        assertEquals("lompat", bannerScrollMode(3000, 800, false))
        assertEquals("lompat", bannerScrollMode(1200, 800, true))
        assertTrue(highlightShouldClear("a", listOf("a"), listOf()))
        assertTrue(highlightShouldClear("a", listOf("b"), listOf("a")))
        assertFalse(highlightShouldClear("a", listOf("a"), listOf("a")))
        assertFalse(highlightShouldClear(null, listOf(), listOf()))
        assertTrue(skeletonGateNodeLabel("muse 1", "proxy gagal")
            .contains("Memeriksa jalur koneksi muse 1"))
        // Picker byte: tak diketahui null, monoton, cap 100.
        assertEquals(null, pickerBytePercent(10, 0))
        assertEquals(50, pickerBytePercent(50, 100))
        assertEquals(100, pickerBytePercent(200, 100))
        assertEquals(60, pickerPercentMonotonic(60, 40))
        assertTrue(pickerByteProgressLabel(50, 100, "muse 1")
            .contains("50%"))
        assertFalse(pickerByteProgressLabel(50, 0, "muse 1")
            .contains("%"))
    }
    @org.junit.Test fun loop7SwarmHoldFlapPickerKey() {
        // Skeleton statis maks 8dtk, tanpa countdown tick.
        assertTrue(skeletonGateWaitLabel("muse 1")
            .contains("maks 8 detik"))
        assertTrue(skeletonGateWaitLabel("muse 1")
            .contains("Belum ada data dikirim"))
        // Sorot: fokus sama tahan, pindah sebelum 1,5dtk tahan,
        // pindah sesudahnya berhenti, pulih langsung berhenti.
        assertFalse(highlightHoldShouldClear("a", "a",
            listOf("a"), listOf("a"), 9_000))
        assertFalse(highlightHoldShouldClear("a", "b",
            listOf("a"), listOf("a"), 1_000))
        assertTrue(highlightHoldShouldClear("a", "b",
            listOf("a"), listOf("a"), 1_500))
        assertTrue(highlightHoldShouldClear("a", "a",
            listOf("a"), listOf(), 0))
        assertTrue(bannerListChangedLabel(2)
            .contains("2 akun masih putus"))
        assertTrue(bannerListChangedLabel(0)
            .contains("semua akun tersambung"))
        // Picker gabungan byte+file, tak diketahui = persen file.
        assertTrue(pickerCombinedProgressLabel(3, 10, 45, 100,
            "muse 1").contains("45% · 3 dari 10 file"))
        assertTrue(pickerCombinedProgressLabel(3, 10, 45, 0,
            "muse 1").contains("30%"))
        // Label dari keadaan gerbang: timeout != flap != cek.
        assertTrue(exitGateStatusLabel("muse 1", "terkunci",
            true, true).contains("kedaluwarsa"))
        assertTrue(exitGateStatusLabel("muse 1", "terkunci",
            false, true).contains("tidak stabil"))
        assertTrue(exitGateStatusLabel("muse 1",
            "memverifikasi", false, false)
            .contains("maks 8 detik"))
        // Single-flight akun+generasi: hasil lama dibuang.
        assertTrue(exitGateResultForKey(
            exitGateSingleFlightKey("a", 3),
            exitGateSingleFlightKey("a", 3)))
        assertFalse(exitGateResultForKey(
            exitGateSingleFlightKey("a", 3),
            exitGateSingleFlightKey("b", 3)))
        assertFalse(exitGateResultForKey(
            exitGateSingleFlightKey("a", 3),
            exitGateSingleFlightKey("a", 4)))
        assertFalse(exitGateResultForKey("", "a#3"))
    }
    @Test fun loop8SwarmRetryPickerFocusPosition() {
        // Picker MB/KB satu sumber dgn persen.
        assertTrue(pickerSizeLabel(9_633_792).contains("9,2 MB"))
        assertTrue(pickerSizeLabel(512_000).contains("KB"))
        assertTrue(pickerCombinedProgressLabelMb(3, 10,
            9_633_792, 20_971_520, "muse 1")
            .contains("9,2 MB dari 20,0 MB"))
        // Retry satu pintu: gerbang tutup/kunci basi/channel asing ditolak.
        assertTrue(retryGatePermit("avatar", "a#3", "a#3", true))
        assertFalse(retryGatePermit("kuota", "a#3", "a#4", true))
        assertFalse(retryGatePermit("download", "a#3", "a#3", false))
        assertFalse(retryGatePermit("load", "a#3", "a#3", true))
        assertTrue(retryGatePriority("download") <
            retryGatePriority("avatar"))
        // Fokus banner tidak dicuri dari tempat lain.
        assertTrue(bannerFocusShouldSteal(true, true))
        assertFalse(bannerFocusShouldSteal(false, true))
        assertFalse(bannerFocusShouldSteal(true, false))
        // Posisi WebView hanya akun+chat sama + stabil.
        assertTrue(webViewPositionRestore("a", "c1", "a", "c1",
            true) == "pulihkan")
        assertTrue(webViewPositionRestore("a", "c2", "a", "c1",
            true) == "judul")
        assertTrue(webViewPositionRestore("a", "c1", "a", "c1",
            false) == "judul")
        assertTrue(flapFinalAnnounceLabel("muse 1", true, "")
            .contains("tersambung lagi"))
        assertTrue(flapFinalAnnounceLabel("muse 1", false,
            "exit gagal").contains("masih terputus"))
    }
    @Test fun loop9SwarmGateDedupeBannerTitle() {
        // Jalur jaringan baru ikut gerbang, asing tetap ditolak.
        for (path in listOf("preconnect", "prefetch",
                "service-worker", "redirect", "resume"))
            assertTrue(exitGatePathAllowed(path, true, "terbuka",
                true, true, true, true))
        for (path in listOf("preconnect", "service-worker"))
            assertFalse(exitGatePathAllowed(path, true,
                "memverifikasi", true, true, true, true))
        assertTrue(exitGatePathSilent("service-worker"))
        // Dedupe akun+sebab+generasi beda = kunci beda.
        assertTrue(retryDedupeKey("a", "download:1", 3) ==
            retryDedupeKey("a", "download:1", 3))
        assertFalse(retryDedupeKey("a", "download:1", 3) ==
            retryDedupeKey("a", "download:1", 4))
        assertFalse(retryDedupeKey("a", "kuota", 3) ==
            retryDedupeKey("b", "kuota", 3))
        // Label antre dedupe + urut prioritas, statis.
        val q = retryQueueLabel("muse 1",
            listOf("avatar", "download", "avatar", "kuota"))
        assertTrue(q.contains("Antre: unduhan, kuota, avatar"))
        assertTrue(retryQueueLabel("muse 1", emptyList()).isBlank())
        assertTrue(retryWaitPositionLabel(2, 3)
            .contains("2 dari 3"))
        // Banner satu simpul + redirect https/generasi.
        assertTrue(bannerFocusLabel(3, 2, 3)
            .contains("3 akun putus"))
        assertTrue(redirectGatePermit("a#3", "a#3", true, true))
        assertFalse(redirectGatePermit("a#3", "a#4", true, true))
        assertFalse(redirectGatePermit("a#3", "a#3", true, false))
        assertFalse(redirectGatePermit("a#3", "a#3", false, true))
        // Judul cache bawa umur, posisi balik jujur.
        assertTrue(titleCacheLabel("muse 1", "Chat", 120_000)
            .contains("2 menit lalu"))
        assertTrue(webViewReturnLabel("muse 1", true)
            .contains("posisi sebelumnya"))
        assertTrue(webViewReturnLabel("muse 1", false)
            .contains("tersambung lagi"))
    }

    @Test fun loop10SwarmQueueNativeSwAnchor() {
        // Prioritas lintas kanal + aging kanal rendah.
        assertTrue(retryQueueOrder(listOf(
            "avatar" to 0L, "kuota" to 0L, "download" to 0L)) ==
            listOf("download", "kuota", "avatar"))
        assertTrue(retryQueueOrder(listOf(
            "download" to 0L, "avatar" to 180_000L)).first() ==
            "avatar")
        assertTrue(retryQueueOrder(listOf(
            "avatar" to 0L, "avatar" to 5_000L)).size == 1)
        // Dispatch dicek ulang: generasi/gate/antre berubah = tahan.
        assertTrue(retryDispatchPermit("kuota", "a#3", "a#3",
            true, true))
        assertFalse(retryDispatchPermit("kuota", "a#3", "a#4",
            true, true))
        assertFalse(retryDispatchPermit("kuota", "a#3", "a#3",
            false, true))
        assertFalse(retryDispatchPermit("kuota", "a#3", "a#3",
            true, false))
        assertTrue(retryQueueCancelLabel("muse 1")
            .contains("tidak dimuat ulang"))
        assertTrue(cardWaitLabel(2, 3, false)
            .contains("2 dari 3"))
        assertTrue(cardWaitLabel(1, 3, true)
            .contains("Memverifikasi exit"))
        // Audit rute native/DNS: proxy gate tutup = tahan.
        assertTrue(nativeRequestRoute("avatar", "ws", false,
            true) == "proxy")
        assertTrue(nativeRequestRoute("avatar", "ws", false,
            false) == "tahan")
        assertTrue(nativeRequestRoute("download", "none", true,
            true) == "tahan")
        assertTrue(nativeRequestRoute("download", "none", false,
            false) == "direct-pilihan")
        assertTrue(nativeRequestRoute("updater", "ws", true,
            false) == "direct-app")
        // SW cleanup identitas/exit saja.
        assertTrue(serviceWorkerCleanupOn("logout"))
        assertTrue(serviceWorkerCleanupOn("ganti-exit"))
        assertFalse(serviceWorkerCleanupOn("proxy-dicek"))
        assertTrue(sessionPreparingLabel("muse 1")
            .contains("Menyiapkan sesi"))
        // Jangkar semantik cocok semua / ragu fallback judul.
        assertTrue(semanticAnchorRestore("a", "chat", 3,
            "a", "chat", 3, "button", "123", true) == "jangkar")
        assertTrue(semanticAnchorRestore("a", "chat", 4,
            "a", "chat", 3, "button", "123", true) == "judul")
        assertTrue(semanticAnchorRestore("a", "chat", 3,
            "a", "lain", 3, "button", "123", true) == "judul")
        assertTrue(semanticAnchorRestore("a", "chat", 3,
            "a", "chat", 3, "", "", true) == "judul")
        // Umumkan sesudah fokus/timeout, sekali saja.
        assertTrue(connectedAnnounceAfterFocus("muse 1",
            false, false, true, false) == null)
        assertTrue(connectedAnnounceAfterFocus("muse 1",
            true, false, true, false)!!
            .contains("posisi sebelumnya"))
        assertTrue(connectedAnnounceAfterFocus("muse 1",
            false, true, false, false)!!
            .contains("tersambung lagi"))
        assertTrue(connectedAnnounceAfterFocus("muse 1",
            true, false, true, true) == null)
    }
    @Test fun loop11SwarmPillSwDirect() {
        // Pill terlihat 28dp, label posisi nyata.
        assertTrue(waitPillHeightDp() == 28)
        assertTrue(waitPillLabel(2, 6, false)
            .contains("2 dari 6"))
        assertTrue(waitPillLabel(1, 6, true)
            .contains("Memverifikasi exit"))
        // SW cleanup: pending tunggu, timeout kunci, bersih buka.
        assertTrue(swCleanupGate(true, false, false) == "tunggu")
        assertTrue(swCleanupGate(true, false, true) == "kunci")
        assertTrue(swCleanupGate(true, true, true) == "buka")
        assertTrue(swCleanupGate(false, false, false) == "buka")
        assertTrue(sessionNotReadyLabel("muse 2")
            .contains("tidak tercampur"))
        // Direct: updater auto ditahan, manual saja + label jujur.
        assertTrue(updaterRoute(false) == "tahan-manual")
        assertTrue(updaterRoute(true) == "direct-app-manual")
        assertTrue(updaterRouteLabel().contains("tanpa data akun"))
        // Log rute teredaksi tanpa IP/host.
        assertTrue(routeLogLabel("tes proxy", true)
            .contains("teredaksi"))
        assertTrue(routeLogLabel("tes proxy", false)
            .contains("tidak fallback direct"))
    }
    @Test fun loop12SwarmDirectQueueUpdater() {
        // PathTest direct dihapus: tanpa proxy selalu tahan.
        assertTrue(pathTestRoute("none", false) == "tahan-direct")
        assertTrue(pathTestRoute("none", true) == "tahan-ketat")
        assertTrue(pathTestRoute("ws", false) == "proxy")
        assertTrue(pathTestDirectLabel("muse 2")
            .contains("tidak memverifikasi exit"))
        // Updater gagal tertutup, progres tonggak saja.
        assertTrue(updaterFailLabel()
            .contains("Tidak ada jalur lain"))
        assertTrue(updaterProgressMilestone(0, -1) == 0)
        assertTrue(updaterProgressMilestone(49, 0) == -1)
        assertTrue(updaterProgressMilestone(55, 0) == 50)
        assertTrue(updaterProgressMilestone(100, 50) == 100)
        // Antre bersama: dedupe, cap 3/akun, aging naik.
        val q = sharedQueueOrder(listOf(
            Triple("a", "avatar", 0L), Triple("a", "avatar", 0L),
            Triple("a", "kuota", 0L), Triple("a", "download", 0L),
            Triple("a", "lain", 0L),
            Triple("b", "avatar", 120_000L)))
        assertTrue(q.size == 4)
        assertTrue(q.count { it.first == "a" } == 3)
        assertTrue(q.first() == ("b" to "avatar")) // aging 120dtk naik
        assertTrue(retryQueueCancelLabel("muse 2")
            .contains("Akun lain tetap berjalan"))
        assertTrue(queueAnnounceKey("a", "exit", 3) ==
            retryDedupeKey("a", "exit", 3))
    }
    @Test fun loop13SwarmQueueUpdaterPillPath() {
        // Dispatch antre: logout/ganti akun, generasi basi,
        // gate tutup, batal, lewat cap = nol keluar.
        assertTrue(sharedQueueDispatchPermit(
            "a", 2, "a", 2, true, true, 3))
        assertTrue(!sharedQueueDispatchPermit(
            "a", 2, "b", 2, true, true, 1))
        assertTrue(!sharedQueueDispatchPermit(
            "a", 1, "a", 2, true, true, 1))
        assertTrue(!sharedQueueDispatchPermit(
            "a", 2, "a", 2, false, true, 1))
        assertTrue(!sharedQueueDispatchPermit(
            "a", 2, "a", 2, true, false, 1))
        assertTrue(!sharedQueueDispatchPermit(
            "a", 2, "a", 2, true, true, 4))
        // Pill font besar tumbuh di slot sendiri.
        assertTrue(waitPillHeightDp(1f) == 28)
        assertTrue(waitPillHeightDp(1.3f) == 32)
        // Batal updater label atomik, versi lama tetap.
        assertTrue(updaterCancelLabel() == "Batalkan unduhan")
        assertTrue(updaterCancelledLabel()
            .contains("Versi sekarang tetap dipakai"))
        assertTrue(updaterCancelledLabel()
            .contains("Tidak ada jalur lain"))
        // Ringkasan PathTest tanpa IP/rute/exit mentah.
        assertTrue(pathTestSummaryLabel("muse 2", "lolos")
            .contains("selesai: lolos"))
        assertTrue(pathTestSummaryLabel("muse 2", "gagal")
            .contains("tidak fallback direct"))
        assertTrue(pathTestSummaryLabel(
            "muse 2", "tidak-dijalankan")
            .contains("tidak dijalankan"))
        assertTrue(!pathTestSummaryLabel("muse 2", "lolos")
            .contains("ipinfo"))
    }
    @Test fun loop14SwarmPerSlotUpdaterPathPill() {
        // Registry lintas proses ditolak: label per-slot
        // jujur, posisi gabungan tidak diklaim.
        assertTrue(queueScopeHonestLabel(false, 2, 6) ==
            "Menunggu di slot ini")
        assertTrue(queueScopeTalkBackLabel(false, 2, 6)
            .contains("bukan gabungan"))
        assertTrue(queueScopeHonestLabel(true, 2, 6)
            .contains("2 dari 6"))
        // Pill lebar minimum digit+font, posisi 9->10 tidak
        // potong: lebar naik dari digit total.
        assertTrue(waitPillMinWidthDp(6, 1f) == 152)
        assertTrue(waitPillMinWidthDp(10, 1.3f) == 192)
        assertTrue(waitPillMinWidthDp(10, 1.3f) >
            waitPillMinWidthDp(9, 1.3f))
        // Batal updater satu kunci, fokus balik pembuka;
        // gagal fokus judul gagal.
        assertTrue(updaterCancelAnnounceKey("0.7.0.0.9") ==
            "updater-cancel:0.7.0.0.9")
        assertTrue(updaterTerminalFocus(true, "pengaturan") ==
            "pengaturan")
        assertTrue(updaterTerminalFocus(false, "banner") ==
            "judul-gagal")
        // Baris hasil PathTest 48dp, ringkasan tanpa IP.
        assertTrue(pathTestResultRowDp() == 48)
        assertTrue(!pathTestSummaryLabel("muse 2", "gagal")
            .contains("ipinfo"))
    }
    @Test fun loop15SwarmCancelStagesAnnounceSwitch() {
        // Batal menang semua tahap, wording tanpa istilah tahap.
        for (s in listOf("konek", "unduh", "hash", "rename"))
            assertTrue(updaterCancelStageWins(s))
        assertTrue(!updaterCancelStageWins("install"))
        assertTrue(updaterCancelStageLabel("hash") ==
            "Membatalkan sesudah tahap ini selesai…")
        assertTrue(updaterCancelStageLabel("unduh")
            .contains("Membatalkan"))
        // Pengumuman antre satu pintu, fase tak dikenal diam.
        assertTrue(queueAnnounceLabel("muse2", "mulai") ==
            "Retry muse2 mulai")
        assertTrue(queueAnnounceLabel("muse2", "selesai") ==
            "muse2 tersambung lagi")
        assertTrue(queueAnnounceLabel("muse2", "gagal",
            "proxy mati") == "muse2 gagal tersambung, proxy mati")
        assertTrue(queueAnnounceLabel("muse2", "antre") == "")
        // Pill semantics jujur per-slot, bukan gabungan.
        assertTrue(waitPillCardSemanticsLabel("muse2", false, 2, 6)
            .contains("bukan gabungan"))
        // Skeleton identitas tujuan + fade maks 150ms.
        assertTrue(switchSkeletonLabel("muse2") ==
            "Menyiapkan sesi muse2…")
        assertTrue(switchFadeMs(false) == 150)
        assertTrue(switchFadeMs(true) == 0)
        // Foreground pause download, jalur verifikasi maks 2.
        assertTrue(foregroundDownloadAction(true, true) ==
            "pause-download")
        assertTrue(foregroundDownloadAction(false, true) ==
            "lanjut-download")
        assertTrue(exitVerifyLanePermit(0))
        assertTrue(exitVerifyLanePermit(1))
        assertTrue(!exitVerifyLanePermit(2))
    }
    @Test fun loop16SwarmVerifyPauseFocus() {
        // Jalur verifikasi maks2, satu cadangan foreground.
        assertTrue(exitVerifyLanePermitFor(0, false))
        assertTrue(!exitVerifyLanePermitFor(1, false))
        assertTrue(exitVerifyLanePermitFor(1, true))
        assertTrue(!exitVerifyLanePermitFor(2, true))
        for (t in listOf("sukses", "gagal", "timeout",
                "batal", "generasi-basi", "destroy"))
            assertTrue(exitVerifyPermitRelease(t))
        assertTrue(exitVerifyWaitLabel("muse3")
            .contains("menunggu di slot ini"))
        assertTrue(exitVerifyRunningLabel("muse3")
            .contains("maks 8 detik"))
        // Pause hanya resumable + hysteresis anti-flap.
        assertTrue(downloadPauseDecision(true, false, 9999,
            false, 0) == "lanjut-tidak-resumable")
        assertTrue(downloadPauseDecision(true, true, 100,
            false, 0) == "lanjut")
        assertTrue(downloadPauseDecision(true, true, 300,
            false, 0) == "pause")
        assertTrue(downloadPauseDecision(false, true, 0,
            true, 100) == "pause")
        assertTrue(downloadPauseDecision(false, true, 0,
            true, 500) == "resume")
        // Resume lintas akun/generasi/gerbang ditolak.
        assertTrue(downloadResumeAllowed(true, true, true))
        assertTrue(!downloadResumeAllowed(false, true, true))
        assertTrue(!downloadResumeAllowed(true, false, true))
        assertTrue(!downloadResumeAllowed(true, true, false))
        assertTrue(downloadPauseLabel("muse2", "muse1")
            .contains("dijeda agar halaman muse1"))
        assertTrue(downloadPauseButtonLabel(true) ==
            "Lanjutkan unduhan")
        // Fokus berantai + umumkan sesudah mendarat sekali.
        assertTrue(focusChainTarget(true, true) == "pembuka")
        assertTrue(focusChainTarget(false, true) == "banner")
        assertTrue(focusChainTarget(false, false) == "judul")
        assertTrue(announceAfterFocusLanded(true, false, false))
        assertTrue(!announceAfterFocusLanded(false, false, false))
        assertTrue(!announceAfterFocusLanded(true, false, true))
        assertTrue(pathTestCloseFocus(true) == "pembuka")
        assertTrue(pathTestCloseFocus(false) == "judul")
    }

    @Test fun loop17SwarmManualPauseAgingPermit() {
        // Jeda manual menang, label beda, antre lanjut.
        assertTrue(downloadPauseOwner(true, true) == "manual")
        assertTrue(downloadPauseOwner(false, true) == "otomatis")
        assertTrue(downloadManualPauseLabel("muse2")
            .contains("dijeda olehmu"))
        assertTrue(downloadResumeQueueLabel("muse2")
            .contains("menunggu giliran lanjut"))
        // Aging hanya otomatis >=5 menit, manual kebal.
        assertTrue(downloadPauseAgingAction(true, 9999999) ==
            "tetap-manual")
        assertTrue(downloadPauseAgingAction(false, 299999) ==
            "tunggu")
        assertTrue(downloadPauseAgingAction(false, 300000) ==
            "tawarkan-lanjut-batal")
        // MB koma desimal + TalkBack megabita/persen.
        assertTrue(downloadMbLabel(10485760, 20971520) ==
            "10,0 dari 20,0 MB")
        assertTrue(downloadMbTalkBackLabel(10485760, 20971520)
            .contains("megabita, 50%"))
        assertTrue(downloadPausedStateLabel(true, true) ==
            "dijeda olehmu")
        // Permit idempotent + in-memory, DNS lewat proxy.
        assertTrue(exitVerifyPermitReleaseOnce(false, "timeout"))
        assertTrue(!exitVerifyPermitReleaseOnce(true, "timeout"))
        assertTrue(exitVerifyPermitValid(true, false))
        assertTrue(!exitVerifyPermitValid(true, true))
        assertTrue(!exitVerifyPermitValid(false, false))
        assertTrue(exitProbeDnsMode(true) ==
            "dns-jarak-jauh-lewat-proxy")
        assertTrue(exitProbeDnsMode(false) ==
            "blokir-tanpa-proxy")
        // Antre basi dibuang saat dispatch.
        assertTrue(dispatchQueueItemAllowed("a", "a", true, true))
        assertTrue(!dispatchQueueItemAllowed("a", "b", true, true))
        assertTrue(!dispatchQueueItemAllowed("a", "a", false, true))
        assertTrue(!dispatchQueueItemAllowed("a", "a", true, false))
        // Token umumkan sekali + fokus basi jatuh banner/judul.
        assertTrue(announceTokenClaim(false))
        assertTrue(!announceTokenClaim(true))
        assertTrue(focusChainTargetValidated(true, false, true) ==
            "banner")
        assertTrue(focusChainTargetValidated(true, false, false) ==
            "judul")
        assertTrue(focusChainTargetValidated(true, true, false) ==
            "pembuka")
    }
    @Test fun loop18SwarmWiringDispatchAnnounceFocus() {
        // Tombol lebar kunci label terpanjang + state.
        assertTrue(downloadPauseButtonWidthLabel() ==
            "Lanjutkan unduhan")
        assertTrue(downloadPauseButtonStateLabel("jalan") ==
            "Jeda unduhan")
        assertTrue(downloadPauseButtonStateLabel("dijeda") ==
            "Lanjutkan unduhan")
        assertTrue(downloadPauseButtonStateLabel("kedaluwarsa") ==
            "Unduh ulang")
        // Aging kedaluwarsa label unduh ulang sebelum ketuk.
        assertTrue(downloadAgingExpiredLabel("muse2")
            .contains("diunduh ulang dari awal"))
        assertTrue(downloadAgingExpiredShortLabel()
            .contains("unduh ulang diperlukan"))
        assertTrue(downloadPauseAgingMinutesLabel(300000) ==
            "dijeda 5 menit")
        assertTrue(downloadPauseAgingMinutesLabel(30000) == "")
        // Antre basi: download berpesan, latar diam.
        assertTrue(dispatchStaleLabel("download", "muse2")
            .contains("sesi muse2 berakhir"))
        assertTrue(dispatchStaleLabel("avatar", "muse2") == "")
        assertTrue(dispatchStaleLabel("kuota", "muse2") == "")
        // Token terikat kejadian+akun+generasi.
        assertTrue(announceTokenKey("terhubung", "a", 3) ==
            "terhubung:a:3")
        assertTrue(announceTokenKey("terhubung", "a", 3) !=
            announceTokenKey("terhubung", "a", 4))
    }
    @Test fun loop19SwarmInAppPauseCasToken() {
        // Permit CAS terminal: pertama menang, sisanya kalah.
        assertTrue(exitVerifyPermitCasWon("jalan", "sukses"))
        assertTrue(exitVerifyPermitNextState("jalan", "timeout") ==
            "timeout")
        assertTrue(!exitVerifyPermitCasWon("timeout", "sukses"))
        assertTrue(exitVerifyPermitNextState("batal", "sukses") ==
            "batal")
        assertTrue(!exitVerifyPermitCasWon("jalan", "aneh"))
        // Token bounded tanpa timer: kedaluwarsa 30dtk,
        // prune buang tua + batasi 32 tertua.
        assertTrue(!announceTokenExpired(0L, 29999L))
        assertTrue(announceTokenExpired(0L, 30000L))
        val many = (0..40).associate { "k$it" to it * 100L }
        assertTrue(announceTokenPrune(many, 4100L).size == 32)
        assertTrue(announceTokenPrune(
            mapOf("lama" to 0L, "baru" to 40000L), 40000L)
            .keys == setOf("baru"))
        // Bar in-app: aksi per state, MB parsial + unduh
        // ulang penuh sebelum ketuk, 0,0 sesudah ketuk.
        assertTrue(downloadInAppAction("jalan") == "jeda")
        assertTrue(downloadInAppAction("dijeda") == "lanjut")
        assertTrue(downloadInAppAction("kedaluwarsa") ==
            "unduh-ulang")
        assertTrue(downloadInAppAction("membatalkan") == "diam")
        val aging = downloadInAppBarLabel("kedaluwarsa",
            "muse2", 10485760, 20971520)
        assertTrue(aging.contains("parsial 10,0 dari 20,0 MB"))
        assertTrue(aging.contains(
            "unduh ulang penuh 20,0 dari 20,0 MB"))
        assertTrue(downloadInAppBarLabel("mengunduh-ulang",
            "muse2", 10485760, 20971520)
            .contains("0,0 dari 20,0 MB"))
        assertTrue(downloadInAppSemanticsLabel("kedaluwarsa",
            "muse2", 10485760, 20971520, 300000)
            .contains("dijeda 5 menit"))
    }

    @Test fun loop20SwarmFinalBarCancelOrphan() {
        // Satu bar multi-job jujur hitungan lain.
        assertTrue(downloadBarOtherLabel(0) == "")
        assertTrue(downloadBarOtherLabel(1)
            .contains("1 unduhan lain"))
        assertTrue(downloadInAppBarLabel("jalan", "muse2",
            10485760, 20971520, 2).contains("2 unduhan lain"))
        assertTrue(downloadOtherActiveCount(setOf(1, 2, 3), 2) == 2)
        assertTrue(downloadOtherActiveCount(setOf(2), 2) == 0)
        // Batal user membunuh restart aging pending.
        assertTrue(downloadRestartAfterCancel(true, false))
        assertTrue(!downloadRestartAfterCancel(true, true))
        assertTrue(!downloadRestartAfterCancel(false, false))
        // Tombol mati saat membatalkan / tanpa aksi jeda.
        assertTrue(downloadPauseEnabled("jalan"))
        assertTrue(downloadPauseEnabled("kedaluwarsa"))
        assertTrue(!downloadPauseEnabled("membatalkan"))
        assertTrue(!downloadPauseEnabled("mengunduh-ulang"))
        assertTrue(downloadCancelEnabled("mengunduh-ulang"))
        assertTrue(!downloadCancelEnabled("membatalkan"))
        assertTrue(!downloadCancelEnabled(""))
    }
    @Test fun v070010CacheAgresifNotifExit() {
        // Slider menang: 6 akun slider 6 tetap 6, jepit akun nyata.
        assertEquals(6, aggressiveCacheMax(6, 6))
        assertEquals(6, aggressiveCacheMax(9, 6))
        assertEquals(1, aggressiveCacheMax(0, 6))
        assertEquals(24, aggressiveCacheMax(30, 30))
        // Trim bertahap: UI_HIDDEN/BACKGROUND/RUNNING tidak
        // evict, MODERATE separuh, COMPLETE sisa 1 (aktif).
        for (level in listOf(5, 10, 15, 20, 40))
            assertEquals(6, trimEvictTarget(level, 6))
        assertEquals(3, trimEvictTarget(60, 6))
        assertEquals(1, trimEvictTarget(60, 1))
        assertEquals(1, trimEvictTarget(80, 6))
        assertEquals(0, trimEvictTarget(80, 0))
        assertEquals(0, trimEvictTarget(60, 0))
        assertEquals(6, trimEvictTarget(80, 6, 6))
        assertEquals(6, SLOT_CACHE_DEFAULT)
        assertTrue(isLogoutPath("https://muse.ai/logout"))
        assertTrue(isLogoutPath("https://muse.ai/auth/sign-out?x=1"))
        assertFalse(isLogoutPath("https://muse.ai/chat/logout-help"))
        assertFalse(isLogoutPath("https://muse.ai/chat?next=/logout"))
        // Slot finish hanya RUNNING_CRITICAL latar bebas.
        assertFalse(slotTrimShouldFinish(15, false, false, false))
        assertFalse(slotTrimShouldFinish(20, false, false, false))
        assertFalse(slotTrimShouldFinish(15, true, false, false))
        assertFalse(slotTrimShouldFinish(15, false, true, false))
        assertFalse(slotTrimShouldFinish(15, false, false, true))
        // Assignment pulih hanya proses hidup + akun valid.
        assertEquals(mapOf(0 to "a", 2 to "c"),
            reconcileSlotAssignments(
                mapOf(0 to "a", 1 to "b", 2 to "c", 3 to "x"),
                setOf(0, 2, 3), setOf("a", "b", "c")))
        // Notif selesai: latar + sibuk>=8dtk + sekali per siklus.
        assertTrue(doneNotifyDecision("working", "idle",
            false, true, true, 8_000, false))
        assertTrue(doneNotifyDecision("waiting_for_subagents",
            "milestone_level_up", false, true, true, 60_000, false))
        assertFalse(doneNotifyDecision("working", "idle",
            true, true, true, 60_000, false))
        assertFalse(doneNotifyDecision("working", "idle",
            false, true, true, 7_999, false))
        assertFalse(doneNotifyDecision("working", "idle",
            false, false, true, 60_000, false))
        assertFalse(doneNotifyDecision("working", "idle",
            false, true, false, 60_000, false))
        assertFalse(doneNotifyDecision("working", "idle",
            false, true, true, 60_000, true))
        assertFalse(doneNotifyDecision("idle", "idle",
            false, true, true, 60_000, false))
        assertTrue(avatarBusyState("waiting_for_subagents"))
        assertFalse(avatarBusyState("idle"))
        assertEquals(doneNotifyId("muse2"), doneNotifyId("muse2"))
        // Cache exit TTL 15 menit + hash sama persis.
        assertTrue(exitCacheValid(1_000, 1_000 + EXIT_CACHE_TTL_MS,
            "abc", "abc", 1_000, 1_000 + EXIT_CACHE_TTL_MS))
        assertFalse(exitCacheValid(1_000,
            1_001 + EXIT_CACHE_TTL_MS, "abc", "abc"))
        assertFalse(exitCacheValid(1_000, 2_000, "abc", "def"))
        assertFalse(exitCacheValid(0, 2_000, "abc", "abc"))
        assertTrue(exitCacheAgeLabel(5 * 60_000)
            .contains("5 mnt lalu"))
        // Monotonik: jam dinding mundur / elapsed lewat TTL /
        // reboot (elapsed reset) = cache hangus.
        assertFalse(exitCacheValid(10_000, 5_000, "abc", "abc",
            1_000, 2_000))
        assertFalse(exitCacheValid(1_000, 2_000, "abc", "abc",
            1_000, 1_000 + EXIT_CACHE_TTL_MS + 1))
        assertFalse(exitCacheValid(1_000, 2_000, "abc", "abc",
            500_000, 1_000))
        assertTrue(exitCacheValid(1_000, 2_000, "abc", "abc",
            1_000, 2_000))
    }
    @Test fun v070010Loop1() {
        // Reconcile idempoten, duplikat akun menang slot rendah,
        // assignment terhapus tidak bangkit.
        val saved = mapOf(2 to "a", 0 to "a", 1 to "b", 3 to "x")
        val once = reconcileSlotAssignments(saved,
            setOf(0, 1, 2, 3), setOf("a", "b"))
        assertEquals(mapOf(0 to "a", 1 to "b"), once)
        assertEquals(once, reconcileSlotAssignments(once,
            setOf(0, 1, 2, 3), setOf("a", "b")))
        assertTrue(reconcileSlotAssignments(once,
            setOf(0, 1), emptySet()).isEmpty())
        assertTrue(reconcileSlotAssignments(emptyMap(),
            setOf(0), setOf("a")).isEmpty())
        // Slider 1 / edge 0-1 akun.
        assertEquals(1, aggressiveCacheMax(1, 6))
        assertEquals(1, aggressiveCacheMax(6, 1))
        assertEquals(1, aggressiveCacheMax(6, 0))
        // Notif anti beruntun + flap pendek tidak lolos.
        assertTrue(notifyCooldownOk(0, 1_000))
        assertFalse(notifyCooldownOk(1_000, 30_000))
        assertTrue(notifyCooldownOk(1_000, 61_000))
        assertFalse(doneNotifyDecision("working",
            "milestone_level_up", false, true, true, 3_000, false))
        // Baris sebab gagal home + chip cakupan.
        assertEquals("⚠ muse2 · jalur internet gagal, muse3 · sesi berakhir",
            homeFailLine(listOf("muse1", "muse2", "muse3"),
                listOf("Hidup", "Hidup", "Mati"),
                listOf("JP", "proxy gagal", "JP")))
        assertEquals(null, homeFailLine(listOf("muse1"),
            listOf("Hidup"), listOf("JP")))
        assertEquals("Siap tanpa muat ulang: 5/6 akun",
            cacheChipLabel(5, 6))
        assertEquals("Kuota semua akun: belum terbaca",
            quotaChipLabel(null, null, null))
        assertEquals("Kuota terendah muse0 81% · 5m lalu",
            quotaChipLabel("muse0", 81, "5m lalu"))
        assertTrue(addAccountDirty("x", ""))
        assertFalse(addAccountDirty("", "  "))
    }

    @Test fun v070010Loop2BahasaNotifExitCache() {
        // Bahasa hasil seragam + edge 0 akun tanpa angka palsu.
        assertEquals("Belum ada akun", cacheChipLabel(0, 0))
        assertEquals(0, recommendedCacheMax(0, 8.0))
        assertEquals(1, recommendedCacheMax(6, 2.0))
        assertTrue(recommendedCacheMax(6, 16.0) in 1..6)
        assertEquals(24, aggressiveCacheMax(30, 24))
        // HTTP bahasa manusia, bukan kode mentah saja.
        assertTrue(humanHttpLabel(403).contains("menolak"))
        assertTrue(humanHttpLabel(503).contains("Server"))
        // Marker v2 terikat slot+akun+generasi+PID.
        val marker = rendererMarkerText(2, "muse2", 3, 123, 999)
        assertTrue(rendererMarkerAlive(marker, 2, "muse2", 3, 123))
        assertFalse(rendererMarkerAlive(marker, 2, "muse2", 4, 123))
        assertFalse(rendererMarkerAlive(marker, 3, "muse2", 3, 123))
        assertFalse(rendererMarkerAlive(marker, 2, "muse3", 3, 123))
        assertFalse(rendererMarkerAlive(marker, 2, "muse2", 3, 456))
        assertFalse(rendererMarkerAlive(marker, 2, "muse2", 3, null))
        assertFalse(rendererMarkerAlive("123|999", 2, "muse2", 3, 123))
        // Cooldown persisten: restart (elapsed reset) tetap tahan,
        // jam mundur tidak membuka spam.
        assertFalse(notifyCooldownOkPersisted(100_000, 50_000,
            130_000, 5_000))
        assertTrue(notifyCooldownOkPersisted(100_000, 50_000,
            161_000, 5_000))
        assertFalse(notifyCooldownOkPersisted(100_000, 50_000,
            90_000, 200_000))
        // Exit-cache konteks: jaringan/versi ganti = hangus.
        assertTrue(exitCacheContextOk("net1", "net1", 32, 32))
        assertFalse(exitCacheContextOk("net1", "net2", 32, 32))
        assertFalse(exitCacheContextOk("net1", "net1", 31, 32))
        assertFalse(exitCacheContextOk("", "", 32, 32))
        // Perilaku state: trim jumlah + urutan LRU korban tertua,
        // baris gagal hilang sesudah pulih.
        assertEquals(3, trimEvictTarget(60, 6))
        assertEquals(listOf("a", "b"),
            slotSuspendOrder(listOf("a", "b", "c", "d"), "d",
                emptySet(), 2))
        assertEquals(null, homeFailLine(listOf("muse2"),
            listOf("Hidup"), listOf("JP / Tokyo")))
    }

    @Test fun v070010Loop3() {
        // Edge 25 akun: LRU korban tertua, cap proses 24.
        val ids25 = (0 until 25).map { "a$it" }
        assertEquals(listOf("a0"),
            slotEvictIdsProtected(ids25, "a24", emptySet(), 24))
        assertEquals(24, aggressiveCacheMax(25, 25))
        assertEquals(1, aggressiveCacheMax(-5L, 6))
        assertEquals(6, aggressiveCacheMax(Long.MAX_VALUE, 6))
        assertEquals(1, aggressiveCacheMax(Long.MIN_VALUE, 6))
        // Protected mutlak: call/upload/draf semua terlindungi =
        // trim berhenti, tidak ada korban paksa.
        assertTrue(slotEvictIdsProtected(listOf("a", "b", "c"), "c",
            setOf("a", "b"), 1).isEmpty())
        assertEquals(listOf("a"), slotEvictIdsProtected(
            listOf("a", "b", "c"), "c", setOf("b"), 2))
        // Hysteresis trim beruntun, COMPLETE selalu jalan.
        assertFalse(trimEvictAllowed(60, 10_000, 30_000))
        assertTrue(trimEvictAllowed(60, 10_000, 70_000))
        assertTrue(trimEvictAllowed(80, 10_000, 11_000))
        // Hash length-prefix: tabrakan delimiter lama hilang.
        assertFalse(lengthPrefixed(listOf("a|b", "c")) ==
            lengthPrefixed(listOf("a", "b|c")))
        // Pending open batal: akun hilang/generasi beda/kedaluwarsa.
        assertTrue(pendingOpenStillValid(true, true, false))
        assertFalse(pendingOpenStillValid(false, true, false))
        assertFalse(pendingOpenStillValid(true, false, false))
        assertFalse(pendingOpenStillValid(true, true, true))
        // Rute exit cadangan tidak pakai label rute utama.
        assertTrue(exitCacheRouteOk("cadangan", "cadangan"))
        assertFalse(exitCacheRouteOk("utama", "cadangan"))
        assertFalse(exitCacheRouteOk("", "utama"))
        // Notif tag unik per akun + aksi unduhan validasi milik.
        assertFalse(doneNotifyTag("a") == doneNotifyTag("b"))
        assertTrue(downloadActionValid("a", "a", 7, 7, 2, 2))
        assertFalse(downloadActionValid("b", "a", 7, 7, 2, 2))
        assertFalse(downloadActionValid("a", "a", 8, 7, 2, 2))
        assertFalse(downloadActionValid("a", "a", 7, 7, 1, 2))
        // Watcher berhenti probe gagal/tanpa perubahan beruntun.
        assertFalse(busyWatchShouldStop(3, 39))
        assertTrue(busyWatchShouldStop(4, 0))
        assertTrue(busyWatchShouldStop(0, 40))
        // Siklus persisten parse + cooldown jam lompat/reboot.
        assertEquals(listOf(123L, 456L, 789L),
            busyCycleParse("123|456|789"))
        assertEquals(null, busyCycleParse("rusak"))
        assertEquals(null, busyCycleParse(null))
        assertFalse(notifyCooldownOkPersisted(100_000, 90_000,
            100_000 + 3_600_000, 95_000))
        // Label kartu: jalur + terverifikasi kapan, Keluar beda
        // Belum dicek.
        assertTrue(cardExitQuotaLine("JP Tokyo", "Hidup", "Kuota 81%",
            verifiedAt = "10:59").contains("10:59"))
        assertEquals("Keluar", statusLabel("Mati"))
        assertEquals("Belum dicek", statusLabel(null))
    }

    @Test fun v070010Loop4() {
        // Marker korup/kosong/terpotong = tidak hidup, tidak crash.
        for (bad in listOf(null, "", "  ", "v3", "v3x:y", "v2|1|a",
                "v9|1|a|0|5|9", "sampah")) {
            assertFalse(rendererMarkerAlive(bad, 1, "a", 0, 5,
                "tok", 1_000))
            assertEquals(null, rendererMarkerPid(bad))
        }
        // Marker v3 token proses: PID sama token beda (PID reuse)
        // ditolak, token sama lolos, elapsed masa depan (reboot)
        // ditolak, akun berisi pemisah tidak menggeser field.
        val m3 = rendererMarkerText(2, "a|b:c", 3, 123, 900, "tok1")
        assertTrue(rendererMarkerAlive(m3, 2, "a|b:c", 3, 123,
            "tok1", 1_000))
        assertFalse(rendererMarkerAlive(m3, 2, "a|b:c", 3, 123,
            "tok2", 1_000))
        assertFalse(rendererMarkerAlive(m3, 2, "a|b:c", 3, 123,
            "tok1", 800))
        assertEquals(123, rendererMarkerPid(m3))
        // Marker v2 lama tetap dibaca, elapsed masa depan ditolak.
        val m2 = "v2|2|muse2|3|123|900"
        assertTrue(rendererMarkerAlive(m2, 2, "muse2", 3, 123,
            "tokApaPun", 1_000))
        assertFalse(rendererMarkerAlive(m2, 2, "muse2", 3, 123,
            null, 800))
        // Token dari /proc stat: comm berisi spasi+kurung.
        val stat = "123 (slot (x) y) S " +
            (4..21).joinToString(" ") { "0" } + " 424242 0 0"
        assertEquals("424242", processTokenFromStat(stat))
        assertEquals(null, processTokenFromStat(null))
        assertEquals(null, processTokenFromStat("rusak"))
        assertEquals(null, processTokenFromStat("1 (x) S 0 0"))
        // Hash length-prefix: field kosong beda field hilang,
        // pemisah di field tidak tabrakan di semua kunci gabungan.
        assertFalse(lengthPrefixed(listOf("a", "")) ==
            lengthPrefixed(listOf("a")))
        assertFalse(lengthPrefixed(listOf("", "")) ==
            lengthPrefixed(listOf("")))
        assertEquals(listOf("a|b", "", "c"),
            parseLengthPrefixed(lengthPrefixed(
                listOf("a|b", "", "c"))))
        assertEquals(null, parseLengthPrefixed("3:ab"))
        assertEquals(null, parseLengthPrefixed("x:abc"))
        assertFalse(routingKey("a|b", "c", "h", 1) ==
            routingKey("a", "b|c", "h", 1))
        assertFalse(retryDedupeKey("a|b", "c", 1) ==
            retryDedupeKey("a", "b|c", 1))
        assertFalse(notifyCooldownKey("a|b", "c") ==
            notifyCooldownKey("a", "b|c"))
        assertFalse(identityKeyForLog("a", "s|x") ==
            identityKeyForLog("x|a", "s"))
        // Protected melebihi cap: tidak ada korban paksa, jumlah
        // protected tidak dibatasi; umur marker dibatasi.
        val ids = (0 until 24).map { "a$it" }
        assertTrue(slotEvictIdsProtected(ids, "a23",
            ids.toSet(), 1).isEmpty())
        assertTrue(slotEvictIdsProtected(ids, "a23",
            ids.toSet(), 0).isEmpty())
        assertTrue(protectedMarkerFresh("busy", 1_000,
            1_000 + PROTECTED_BUSY_MAX_AGE_MS))
        assertFalse(protectedMarkerFresh("busy", 1_000,
            1_001 + PROTECTED_BUSY_MAX_AGE_MS))
        assertFalse(protectedMarkerFresh("busy", 0, 1_000))
        assertTrue(protectedMarkerFresh("draft", 1_000,
            1_000 + PROTECTED_DRAFT_MAX_AGE_MS))
        assertFalse(protectedMarkerFresh("draft", 1_000,
            1_001 + PROTECTED_DRAFT_MAX_AGE_MS))
        assertFalse(protectedMarkerFresh("pin", 1_000, 1_000))
        // Hysteresis ambang tepat: trim 60 dtk, cooldown 60 dtk.
        assertFalse(trimEvictAllowed(60, 10_000, 69_999))
        assertTrue(trimEvictAllowed(60, 10_000, 70_000))
        assertFalse(notifyCooldownOk(1_000, 60_999))
        assertTrue(notifyCooldownOk(1_000, 61_000))
        // Rute utama<->cadangan bolak-balik: hanya rute sama
        // persis yang memakai cache/label rute itu.
        assertTrue(exitCacheRouteOk("utama", "utama"))
        assertFalse(exitCacheRouteOk("utama", "cadangan"))
        assertFalse(exitCacheRouteOk("cadangan", "utama"))
        assertFalse(exitCacheRouteOk("", ""))
        assertFalse(exitCacheRouteOk("cadangan", ""))
        // Cooldown reboot: elapsed reset, wall yang menentukan;
        // ambang tepat 60 dtk, jam mundur tetap tertahan.
        assertFalse(notifyCooldownOkPersisted(100_000, 900_000,
            159_999, 1_000))
        assertTrue(notifyCooldownOkPersisted(100_000, 900_000,
            160_000, 1_000))
        assertFalse(notifyCooldownOkPersisted(100_000, 900_000,
            99_999, 1_000))
        // Siklus sibuk format baru length-prefix + lama terbaca.
        assertEquals(listOf(7L, 8L, 9L),
            busyCycleParse(busyCycleText(7, 8, 9)))
        assertEquals(listOf(7L, 8L, 9L), busyCycleParse("7|8|9"))
        assertEquals(null, busyCycleParse(""))
        assertEquals(null, busyCycleParse("0|8|9"))
        // doneNotifyId tabrakan nyata (muse44 vs muse16900):
        // pasangan (tag,id) tetap unik per akun.
        assertEquals(doneNotifyId("muse44"),
            doneNotifyId("muse16900"))
        assertFalse(doneNotifyTag("muse44") ==
            doneNotifyTag("muse16900"))
        assertFalse(downloadNotifyTag("a|1", 2) ==
            downloadNotifyTag("a", 12))
        // exitCacheValid elapsed hilang/<=0 = hangus walau wall
        // segar + hash sama (format lama verifikasi ulang).
        assertFalse(exitCacheValid(1_000, 2_000, "abc", "abc"))
        assertFalse(exitCacheValid(1_000, 2_000, "abc", "abc",
            0, 2_000))
        assertFalse(exitCacheValid(1_000, 2_000, "abc", "abc",
            1_000, 0))
        assertFalse(exitCacheValid(1_000, 2_000, "abc", "abc",
            -5, 2_000))
        assertTrue(exitCacheValid(1_000, 2_000, "abc", "abc",
            1_000, 1_000 + EXIT_CACHE_TTL_MS))
        // Jitter deterministik + rentang 0..10,1% TTL, beda
        // jenis beda titik; refresh terlihat selalu <= latar.
        for (kind in listOf("exit", "avatar", "quota")) {
            val ttl = cacheTtlMs(kind)
            for (i in 0 until 24) {
                val j = ttlJitterMs(kind, "akun$i")
                assertEquals(j, ttlJitterMs(kind, "akun$i"))
                assertTrue(j in 0..(ttl / 10 + ttl / 1000))
                val vis = refreshDelayMs(kind, "akun$i", true)
                val hid = refreshDelayMs(kind, "akun$i", false)
                assertTrue(vis in 0..(ttl / 100 + ttl / 10_000))
                assertTrue(hid in (ttl / 10)..(ttl / 5 + ttl / 1000))
                assertTrue(vis < hid)
            }
        }
        assertTrue((0 until 24).map {
            ttlJitterMs("exit", "akun$it") }.distinct().size > 12)
        // Reconcile nol tulis: isi sama = tidak perlu tulis.
        assertFalse(assignmentPersistNeeded("{\"0\":\"a\"}",
            "{\"0\":\"a\"}"))
        assertTrue(assignmentPersistNeeded(null, "{}"))
        assertTrue(assignmentPersistNeeded("{}", "{\"0\":\"a\"}"))
        // Cap RAM avatar: byte + entri terpisah dari disk,
        // overflow ukuran bitmap tidak membungkus negatif.
        assertEquals(Int.MAX_VALUE, bitmapBytes(100_000, 100_000))
        assertFalse(avatarCacheFits(Int.MAX_VALUE, 4))
        assertTrue(avatarCacheEntryAllowed(
            AVATAR_DECODE_MAX_ENTRIES - 1))
        assertFalse(avatarCacheEntryAllowed(
            AVATAR_DECODE_MAX_ENTRIES))
        assertFalse(avatarCacheEntryAllowed(-1))
    }

    @org.junit.Test fun exitInternalSatuJalur() {
        // Log error spesifik, bukan IOException generik.
        assertTrue(proxyErrorLabel("IOException", "HTTP 407").contains("407"))
        assertTrue(proxyErrorLabel("IllegalArgumentException",
            "ws upgrade ditolak: 404").contains("404"))
        assertTrue(proxyErrorLabel("ConnectException",
            "Connection refused").contains("refused"))
        assertTrue(proxyErrorLabel("SocketTimeoutException").contains("timeout"))
        // Chunked decoder klien internal.
        val raw = "5\r\nhello\r\n6\r\n world\r\n0\r\n\r\n"
        assertEquals("hello world", ChunkedInputStream(
            raw.byteInputStream()).readBytes().decodeToString())
        assertEquals("", ChunkedInputStream(
            "0\r\n\r\n".byteInputStream()).readBytes().decodeToString())
    }

    @org.junit.Test fun proxyLocalAuth() {
        fun basic(u: String, pw: String) = "Basic " +
            java.util.Base64.getEncoder()
                .encodeToString("$u:$pw".toByteArray())
        // Kredensial benar lolos, salah/kosong/rusak ditolak.
        assertTrue(proxyCredentialsMatch(
            basic("musecontrol", "rahasia-acak"), "musecontrol", "rahasia-acak"))
        assertFalse(proxyCredentialsMatch(
            basic("musecontrol", "salah"), "musecontrol", "rahasia-acak"))
        assertFalse(proxyCredentialsMatch(
            basic("lain", "rahasia-acak"), "musecontrol", "rahasia-acak"))
        assertFalse(proxyCredentialsMatch(null, "musecontrol", "rahasia-acak"))
        assertFalse(proxyCredentialsMatch("", "musecontrol", "rahasia-acak"))
        assertFalse(proxyCredentialsMatch(
            "Basic !!!bukan-base64!!!", "musecontrol", "rahasia-acak"))
        assertFalse(proxyCredentialsMatch(
            "Bearer abc", "musecontrol", "rahasia-acak"))
        // Parsing header dari head CONNECT + HTTP biasa.
        val head = "CONNECT muse.ai:443 HTTP/1.1\r\nHost: muse.ai:443\r\n" +
            "Proxy-Authorization: " + basic("musecontrol", "x") + "\r\n\r\n"
        assertEquals(basic("musecontrol", "x"), proxyAuthorizationValue(head))
        assertEquals(null, proxyAuthorizationValue(
            "GET http://contoh.id/ HTTP/1.1\r\nHost: contoh.id\r\n\r\n"))
        assertEquals(null, proxyAuthorizationValue(
            "CONNECT a:443 HTTP/1.1\r\nProxy-Authorization: \r\n\r\n"))
        // Jawaban WebView hanya host loopback + realm port persis.
        assertTrue(proxyAuthAnswerAllowed(
            "127.0.0.1", proxyAuthRealm(54321), 54321))
        assertFalse(proxyAuthAnswerAllowed(
            "127.0.0.1", proxyAuthRealm(54322), 54321))
        assertFalse(proxyAuthAnswerAllowed(
            "muse.ai", proxyAuthRealm(54321), 54321))
        assertFalse(proxyAuthAnswerAllowed(null, null, 54321))
        assertFalse(proxyAuthAnswerAllowed("127.0.0.1", null, 54321))
    }

    @org.junit.Test fun sharedExitMode() {
        val own = Account("a1", "muse 1", "wss", "jp.contoh", 443,
            pass = "tok-own", backup = "wss://cad.contoh/ws?k=x",
            strict = false, path = "/ws")
        val shared = Account("__shared__", "Bersama", "socks5",
            "sg.contoh", 1080, user = "u", pass = "p",
            backup = "http://cad2.contoh:8080", strict = true)
        // Mati: exit sendiri utuh.
        assertEquals(own, effectiveAccount(own, false, shared))
        assertEquals("exit sendiri", exitModeLabel(false))
        // Nyala: override utama+cadangan, identitas akun tetap.
        val eff = effectiveAccount(own, true, shared)
        assertEquals("a1", eff.id); assertEquals("muse 1", eff.label)
        assertEquals("socks5", eff.type); assertEquals("sg.contoh", eff.host)
        assertEquals(1080, eff.port)
        assertEquals("http://cad2.contoh:8080", eff.backup)
        assertTrue(eff.strict)
        assertEquals("exit bersama", exitModeLabel(true))
        // Nyala tapi belum diatur: ditahan, bukan internet biasa.
        val held = effectiveAccount(own, true, null)
        assertTrue(held.type != "none"); assertTrue(held.strict)
        assertEquals("", held.host)
        // Fingerprint exit berubah saat mode/exit bersama berubah.
        assertTrue(exitConfigKey(own) != exitConfigKey(eff))
        val shared2 = shared.copy(host = "id.contoh")
        assertTrue(exitConfigKey(eff) !=
            exitConfigKey(effectiveAccount(own, true, shared2)))
        assertEquals(exitConfigKey(eff),
            exitConfigKey(effectiveAccount(own, true, shared)))
    }

    @org.junit.Test fun autoApproveRules() {
        // Semantik OR: global semua, per-akun itu saja.
        assertTrue(autoApproveEffective(true, false))
        assertTrue(autoApproveEffective(false, true))
        assertTrue(autoApproveEffective(true, true))
        assertFalse(autoApproveEffective(false, false))
        // Varian tombol nyata boleh, always/forever tidak.
        for (t in listOf("Approve", "Allow", "Setujui", "Izinkan",
                "Approve once", "Allow once", "Setujui sekali",
                "Izinkan sekali", "Approve & run", "allow and run"))
            assertTrue(t, approveButtonAllowed(t))
        for (t in listOf("Always allow", "Allow always",
                "Approve forever", "Deny", "Cancel", "Approve all"))
            assertFalse(t, approveButtonAllowed(t))
        // Deny sempit: run/shell/mcp/email boleh, keras ditolak.
        assertEquals(null, approveDenyWord(
            "Run shell command via MCP to read email"))
        assertEquals("pay", approveDenyWord("Pay invoice now"))
        assertEquals("hapus", approveDenyWord("Hapus file ini"))
        assertEquals("send", approveDenyWord("Send email to team"))
        assertEquals("token", approveDenyWord("Share the token"))
        // approveJs memuat varian + deny sempit, tanpa shell/mcp.
        val js = approveJs()
        assertTrue(js.contains("once")); assertTrue(js.contains("sekali"))
        assertFalse(js.contains("shell")); assertFalse(js.contains("mcp"))
        // Alasan skip terparse dari hasil evaluateJavascript.
        assertEquals("deny:pay", approveSkipReason("\"skip:deny:pay\""))
        assertEquals(null, approveSkipReason("\"clicked\""))
        assertEquals(null, approveSkipReason(null))
    }

    @Test fun desainDeepSeekBatch() {
        assertEquals("3 siap · 21 belum siap", readyHeaderLabel(3, 24))
        assertEquals("1 siap · 0 belum siap", readyHeaderLabel(9, 1))
        assertEquals(null, readySliderWarning(9))
        assertTrue(readySliderWarning(10)!!.contains("boros"))
        assertTrue(readySliderWarning(16)!!.contains("sangat boros"))
        assertEquals(70, densityCardMinDp(false)); assertEquals(54, densityCardMinDp(true))
        assertEquals(40, densityAvatarDp(false)); assertEquals(32, densityAvatarDp(true))
        assertEquals("Proxy gagal — keluar ditahan", PROXY_FAILED_LABEL)
        assertTrue(accountMatchesQuery("muse 1", "Utama", "utama"))
        assertTrue(accountMatchesQuery("muse 1", "Utama", "MUSE"))
        assertFalse(accountMatchesQuery("muse 1", "Utama", "farm"))
    }
    @Test fun batch14SatuKesatuan() {
        assertEquals(2, readyCountIntersect(setOf("a","x","b"), listOf("a","b","c")))
        assertEquals(6, sliderEffectiveMax(6)); assertEquals(24, sliderEffectiveMax(30))
        assertEquals(1, sliderEffectiveMax(0))
        assertEquals(6, clampStoredCache(24, 6)); assertEquals(1, clampStoredCache(0, 6))
        assertTrue(cardHeightDp(true) <= 60); assertTrue(sixComfortableFitDp())
        val sec = accountSections(
            listOf("a" to true, "b" to false, "c" to false, "d" to true),
            listOf("Utama", "Utama", "Farm", "Farm"))
        assertEquals(listOf("Disematkan", "Utama", "Farm"), sec.map { it.first })
        assertEquals(listOf("a", "d"), sec[0].second)
        assertEquals(listOf("b"), sec[1].second)
    }

    @org.junit.Test fun draftComposerChatSajaCapKecilBersih() {
        assertTrue(draftChatUrl("https://muse.ai/"))
        assertTrue(draftChatUrl("https://muse.ai/chat/abc"))
        assertFalse(draftChatUrl("https://muse.ai/login"))
        assertFalse(draftChatUrl("https://muse.ai/auth/callback"))
        assertFalse(draftChatUrl("https://www.facebook.com/login"))
        assertFalse(draftChatUrl("https://muse.ai/chat/abc?error=1"))
        assertFalse(draftChatUrl("https://muse.ai/settings"))
        assertFalse(draftChatUrl(null))
        assertEquals(2000, DRAFT_CAP)
        assertEquals(2000, draftCapped("x".repeat(5000)).length)
        // Tercemar: format lama, dump lewat cap, ikatan auth.
        assertTrue(draftContaminated("dump halaman lama"))
        assertTrue(draftContaminated(
            "v3\tacc\t1\thttps://muse.ai/chat/a\n" + "x".repeat(2001)))
        assertTrue(draftContaminated(
            "v3\tacc\t1\thttps://muse.ai/login\nhalo"))
        assertFalse(draftContaminated(
            "v4\tacc\t1\thttps://muse.ai/chat/a\nhalo"))
        assertFalse(draftContaminated(
            "v3\tacc\t1\thttps://muse.ai/chat/a\nhalo"))
        // State auth/loading tidak dipulihkan.
        assertTrue(webStateRestoreAllowed("https://muse.ai/chat/a", false))
        assertFalse(webStateRestoreAllowed("https://muse.ai/chat/a", true))
        assertFalse(webStateRestoreAllowed("https://muse.ai/login", false))
        assertFalse(webStateRestoreAllowed(null, false))
    }

    @Test fun auditPatchKuotaStatusProxyBackup() {
        // Kuota invalid ditolak, bukan di-coerce 0/100.
        assertEquals(0, validPercentUsed(0))
        assertEquals(100, validPercentUsed(100))
        assertEquals(42, validPercentUsed(42))
        assertNull(validPercentUsed(-1))
        assertNull(validPercentUsed(101))
        assertNull(validPercentUsed(1000))
        // Status: host asing/error = Belum dicek, bukan Mati.
        assertEquals("Belum dicek",
            statusHostVerdict("example.com", "https://example.com/"))
        assertEquals("Belum dicek",
            statusHostVerdict("muse.ai", "https://muse.ai/",
                mainFrameError = true))
        assertEquals("Belum dicek",
            statusHostVerdict(null, "about:blank"))
        // Checkpoint/captcha hanya host terkait login.
        assertEquals("Captcha", statusHostVerdict(
            "www.facebook.com", "https://www.facebook.com/checkpoint/"))
        assertEquals("Captcha", statusHostVerdict(
            "muse.ai", "https://muse.ai/captcha"))
        assertEquals("Belum dicek", statusHostVerdict(
            "evil.example.com", "https://evil.example.com/checkpoint"))
        // Host Muse tanpa checkpoint = baca DOM (null).
        assertNull(statusHostVerdict("muse.ai", "https://muse.ai/"))
        assertNull(statusHostVerdict("app.muse.ai",
            "https://app.muse.ai/chat"))
        // Host terkait bukan Muse tanpa checkpoint: belum dicek.
        assertEquals("Belum dicek", statusHostVerdict(
            "www.meta.com", "https://www.meta.com/"))
        // proxySummary: host/path tidak mentah.
        val sum = proxySummary(ProxySpec("socks5", "jp.secret.example",
            1080, "user", "pass"))
        assertFalse(sum.contains("secret"))
        assertTrue(sum.contains("***:1080"))
        // Backup strict tetap dipakai (fail-closed, bukan direct).
        val strict = Account("id", "x", "wss", "jp.example", 443,
            "", "tok", backup = "wss://us.example/ws?k=tok2",
            strict = true)
        assertEquals(2, forwarderProxies(strict).size)
        assertEquals("us.example", forwarderProxies(strict)[1].host)
        val strictNoBackup = strict.copy(backup = "")
        assertEquals(1, forwarderProxies(strictNoBackup).size)
        val nonStrict = strict.copy(strict = false)
        assertEquals(2, forwarderProxies(nonStrict).size)
    }
}
