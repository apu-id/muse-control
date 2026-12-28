package id.apu.musecontrol

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Export file: "MC1" + salt(16) + iv(12) + AES-GCM ciphertext. */
object Vault {
    private fun cipher(mode: Int, pass: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pass, salt, 210_000, 256)).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        }
    }

    fun seal(data: ByteArray, pass: CharArray): ByteArray {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        return "MC1".toByteArray() + salt + iv + cipher(Cipher.ENCRYPT_MODE, pass, salt, iv).doFinal(data)
    }

    fun open(file: ByteArray, pass: CharArray): ByteArray {
        require(file.size > 31 && String(file, 0, 3) == "MC1")
        return cipher(Cipher.DECRYPT_MODE, pass, file.copyOfRange(3, 19), file.copyOfRange(19, 31))
            .doFinal(file, 31, file.size - 31)
    }
}

data class ProxySpec(val type: String, val host: String = "", val port: Int = 0,
                     val user: String = "", val pass: String = "", val path: String = "/ws")

/** socks5/http as before. wss://host[/path][?k=token] or wss://token@host[/path]; ws:// for local tests. */
fun parseProxy(raw: String): ProxySpec? {
    // Paste utuh dari terminal/clipboard sering kotor: prompt, kutip, wrap baris,
    // tanda baca nempel di akhir, zero-width. Ambil URL pertama, buang whitespace.
    val cleaned = raw.filterNot { it.isWhitespace() || it == '\u200b' || it == '\ufeff' }
    if (cleaned.isEmpty()) return ProxySpec("none")
    val found = Regex("(?i)(wss?|socks5|http)://[^\\s\"'<>]+").find(cleaned)?.value ?: return null
    var text = found.trimEnd('.', ',', ';', ':', ')', ']', '}', '>', '$', '"', '\'')
    // Skema/host tidak case-sensitive; token tetap apa adanya.
    text = text.replace(Regex("(?i)^(wss?|socks5|http)://")) { it.value.lowercase() }
    Regex("^(wss?)://(?:([^:@/?]+)@)?([^:/@?]+)(?::(\\d{1,5}))?(/[^?\\s]*)?(?:\\?k=([^&\\s]+))?(?:&.*)?$").find(text)?.let { m ->
        val (type, tokenAt, host, portS, path, tokenQ) = m.destructured
        val port = portS.toIntOrNull() ?: if (type == "wss") 443 else 80
        if (port !in 1..65535) return null
        val token = percentDecode(tokenQ.ifEmpty { tokenAt })
        return ProxySpec(type, host.lowercase(), port, "", token, path.ifEmpty { "/ws" })
    }
    val m = Regex("^(socks5|http)://(?:([^:@]+):([^@]*)@)?([^:/@]+):(\\d{1,5})$").find(text) ?: return null
    val (type, user, pass, host, port) = m.destructured
    if (port.toInt() !in 1..65535) return null
    return ProxySpec(type, host.lowercase(), port.toInt(), percentDecode(user), percentDecode(pass))
}

private fun percentDecode(s: String): String {
    if ('%' !in s) return s
    val out = java.io.ByteArrayOutputStream(); var i = 0
    while (i < s.length) {
        val hex = if (s[i] == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null) { out.write(hex); i += 3 }
        else { out.write(s[i].toString().toByteArray()); i++ }
    }
    return String(out.toByteArray())
}

/** Ringkasan aman buat UI/log: host/path + panjang token saja, token tidak pernah tampil. */
fun proxySummary(p: ProxySpec): String = when (p.type) {
    "none" -> "tanpa proxy"
    "ws", "wss" -> "${p.type} ${p.host}:${p.port}${p.path} tokenLen=${p.pass.length}"
    else -> "${p.type} ${p.host}:${p.port}" + if (p.user.isEmpty()) "" else " loginLen=${p.pass.length}"
}
fun proxySummary(a: Account): String =
    proxySummary(ProxySpec(a.type, a.host, a.port, a.user, a.pass, a.path))

/** URL kanonis buat simpan backup. Mengandung token: jangan pernah di-log. */
fun proxyUrl(p: ProxySpec): String = when (p.type) {
    "none" -> ""
    "ws", "wss" -> "${p.type}://${p.host}:${p.port}${p.path}" +
        if (p.pass.isEmpty()) "" else "?k=" + percentEncode(p.pass)
    else -> "${p.type}://" + (if (p.user.isEmpty()) "" else "${percentEncode(p.user)}:${percentEncode(p.pass)}@") +
        "${p.host}:${p.port}"
}

fun percentEncode(s: String): String = s.toByteArray().joinToString("") { b ->
    val c = b.toInt() and 0xff
    if (c.toChar().isLetterOrDigit() || c.toChar() in "-._~") c.toChar().toString() else "%%%02X".format(c)
}

/** Cards mentioning these are never auto-approved. A safety net, not a security boundary. */
const val DENY = "send|kirim|post|publish|delete|remove|hapus|pay|bayar|buy|beli|purchase|order|transfer|" +
    "shell|command|terminal|execute|run|jalankan|mcp|email|password|token"

/** Clicks one approve button if its card is readable and has no denied word. */
fun approveJs(): String = """
(()=>{const deny=/$DENY/i;
for(const b of document.querySelectorAll('button,[role=button]')){
if(b.disabled||b.dataset.mc||!/^(approve|allow|setujui|izinkan)$/i.test((b.innerText||'').trim()))continue;
let c=b;for(let i=0;i<6&&c.parentElement&&c.innerText.length<60;i++)c=c.parentElement;
const t=c.innerText;if(t.length<60||t.length>1500||deny.test(t))continue;
b.dataset.mc='1';b.click();return true}return false})()
"""

/** Netscape cookie file to (url, Set-Cookie header) pairs, plus the number of skipped rows. */
fun parseCookies(text: String, now: Long): Pair<List<Pair<String, String>>, Int> {
    var skipped = 0
    val out = mutableListOf<Pair<String, String>>()
    for (raw in text.lines()) {
        val httpOnly = raw.startsWith("#HttpOnly_")
        val line = raw.removePrefix("#HttpOnly_")
        if (line.isBlank() || line.startsWith("#")) continue
        val f = line.split("\t")
        val expiry = f.getOrNull(4)?.toLongOrNull()
        val host = f[0].removePrefix(".").lowercase()
        val allowed = listOf("muse.ai", "meta.com", "facebook.com").any { host == it || host.endsWith(".$it") }
        if (f.size != 7 || expiry == null || !allowed || (expiry != 0L && expiry <= now) ||
            f[5].isEmpty() || f[5].contains(';') || f[6].contains(';')) { skipped++; continue }
        var h = "${f[5]}=${f[6]}; Path=${f[2]}"
        if (f[1].equals("TRUE", true)) h += "; Domain=.$host"
        if (f[3].equals("TRUE", true)) h += "; Secure"
        if (httpOnly) h += "; HttpOnly"
        if (expiry != 0L) h += "; Max-Age=${expiry - now}"
        out += "https://$host/" to h
    }
    return out to skipped
}

/** Blank keeps the proxy, "-" removes it, anything else must be a full proxy URL. Null means invalid. */
fun editProxy(a: Account, input: String): Account? {
    val text = input.trim()
    if (text.isEmpty()) return a
    val p = (if (text == "-") ProxySpec("none") else parseProxy(text)) ?: return null
    return a.copy(type = p.type, host = p.host, port = p.port, user = p.user, pass = p.pass, path = p.path,
        backup = if (p.type == "none") "" else a.backup)
}

/** Same input rules as editProxy. A backup needs a primary proxy. */
fun editBackup(a: Account, input: String): Account? {
    val text = input.trim()
    if (text.isEmpty()) return a
    if (text == "-") return a.copy(backup = "")
    val p = parseProxy(text) ?: return null
    return if (a.type == "none" || p.type == "none") null else a.copy(backup = proxyUrl(p))
}

/** Returns "Mati", "Hidup" or "Belum dicek". Alive needs positive evidence. */
val STATUS_JS = """
(()=>{const seen=s=>[...document.querySelectorAll(s)].filter(e=>e.getClientRects().length);
const login=/^(log ?in|sign ?in|sign ?up|masuk|daftar|(continue|lanjutkan) (with|dengan) (meta|facebook|instagram|email|google))$/i;
if(/\/(login|signin|signup|auth)/i.test(location.pathname))return 'Mati';
if(seen('input[type=password],input[autocomplete=one-time-code],input[inputmode=numeric]').length)return 'Mati';
if(seen('button,a,[role=button]').some(e=>login.test((e.innerText||e.getAttribute('aria-label')||'').trim())))return 'Mati';
if(seen('textarea,[contenteditable=true],[role=textbox]').length)return 'Hidup';
if(seen('input[type=email],input[type=tel]').length)return 'Mati';
return 'Belum dicek'})()
"""

/** Label status tampil: teks saja, tanpa dot. Nilai internal tetap
 *  Hidup/Mati/Captcha (event/filter lama tidak berubah). */
fun statusLabel(status: String?): String = when (status) {
    "Hidup" -> "Online"
    "Mati" -> "Offline"
    "Captcha" -> "Captcha"
    else -> "Belum dicek"
}


/** Retry avatar: berhenti kalau kode gagal sama konsisten, backoff naik.
 *  Murni buat test. Kode host-salah/kandidat-0 tidak akan sembuh
 *  dengan retry membabi buta 5x dalam semenit. */
fun avatarRetryDelayMs(consecutiveSameFail: Int): Long = when {
    consecutiveSameFail <= 0 -> 8_000L
    consecutiveSameFail == 1 -> 20_000L
    consecutiveSameFail == 2 -> 45_000L
    else -> -1L // berhenti ronde ini
}
/** Baris exit+kuota kartu ringkas, persen wajib muat. Exit stale akun
 *  Offline dilabeli Terakhir, bukan tampil kayak aktif. Murni buat test. */
fun cardExitQuotaLine(exit: String?, status: String?, quotaShort: String,
                      noProxy: Boolean = false): String {
    val exitShort = when {
        noProxy -> "Tanpa proxy"
        exit.isNullOrBlank() || exit == "belum dicek" -> "Exit —"
        else -> exit.replace(" / ", " ").trim()
    }
    val prefix = if (status == "Mati" && !noProxy &&
        !exit.isNullOrBlank() && exit != "belum dicek") "Terakhir " else ""
    return "$prefix$exitShort · $quotaShort"
}
/** Hasil cek video versi kartu: pendek, detail penuh di semantics. */
fun unlockCardLabel(code: String): String? = when (code) {
    "bisa" -> "Video bisa"
    "locked-403" -> "Video locked"
    "jalan" -> "Cek video…"
    else -> null
}
/** State resmi avatar Muse (7, persis): idle, connecting, waking,
 *  working, waiting_for_subagents, making_something, milestone_level_up.
 *  Klasifikasi dari src/alt/class/title kandidat DOM. Semua 7 state
 *  ikut sinkron tampil, termasuk waking. Murni buat test, JS mirror. */
val AVATAR_STATES = listOf("idle", "connecting", "waking", "working",
    "waiting_for_subagents", "making_something", "milestone_level_up")
fun avatarStateOf(text: String): String? {
    val s = text.lowercase()
    return when {
        Regex("waking|wake[-_ ]?up").containsMatchIn(s) -> "waking"
        Regex("milestone[-_ ]?level[-_ ]?up|milestone").containsMatchIn(s) ->
            "milestone_level_up"
        Regex("waiting[-_ ]?for[-_ ]?subagents|waiting[-_ ]?subagents")
            .containsMatchIn(s) -> "waiting_for_subagents"
        Regex("making[-_ ]?something").containsMatchIn(s) -> "making_something"
        Regex("working").containsMatchIn(s) -> "working"
        Regex("connecting").containsMatchIn(s) -> "connecting"
        Regex("idle|resting|standby").containsMatchIn(s) -> "idle"
        else -> null
    }
}
/** Label kartu ringkas: idle tanpa label, 6 state lain berlabel. */
fun avatarStateLabel(state: String?): String? = when (state) {
    "working" -> "working"
    "making_something" -> "making"
    "waiting_for_subagents" -> "waiting"
    "connecting" -> "connecting"
    "waking" -> "waking"
    "milestone_level_up" -> "milestone"
    else -> null
}
/** waking/connecting/milestone sesaat: tampil sebentar lalu balik state stabil
 *  sebelumnya kalau tidak ada deteksi baru. */
fun avatarStateTransient(state: String?): Boolean =
    state == "waking" || state == "connecting" ||
        state == "milestone_level_up"
/** Keputusan sinkron state: lewati (invalid), sama (tidak ada
 *  perubahan, jangan capture/log), ganti-cache (state berubah tapi file
 *  state itu sudah ada + hash sama, cukup ganti penunjuk), simpan
 *  (capture kandidat state itu). Murni buat test. */
fun avatarStateDecision(lastState: String?, detected: String?,
                        hasStateCache: Boolean, hashSame: Boolean,
                        forceRefresh: Boolean): String = when {
    detected == null || detected !in AVATAR_STATES -> "lewati"
    forceRefresh -> "simpan"
    detected == lastState && hasStateCache && hashSame -> "sama"
    detected != lastState && hasStateCache && hashSame -> "ganti-cache"
    else -> "simpan"
}
/** Probe state berkala terbatas selama slot terbuka: tiap 15 dtk,
 *  maks 40x (~10 menit), sesudah itu berhenti sampai slot dibuka ulang. */
fun avatarProbeAllowed(probes: Int, lastProbeAt: Long, now: Long): Boolean =
    probes < 40 && now - lastProbeAt >= 15_000L
fun avatarFailKey(code: String): String = when {
    code.startsWith("host-salah") -> "host-salah"
    code.startsWith("kandidat-0") || code.contains("tidak-ada-kandidat") -> "kandidat-0"
    else -> code.take(40)
}
/** Quota nav: maks percobaan + jeda naik, jangan spam settings-tidak-ketemu. */
fun usageNavDelayMs(tryIndex: Int): Long = when {
    tryIndex < 2 -> 2_000L
    tryIndex < 4 -> 4_000L
    tryIndex < 6 -> 8_000L
    else -> -1L
}
/** Proxy DNS/SSL/abort: retry terbatas, error lain langsung final. */
fun proxyRetryable(errorClass: String): Boolean =
    errorClass in setOf("UnknownHostException", "SSLHandshakeException",
        "ConnectException", "SocketTimeoutException", "SocketException")
fun proxyErrorLabel(errorClass: String): String = when (errorClass) {
    "UnknownHostException" -> "DNS proxy tidak ketemu (jaringan/DNS)"
    "SSLHandshakeException" -> "TLS proxy gagal handshake"
    "ConnectException", "SocketException" -> "koneksi proxy terputus"
    "SocketTimeoutException" -> "proxy timeout"
    else -> "cek exit gagal ($errorClass)"
}
/** Filter log detail: level+kategori+akun+cari. Murni buat test. */
fun logMatches(line: LogLine, level: String, category: String,
               account: String, query: String, detail: Boolean,
               salt: String = ""): Boolean {
    if (!detail && line.level == "DEBUG") return false
    if (level != "Semua" && line.level != level) return false
    if (category != "Semua" && line.tag != category) return false
    // Log baru simpan hash identitas, log lama id mentah: dua-duanya
    // cocok buat filter, yang tampil/ekspor tetap hash.
    if (account.isNotEmpty() && line.account != account &&
        line.account != identityKeyForLog(account) &&
        line.account != identityKeyForLog(account, salt)) return false
    if (query.isNotBlank() && !line.message.contains(query, true) &&
        !line.tag.contains(query, true)) return false
    return true
}
val LOG_CATEGORIES = listOf("Semua", "slot", "proxy", "avatar", "quota",
    "unlock", "halaman", "sesi")

/** Cache WebView hidup: slider langkah 1, default 3, max dinamis =
 *  jumlah akun terdaftar (minimal 6, ikut nambah kalau akun ditambah).
 *  Proses slot tersedia SLOT_PROCESS_MAX; nilai di atas itu efektif
 *  dijepit ke jumlah proses. Isolasi cookie/data directory per akun
 *  tetap. Order LRU->MRU; akun sekarang + cek-video jalan dilindungi. */
const val SLOT_CACHE_MIN = 1
const val SLOT_CACHE_MIN_MAX = 6
const val SLOT_PROCESS_MAX = 24
const val SLOT_CACHE_DEFAULT = 3
fun slotCacheSliderMax(accountCount: Int): Int =
    maxOf(SLOT_CACHE_MIN_MAX, accountCount)
/** Cap RAM perangkat: WebView Muse berat, slider tidak boleh janji
 *  melebihi RAM. totalMemGb<=0 = tidak terbaca, cap konservatif 3. */
fun slotCacheRamCap(totalMemGb: Double): Int = when {
    totalMemGb <= 0.0 -> 3
    totalMemGb <= 2.5 -> 1
    totalMemGb <= 4.5 -> 2
    totalMemGb <= 6.5 -> 3
    totalMemGb <= 8.5 -> 4
    totalMemGb <= 12.5 -> 6
    else -> 8
}
fun slotCacheEffectiveMax(accountCount: Int, totalMemGb: Double): Int =
    minOf(slotCacheSliderMax(accountCount), slotCacheRamCap(totalMemGb),
        SLOT_PROCESS_MAX).coerceAtLeast(SLOT_CACHE_MIN)
fun slotCacheMax(raw: String?, accountCount: Int = SLOT_CACHE_MIN_MAX,
                 totalMemGb: Double = 0.0): Int =
    (raw?.trim()?.toIntOrNull() ?: SLOT_CACHE_DEFAULT)
        .coerceIn(SLOT_CACHE_MIN,
            slotCacheEffectiveMax(accountCount, totalMemGb))
/** Turun slider di bawah jumlah Hidup = konfirmasi dulu, akun aktif
 *  Ditangguhkan (bukan logout, sesi/cookie tetap). */
fun slotCacheNeedsConfirm(oldMax: Int, newMax: Int, aliveCount: Int): Boolean =
    newMax < oldMax && aliveCount > newMax
/** Label "x dari N akun hidup" + keterangan RAM/baterai ikut nilai. */
fun slotCacheLabel(n: Int, accountCount: Int): String {
    val total = slotCacheSliderMax(accountCount)
    val v = n.coerceIn(SLOT_CACHE_MIN, total)
    return "$v Hidup · ${total - v} Ditangguhkan" + when {
        v == 1 -> " · paling ringan"
        v == total -> " · semua"
        else -> ""
    }
}
fun slotCacheDesc(n: Int, accountCount: Int): String {
    val total = slotCacheSliderMax(accountCount)
    val v = n.coerceIn(SLOT_CACHE_MIN, total)
    val base = when {
        v == 1 -> "Paling ringan, pindah akun selalu cold/refresh. RAM per akun belum terukur di perangkat ini."
        v == SLOT_CACHE_DEFAULT -> "Seimbang (default): $v akun terakhir tanpa refresh. RAM per akun belum terukur."
        v == total -> "Semua akun Hidup tanpa refresh, paling boros. Risiko OOM: " +
            "sistem bisa mematikan slot/sesi, buka lagi cold (bukan logout)."
        v <= total / 2 -> "$v akun terakhir tanpa refresh, sisanya Ditangguhkan."
        else -> "$v akun terakhir tanpa refresh, sisanya Ditangguhkan. " +
            "Makin tinggi makin berisiko OOM/sesi dimatikan sistem."
    }
    return if (v > SLOT_PROCESS_MAX) base +
        " Proses slot tersedia $SLOT_PROCESS_MAX, efektif maks $SLOT_PROCESS_MAX hidup."
    else base
}
fun slotEvictIds(order: List<String>, current: String,
                 protected: Set<String> = emptySet(),
                 max: Int = SLOT_CACHE_DEFAULT): List<String> {
    // Cap keras menang: akun sekarang dulu, lalu protected/pin paling
    // baru, lalu MRU lain, total tidak pernah melebihi cap diam-diam.
    // Pin berlebih dari cap: pin paling lama jadi korban eksplisit
    // (terlihat di konfirmasi/label), bukan langgar cap.
    val keep = mutableSetOf<String>()
    if (max > 0) keep += current
    for (id in order.asReversed()) {
        if (keep.size >= max) break
        if (id in protected) keep += id
    }
    for (id in order.asReversed()) {
        if (keep.size >= max) break
        keep += id
    }
    return order.filter { it !in keep }
}
/** Buka slot: cache-hit = WebView hidup di URL Muse, JANGAN reload/
 *  connect/cek proxy ulang. Cold = proses/renderer baru. */
fun slotOpenKind(reuse: Boolean, webAlive: Boolean, url: String?): String =
    if (reuse && webAlive && url != null &&
        (url.startsWith("https://muse.ai/") || url == "https://muse.ai"))
        "cache-hit" else "cold"
/** Reload hanya: manual tombol, sesi kedaluwarsa terbukti, proxy berubah.
 *  Pindah akun/resume/rotasi/keluar-masuk slot bukan alasan. */
fun reloadAllowed(manual: Boolean, sessionExpired: Boolean,
                  proxyChanged: Boolean): Boolean =
    manual || sessionExpired || proxyChanged
/** Probe avatar/quota jangan rebutan load awal: tunda sampai 8 dtk
 *  sesudah halaman selesai; aksi eksplisit user (force) lewat. */
fun probeDelayMs(pageReadyAt: Long, now: Long, force: Boolean): Long =
    if (force || pageReadyAt <= 0L) 0L
    else (pageReadyAt + 8_000L - now).coerceAtLeast(0L)
/** Profil WebView aman+cepat, murni buat test: cache default (HTTP cache
 *  + service worker situs), mixed content tidak pernah, WebRTC mati di
 *  akun proxy, safe browsing hanya akun tanpa proxy (lookup-nya tidak
 *  lewat proxy akun, jangan bocorkan/bypass). */
fun webViewPerfProfile(proxy: Boolean): List<String> = listOf(
    "hardware-acceleration", "cache-load-default", "dom-storage",
    "database", "renderer-important-waived-hidden",
    "offscreen-preraster", "media-gesture-free-muted-avatar",
    "mixed-content-never", "zoom-controls-hidden", "text-zoom-100",
    if (proxy) "webrtc-off" else "safe-browsing")

/** Loop2: cap PSS dinamis. PSS/slot terukur (MB), avail RAM, sisakan
 *  cadangan sistem 512MB. Belum terukur = estimasi konservatif 350MB. */
fun slotCachePssCap(availMb: Long, pssPerSlotMb: Long,
                    measured: Boolean = false): Int {
    // Margin 25% tidak pernah dikikis, terukur atau estimasi:
    // PSS tidak menangkap GPU/native, shared yang sudah dibagi
    // proporsional bukan alasan melepas margin. Cadangan 512MB tetap.
    // Frame avatar (double-buffer) masuk budget per slot, bukan
    // gratis di luar PSS: cadangan tetap walau PSS terukur.
    val base = (if (pssPerSlotMb > 0) pssPerSlotMb else 350L) +
        AVATAR_FRAME_RESERVE_MB
    val per = (base * 5 + 3) / 4
    return ((availMb - 512L).coerceAtLeast(0L) / per).toInt()
        .coerceAtLeast(SLOT_CACHE_MIN)
}
fun slotCacheEffectiveMaxPss(accountCount: Int, totalMemGb: Double,
                             availMb: Long, pssPerSlotMb: Long,
                             measured: Boolean = false): Int =
    minOf(slotCacheEffectiveMax(accountCount, totalMemGb),
        slotCachePssCap(availMb, pssPerSlotMb, measured))
        .coerceAtLeast(SLOT_CACHE_MIN)
/** Label kalibrasi PSS jujur: nyata terkalibrasi vs estimasi. */
fun pssCalibrationLabel(measured: Boolean, totalPssMb: Long): String =
    if (measured && totalPssMb > 0)
        "PSS nyata terkalibrasi, margin GPU/native 25% tetap"
    else "PSS estimasi, belum terkalibrasi di HP ini"
/** Urutan tangguhkan deterministik: LRU dulu, akun dibuka/aktif +
 *  protected tidak pernah, urutan terlihat buat konfirmasi. */
fun slotSuspendOrder(order: List<String>, opened: String?,
                     protected: Set<String>, newMax: Int): List<String> {
    val keep = mutableSetOf<String>()
    if (newMax > 0) opened?.let { keep += it }
    for (id in order.asReversed()) {
        if (keep.size >= newMax) break
        if (id in protected) keep += id
    }
    for (id in order.asReversed()) {
        if (keep.size >= newMax) break
        keep += id
    }
    return order.filter { it !in keep }
}
fun dataAgeLabel(ageMs: Long): String = when {
    ageMs < 60_000L -> "baru saja"
    ageMs < 3_600_000L -> "${ageMs / 60_000L}m lalu"
    ageMs < 86_400_000L -> "${ageMs / 3_600_000L}j lalu"
    else -> "${ageMs / 86_400_000L}h lalu"
}
fun dataStale(ageMs: Long): Boolean = ageMs > 30L * 60_000L
/** Baterai kualitatif, bukan janji jam. */
fun batteryQualitative(alive: Int): String = when {
    alive <= 1 -> "baterai ringan"
    alive <= 3 -> "baterai sedang"
    else -> "baterai lebih boros"
}
fun totalCacheLabel(alive: Int, totalPssMb: Long,
                    measured: Boolean = false): String =
    "Cache sekarang: $alive Hidup" +
        (if (totalPssMb > 0) " · PSS ±$totalPssMb MB"
         else " · PSS belum terukur") +
        " (" + pssCalibrationLabel(measured, totalPssMb) + ")"
/** Routing terikat akun+exit sendiri: fail satu tidak jatuhkan lain. */
fun routingKey(accountId: String, proxyType: String, host: String, port: Int): String =
    "$accountId|$proxyType|$host|$port"
fun routingFailIsolated(failedKey: String, otherKey: String): Boolean =
    failedKey != otherKey
/** Reset kuota ikut zona waktu perangkat. */
fun quotaResetDue(reset: String, today: java.time.LocalDate): Boolean =
    runCatching { !java.time.LocalDate.parse(reset).isAfter(today) }
        .getOrDefault(false)
fun quotaResetLabel(reset: String, zoneId: String): String =
    if (reset.isBlank()) "" else "reset $reset ($zoneId)"
/** Chrome tetap: banner gantikan baris filter sementara. */
fun bannerReplacesFilter(banner: Boolean): Boolean = banner
fun chipCheckSlot(selected: Boolean): String = if (selected) "✓" else " "

/** Loop3 murni buat test. */
fun pssMeasureDue(lastAt: Long, now: Long): Boolean =
    lastAt <= 0L || now - lastAt >= 60_000L
fun evictionHitRateLabel(hits: Int, misses: Int): String {
    val total = hits + misses
    return if (total <= 0) "cache-hit belum ada data"
    else "cache-hit ${hits * 100 / total}% ($hits/$total)"
}
const val DISK_CACHE_CAP_MB = 64L
fun diskCacheTrimBytes(sizeBytes: Long, capMb: Long = DISK_CACHE_CAP_MB): Long =
    (sizeBytes - capMb * 1048576L).coerceAtLeast(0L)
/** Background tidak reconnect/dial baru; resume eksplisit yang membuka.
 *  Akun Ditangguhkan tidak dial sama sekali. */
fun backgroundDialAllowed(foreground: Boolean, explicitResume: Boolean,
                          suspended: Boolean): Boolean =
    !suspended && (foreground || explicitResume)
/** Korban berikutnya terlihat sebelum slider turun; pin favorit,
 *  akun dibuka, dan protected tidak pernah jadi korban. */
fun nextSuspendVictim(order: List<String>, opened: String?,
                      protected: Set<String>, max: Int): String? =
    if (order.size < max) null
    else order.firstOrNull { it != opened && it !in protected }
const val UNDO_WINDOW_MS = 10_000L
fun undoHonestLabel(prev: Int): String =
    "Urungkan cap ke $prev Hidup saja; akun Ditangguhkan tidak hidup " +
        "lagi otomatis, buka lagi buat memuat halamannya."
fun cacheExplainOneLine(): String =
    "Hidup = halaman siap tanpa muat ulang; Ditangguhkan = sesi tetap, " +
        "buka lagi memuat ulang. Nilai 1 = cuma akun aktif yang Hidup."
fun sliderValueLabel(n: Int): String = "$n akun Hidup"
fun cardDataStateLabel(exit: String?, status: String?,
                       quotaKnown: Boolean, error: Boolean): String = when {
    error -> "ada error, data terakhir tetap tampil"
    status == "Mati" -> "data terakhir, bukan aktif"
    exit.isNullOrBlank() || exit == "belum dicek" -> "exit belum dicek"
    !quotaKnown -> "kuota belum terbaca"
    else -> "exit sudah dicek"
}
fun emptyFilterLabel(query: String, group: String, status: String?): String {
    val parts = listOfNotNull(
        if (group != "Semua") "grup $group" else null,
        status?.let { "status ${statusLabel(it)}" },
        query.trim().takeIf { it.isNotEmpty() }?.let { "cari \"$it\"" })
    return "Tidak ada akun yang cocok" +
        if (parts.isEmpty()) "" else " (" + parts.joinToString(", ") + ")"
}
/** Status beda tanpa warna (buta warna/grayscale): simbol + teks. */
fun statusSymbol(status: String?): String = when (status) {
    "Hidup" -> "✓"; "Mati" -> "✕"; "Captcha" -> "!"
    else -> "?"
}
fun autoApproveSwitchLabel(on: Boolean, scope: String): String =
    "Auto-approve $scope " + if (on) "menyala: kartu approval diklik otomatis"
    else "mati: tidak ada klik otomatis"
fun quotaTalkBackLabel(percentLeft: Int?): String =
    percentLeft?.let { "kuota sisa $it persen" } ?: "kuota belum terbaca"
/** Polling status tidak spam TalkBack: umumkan cuma berubah dan
 *  jeda minimal 30 dtk. */
fun announceAllowed(changed: Boolean, lastAt: Long, now: Long): Boolean =
    changed && (lastAt <= 0L || now - lastAt >= 30_000L)
/** Notif/pesan latar wajib berlabel akun asal; Ditangguhkan = mati. */
fun backgroundNoticeLabel(accountLabel: String, suspended: Boolean): String? =
    if (suspended) null else "[$accountLabel]"
fun checkpointHelpText(accountLabel: String): String =
    "$accountLabel | Checkpoint/captcha: selesaikan di halaman ini, " +
        "atau ketuk ‹ Akun buat kembali. Tidak jalan buntu."

/** Loop4 murni buat test. */
/** Sematan vs cap: cap keras jumlah Hidup menang, sematan menang atas
 *  LRU di dalam cap. Semat baru saat sematan sudah >= cap ditolak
 *  terang-terangan (naikkan cap / lepas sematan lain), tidak diam. */
fun pinAllowed(pinnedCount: Int, cap: Int, alreadyPinned: Boolean): Boolean =
    alreadyPinned || pinnedCount < cap.coerceAtLeast(SLOT_CACHE_MIN)
fun pinCapLabel(pinnedCount: Int, cap: Int): String =
    "Sematan $pinnedCount/$cap Hidup" + when {
        pinnedCount > cap -> " · melebihi cap: sematan paling lama " +
            "Ditangguhkan, cap tidak dilanggar diam-diam"
        pinnedCount == cap -> " · penuh: lepas sematan lain atau naikkan cap"
        else -> " · sematan anti Ditangguhkan di dalam cap"
    }
fun cacheStateLabel(alive: Boolean): String =
    if (alive) "Hidup" else "Ditangguhkan"
fun cacheSummaryLabel(alive: Int, total: Int, pinnedCount: Int, cap: Int): String =
    "Cache $alive Hidup · ${(total - alive).coerceAtLeast(0)} Ditangguhkan · " +
        pinCapLabel(pinnedCount, cap)
/** Disk cache hanya folder cache murni. Storage sesi/login tidak
 *  pernah disentuh: Cookies, Local/Session Storage, IndexedDB,
 *  Databases, Service Worker, SharedStorage, blob_storage ditolak
 *  walau namanya mengandung cache. */
fun diskCachePathSafe(path: String): Boolean {
    val segments = path.replace('\\', '/').split('/')
        .map { it.lowercase() }.filter { it.isNotEmpty() }
    val denied = setOf("cookies", "local storage", "session storage",
        "indexeddb", "databases", "service worker", "sharedstorage",
        "blob_storage", "file system", "network", "trust tokens",
        "shared dictionary", "webstorage")
    if (segments.any { it in denied }) return false
    val allowed = setOf("cache", "code cache", "gpucache",
        "shadercache", "grshadercache", "dawncache", "dawngraphitecache",
        "dawnwebgpucache")
    return segments.any { it in allowed }
}
/** Buka banyak akun cold beruntun di-stagger, jangan stampede
 *  proses/proxy/cache sekaligus. Cache-hit tidak ditunda. */
fun staggerDelayMs(sinceLastColdMs: Long, queuedCold: Int): Long =
    if (sinceLastColdMs >= 2_000L) 300L
    else 300L + (queuedCold.coerceIn(0, 8) * 350L)
/** Skeleton/loading lama = error jujur + coba lagi/batal, bukan
 *  loading abadi mengunci akun salah. */
const val SKELETON_TIMEOUT_MS = 30_000L
fun skeletonTimedOut(startedAt: Long, now: Long, finished: Boolean): Boolean =
    !finished && startedAt > 0L && now - startedAt >= SKELETON_TIMEOUT_MS
/** Panas kualitatif dari thermal status Android (0..6), bukan janji. */
fun thermalLabel(status: Int): String = when (status) {
    0 -> "panas normal"; 1 -> "panas ringan"; 2 -> "panas sedang"
    3 -> "panas berat"; 4 -> "panas kritis"; 5 -> "panas darurat"
    6 -> "panas shutdown"; else -> "panas tidak terbaca"
}
/** Getar/suara/toast bukan satu-satunya tanda: hasil selalu teks
 *  menetap yang bisa dibaca ulang di banner/header. */
fun persistentStatusLabel(message: String): String =
    if (message.isBlank()) "" else "Status terakhir: $message"

/** Loop5 murni buat test. */
/** Tap user = prioritas pertama: stagger antrian dibatalkan, buka
 *  sekarang. Stagger hanya buat buka bukan-tap (bulk/antrian). */
fun staggerDelayForTap(userTap: Boolean, sinceLastColdMs: Long,
                       queuedCold: Int): Long =
    if (userTap) 0L else staggerDelayMs(sinceLastColdMs, queuedCold)
/** Prefetch avatar/kuota: tunda sesudah foreground siap, mati di
 *  jaringan metered / hemat baterai sistem. Aksi eksplisit user
 *  (refresh/Usage) tetap jalan. */
fun prefetchAllowed(foreground: Boolean, metered: Boolean,
                    powerSave: Boolean, explicit: Boolean): Boolean =
    explicit || (foreground && !metered && !powerSave)
/** Decode avatar dibatasi: sample size pangkat 2 sampai sisi maks. */
fun avatarSampleSize(width: Int, height: Int, maxSide: Int = 256): Int {
    var sample = 1
    var w = width; var h = height
    while (w / 2 >= maxSide && h / 2 >= maxSide && sample < 64) {
        w /= 2; h /= 2; sample *= 2
    }
    return sample
}
fun avatarDecodeAllowed(width: Int, height: Int): Boolean =
    width in 16..8192 && height in 16..8192
/** Hemat baterai sistem: cap cache otomatis turun, pilihan user di
 *  file tidak ditimpa (balik normal saat hemat baterai mati). */
const val POWER_SAVE_CACHE_CAP = 2
fun powerSaveEffectiveCap(userCap: Int, powerSave: Boolean): Int =
    if (powerSave) minOf(userCap, POWER_SAVE_CACHE_CAP)
        .coerceAtLeast(SLOT_CACHE_MIN) else userCap
fun powerSaveCapLabel(userCap: Int, powerSave: Boolean): String =
    if (!powerSave) "" else "Hemat baterai sistem nyala: cap otomatis " +
        "maks ${powerSaveEffectiveCap(userCap, true)} Hidup " +
        "(pilihanmu $userCap tetap tersimpan, balik saat hemat baterai mati)."
/** Fade kartu 150-200ms; kartu hantu (alpha belum penuh) tidak bisa
 *  dipencet; kurangi gerak = seketika tanpa fade. */
const val CARD_FADE_MS = 180
fun cardFadeMs(reduceMotion: Boolean): Int =
    if (reduceMotion) 0 else CARD_FADE_MS
fun ghostCardClickable(alpha: Float): Boolean = alpha >= 0.99f
/** Scroll balik jangkar akun teratas, bukan piksel. Ganti filter
 *  sengaja = mulai atas, posisi lama tidak dipulihkan. */
fun scrollRestoreAnchor(intentionalFilterChange: Boolean,
                        anchorAccountId: String?,
                        shownIds: List<String>): String? =
    if (intentionalFilterChange) null
    else anchorAccountId?.takeIf { it in shownIds }
/** Fokus hilang karena kartu terfilter: pindah ke kartu pertama,
 *  umumkan jumlah hasil (perubahan diminta user saja). */
fun focusAfterFilter(focusedId: String?, shownIds: List<String>): String? =
    if (focusedId != null && focusedId in shownIds) focusedId
    else shownIds.firstOrNull()
fun filterResultLabel(count: Int): String = "$count akun ditampilkan"
/** Batal pindah sebut tujuan: akun sebelumnya utuh, bukan daftar. */
fun cancelMoveLabel(previousLabel: String?): String =
    if (previousLabel.isNullOrBlank()) "Batal, kembali ke daftar akun"
    else "Batal, kembali ke $previousLabel"
/** Timeout dibedakan penyebabnya; retry dibatasi. */
const val LOADING_RETRY_MAX = 2
fun loadingTimeoutCause(networkUp: Boolean, exitKnown: Boolean,
                        status: String?, proxyAccount: Boolean): String = when {
    !networkUp -> "jaringan-mati"
    status == "Mati" -> "sesi-kedaluwarsa"
    status == "Captcha" -> "checkpoint"
    proxyAccount && !exitKnown -> "exit-gagal"
    status.isNullOrBlank() || status == "Belum dicek" -> "belum-pasti"
    else -> "halaman-lama"
}
fun loadingTimeoutText(accountLabel: String, cause: String,
                       previousLabel: String?): String {
    val sebab = when (cause) {
        "jaringan-mati" -> "Jaringan perangkat mati/putus."
        "sesi-kedaluwarsa" -> "Sesi kedaluwarsa, perlu login ulang."
        "checkpoint" -> "Checkpoint/captcha menunggu diselesaikan."
        "exit-gagal" -> "Exit proxy gagal dicek, halaman tidak dimuat " +
            "lewat IP asli."
        // Belum pasti bukan vonis sesi mati: tawarkan dua jalan.
        "belum-pasti" -> "Penyebabnya belum pasti, bukan vonis sesi " +
            "mati. Coba lagi, atau login ulang kalau halaman login muncul."
        else -> "Halaman terlalu lama dimuat."
    }
    return "$accountLabel | $sebab Coba lagi (maks $LOADING_RETRY_MAX), " +
        "atau ${cancelMoveLabel(previousLabel).lowercase()}. Sesi tidak dihapus."
}
fun loadingRetryAllowed(attempts: Int): Boolean =
    attempts < LOADING_RETRY_MAX
/** Sematan melebihi cap: jalan keluar sekali ketuk. */
fun pinOverflowAction(pinnedCount: Int, cap: Int,
                      effectiveMax: Int): String = when {
    pinnedCount <= cap -> "tidak-perlu"
    cap < effectiveMax -> "naikkan-cap"
    else -> "lepas-terlama"
}
/** Status menetap satu baris, kartu tidak tumbuh lewat 112dp di
 *  font normal/1,3; font lebih besar boleh tumbuh (aksesibilitas). */
fun cardMaxHeightDp(fontScale: Float): Int =
    if (fontScale <= 1.3f) 112 else Int.MAX_VALUE
fun persistentStatusOneLine(message: String): String =
    persistentStatusLabel(message.replace(Regex("\\s+"), " ").trim())
/** TalkBack: umumkan cuma perubahan diminta user; polling diam. */
fun talkBackAnnounce(userRequested: Boolean, changed: Boolean,
                     lastAt: Long, now: Long): Boolean =
    userRequested && announceAllowed(changed, lastAt, now)
/** Identitas slot: kunci akun. Intent akun lain ke slot hidup =
 *  tolak, jangan pernah tampilkan cache/sesi akun sebelumnya. */
fun slotIdentityDecision(currentId: String, requestedId: String,
                         webAlive: Boolean): String = when {
    requestedId.isBlank() -> "tolak-kosong"
    currentId.isBlank() -> "cold"
    currentId == requestedId -> if (webAlive) "cache-hit" else "cold"
    else -> "tolak-beda-akun"
}
fun safeAccountKey(id: String): Boolean =
    id.matches(Regex("[A-Za-z0-9_-]{8,64}"))
/** Login/logout = identitas bisa berganti: cache avatar/kuota/state
 *  akun itu wajib invalidasi, jangan wariskan ke orang berikutnya. */
fun identityChangeInvalidates(event: String): Boolean =
    event in setOf("logout", "login-ulang", "impor-cookie", "hapus-akun")
/** TTL cache basi + label umur. Kuota 24j, avatar 7 hari, exit/status
 *  30 menit (dataStale). Lewat TTL tampil berlabel lama, bukan aktif. */
const val QUOTA_TTL_MS = 24L * 3_600_000L
const val AVATAR_TTL_MS = 7L * 86_400_000L
fun cacheTtlMs(kind: String): Long = when (kind) {
    "quota" -> QUOTA_TTL_MS
    "avatar" -> AVATAR_TTL_MS
    else -> 30L * 60_000L
}
fun cacheExpired(kind: String, checkedAt: Long, now: Long): Boolean =
    checkedAt <= 0L || now - checkedAt > cacheTtlMs(kind)
fun cacheAgeLabel(kind: String, checkedAt: Long, now: Long): String =
    if (checkedAt <= 0L) "umur tidak diketahui"
    else dataAgeLabel((now - checkedAt).coerceAtLeast(0L)) +
        if (cacheExpired(kind, checkedAt, now)) " (lama, lewat TTL)" else ""
/** Migrasi format lama: akun polos/sealed, kuota baris kurang,
 *  avatar tanpa state, webstate rusak = cold jujur bukan crash. */
fun legacyFormatKind(raw: String?): String = when {
    raw.isNullOrBlank() -> "kosong"
    raw.trimStart().startsWith("[") -> "akun-polos-lama"
    raw.trimStart().startsWith("{") -> "json-lama"
    else -> "sealed"
}
fun quotaLegacyCheckedAt(raw: String?): Long =
    raw?.trim()?.toLongOrNull()?.takeIf { it > 0 } ?: 0L

/** Loop6 murni buat test. */
/** Cap hemat baterai hysteresis: turun seketika saat nyala, naik
 *  balik hanya sesudah mati stabil beberapa menit (180 dtk).
 *  Flap on/off cepat tidak
 *  bikin cap (dan slot Hidup) naik-turun beruntun. */
const val POWER_SAVE_HYSTERESIS_MS = 180_000L
fun powerSaveCapHysteresis(userCap: Int, powerSave: Boolean,
                           wasApplied: Boolean, offForMs: Long): Int =
    if (powerSave || (wasApplied && offForMs < POWER_SAVE_HYSTERESIS_MS))
        powerSaveEffectiveCap(userCap, true) else userCap
/** Prefetch/decode antre batal saat identitas/exit berganti. */
fun prefetchCancelEvent(event: String): Boolean =
    event in setOf("logout", "login-ulang", "impor-cookie",
        "hapus-akun", "ganti-exit")
/** Prioritas buka: tap user pertama, antre lama (aging) naik di atas
 *  antre baru biar tidak kelaparan dibatalkan tap terus. */
const val OPEN_AGING_MS = 5_000L
/** Aging bukan abadi: tugas antre lewat TTL dibuang, jangan buka
 *  akun basi berpuluh detik kemudian mengagetkan user. */
const val OPEN_TASK_TTL_MS = 15_000L
fun openTaskExpired(waitedMs: Long): Boolean =
    waitedMs > OPEN_TASK_TTL_MS
fun openPriority(userTap: Boolean, waitedMs: Long): Int = when {
    userTap -> 0
    openTaskExpired(waitedMs) -> 3
    waitedMs >= OPEN_AGING_MS -> 1
    else -> 2
}
fun tapCancelsQueued(waitedMs: Long): Boolean =
    openTaskExpired(waitedMs) || openPriority(false, waitedMs) > 1
/** Budget memori cache decode avatar: bitmap 256px ARGB ~256KB,
 *  budget total 8MB, evict LRU di atas itu. */
const val AVATAR_DECODE_BUDGET_BYTES = 8 * 1024 * 1024
fun bitmapBytes(width: Int, height: Int): Int =
    (width.coerceAtLeast(0) * height.coerceAtLeast(0) * 4)
fun avatarCacheFits(currentBytes: Int, addBytes: Int): Boolean =
    currentBytes + addBytes <= AVATAR_DECODE_BUDGET_BYTES
/** Ganti tema/font/density: activity tangani config sendiri,
 *  WebView tidak reload (manifest configChanges). */
val NO_RELOAD_CONFIG_CHANGES = listOf("uiMode", "fontScale",
    "density", "orientation", "screenSize", "keyboardHidden")
fun configChangeReloadsWebView(change: String): Boolean =
    change !in NO_RELOAD_CONFIG_CHANGES
/** Jangkar scroll terhapus/terfilter: cadangan akun terdekat sesudah
 *  jangkar di urutan lama, kalau tidak ada yang sebelum, kalau daftar
 *  kosong null. Banner tengah: jangkar sama dipakai lagi. */
fun scrollAnchorFallback(anchorId: String?, previousOrder: List<String>,
                         shownIds: List<String>): String? {
    if (anchorId == null) return shownIds.firstOrNull()
    if (anchorId in shownIds) return anchorId
    val idx = previousOrder.indexOf(anchorId)
    if (idx < 0) return shownIds.firstOrNull()
    for (i in idx + 1 until previousOrder.size)
        if (previousOrder[i] in shownIds) return previousOrder[i]
    for (i in idx - 1 downTo 0)
        if (previousOrder[i] in shownIds) return previousOrder[i]
    return shownIds.firstOrNull()
}
fun bannerScrollAnchor(anchorId: String?, previousOrder: List<String>,
                       shownIds: List<String>): String? =
    scrollAnchorFallback(anchorId, previousOrder, shownIds)
/** TalkBack filter beruntun: umumkan hasil terakhir saja sesudah
 *  tenang 600ms, bukan tiap ketukan chip. */
const val FILTER_ANNOUNCE_DEBOUNCE_MS = 600L
fun filterAnnounceDue(lastChangeAt: Long, now: Long): Boolean =
    lastChangeAt > 0L && now - lastChangeAt >= FILTER_ANNOUNCE_DEBOUNCE_MS
/** Lepas sematan terlama: pilihan aman (naikkan cap) utama/dekat,
 *  lepas jauh + urungkan sesudahnya. */
fun pinReleaseUndoLabel(label: String): String =
    "Sematan $label dilepas. Urungkan buat pasang lagi."
/** Label batal tujuan: nama akun utuh, font besar boleh 2 baris,
 *  tidak elipsis. */
fun cancelLabelMaxLines(fontScale: Float): Int =
    if (fontScale > 1.3f) 2 else 2
/** Balapan respons: respons generasi lama tidak menimpa data baru. */
fun responseGenerationAccepted(current: Long, response: Long): Boolean =
    response >= current && current > 0L
/** TTL kedaluwarsa bareng: jitter deterministik per akun 0..10% TTL
 *  + batas refresh serentak, jangan stampede semua akun. */
fun ttlJitterMs(kind: String, accountKey: String): Long {
    val ttl = cacheTtlMs(kind)
    val h = accountKey.fold(0L) { acc, c -> acc * 31 + c.code }
    return (kotlin.math.abs(h) % 101) * ttl / 1000L
}
fun cacheExpiredJittered(kind: String, accountKey: String,
                         checkedAt: Long, now: Long): Boolean =
    checkedAt <= 0L ||
        now - checkedAt > cacheTtlMs(kind) + ttlJitterMs(kind, accountKey)
const val TTL_REFRESH_MAX_CONCURRENT = 2
fun ttlRefreshAllowed(activeRefreshes: Int): Boolean =
    activeRefreshes < TTL_REFRESH_MAX_CONCURRENT
/** Umur TTL monoton: elapsedRealtime menang atas jam dinding yang
 *  bisa loncat/ganti zona; reset kuota tampil zona (quotaResetLabel). */
fun ttlAgeMs(checkedWall: Long, nowWall: Long,
             checkedElapsed: Long, nowElapsed: Long): Long =
    if (checkedElapsed > 0L && nowElapsed >= checkedElapsed)
        nowElapsed - checkedElapsed
    else (nowWall - checkedWall).coerceAtLeast(0L)
/** Kunci identitas tidak bocor log/ekspor log: hash SHA-256 pendek,
 *  bukan id akun mentah. Ekspor akun tetap terenkripsi passphrase. */
fun identityKeyForLog(id: String, salt: String = ""): String {
    if (id.isBlank() || id == "-") return "-"
    // Salt per-install (tidak pernah diekspor): hash tanpa salt bisa
    // ditebak kamus kalau id akun terprediksi. Salt kosong = format
    // lama, cuma buat cocokkan log lama.
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest((if (salt.isBlank()) id else salt + "|" + id)
            .toByteArray(Charsets.UTF_8))
    return "akun-" + digest.joinToString("") { "%02x".format(it) }
        .take(12)
}
fun logAccountDisplay(stored: String): String =
    if (stored.startsWith("akun-") || stored == "-") stored
    else identityKeyForLog(stored)

/** Loop7 murni buat test. */
/** Avatar animasi/video: jalan hanya di layar + foreground +
 *  kurangi-animasi sistem mati. Luar layar/background/kurangi
 *  animasi = poster statis, bukan animasi diam-diam. */
fun avatarAnimationAllowed(animate: Boolean, onScreen: Boolean,
                           foreground: Boolean,
                           reduceMotion: Boolean): Boolean =
    animate && onScreen && foreground && !reduceMotion
/** Log metrik disampling: bukan tiap buka slot nulis angka yang
 *  sama. Kejadian penting (error/evict) tetap dilog penuh di
 *  tempatnya, yang disampling cuma suffix metrik berkala. */
const val METRIC_LOG_EVERY = 10
fun metricSampleDue(sequence: Int): Boolean =
    sequence > 0 && sequence % METRIC_LOG_EVERY == 0
/** TalkBack debounce: hasil filter biasa menunggu tenang, error
 *  penting langsung lewat (assertive), tidak ikut tertahan. */
fun importantErrorMessage(text: String): Boolean =
    Regex("(?i)gagal|error|diblokir|tidak bisa|kedaluwarsa|mati")
        .containsMatchIn(text)
fun announceDelayMs(importantError: Boolean): Long =
    if (importantError) 0L else FILTER_ANNOUNCE_DEBOUNCE_MS
/** Timeout belum pasti: dua jalan jangan sama menonjol. Coba lagi
 *  utama (penyebab belum tentu sesi), login ulang sekunder.
 *  Sesi kedaluwarsa terbukti: login ulang yang utama. */
fun timeoutPrimaryAction(cause: String): String =
    if (cause == "sesi-kedaluwarsa") "login-ulang" else "coba-lagi"
/** Kegagalan ter-cache (alasan kuota dll) TTL pendek: jangan
 *  label gagal nempel berhari-hari sesudah keadaan berubah. */
const val FAILURE_CACHE_TTL_MS = 15L * 60_000L
fun failureCacheFresh(savedAt: Long, now: Long): Boolean =
    savedAt > 0L && now >= savedAt &&
        now - savedAt <= FAILURE_CACHE_TTL_MS
/** Disk cache avatar berbatas total, eviksi file tertua dulu.
 *  File yang baru disimpan / state tampil tidak dieviksi. */
const val AVATAR_DISK_BUDGET_BYTES = 32L * 1024 * 1024
fun avatarDiskEvictBytes(totalBytes: Long): Long =
    (totalBytes - AVATAR_DISK_BUDGET_BYTES).coerceAtLeast(0L)
fun avatarDiskFileEvictable(name: String, keepPrefix: String): Boolean =
    name.startsWith("avatar_") &&
        !name.startsWith(keepPrefix) &&
        !name.endsWith(".gen") && !name.endsWith(".state") &&
        !name.endsWith(".prevstate") && !name.endsWith(".animcheck")

/** Loop8 murni buat test. */
/** Assertive cuma kritis: sesi mati/kedaluwarsa terbukti, aksi
 *  merusak selesai, atau error penghalang total (halaman tidak
 *  dimuat). Rutin (gagal biasa, timeout, hasil filter, state
 *  kartu) polite, jangan potong bacaan TalkBack. */
fun assertiveAnnounce(text: String): Boolean =
    Regex("(?i)sesi (mati|kedaluwarsa)|login ulang.*(wajib|harus)|" +
        "(akun|sematan|proxy|data).*(dihapus|terhapus)|logout.*(selesai|berhasil)|" +
        "halaman tidak dimuat|tidak mendukung proxy yang aman")
        .containsMatchIn(text)
fun announceModeLabel(text: String): String =
    if (assertiveAnnounce(text)) "assertive" else "polite"
/** State kartu diumumkan sekali per perubahan nyata; tick/polling
 *  dengan state sama diam. */
fun cardStateAnnounceOnce(previous: String?, current: String,
                         lastAnnounced: String?): Boolean =
    current.isNotBlank() && current != previous &&
        current != lastAnnounced
/** TTL monotonik: umur dari elapsedRealtime menang jam dinding
 *  loncat; tanpa cap elapsed (format lama/boot baru) jatuh ke
 *  jam dinding apa adanya, tidak dikarang. */
fun ttlExpiredMonotonic(kind: String, checkedWall: Long, nowWall: Long,
                        checkedElapsed: Long, nowElapsed: Long,
                        jitterMs: Long = 0L): Boolean =
    checkedWall <= 0L && checkedElapsed <= 0L ||
        ttlAgeMs(checkedWall, nowWall, checkedElapsed, nowElapsed) >
            cacheTtlMs(kind) + jitterMs
fun failureCacheFreshMonotonic(savedWall: Long, nowWall: Long,
                               savedElapsed: Long,
                               nowElapsed: Long): Boolean =
    (savedWall > 0L || savedElapsed > 0L) &&
        ttlAgeMs(savedWall, nowWall, savedElapsed, nowElapsed) <=
            FAILURE_CACHE_TTL_MS
/** Retry gagal backoff naik berbatas, bukan ketuk beruntun
 *  menghajar proxy/server: 2dtk, 5dtk, 12dtk, lalu tetap 12dtk. */
fun retryBackoffMs(attempt: Int): Long = when {
    attempt <= 0 -> 2_000L
    attempt == 1 -> 5_000L
    else -> 12_000L
}
/** Eviksi avatar LRU: file state yang sedang tampil akun mana pun
 *  tidak dibuang, walau paling tua. */
fun avatarDiskFileEvictableAny(name: String,
                               keepPrefixes: List<String>): Boolean =
    avatarDiskFileEvictable(name, "\u0000tidak-ada") &&
        keepPrefixes.none { name.startsWith(it) }
/** Cache sensitif (sesi/cookie/avatar/kuota/log) tidak ikut
 *  Android backup/cloud/device-transfer sama sekali. */
val BACKUP_EXCLUDED_DOMAINS = listOf("file", "database",
    "sharedpref", "external", "root")
fun backupExcluded(domain: String): Boolean =
    domain in BACKUP_EXCLUDED_DOMAINS

/** Loop9 murni buat test. */
/** Inti yang tidak boleh ikut dibuang penyederhanaan loop8:
 *  cap PSS, destroy saat trim/logout, invalidasi saat ganti exit.
 *  Mekanisme murni tak terpakai boleh dibuang, empat ini tidak. */
val CORE_MECHANISMS = listOf("cap-pss", "destroy-trim",
    "destroy-logout", "invalidate-exit")
fun coreMechanismKept(name: String): Boolean = name in CORE_MECHANISMS
/** Cold start konservatif naik bertahap: sesudah boot proses utama
 *  cap Hidup mulai 1, naik 2/3 lalu penuh seiring cold open yang
 *  sudah jalan atau umur boot. Pilihan slider di disk tidak
 *  ditimpa; ini cuma rem sementara biar boot tidak stampede
 *  proses/proxy/cache sekaligus. Akun Ditangguhkan sesi tetap. */
fun coldStartCap(cap: Int, coldOpensDone: Int, bootAgeMs: Long): Int {
    val allowed = when {
        coldOpensDone >= 3 || bootAgeMs >= 120_000L -> cap
        coldOpensDone >= 2 || bootAgeMs >= 60_000L -> 3
        coldOpensDone >= 1 || bootAgeMs >= 30_000L -> 2
        else -> 1
    }
    return minOf(cap, allowed).coerceAtLeast(SLOT_CACHE_MIN)
}
fun coldStartLabel(cap: Int, allowed: Int): String =
    if (allowed >= cap) "" else "Cold start: cap Hidup naik bertahap " +
        "($allowed dari $cap sekarang), pilihan slider tetap $cap."
/** Frame avatar masuk budget memori: double-buffer ARGB per frame
 *  animasi/video dihitung, bukan cuma bitmap statis di LRU. */
const val AVATAR_FRAME_RESERVE_MB = 2L
fun avatarFrameBytes(width: Int, height: Int, buffers: Int = 2): Long =
    width.coerceAtLeast(0).toLong() * height.coerceAtLeast(0) * 4L *
        buffers.coerceAtLeast(1)
fun avatarFrameFits(currentBytes: Long, width: Int, height: Int): Boolean =
    width in 1..8192 && height in 1..8192 &&
        currentBytes + avatarFrameBytes(width, height) <=
            AVATAR_DECODE_BUDGET_BYTES
/** Umumkan sekali PER PERUBAHAN, bukan selamanya: timeout pulih
 *  lalu gagal lagi (sebab sama atau beda) diumumkan lagi; tick
 *  timeout yang sama tanpa pulih di antaranya diam. */
fun timeoutAnnounceOnce(lastCause: String?, cause: String,
                        recoveredSince: Boolean): Boolean =
    cause.isNotBlank() && (cause != lastCause || recoveredSince)
/** Retry backoff jangan terasa app melawan pengguna: hitung mundur
 *  tampil, berhenti/batal selalu bisa, berhenti total sesudah
 *  batas, sebab yang tidak sembuh sendiri (sesi kedaluwarsa,
 *  checkpoint) tidak di-retry, dan satu retry tidak mengunci
 *  app/akun lain. */
fun retryAllowedForCause(cause: String, attempts: Int): Boolean =
    cause !in setOf("sesi-kedaluwarsa", "checkpoint") &&
        loadingRetryAllowed(attempts)
fun retryCountdownLabel(remainingMs: Long, attempts: Int): String {
    // Angka lebar tetap (%02d): hitungan tidak menggeser tombol
    // atau tinggi kartu saat digit berubah 12 -> 9 -> 1.
    val secs = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
        .coerceIn(1L, 99L)
    return "Coba lagi dalam %02d dtk ".format(secs) +
        "(${attempts.coerceIn(0, LOADING_RETRY_MAX)}/$LOADING_RETRY_MAX) — " +
        "Coba sekarang/Batal/Tunda tetap bisa, akun lain tidak terkunci"
}
fun retryStopLabel(previousLabel: String?): String =
    "Berhenti retry, " + cancelMoveLabel(previousLabel).lowercase()
fun retryLocksOtherAccounts(): Boolean = false
/** Cache korup pulih kosong-jujur, bukan crash dan bukan angka
 *  karangan: entri rusak dilewati, sisanya yang valid tetap
 *  dipakai, sesi/cookie tidak disentuh pemulihan cache. */
fun corruptCacheLabel(kind: String): String =
    "Cache $kind rusak, mulai kosong (jujur); sesi tidak disentuh"
fun corruptEntriesSkipped(total: Int, valid: Int): Int =
    (total - valid).coerceAtLeast(0)

/** Loop10 murni buat test. */
/** Cap naik cuma sesudah stabil terukur beberapa detik: load
 *  (akun Hidup sekarang) + margin PSS positif dan nilai cap
 *  tujuan tidak berubah selama jendela stabil. Cap turun selalu
 *  seketika (memori menekan tidak menunggu). Inti tetap sama:
 *  cap PSS+margin 25%, LRU, destroy trim/logout/ganti exit,
 *  background pause, slider dibatasi RAM (effectiveMax). */
const val CAP_STABLE_MS = 3_000L
fun pssMarginMb(availMb: Long, alive: Int, pssPerSlotMb: Long): Long {
    if (availMb <= 0L) return -1L
    val base = (if (pssPerSlotMb > 0) pssPerSlotMb else 350L) +
        AVATAR_FRAME_RESERVE_MB
    val per = (base * 5 + 3) / 4
    return availMb - 512L - alive.coerceAtLeast(0) * per
}
fun stableCapAllowed(previous: Int, desired: Int, stableForMs: Long,
                     marginMb: Long): Int = when {
    previous <= 0 -> desired
    desired <= previous -> desired
    stableForMs >= CAP_STABLE_MS && marginMb > 0L -> desired
    else -> previous
}
/** Frame/decode avatar dieviksi dari paling lama tidak terlihat
 *  dulu (urutan LRU dipertahankan), frame akun yang sedang
 *  tampil/foreground tidak pernah jadi korban. */
fun frameEvictable(key: String, visibleKeys: Set<String>,
                   foregroundKey: String?): Boolean =
    key !in visibleKeys && key != foregroundKey
fun frameEvictOrder(keysOldestFirst: List<String>,
                    visibleKeys: Set<String>,
                    foregroundKey: String?): List<String> =
    keysOldestFirst.filter { frameEvictable(it, visibleKeys, foregroundKey) }
/** Countdown retry: tampil hanya kalau retry memang terjadwal
 *  otomatis; sisa dihitung jam monotonik (elapsedRealtime)
 *  jadi benar sesudah app latar/proses dibekukan. TalkBack
 *  cuma awal+akhir, tick per detik diam; pengguna selalu bisa
 *  coba sekarang, batal, atau tunda — tanpa tekanan waktu. */
fun retryCountdownRemaining(untilElapsed: Long, nowElapsed: Long): Long =
    (untilElapsed - nowElapsed).coerceAtLeast(0L)
fun retryCountdownVisible(scheduled: Boolean, remainingMs: Long): Boolean =
    scheduled && remainingMs > 0L
fun retryCountdownAnnounce(phase: String): String? = when (phase) {
    "awal" -> "Coba lagi terjadwal otomatis. Bisa coba sekarang, " +
        "batal, atau tunda; tidak ada tekanan waktu."
    "akhir" -> "Coba lagi jalan sekarang."
    "tunda" -> "Retry ditunda. Coba manual kapan saja."
    else -> null
}
fun retryNowLabel(): String = "Coba sekarang"
fun retryDeferLabel(): String = "Tunda retry"
