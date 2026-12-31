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
    // Host/path proxy tidak tampil mentah (UI/log): cukup tipe,
    // port, dan panjang kredensial buat verifikasi.
    "none" -> "tanpa proxy"
    "ws", "wss" -> "${p.type} ***:${p.port} tokenLen=${p.pass.length}"
    else -> "${p.type} ***:${p.port}" + if (p.user.isEmpty()) "" else " loginLen=${p.pass.length}"
}
fun proxySummary(a: Account): String =
    proxySummary(ProxySpec(a.type, a.host, a.port, a.user, a.pass, a.path))

/** Persen kuota valid 0..100 saja; di luar itu data rusak,
 *  ditolak (null), BUKAN di-coerce jadi 0/100 karangan. */
fun validPercentUsed(v: Int): Int? = v.takeIf { it in 0..100 }

/** Host terkait login Muse: muse.ai + Meta/Facebook. */
fun loginRelatedHost(host: String?): Boolean {
    val h = host?.lowercase().orEmpty()
    return listOf("muse.ai", "meta.com", "facebook.com")
        .any { h == it || h.endsWith(".$it") }
}
fun museHost(host: String?): Boolean {
    val h = host?.lowercase().orEmpty()
    return h == "muse.ai" || h.endsWith(".muse.ai")
}

/** Vonis status dari host/URL saja, sebelum JS halaman:
 *  "Captcha" hanya host terkait login, host asing/error =
 *  "Belum dicek" (bukan "Mati"), null = host Muse, baca DOM.
 *  "Mati" hanya dari bukti DOM host Muse. Murni buat tes. */
fun statusHostVerdict(host: String?, url: String,
                      mainFrameError: Boolean = false): String? {
    if (mainFrameError) return "Belum dicek"
    val u = url.lowercase()
    if (loginRelatedHost(host) &&
        (u.contains("checkpoint") || u.contains("captcha")))
        return "Captcha"
    return if (museHost(host)) null else "Belum dicek"
}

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

/** Kartu yang menyebut ini tidak pernah di-auto-approve.
 *  Sempit disengaja: run/shell/mcp/email justru gunanya fitur.
 *  Jaring pengaman, bukan batas keamanan. */
const val DENY = "pay|bayar|buy|beli|purchase|transfer|" +
    "delete|remove|hapus|send|kirim|post|publish|password|token"

/** Efektif: global ON = semua akun, per-akun ON = akun itu saja. */
fun autoApproveEffective(globalOn: Boolean, accountOn: Boolean): Boolean =
    globalOn || accountOn

/** Teks tombol yang boleh diklik otomatis. Varian always/forever
 *  sengaja tidak masuk: izin permanen tidak diberikan diam-diam. */
fun approveButtonAllowed(text: String): Boolean =
    Regex("^(approve|allow|setujui|izinkan)" +
        "( once| sekali| & run| and run| & jalankan)?$",
        RegexOption.IGNORE_CASE).matches(text.trim())

/** Kata deny pertama di teks kartu, atau null. Murni buat test. */
fun approveDenyWord(cardText: String): String? =
    Regex("\\b($DENY)\\b", RegexOption.IGNORE_CASE)
        .find(cardText)?.value?.lowercase()

/** Hasil approveJs dari evaluateJavascript (string berkuot JSON):
 *  "clicked", "skip:<alasan>", atau null. */
fun approveSkipReason(raw: String?): String? {
    val v = raw?.trim()?.removeSurrounding("\"") ?: return null
    return if (v.startsWith("skip:")) v.removePrefix("skip:")
        .take(80).ifBlank { "tidak diketahui" } else null
}

/** Klik satu tombol approve yang kartunya terbaca + tanpa kata
 *  deny. Balikan: clicked / skip:<alasan ringkas> / none, buat
 *  log diagnostik teredaksi (tanpa teks kartu). */
fun approveJs(): String = """
(()=>{const deny=/\b($DENY)\b/i;
const ok=/^(approve|allow|setujui|izinkan)( once| sekali| & run| and run| & jalankan)?$/i;
const like=/(approve|allow|setujui|izinkan)/i;
let skip='';
for(const b of document.querySelectorAll('button,[role=button]')){
const label=(b.innerText||'').trim();
if(b.disabled||b.dataset.mc||!like.test(label))continue;
if(!ok.test(label)){if(!skip)skip='tombol:'+label.slice(0,40);continue}
let c=b;for(let i=0;i<6&&c.parentElement&&c.innerText.length<60;i++)c=c.parentElement;
const t=c.innerText;
if(t.length<60||t.length>1500){if(!skip)skip='kartu-tidak-terbaca';continue}
const d=t.match(deny);
if(d){if(!skip)skip='deny:'+d[1].toLowerCase();continue}
b.dataset.mc='1';b.click();return 'clicked'}
return skip?'skip:'+skip:'none'})()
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
    "Mati" -> "Keluar"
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
                      noProxy: Boolean = false,
                      verifiedAt: String? = null): String {
    val exitShort = when {
        noProxy -> "Jalur langsung"
        exit.isNullOrBlank() || exit == "belum dicek" ->
            "Jalur ?"
        else -> "Jalur " + exit.replace(" / ", " ").trim()
    }
    val prefix = if (status == "Mati" && !noProxy &&
        !exit.isNullOrBlank() && exit != "belum dicek") "Terakhir " else ""
    val verified = if (!noProxy && !verifiedAt.isNullOrBlank() &&
        !exit.isNullOrBlank() && exit != "belum dicek" &&
        exit !in listOf("proxy gagal", "diblokir"))
        " · $verifiedAt" else ""
    return "$prefix$exitShort$verified · $quotaShort"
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
fun proxyRetryable(errorClass: String, message: String? = null): Boolean =
    "background:" in message.orEmpty() ||
    errorClass in setOf("UnknownHostException", "SSLHandshakeException",
        "ConnectException", "SocketTimeoutException", "SocketException")
fun proxyErrorLabel(errorClass: String, message: String? = null): String {
    val m = message.orEmpty()
    return when {
        Regex("HTTP 407\\b").containsMatchIn(m) -> "auth proxy lokal ditolak (407)"
        "404" in m && "ws" in m.lowercase() -> "upgrade WSS ditolak (404, token/path)"
        "refused" in m.lowercase() || "ECONNREFUSED" in m ->
            "koneksi proxy ditolak (refused)"
        errorClass == "UnknownHostException" -> "DNS proxy tidak ketemu (jaringan/DNS)"
        errorClass == "SSLHandshakeException" -> "TLS proxy gagal handshake"
        errorClass == "SocketTimeoutException" -> "proxy timeout"
        errorClass == "ConnectException" || errorClass == "SocketException" ->
            "koneksi proxy terputus"
        else -> "cek exit gagal ($errorClass)"
    }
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

/** Cache WebView hidup: slider langkah 1, default 6, max dinamis =
 *  jumlah akun terdaftar (minimal 6, ikut nambah kalau akun ditambah).
 *  Proses slot tersedia SLOT_PROCESS_MAX; nilai di atas itu efektif
 *  dijepit ke jumlah proses. Isolasi cookie/data directory per akun
 *  tetap. Order LRU->MRU; akun sekarang + cek-video jalan dilindungi. */
const val SLOT_CACHE_MIN = 1
const val SLOT_CACHE_MIN_MAX = 6
const val SLOT_PROCESS_MAX = 24
const val SLOT_CACHE_DEFAULT = 6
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
    return "$v siap tanpa muat ulang · ${total - v} dimuat lagi saat dibuka" + when {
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
    "database", "renderer-important-not-waived",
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
    lengthPrefixed(listOf(accountId, proxyType, host, port.toString()))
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
    "Urungkan ke $prev akun siap saja; akun yang sudah dimuat " +
        "ulang tidak siap lagi otomatis, buka lagi buat memuatnya."
fun cacheExplainOneLine(): String =
    "Akun hidup tetap siap dibuka tanpa refresh."
fun sliderValueLabel(n: Int): String = "$n akun siap tanpa muat ulang"
fun cardDataStateLabel(exit: String?, status: String?,
                       quotaKnown: Boolean, error: Boolean): String = when {
    error -> "ada error, data terakhir tetap tampil"
    status == "Mati" -> "data terakhir, bukan aktif"
    exit.isNullOrBlank() || exit == "belum dicek" -> "jalur internet belum dicek"
    !quotaKnown -> "kuota belum terbaca"
    else -> "jalur internet sudah dicek"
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
    "Sematan $pinnedCount/$cap akun siap" + when {
        pinnedCount > cap -> " · melebihi batas: sematan paling lama " +
            "dimuat lagi saat dibuka, batas tidak dilanggar diam-diam"
        pinnedCount == cap -> " · penuh: lepas sematan lain atau naikkan batas"
        else -> " · sematan tetap siap di dalam batas"
    }
fun cacheStateLabel(alive: Boolean): String =
    if (alive) "Siap" else "Muat ulang halaman"
fun cacheSummaryLabel(alive: Int, total: Int, pinnedCount: Int, cap: Int): String =
    "${alive.coerceIn(0, total.coerceAtLeast(0))} dari $total akun siap tanpa muat ulang"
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
    "exit" -> EXIT_CACHE_TTL_MS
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
    (width.coerceAtLeast(0).toLong() * height.coerceAtLeast(0) * 4L)
        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
fun avatarCacheFits(currentBytes: Int, addBytes: Int): Boolean =
    currentBytes.coerceAtLeast(0).toLong() +
        addBytes.coerceAtLeast(0) <= AVATAR_DECODE_BUDGET_BYTES
/** Cap entri RAM avatar terpisah dari cap byte + disk: bitmap
 *  kecil-kecil tidak menumpuk entri/key tanpa batas. */
const val AVATAR_DECODE_MAX_ENTRIES = 64
fun avatarCacheEntryAllowed(currentEntries: Int): Boolean =
    currentEntries in 0 until AVATAR_DECODE_MAX_ENTRIES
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
    // Jenis ikut di-hash (length-prefix): jitter exit/avatar/kuota
    // akun yang sama tidak jatuh di titik relatif yang sama.
    val h = lengthPrefixed(listOf(kind, accountKey))
        .fold(0L) { acc, c -> acc * 31 + c.code }
    return ((h and Long.MAX_VALUE) % 101) * ttl / 1000L
}
/** Refresh sesudah TTL: yang terlihat duluan, semua tersebar
 *  deterministik per akun (tidak serentak/stampede). Terlihat
 *  0..1% TTL, latar 10..20% TTL. Murni; pemanggil menjadwalkan. */
fun refreshDelayMs(kind: String, accountKey: String,
                   visible: Boolean): Long {
    val ttl = cacheTtlMs(kind)
    val jitter = ttlJitterMs(kind, accountKey)
    return if (visible) jitter / 10L else ttl / 10L + jitter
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
        .digest((if (salt.isBlank()) id else lengthPrefixed(listOf(salt, id)))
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

/** 0.7.0.0.9 sebab putus halaman utama, bahasa manusia buat
 *  log + overlay. Kode WebViewClient.ERROR_*; subresource
 *  gagal tidak masuk sini (bukan sesi putus). */
fun webErrorCause(errorCode: Int): String = when (errorCode) {
    -2 -> "host tidak ketemu (DNS/exit)"
    -6 -> "koneksi ditolak/gagal sambung (exit/jaringan)"
    -7 -> "koneksi putus di tengah (IO)"
    -8 -> "timeout jaringan/exit"
    -11 -> "TLS gagal (exit/jaringan)"
    -15 -> "terlalu banyak permintaan (429)"
    -9 -> "redirect berputar"
    -12 -> "URL rusak"
    else -> "error jaringan kode $errorCode"
}
/** Privasi Recents tanpa blokir screenshot/record user. */
fun recentsPrivacyMode(sdkInt: Int): String =
    if (sdkInt >= 33) "thumbnail-recents-mati"
    else "thumbnail-recents-tanpa-jaminan-api<33"

/** Loop1 swarm: putus dibedakan, bukan satu vonis "offline".
 *  Urutan: jaringan perangkat mati > sesi > server > exit. */
fun disconnectKind(networkUp: Boolean, proxyAccount: Boolean,
                   exitKnown: Boolean, httpStatus: Int = 0,
                   sessionStatus: String? = null): String = when {
    !networkUp -> "offline"
    sessionStatus == "Mati" || httpStatus == 401 -> "sesi"
    // 403 != sesi: bisa region/captcha/WAF. Jangan vonis sesi/
    // sarankan logout dari tebakan (loop2 QC-exit).
    httpStatus == 403 -> "ditolak"
    httpStatus == 429 || httpStatus >= 500 -> "server"
    proxyAccount && !exitKnown -> "exit"
    else -> "belum-pasti"
}
/** Banner per akun: sebab + data lama berlabel + ketikan utuh.
 *  Exit = fail-closed disebut eksplisit, tidak fallback IP asli. */
fun disconnectBanner(accountLabel: String, kind: String,
                     staleLine: String): String {
    val sebab = when (kind) {
        "offline" -> "Jaringan HP putus (offline), bukan exit/sesi."
        "exit" -> "Exit proxy akun ini putus; halaman ditahan " +
            "fail-closed, tidak lewat IP asli."
        "sesi" -> "Sesi akun ini kedaluwarsa/ditolak server, " +
            "perlu login ulang."
        "server" -> "Server muse.ai bermasalah/limit (429/5xx), " +
            "bukan jaringan/exitmu. Coba lagi nanti."
        "ditolak" -> "Server menolak permintaan (403), sebab belum " +
            "pasti (region/captcha/WAF), bukan vonis sesi mati. " +
            "Jangan logout dulu; coba lagi atau kembali."
        else -> "Koneksi putus, penyebab belum pasti (bukan vonis sesi mati)."
    }
    val lama = if (staleLine.isBlank()) "Data lama: belum ada status tersimpan."
        else "Data lama (belum segar): $staleLine."
    return "⚠ Putus — $accountLabel | $sebab $lama Ketikanmu disimpan utuh di akun ini."
}
/** HW accel jangan dimatikan global gara-gara hitam satu slot:
 *  tetap nyala; renderer crash berulang pun cuma slot itu yang
 *  dibuat ulang, bukan software-render semua akun. */
fun hwAccelMode(rendererCrashes: Int): String =
    if (rendererCrashes >= 3) "tetap-nyala-slot-dibuat-ulang"
    else "tetap-nyala"

/** Loop2: banner anti-flap — umumkan/tulis ulang hanya kalau
 *  pesan berubah; putus-nyambung sebab sama diam. */
fun disconnectBannerChanged(prev: String?, next: String): Boolean =
    prev != next
/** Draft cap kecil: composer chat, bukan dump halaman.
 *  Ketikan lebih panjang dipotong, ekor tetap utuh. */
const val DRAFT_CAP = 2000
fun draftCapped(text: String, cap: Int = DRAFT_CAP): String =
    if (text.length <= cap) text else text.takeLast(cap)
/** URL chat muse.ai saja buat capture/restore draf + state:
 *  login/auth/error/settings dll ditolak (segmen utuh, bukan
 *  substring chat). Host lain (Meta/FB login) juga ditolak. */
fun draftChatUrl(url: String?): Boolean {
    val u = url.orEmpty().trim()
    if (!u.startsWith("https://")) return false
    val rest = u.removePrefix("https://")
    val host = rest.substringBefore('/').substringBefore('?')
        .substringBefore('#').substringBefore(':').lowercase()
    if (host != "muse.ai" && !host.endsWith(".muse.ai")) return false
    val path = rest.substringAfter('/', "")
        .substringBefore('?').substringBefore('#').lowercase()
    val blocked = setOf("login", "signin", "sign-in", "signup",
        "sign-up", "auth", "oauth", "callback", "logout",
        "signout", "sign-out", "error", "captcha", "verify",
        "verification", "checkpoint", "challenge", "password",
        "settings", "profile", "usage", "billing", "help",
        "account", "accounts", "privacy", "terms")
    if (path.split('/').any { it in blocked }) return false
    val query = u.substringAfter('?', "").substringBefore('#').lowercase()
    if (query.split('&').any {
            it.startsWith("error=") || it.startsWith("error_code=") })
        return false
    return true
}
/** Draf lama tercemar: format tanpa header v3/v4, isi lewat
 *  cap kecil (dump halaman era cap 20000), atau terikat URL
 *  bukan chat (login/auth/error) = buang, jangan dipulihkan. */
fun draftContaminated(raw: String): Boolean {
    if (raw.isBlank()) return false
    if (!raw.startsWith("v3\t") && !raw.startsWith("v4\t")) return true
    val head = raw.substringBefore('\n').split("\t", limit = 4)
    val text = raw.substringAfter('\n', "")
    if (head.size < 4 || head[1].isBlank()) return true
    if (text.length > DRAFT_CAP) return true
    return !draftChatUrl(head[3])
}
/** Pulihkan webstate hanya URL chat tersimpan + tidak sedang
 *  loading: state auth/error/loading dipulihkan = refresh
 *  login berulang. Ragu = cold HOME sekali. */
fun webStateRestoreAllowed(savedUrl: String?, loading: Boolean): Boolean =
    !loading && draftChatUrl(savedUrl)
/** Renderer crash loop: sesudah 3x berhenti buat-ulang otomatis,
 *  tampilkan jalan keluar manual (bukan hitam berkedip). */
fun rendererRecreateAllowed(crashes: Int): Boolean = crashes <= 3

/** Loop3 gerbang exit: mesin keadaan, bukan cek sekali.
 *  TERKUNCI->MEMVERIFIKASI->TERBUKA; gagal/ganti akun/ganti
 *  jaringan/renderer crash/kedaluwarsa balik TERKUNCI. Request
 *  pertama (load/prefetch/avatar/kuota/download latar) hanya
 *  saat TERBUKA + proxy terpasang + exit terverifikasi +
 *  identitas akun cocok + generasi slot sama. Probe sendiri
 *  wajib lewat proxy yang sama, bukan direct. */
fun exitGateNext(state: String, event: String): String = when {
    event in listOf("gagal","ganti-akun","ganti-jaringan",
        "renderer-crash","kedaluwarsa") -> "terkunci"
    state == "terkunci" && event == "mulai" -> "memverifikasi"
    state == "memverifikasi" && event == "lolos" -> "terbuka"
    else -> state
}
fun exitGateAllowsRequest(state: String, proxyInstalled: Boolean,
                          exitVerified: Boolean, accountMatches: Boolean,
                          generationMatches: Boolean): Boolean =
    state == "terbuka" && proxyInstalled && exitVerified &&
        accountMatches && generationMatches
fun exitGateBanner(accountLabel: String): String =
    "Exit belum terverifikasi — $accountLabel ditahan sampai " +
    "jalur terverifikasi. Koneksi tidak dialihkan ke IP asli."
/** Loop3 banner ringkasan daftar: satu banner agregat, detail
 *  tetap di kartu; 403/sesi per kartu tidak tenggelam. */
fun disconnectSummary(labels: List<String>,
                      statuses: List<String?>): String? {
    val problem = labels.zip(statuses).filter {
        it.second == "Mati" || it.second == "Captcha" }
    if (problem.isEmpty()) return null
    val detail = problem.joinToString(", ") {
        "${it.first} ${if (it.second == "Mati") "sesi berakhir" else "captcha"}" }
    return "⚠ ${problem.size} akun bermasalah: $detail. " +
        "Akun lain tetap bisa dipakai."
}
/** Loop3 draft terikat akun+chat: draft akun/chat lain tidak
 *  dipulihkan/ditimpa diam-diam; chat kosong (format lama)
 *  hanya lolos kalau akun sama. Isi draft tidak diumumkan. */
fun draftBoundOk(savedAccount: String, currentAccount: String,
                 savedChat: String, currentChat: String): Boolean =
    savedAccount == currentAccount &&
        (savedChat.isBlank() || savedChat == currentChat)
/** Loop3 salin picker: cap jumlah+total ukuran sebelum IO liar;
 *  batal bukan error, hasil terikat akun asal+generasi. */
fun pickerCopyAllowed(count: Int, totalBytes: Long): Boolean =
    count in 1..20 && totalBytes in 0..(50L * 1024 * 1024)
/** Loop3 fokus TalkBack sesudah retry: hasil final saja,
 *  countdown diam; berhasil balik posisi, gagal ke judul,
 *  batal balik pemicu. */
fun retryFocusAfter(outcome: String): String = when (outcome) {
    "berhasil" -> "posisi-sebelum"
    "gagal" -> "judul-gagal"
    "batal" -> "pemicu"
    else -> "tetap"
}
fun retryAnnounceAfter(accountLabel: String, outcome: String): String? =
    when (outcome) {
        "berhasil" -> "$accountLabel tersambung lagi."
        "gagal" -> "$accountLabel masih gagal. Tombol coba lagi tersedia."
        else -> null
    }

/** Loop4 wiring gerbang: satu pintu buat load/avatar/kuota/
 *  download. Akun tanpa proxy non-strict memang direct atas
 *  pilihan user; akun proxy/strict hanya jalan saat TERBUKA
 *  generasi sama. Jalur latar (avatar/kuota) gagal diam. */
fun exitGatePathAllowed(path: String, needsProxy: Boolean,
                        state: String, proxyInstalled: Boolean,
                        exitVerified: Boolean, accountMatches: Boolean,
                        generationMatches: Boolean): Boolean =
    path in listOf("load","avatar","kuota","download",
        "preconnect","prefetch","service-worker","redirect",
        "resume") &&
        (!needsProxy || exitGateAllowsRequest(state, proxyInstalled,
            exitVerified, accountMatches, generationMatches))
fun exitGatePathSilent(path: String): Boolean =
    path in listOf("avatar","kuota","preconnect","prefetch",
        "service-worker")
/** Loop4 banner ketuk: kartu bermasalah pertama urutan daftar
 *  stabil (bukan paling baru putus); -1 kalau semua pulih. */
fun firstProblemIndex(statuses: List<String?>): Int =
    statuses.indexOfFirst { it == "Mati" || it == "Captcha" }
/** Loop4 picker progress/cancel: label jujur, batal bukan error,
 *  parsial disebut apa adanya, tidak diklaim terkirim. */
fun pickerPercent(doneFiles: Int, totalFiles: Int): Int =
    if (totalFiles <= 0) 0 else (doneFiles.coerceIn(0, totalFiles) * 100) / totalFiles
fun pickerProgressLabel(doneFiles: Int, totalFiles: Int,
                        accountLabel: String): String =
    "Menyalin ${pickerPercent(doneFiles, totalFiles)}% · " +
    "$doneFiles dari $totalFiles file untuk $accountLabel…"
fun pickerCancelLabel(doneFiles: Int, totalFiles: Int,
                      accountLabel: String): String =
    "Penyalinan dibatalkan. $doneFiles dari $totalFiles file " +
    "sempat tersalin sementara untuk $accountLabel lalu " +
    "dibersihkan, tidak terkirim."
/** Loop4 chip draft undo: hanya akun+chat sama, jendela 10 detik;
 *  undo sesudah pindah akun/chat tidak menghidupkan draft lama. */
fun draftUndoOk(savedAccount: String, currentAccount: String,
                savedChat: String, currentChat: String,
                ageMs: Long): Boolean =
    draftBoundOk(savedAccount, currentAccount, savedChat, currentChat) &&
        ageMs in 0..10_000
fun draftChipLabel(accountLabel: String, savedAtLabel: String): String =
    "Draf $accountLabel tersimpan $savedAtLabel untuk percakapan " +
    "ini. Ketikan barumu tidak ditimpa."


/** Loop5 gerbang timeout/cache: cache verifikasi hanya tampilan
 *  umur status, TIDAK PERNAH membuka gerbang sendiri. Request
 *  pertama sesudah slot dibuat/ganti jaringan/generasi selalu
 *  verifikasi segar; timeout = kunci lagi + sebab, bukan diam. */
fun exitGateCacheOpensGate(ageMs: Long, sameAccount: Boolean,
                           sameGeneration: Boolean): Boolean = false
fun exitGateTimeoutMs(): Int = 8_000
fun exitGateVerifiedAgeLabel(ageMs: Long): String = when {
    ageMs < 0 -> "Exit belum terverifikasi"
    ageMs < 60_000 -> "Exit terverifikasi baru saja"
    else -> "Exit terverifikasi ${ageMs / 60_000} menit lalu " +
        "(status lama, bukan izin jalan)"
}
fun exitGateSkeletonLabel(accountLabel: String, state: String): String =
    if (state == "memverifikasi")
        "Memeriksa jalur internet $accountLabel, maks " +
            "${exitGateTimeoutMs() / 1000} detik. Halaman ditahan " +
            "sampai jalur terverifikasi, tidak dialihkan ke IP asli."
    else exitGateBanner(accountLabel)
/** Loop5 picker throttle: update tampilan tiap lompat >=5% atau
 *  selesai; pengumuman TalkBack hanya tonggak 0/50/100. */
fun pickerProgressShouldUpdate(prevPercent: Int, newPercent: Int): Boolean =
    newPercent >= 100 || newPercent - prevPercent >= 5
fun pickerMilestone(prevPercent: Int, newPercent: Int): Int? = when {
    prevPercent < 50 && newPercent >= 50 && newPercent < 100 -> 50
    newPercent >= 100 && prevPercent < 100 -> 100
    else -> null
}
/** Loop5 banner ketuk berikutnya: urutan daftar stabil, sesudah
 *  terakhir balik pertama (diumumkan jujur di label posisi). */
fun nextProblemIndex(statuses: List<String?>, afterIndex: Int): Int {
    val problems = statuses.indices.filter {
        statuses[it] == "Mati" || statuses[it] == "Captcha" }
    if (problems.isEmpty()) return -1
    return problems.firstOrNull { it > afterIndex } ?: problems.first()
}
fun problemPositionLabel(position: Int, total: Int): String =
    if (total <= 1) "Lihat" else "Lihat berikutnya · $position dari $total"
/** Loop5 TalkBack anti-flap gabungan: pesan sama dalam 10 detik
 *  tidak diumumkan ulang; hasil beda tetap bicara sekali. */
fun retryAnnounceShouldSend(prev: String?, next: String,
                            ageMs: Long): Boolean =
    prev != next || ageMs !in 0..10_000

/** Loop6 timeout vs flap: sukses terlambat sesudah timeout/
 *  generasi ditinggalkan TIDAK membuka gerbang belakangan.
 *  Timeout bukan vonis exit mati; retry single-flight berbatas,
 *  tidak menumpuk verifikasi paralel. */
fun exitGateLateResultOpensGate(generationMatches: Boolean,
                                timedOut: Boolean): Boolean =
    generationMatches && !timedOut
fun exitGateTimeoutLabel(accountLabel: String): String =
    "Verifikasi exit $accountLabel kedaluwarsa dalam " +
    "${exitGateTimeoutMs() / 1000} detik. Jalur belum " +
    "terverifikasi, koneksi tetap ditahan dan tidak " +
    "dialihkan ke IP asli."
fun exitGateFlapLabel(accountLabel: String): String =
    "Koneksi $accountLabel tidak stabil, menunggu jalur " +
    "tenang. Koneksi tetap ditahan, tidak dialihkan ke IP asli."
fun exitGateRetryShouldStart(inFlight: Boolean, attempts: Int): Boolean =
    !inFlight && attempts in 0..2
/** Loop6 banner scroll: kartu jauh/reduce-motion = lompat
 *  seketika, dekat = geser halus pendek, sudah terlihat = diam.
 *  Sorot berhenti kalau kartu tak lagi tampil/bermasalah. */
fun bannerScrollMode(distancePx: Int, viewportPx: Int,
                     reduceMotion: Boolean): String = when {
    viewportPx > 0 && distancePx in 0..viewportPx -> "diam"
    reduceMotion || viewportPx <= 0 ||
        distancePx > viewportPx * 2 -> "lompat"
    else -> "geser"
}
fun highlightShouldClear(highlightId: String?, shownIds: List<String>,
                         problemIds: List<String>): Boolean =
    highlightId != null &&
        (highlightId !in shownIds || highlightId !in problemIds)
/** Loop6 skeleton gerbang satu simpul TalkBack: nama+sebab
 *  dalam satu label, Kembali tetap tombol terpisah 48dp. */
fun skeletonGateNodeLabel(accountLabel: String, statusLine: String): String =
    listOf("Memeriksa jalur koneksi $accountLabel",
        statusLine).filter { it.isNotBlank() }.joinToString(". ")
/** Loop6 picker persen per byte file besar: total tak diketahui
 *  = null (tampil tak tentu/file persen, bukan 0% selamanya);
 *  persen monoton, batal menghentikan hitungan di pemanggil. */
fun pickerBytePercent(doneBytes: Long, totalBytes: Long): Int? =
    if (totalBytes <= 0) null else
        ((doneBytes.coerceIn(0, totalBytes) * 100) / totalBytes).toInt()
fun pickerPercentMonotonic(prevPercent: Int, newPercent: Int): Int =
    maxOf(prevPercent, newPercent).coerceIn(0, 100)
fun pickerByteProgressLabel(doneBytes: Long, totalBytes: Long,
                            accountLabel: String): String =
    pickerBytePercent(doneBytes, totalBytes)?.let {
        "Menyalin $it% untuk $accountLabel…" }
        ?: "Menyalin untuk $accountLabel…"

/** Loop7 skeleton tanpa timer tick: label statis maks 8 detik
 *  (countdown hidup = timer+recompose, TalkBack diam per detik;
 *  hasil akhir mengubah simpul/status yang sama). */
fun skeletonGateWaitLabel(accountLabel: String): String =
    "Memeriksa jalur internet $accountLabel, maks " +
    "${exitGateTimeoutMs() / 1000} detik. Belum ada data " +
    "dikirim, halaman ditahan agar tidak dialihkan ke IP asli."
/** Loop7 sorot tahan fokus: minimal 1,5 detik, sesudah itu
 *  berhenti saat fokus pindah; daftar berubah/pulih langsung
 *  berhenti (highlightShouldClear). */
fun highlightHoldShouldClear(highlightId: String?,
                             focusedId: String?,
                             shownIds: List<String>,
                             problemIds: List<String>,
                             elapsedMs: Long): Boolean =
    highlightShouldClear(highlightId, shownIds, problemIds) ||
        (highlightId != null && focusedId != null &&
            focusedId != highlightId && elapsedMs >= 1_500)
/** Loop7 banner daftar berubah: umumkan sekali keadaan akhir,
 *  bukan tiap flap mentah. */
fun bannerListChangedLabel(problemCount: Int): String =
    if (problemCount <= 0)
        "Daftar berubah, semua akun tersambung."
    else "Daftar berubah, $problemCount akun masih putus."
/** Loop7 picker label gabungan byte+file di tonggak yang sama:
 *  persen byte bila total diketahui, file selalu disebut. */
fun pickerCombinedProgressLabel(doneFiles: Int, totalFiles: Int,
                                doneBytes: Long, totalBytes: Long,
                                accountLabel: String): String =
    pickerBytePercent(doneBytes, totalBytes)?.let {
        "Menyalin $it% · $doneFiles dari $totalFiles file " +
            "untuk $accountLabel…" }
        ?: pickerProgressLabel(doneFiles, totalFiles, accountLabel)
/** Loop7 label status diturunkan dari keadaan gerbang saat itu
 *  juga (event-driven, tanpa polling): timeout != flap !=
 *  memverifikasi, anti-flap tidak menahan label lama. */
fun exitGateStatusLabel(accountLabel: String, state: String,
                        timedOut: Boolean,
                        flapping: Boolean): String = when {
    timedOut -> exitGateTimeoutLabel(accountLabel)
    flapping -> exitGateFlapLabel(accountLabel)
    state == "memverifikasi" -> skeletonGateWaitLabel(accountLabel)
    state == "terbuka" -> "$accountLabel tersambung."
    else -> exitGateBanner(accountLabel)
}
/** Loop7 single-flight terikat akun+generasi: hasil verifikasi
 *  akun/generasi lama tidak membuka gerbang akun baru. */
fun exitGateSingleFlightKey(accountId: String,
                            generation: Int): String =
    "$accountId#$generation"
fun exitGateResultForKey(resultKey: String,
                         currentKey: String): Boolean =
    resultKey.isNotBlank() && resultKey == currentKey

/** Loop8 picker MB manusia dari sumber hitungan sama dgn persen:
 *  <1MB KB bulat, selain itu MB satu desimal koma. */
fun pickerSizeLabel(bytes: Long): String {
    val b = bytes.coerceAtLeast(0)
    if (b < 1_048_576) return "${(b + 512) / 1024} KB"
    val tenth = (b * 10 + 524_288) / 1_048_576
    return "${tenth / 10},${tenth % 10} MB"
}
fun pickerCombinedProgressLabelMb(doneFiles: Int, totalFiles: Int,
                                doneBytes: Long, totalBytes: Long,
                                accountLabel: String): String =
    pickerBytePercent(doneBytes, totalBytes)?.let {
        "Menyalin $it% · $doneFiles dari $totalFiles file · " +
            "${pickerSizeLabel(doneBytes)} dari " +
            "${pickerSizeLabel(totalBytes)} untuk $accountLabel…" }
        ?: pickerProgressLabel(doneFiles, totalFiles, accountLabel)
/** Loop8 retry avatar/kuota/download satu pintu: izin hanya
 *  bila gerbang terbuka + kunci akun+generasi masih sama saat
 *  dispatch DAN saat hasil tiba (retry terjadwal/hasil lama
 *  sesudah kunci/pindah akun dibuang, bukan fallback). */
fun retryGatePermit(channel: String, permitKey: String,
                    currentKey: String,
                    gateOpen: Boolean): Boolean =
    channel in listOf("avatar", "kuota", "download") &&
        gateOpen && exitGateResultForKey(permitKey, currentKey)
fun retryGatePriority(channel: String): Int = when (channel) {
    "download" -> 1; "kuota" -> 2; "avatar" -> 3; else -> 9 }
/** Loop8 banner fokus balik nyata hanya bila fokus sebelumnya
 *  di banner/kartu yang hilang; di tempat lain jangan dicuri. */
fun bannerFocusShouldSteal(prevFocusGoneOrBanner: Boolean,
                           bannerVisible: Boolean): Boolean =
    prevFocusGoneOrBanner && bannerVisible
/** Loop8 posisi WebView TalkBack: pulihkan hanya akun+chat
 *  sama + halaman stabil; ragu = fallback judul akun, bukan
 *  tebakan konteks. Umumkan tersambung sekali sesudah mendarat. */
fun webViewPositionRestore(accountId: String, chatId: String,
                           savedAccountId: String,
                           savedChatId: String,
                           pageStable: Boolean): String =
    if (pageStable && accountId.isNotBlank() &&
            accountId == savedAccountId && chatId.isNotBlank() &&
            chatId == savedChatId) "pulihkan" else "judul"
fun connectedAnnounceOnceLabel(accountLabel: String): String =
    "$accountLabel tersambung lagi."
/** Loop8 anti-flap: keadaan akhir menetap wajib diumumkan
 *  sekali, tidak ditelan jendela anti-flap. */
fun flapFinalAnnounceLabel(accountLabel: String,
                           connected: Boolean,
                           cause: String): String =
    if (connected) connectedAnnounceOnceLabel(accountLabel)
    else "$accountLabel masih terputus: $cause. Coba lagi tersedia."

/** Loop9 dedupe retry: kunci akun+sebab+generasi; pemicu
 *  duplikat tidak bikin antrean/pengumuman/label baru. */
fun retryDedupeKey(accountId: String, cause: String,
                   generation: Int): String =
    lengthPrefixed(listOf(accountId, cause, generation.toString()))
/** Loop9 label antre statis (tanpa timer/tick): kanal dedupe
 *  urut prioritas loop8, teks satu baris slot status sama. */
fun retryQueueLabel(accountLabel: String,
                    channels: List<String>): String {
    val names = channels.distinct()
        .sortedBy { retryGatePriority(it) }.map { when (it) {
            "download" -> "unduhan"; "kuota" -> "kuota"
            "avatar" -> "avatar"; else -> it } }
    if (names.isEmpty()) return ""
    return "$accountLabel menunggu exit terverifikasi. " +
        "Antre: ${names.joinToString(", ")}."
}
fun retryWaitPositionLabel(position: Int, total: Int): String =
    if (total <= 1) "Menunggu giliran"
    else "Menunggu giliran • ${position.coerceIn(1, total)} " +
        "dari $total"
/** Loop9 banner fokus view sendiri: satu simpul TalkBack,
 *  label persis jumlah + posisi berikutnya. */
fun bannerFocusLabel(problemCount: Int, position: Int,
                     total: Int): String =
    "⚠ $problemCount akun putus. Lihat berikutnya, " +
        "${position.coerceAtLeast(1)} dari ${total.coerceAtLeast(1)}."
/** Loop9 redirect/resume download: tiap hop izin ulang
 *  akun+generasi + https; resume lintas generasi ditolak. */
fun redirectGatePermit(permitKey: String, currentKey: String,
                       gateOpen: Boolean,
                       targetHttps: Boolean): Boolean =
    targetHttps && retryGatePermit("download", permitKey,
        currentKey, gateOpen)
/** Loop9 judul cache event navigasi: bawa umur, bukan
 *  keadaan sekarang, tanpa polling JS. */
fun titleCacheLabel(accountLabel: String, title: String,
                    ageMs: Long): String {
    val clean = title.trim().take(80)
    if (clean.isBlank()) return accountLabel
    val age = when {
        ageMs < 60_000 -> "baru saja"
        ageMs < 3_600_000 -> "${ageMs / 60_000} menit lalu"
        else -> "${ageMs / 3_600_000} jam lalu" }
    return "$accountLabel, $clean, $age."
}
fun webViewReturnLabel(accountLabel: String,
                       restored: Boolean): String =
    if (restored) "$accountLabel tersambung lagi, " +
        "kembali ke posisi sebelumnya."
    else connectedAnnounceOnceLabel(accountLabel)


/** Loop10 antre retry prioritas nyata lintas kanal + aging:
 *  download>kuota>avatar, menunggu >=60dtk naik satu tingkat
 *  (maks tingkat download) biar kanal rendah tidak kelaparan.
 *  Urutan tampil = urutan dispatch; label posisi dihitung saat
 *  fokus/dispatch, tidak disimpan basi. */
fun retryQueueOrder(items: List<Pair<String, Long>>): List<String> =
    items.distinctBy { it.first }.sortedWith(
        compareBy<Pair<String, Long>> {
            maxOf(1, retryGatePriority(it.first) -
                (it.second.coerceAtLeast(0) / 60_000).toInt())
        }.thenByDescending { it.second }
            .thenBy { retryGatePriority(it.first) })
        .map { it.first }
/** Loop10 dispatch antre dicek ulang saat jalan (bukan saat
 *  masuk antre): akun/generasi/gate berubah = tidak keluar. */
fun retryDispatchPermit(channel: String, permitKey: String,
                        currentKey: String, gateOpen: Boolean,
                        stillQueued: Boolean): Boolean =
    stillQueued && retryGatePermit(channel, permitKey,
        currentKey, gateOpen)
fun retryQueueCancelLabel(accountLabel: String): String =
    "Antrean $accountLabel dibatalkan. Akun lain tetap " +
    "berjalan. Halaman, avatar, dan kuota tidak dimuat ulang."
fun cardWaitLabel(position: Int, total: Int,
                  active: Boolean): String =
    if (active) "Memverifikasi exit…"
    else retryWaitPositionLabel(position, total)
/** Loop10 audit DNS/rute native: akun proxy/strict hanya lewat
 *  proxy akun saat gate terbuka; direct hanya akun tanpa proxy
 *  non-strict pilihan user, atau updater app tanpa data akun.
 *  Selain itu tahan (nol DNS resolver asli). */
fun nativeRequestRoute(path: String, accountType: String,
                       strict: Boolean, gateOpen: Boolean): String =
    when {
        path == "updater" -> "direct-app"
        accountType == "none" && !strict -> "direct-pilihan"
        accountType != "none" && gateOpen -> "proxy"
        else -> "tahan"
    }
/** Loop10 SW registrasi lama dibersihkan saat identitas/exit
 *  berganti; selama gate tutup fetch/update SW tetap 503. */
fun serviceWorkerCleanupOn(event: String): Boolean =
    event in setOf("logout", "login-ulang", "ganti-akun",
        "hapus-akun", "ganti-exit", "impor-cookie")
fun sessionPreparingLabel(accountLabel: String): String =
    switchSkeletonLabel(accountLabel)
/** Loop10 jangkar semantik tanpa isi pesan: peran+hash nama+
 *  akun+chat+generasi cocok semua + halaman stabil, selain
 *  itu fallback judul (ragu = judul, bukan tebakan). */
fun semanticAnchorRestore(accountId: String, chatId: String,
                          generation: Int, savedAccountId: String,
                          savedChatId: String, savedGeneration: Int,
                          role: String, nameHash: String,
                          pageStable: Boolean): String =
    if (pageStable && accountId.isNotBlank() &&
            accountId == savedAccountId && chatId.isNotBlank() &&
            chatId == savedChatId && generation == savedGeneration &&
            role.isNotBlank() && nameHash.isNotBlank())
        "jangkar" else "judul"
/** Loop10 umumkan tersambung hanya sesudah fokus mendarat
 *  (atau batas waktu habis), sekali saja dari jalur mana pun. */
fun connectedAnnounceAfterFocus(accountLabel: String,
                                focusLanded: Boolean,
                                timedOut: Boolean,
                                restored: Boolean,
                                alreadyAnnounced: Boolean): String? =
    if (alreadyAnnounced || (!focusLanded && !timedOut)) null
    else webViewReturnLabel(accountLabel, restored)

/** Loop11 pill menunggu TERLIHAT di baris status kartu yang
 *  sudah ada (bukan baris baru): visual 28dp non-interaktif,
 *  kartu/urutan tidak pindah, anti-scroll 6 akun utuh.
 *  Batal antre tetap di menu/detail (target sentuh 48dp). */
fun waitPillLabel(position: Int, total: Int,
                  active: Boolean): String =
    "⏳ " + cardWaitLabel(position, total, active)
fun waitPillHeightDp(): Int = 28
/** Loop11 SW cleanup harus TERverifikasi sebelum load akun
 *  baru: pending=tunggu (skeleton Menyiapkan sesi), timeout/
 *  gagal=kunci dgn sebab manusia, bersih=buka. Tanpa polling:
 *  event selesai Promise JS saja. */
fun swCleanupGate(pending: Boolean, verified: Boolean,
                  timedOut: Boolean): String = when {
    verified -> "buka"
    timedOut -> "kunci"
    pending -> "tunggu"
    else -> "buka"
}
fun sessionNotReadyLabel(accountLabel: String): String =
    "Sesi $accountLabel belum siap. $accountLabel belum " +
    "dibuka agar sesi akun lain tidak tercampur."
/** Loop11 audit direct: updater TIDAK cek otomatis di
 *  background (direct diam = bocor IP asli+waktu pakai);
 *  hanya manual ketukan user, tanpa data akun, label jujur.
 *  PathTest hanya ketukan user lewat exit akun; log rute
 *  teredaksi (tanpa IP/host/proxy). */
fun updaterRoute(manual: Boolean): String =
    if (manual) "direct-app-manual" else "tahan-manual"
fun updaterRouteLabel(): String =
    "cek update jalur app langsung, tanpa data akun"
fun routeLogLabel(path: String, ok: Boolean): String =
    if (ok) "$path exit terverifikasi (rute akun, teredaksi)"
    else "$path gagal tertutup, tidak fallback direct"

/** Loop12 PathTest direct DIHAPUS dari jalur rilis: akun
 *  tanpa proxy (ketat maupun tidak) tidak dites direct —
 *  server tujuan melihat IP asli dan hasil direct bukan
 *  bukti exit akun. Hanya akun proxy lewat exit-nya. */
fun pathTestRoute(accountType: String, strict: Boolean): String =
    when {
        accountType != "none" -> "proxy"
        strict -> "tahan-ketat"
        else -> "tahan-direct"
    }
fun pathTestDirectLabel(accountLabel: String): String =
    "Tes jalur langsung $accountLabel tidak dijalankan. " +
    "Hasil tes langsung tidak memverifikasi exit akun mana pun."
/** Loop12 updater TIDAK lewat proxy akun (mengikat update ke
 *  akun aktif + gagal saat exit mati): manual jalur app
 *  langsung berlabel saja, gagal = berhenti, tidak pindah
 *  jalur diam-diam. Progres diumumkan tonggak saja. */
fun updaterFailLabel(): String =
    "Update belum bisa diperiksa lewat jalur app langsung. " +
    "Tidak ada jalur lain yang dipakai."
fun updaterProgressMilestone(pct: Int, announced: Int): Int =
    listOf(100, 50, 0).firstOrNull { pct >= it && it > announced } ?: -1
/** Loop12 antre bersama lintas slot/akun: dedupe akun+kanal,
 *  cap 3 kanal per akun (satu akun tidak monopoli), urutan
 *  prioritas+aging 60dtk sama retryQueueOrder, seri stabil
 *  akun+kanal. Dispatch tetap dicek ulang akun+generasi+gate
 *  (retryDispatchPermit); item logout/ganti akun dibuang
 *  pemanggil. Pengumuman dedupe akun+sebab+generasi. */
fun sharedQueueOrder(
    items: List<Triple<String, String, Long>>
): List<Pair<String, String>> {
    val perAccount = mutableMapOf<String, Int>()
    return items.distinctBy { it.first to it.second }
        .sortedWith(compareBy<Triple<String, String, Long>> {
            maxOf(1, retryGatePriority(it.second) -
                (it.third.coerceAtLeast(0) / 60_000).toInt())
        }.thenByDescending { it.third }
            .thenBy { it.first }.thenBy { it.second })
        .filter { (perAccount.merge(it.first, 1, Int::plus) ?: 1) <= 3 }
        .map { it.first to it.second }
}
fun queueAnnounceKey(accountId: String, cause: String,
                     generation: Int): String =
    retryDedupeKey(accountId, cause, generation)

/** Loop13 dispatch antre bersama dicek ulang saat jalan:
 *  item akun lain (logout/ganti akun), generasi basi, gate
 *  tutup, sudah dibatalkan, atau lewat cap 3 kanal/akun
 *  tidak pernah keluar. Slot beda proses: registry lintas
 *  proses belum ada, jadi izin ini dipakai dispatch slot
 *  pemilik item; label gabungan tidak diklaim. */
fun sharedQueueDispatchPermit(
    itemAccountId: String, itemGeneration: Int,
    currentAccountId: String, currentGeneration: Int,
    gateOpen: Boolean, stillQueued: Boolean,
    queuedForAccount: Int): Boolean =
    itemAccountId.isNotBlank() &&
        itemAccountId == currentAccountId &&
        itemGeneration == currentGeneration &&
        gateOpen && stillQueued &&
        queuedForAccount in 1..3
/** Loop13 pill menunggu tumbuh di slot status sendiri saat
 *  font besar: 28dp normal, 32dp font >1,15; kartu/urutan
 *  tidak pindah, teks tidak terpotong fixed-height. */
fun waitPillHeightDp(fontScale: Float): Int =
    if (fontScale > 1.15f) 32 else 28
/** Loop13 batal updater atomik: berhenti nyata, parsial
 *  dibuang, tidak ada resume/installer tanpa ketukan baru,
 *  tidak pindah jalur. */
fun updaterCancelLabel(): String = "Batalkan unduhan"
fun updaterCancelledLabel(): String =
    "Unduhan update dibatalkan. Versi sekarang tetap " +
    "dipakai. Tidak ada jalur lain yang dipakai."
fun updaterCancelRequestedLabel(): String =
    "Membatalkan unduhan update…"
/** Loop13 ringkasan PathTest sekali, tanpa IP/rute/exit:
 *  cukup lolos/gagal/tidak dijalankan + sebab kelasnya,
 *  aman dibaca TalkBack/disalin, status kartu tak berubah
 *  gara-gara ringkasan ini. */
fun pathTestSummaryLabel(accountLabel: String,
                         state: String): String = when (state) {
    "lolos" -> "Tes jalur $accountLabel selesai: lolos, " +
        "exit terverifikasi lewat rute akun."
    "tidak-dijalankan" -> pathTestDirectLabel(accountLabel)
    else -> "Tes jalur $accountLabel selesai: gagal, " +
        "proxy gagal, tidak fallback direct."
}

/** Loop14 registry antre lintas proses DITOLAK: slot beda
 *  proses (:slotN), file/IPC bersama = lock basi sesudah
 *  proses mati + permukaan palsu. Antre jujur per-slot;
 *  label gabungan/posisi hanya bila registry nyata ada. */
fun queueScopeHonestLabel(crossProcessRegistry: Boolean,
                          position: Int, total: Int): String =
    if (crossProcessRegistry)
        retryWaitPositionLabel(position, total)
    else "Menunggu di slot ini"
fun queueScopeTalkBackLabel(crossProcessRegistry: Boolean,
                            position: Int, total: Int): String =
    if (crossProcessRegistry)
        retryWaitPositionLabel(position, total)
    else "Menunggu giliran di slot ini, antre per slot " +
        "bukan gabungan"
/** Loop14 pill angka lebar tetap: lebar minimum dipesan
 *  dari digit total + font besar, posisi berubah pill
 *  tidak melebar-menyempit, kartu tidak pindah. */
fun waitPillMinWidthDp(total: Int, fontScale: Float): Int {
    val digits = total.coerceAtLeast(1).toString().length
    val base = if (fontScale > 1.15f) 176 else 152
    return base + (digits - 1) * 16
}
/** Loop14 batal updater satu pengumuman: permukaan mana
 *  pun (banner/Pengaturan) kunci unduhan sama, batal
 *  kedua diam; fokus balik tombol pembuka, gagal fokus
 *  judul gagal. */
fun updaterCancelAnnounceKey(version: String): String =
    "updater-cancel:$version"
fun updaterTerminalFocus(cancelled: Boolean,
                         opener: String): String =
    if (cancelled) opener else "judul-gagal"
/** Loop14 baris hasil PathTest 48dp permukaan tes (bukan
 *  slot status kartu), satu simpul tanpa IP/rute/exit,
 *  log liveRegion mati terbaca saat difokus saja. */
fun pathTestResultRowDp(): Int = 48
/** Loop15 batal updater semua tahap: state terminal batal
 *  menang race konek/unduh/hash/rename, parsial/APK yatim
 *  dibuang, installer tidak dibuka. Wording pengguna tanpa
 *  istilah tahap; hash/rename jujur menunggu tahap selesai
 *  (cek batal tiap potongan hash di Updater). */
fun updaterCancelStageWins(stage: String): Boolean =
    stage in listOf("konek", "unduh", "hash", "rename")
fun updaterCancelStageLabel(stage: String): String =
    if (stage == "hash" || stage == "rename")
        "Membatalkan sesudah tahap ini selesai…"
    else updaterCancelRequestedLabel()
/** Loop15 pengumuman antre satu pintu queueAnnounceKey:
 *  label per slot boleh beda, liveRegion hanya teks ini
 *  (mulai/selesai/gagal final), slot lain diam. */
fun queueAnnounceLabel(accountLabel: String, phase: String,
                       cause: String = ""): String = when (phase) {
    "mulai" -> "Retry $accountLabel mulai"
    "selesai" -> "$accountLabel tersambung lagi"
    "gagal" -> "$accountLabel gagal tersambung" +
        if (cause.isBlank()) "" else ", $cause"
    else -> ""
}
/** Loop15 pill semantics gabung label kartu, bukan simpul
 *  TalkBack terpisah; tetap jujur per-slot, posisi gabungan
 *  tidak diklaim selama registry lintas proses ditolak. */
fun waitPillCardSemanticsLabel(accountLabel: String,
                               crossProcessRegistry: Boolean,
                               position: Int, total: Int): String =
    "$accountLabel, " + queueScopeTalkBackLabel(
        crossProcessRegistry, position, total)
/** Loop15 pindah cepat: skeleton identitas tujuan seketika
 *  (nama tujuan, bukan frame akun lama/hitam polos), fade
 *  maks 150ms, kurangi-gerak = seketika. */
fun switchSkeletonLabel(accountLabel: String): String =
    "Menyiapkan sesi $accountLabel…"
fun switchFadeMs(reducedMotion: Boolean): Int =
    if (reducedMotion) 0 else 150
/** Loop15 foreground lawan download slot lain: load
 *  foreground tidak antre di belakang download, download
 *  pause sesaat lalu lanjut (aging cegah kelaparan).
 *  Verifikasi exit jalur prioritas terbatas maks 2 bersamaan,
 *  tidak memotong socket download, tidak lewati gerbang. */
fun foregroundDownloadAction(foregroundLoading: Boolean,
                             downloadRunning: Boolean): String =
    if (foregroundLoading && downloadRunning) "pause-download"
    else if (downloadRunning) "lanjut-download" else "idle"
fun exitVerifyLanePermit(activeVerifications: Int): Boolean =
    activeVerifications in 0..1

/** Loop16 jalur verifikasi exit maks 2, satu dicadangkan
 *  foreground: background hanya jalan bila jalur kosong,
 *  foreground boleh pakai jalur kedua. Permit wajib dilepas
 *  di semua terminal (sukses/gagal/timeout/batal/basi),
 *  kalau tidak gerbang macet permanen. Batas ini per proses;
 *  slot :slotN beda proses, label global tidak diklaim. */
fun exitVerifyLanePermitFor(activeVerifications: Int,
                            foreground: Boolean): Boolean =
    if (foreground) exitVerifyLanePermit(activeVerifications)
    else activeVerifications == 0
fun exitVerifyPermitRelease(stage: String): Boolean =
    stage in listOf("sukses", "gagal", "timeout", "batal",
        "generasi-basi", "destroy")
fun exitVerifyWaitLabel(accountLabel: String): String =
    // Loop17 batas global lintas proses belum nyata:
    // label per-slot jujur, jangan klaim giliran global.
    "$accountLabel menunggu di slot ini"
fun exitVerifyRunningLabel(accountLabel: String): String =
    "Memeriksa exit $accountLabel, maks 8 detik"
/** Loop16 pause download demi foreground: hanya yang bisa
 *  resume (Accept-Ranges), hysteresis 300ms sebelum pause
 *  + 500ms tenang sebelum resume anti-flap switch cepat.
 *  Tidak resumable = lanjut, jangan unduh ulang dari nol. */
fun downloadPauseDecision(foregroundLoading: Boolean,
                          resumable: Boolean,
                          foregroundMs: Long,
                          paused: Boolean,
                          foregroundIdleMs: Long): String = when {
    !resumable -> "lanjut-tidak-resumable"
    foregroundLoading && foregroundMs >= 300 -> "pause"
    paused && foregroundIdleMs < 500 -> "pause"
    paused -> "resume"
    else -> "lanjut"
}
/** Resume izin ulang akun+generasi+gerbang: berubah = batal,
 *  bukan lanjut socket lama lintas exit/akun. */
fun downloadResumeAllowed(sameAccount: Boolean,
                          sameGeneration: Boolean,
                          gateAllows: Boolean): Boolean =
    sameAccount && sameGeneration && gateAllows
fun downloadPauseLabel(accountLabel: String,
                       foregroundLabel: String): String =
    "Download $accountLabel dijeda agar halaman " +
        "$foregroundLabel dimuat. Lanjut otomatis sesudahnya."
fun downloadResumeLabel(accountLabel: String): String =
    "Download $accountLabel dilanjutkan."
fun downloadPauseButtonLabel(paused: Boolean): String =
    if (paused) "Lanjutkan unduhan" else "Jeda unduhan"
/** Loop16 fokus balik berantai satu lompatan: pembuka ->
 *  banner -> judul, berhenti di yang masih ada, umumkan
 *  sekali sesudah mendarat/timeout, tidak muter balik. */
fun focusChainTarget(openerExists: Boolean,
                     bannerExists: Boolean): String = when {
    openerExists -> "pembuka"
    bannerExists -> "banner"
    else -> "judul"
}
fun announceAfterFocusLanded(focusLanded: Boolean,
                             timedOut: Boolean,
                             alreadyAnnounced: Boolean): Boolean =
    !alreadyAnnounced && (focusLanded || timedOut)
fun pathTestCloseFocus(openerExists: Boolean): String =
    if (openerExists) "pembuka" else "judul"

/** Loop17 jeda manual menang atas otomatis: dispatcher
 *  tidak pernah melanjutkan jeda manual, label beda.
 *  Lanjut manual saat foreground sibuk = antre giliran,
 *  bukan menabrak prioritas, bukan diam. */
fun downloadManualPauseLabel(accountLabel: String): String =
    "Download $accountLabel dijeda olehmu. " +
        "Tidak lanjut otomatis."
fun downloadResumeQueueLabel(accountLabel: String): String =
    "Download $accountLabel menunggu giliran lanjut."
fun downloadPauseOwner(manualPaused: Boolean,
                       autoPaused: Boolean): String = when {
    manualPaused -> "manual"
    autoPaused -> "otomatis"
    else -> "jalan"
}
/** Aging jeda otomatis >=5 menit: tawarkan lanjut/batal,
 *  parsial tidak dihapus/dibatalkan diam-diam. Jeda
 *  manual tidak kena aging, keputusan pengguna. */
fun downloadPauseAgingAction(manualPaused: Boolean,
                             pausedMs: Long): String = when {
    manualPaused -> "tetap-manual"
    pausedMs >= 300_000L -> "tawarkan-lanjut-batal"
    else -> "tunggu"
}
/** MB satu desimal koma, tabular di UI; TalkBack satuan
 *  dieja + persen, liveRegion tonggak saja. */
fun downloadMbLabel(doneBytes: Long, totalBytes: Long): String {
    fun mb(b: Long): String {
        val v = b.coerceAtLeast(0L) * 10L / 1048576L
        return "${v / 10},${v % 10}"
    }
    return if (totalBytes > 0)
        "${mb(doneBytes)} dari ${mb(totalBytes)} MB"
    else "${mb(doneBytes)} MB"
}
fun downloadMbTalkBackLabel(doneBytes: Long,
                            totalBytes: Long): String =
    if (totalBytes > 0) downloadMbLabel(doneBytes, totalBytes)
        .replace(" MB", " megabita") +
        ", ${(doneBytes.coerceAtLeast(0L) * 100L /
            totalBytes).coerceIn(0L, 100L)}%"
    else downloadMbLabel(doneBytes, totalBytes)
        .replace(" MB", " megabita")
fun downloadPausedStateLabel(paused: Boolean,
                             manualPaused: Boolean): String =
    when {
        manualPaused -> "dijeda olehmu"
        paused -> "dijeda"
        else -> "sedang berjalan"
    }
/** Permit verifikasi: release idempotent per generasi
 *  (terminal mana pun menang, lepas sekali), hanya di
 *  memori — tersimpan/restart = tidak berlaku, jangan
 *  fail-open membuka gerbang tanpa verifikasi baru. */
fun exitVerifyPermitReleaseOnce(alreadyReleased: Boolean,
                                stage: String): Boolean =
    !alreadyReleased && exitVerifyPermitRelease(stage)
fun exitVerifyPermitValid(sameProcessGeneration: Boolean,
                          persisted: Boolean): Boolean =
    sameProcessGeneration && !persisted
/** Probe verifikasi wajib DNS jarak jauh lewat proxy;
 *  tanpa proxy = blokir, resolver asli tidak melihat. */
fun exitProbeDnsMode(proxyConfigured: Boolean): String =
    if (proxyConfigured) "dns-jarak-jauh-lewat-proxy"
    else "blokir-tanpa-proxy"
/** Antre dispatcher basi dibuang saat dispatch (logout/
 *  ganti akun/generasi), bukan dijalankan lalu dibuang. */
fun dispatchQueueItemAllowed(itemAccountId: String,
                             currentAccountId: String,
                             sameGeneration: Boolean,
                             loggedIn: Boolean): Boolean =
    loggedIn && sameGeneration &&
        itemAccountId == currentAccountId
/** Umumkan sesudah fokus: token sekali pakai, callback
 *  mendarat vs timeout berlomba yang pertama menang. */
fun announceTokenClaim(alreadyClaimed: Boolean): Boolean =
    !alreadyClaimed
/** Target rantai fokus basi (akun/layar/generasi lama)
 *  dibuang, lanjut banner lalu judul, tidak muter. */
fun focusChainTargetValidated(openerExists: Boolean,
                              openerCurrent: Boolean,
                              bannerExists: Boolean): String =
    focusChainTarget(openerExists && openerCurrent,
        bannerExists)

/** Loop18 tombol jeda satu slot lebar kunci label
 *  terpanjang; aging kedaluwarsa label unduh ulang
 *  sebelum ketuk, MB tidak balik nol diam-diam. */
fun downloadPauseButtonWidthLabel(): String =
    "Lanjutkan unduhan"
fun downloadPauseButtonStateLabel(state: String): String =
    when (state) {
        "kedaluwarsa" -> "Unduh ulang"
        "dijeda" -> "Lanjutkan unduhan"
        else -> "Jeda unduhan" }
fun downloadAgingExpiredLabel(accountLabel: String): String =
    "Download $accountLabel dijeda lama dan harus " +
        "diunduh ulang dari awal."
fun downloadAgingExpiredShortLabel(): String =
    "Jeda kedaluwarsa • unduh ulang diperlukan"
fun downloadPauseAgingMinutesLabel(pausedMs: Long): String =
    if (pausedMs >= 60_000L)
        "dijeda ${pausedMs / 60_000L} menit" else ""
/** Antre basi: latar diam, aksi pengguna berpesan. */
fun dispatchStaleLabel(channel: String,
                       accountLabel: String): String =
    if (channel == "download")
        "Download $accountLabel dibatalkan karena sesi " +
            "$accountLabel berakhir. Login ulang untuk " +
            "mengunduh lagi."
    else ""
/** Token umumkan terikat kejadian+akun+generasi. */
fun announceTokenKey(event: String, accountId: String,
                     generation: Int): String =
    "$event:$accountId:$generation"

/** Loop19 permit CAS terminal eksplisit: transisi pertama
 *  dari "jalan" ke terminal menang, terminal lain sesudahnya
 *  kalah dan tidak mengubah state/melepas permit lagi.
 *  Wiring memakai compareAndSet, helper ini kontraknya. */
fun exitVerifyPermitNextState(current: String,
                              stage: String): String =
    if (current != "jalan") current
    else if (exitVerifyPermitRelease(stage)) stage
    else current
fun exitVerifyPermitCasWon(current: String,
                           stage: String): Boolean =
    exitVerifyPermitNextState(current, stage) != current
/** Loop19 token umumkan bounded: hidup melewati jendela
 *  fokus/timeout (30dtk), dibersihkan saat klaim berikutnya
 *  (tanpa timer/polling), set dibatasi buang tertua. Token
 *  belum kedaluwarsa tidak dibuang agresif. */
fun announceTokenExpired(claimedAtMs: Long, nowMs: Long,
                         windowMs: Long = 30_000L): Boolean =
    nowMs - claimedAtMs >= windowMs
fun announceTokenPrune(claimedAt: Map<String, Long>,
                       nowMs: Long,
                       maxKeys: Int = 32): Map<String, Long> {
    val live = claimedAt.filterValues {
        !announceTokenExpired(it, nowMs) }
    if (live.size <= maxKeys) return live
    return live.entries.sortedByDescending { it.value }
        .take(maxKeys).associate { it.key to it.value }
}
/** Loop19 bar unduhan in-app satu slot aksi: label baris
 *  tetap, MB parsial lama + biaya unduh ulang penuh tampil
 *  SEBELUM ketuk (bukan reset diam sesudah ketuk); sesudah
 *  ketuk Unduh ulang MB mulai 0,0 jujur. */
fun downloadInAppAction(state: String): String = when (state) {
    "jalan" -> "jeda"
    "dijeda" -> "lanjut"
    "kedaluwarsa" -> "unduh-ulang"
    else -> "diam" }
fun downloadInAppBarLabel(state: String, accountLabel: String,
                          doneBytes: Long,
                          totalBytes: Long,
                          otherCount: Int = 0): String =
    (when (state) {
    "kedaluwarsa" -> downloadAgingExpiredShortLabel() +
        " • parsial " + downloadMbLabel(doneBytes, totalBytes) +
        " • unduh ulang penuh " +
        downloadMbLabel(totalBytes, totalBytes)
    "dijeda" -> "Unduhan $accountLabel dijeda • " +
        downloadMbLabel(doneBytes, totalBytes)
    "membatalkan" -> "Membatalkan unduhan $accountLabel… • " +
        downloadMbLabel(doneBytes, totalBytes)
    "mengunduh-ulang" -> "Mengunduh ulang $accountLabel • " +
        downloadMbLabel(0L, totalBytes)
    else -> "Mengunduh $accountLabel • " +
        downloadMbLabel(doneBytes, totalBytes) }) +
        downloadBarOtherLabel(otherCount)
fun downloadInAppSemanticsLabel(state: String,
                                accountLabel: String,
                                doneBytes: Long,
                                totalBytes: Long,
                                pausedMs: Long,
                                otherCount: Int = 0): String {
    val aging = downloadPauseAgingMinutesLabel(pausedMs)
    return downloadPauseButtonStateLabel(state) + ", " +
        downloadInAppBarLabel(state, accountLabel,
            doneBytes, totalBytes, otherCount)
            .replace(" MB", " megabita") +
        if (aging.isBlank()) "" else ", $aging" }

/** Loop20 final satu bar multi-job jujur: bar tetap satu
 *  (anti-scroll), job lain disebut hitungannya, detail +
 *  batal per job tetap di notifikasi per job. Batal user
 *  (bar/notifikasi) selalu membunuh restart aging pending;
 *  restart hanya jalan tanpa batal user. Tombol mati saat
 *  membatalkan, jeda mati saat tidak ada aksi jeda. */
fun downloadBarOtherLabel(otherCount: Int): String = when {
    otherCount <= 0 -> ""
    otherCount == 1 -> " • 1 unduhan lain"
    else -> " • $otherCount unduhan lain" }
fun downloadOtherActiveCount(activeIds: Set<Int>,
                             shownId: Int): Int =
    activeIds.count { it != shownId }
fun downloadRestartAfterCancel(restartPending: Boolean,
                               userCancelled: Boolean): Boolean =
    restartPending && !userCancelled
fun downloadPauseEnabled(state: String): Boolean =
    downloadInAppAction(state) != "diam"
fun downloadCancelEnabled(state: String): Boolean =
    state.isNotBlank() && state != "membatalkan"


/** 0.7.0.0.10 cache agresif: slider user menang. Cap RAM/PSS/
 *  cold-start/power-save tidak lagi menjepit eviksi; slider
 *  hanya dijepit jumlah akun nyata + proses slot tersedia. */
fun aggressiveCacheMax(stored: Int, accountCount: Int): Int =
    aggressiveCacheMax(stored.toLong(), accountCount)
fun aggressiveCacheMax(stored: Long, accountCount: Int): Int {
    val cap = maxOf(SLOT_CACHE_MIN,
        minOf(accountCount.coerceAtLeast(0), SLOT_PROCESS_MAX))
    return stored.coerceIn(SLOT_CACHE_MIN.toLong(), cap.toLong()).toInt()
}
/** Level trim Android tidak monoton lintas kategori:
 *  UI_HIDDEN=20/BACKGROUND=40/MODERATE=60 bukan memori rendah.
 *  Hanya COMPLETE=80 yang menurunkan cache ke 1 akun. */
fun trimEvictTarget(level: Int, aliveCount: Int,
                    sliderMax: Int = 0): Int {
    val n = aliveCount.coerceAtLeast(0)
    val base = when (level) {
        80 -> minOf(1, n)
        60 -> (n + 1) / 2
        else -> n
    }
    // Trim hormati slider user: tidak mengusir di bawah
    // pilihan slider (maks jumlah hidup).
    return maxOf(base, minOf(n, sliderMax.coerceAtLeast(0)))
}
/** Logout hanya path persis /logout|/signout|/sign-out
 *  (segmen utuh), bukan substring di query/chat. */
fun isLogoutPath(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#')
        .substringAfter("://", path0(url)).substringAfter('/', "")
    return path.split('/').any {
        it.lowercase() in setOf("logout", "signout", "sign-out") }
}
private fun path0(url: String): String = url
/** Slot mengusir diri hanya RUNNING_CRITICAL=15 di latar,
 *  tidak saat cek video / watch notifikasi sibuk jalan. */
fun slotTrimShouldFinish(level: Int, resumed: Boolean,
                         unlockRunning: Boolean,
                         busyWatch: Boolean): Boolean =
    false // trim15 tidak lagi finish slot (sesi/refresh)
/** Pulihkan assignment slot sesudah proses utama restart:
 *  hanya slot yang prosesnya masih hidup + akunnya masih ada. */
fun reconcileSlotAssignments(saved: Map<Int, String>,
                             aliveSlots: Set<Int>,
                             validAccountIds: Set<String>):
        Map<Int, String> {
    // Idempoten + satu akun satu slot: duplikat akun yang sama
    // (file rusak/balapan) menang slot terendah, sisanya dibuang
    // biar tidak bangkit lagi di reconcile berikutnya.
    val seen = mutableSetOf<String>()
    return saved.entries.sortedBy { it.key }.filter { (slot, id) ->
        slot in aliveSlots && id in validAccountIds &&
            slot in 0 until SLOT_PROCESS_MAX && seen.add(id)
    }.associate { it.key to it.value }
}
/** Notifikasi selesai per akun: sibuk -> idle/milestone di
 *  latar, sekali per siklus, anti-flap sibuk >= 8 detik. */
fun avatarBusyState(state: String?): Boolean =
    state in setOf("working", "making_something",
        "waiting_for_subagents")
fun avatarDoneState(state: String?): Boolean =
    state == "idle" || state == "milestone_level_up"
fun doneNotifyDecision(prev: String?, next: String?,
                       resumed: Boolean, enabled: Boolean,
                       permissionGranted: Boolean,
                       busyObservedMs: Long,
                       alreadyNotified: Boolean): Boolean =
    enabled && permissionGranted && !resumed &&
        !alreadyNotified && avatarBusyState(prev) &&
        avatarDoneState(next) && busyObservedMs >= 8_000L
fun doneNotifyId(accountId: String): Int =
    700_000 + (accountId.hashCode() and 0x3FFFF)
/** Tag notif unik per akun: ID int boleh tabrakan, pasangan
 *  (tag,id) tidak. Tap intent juga bawa data URI per akun. */
fun doneNotifyTag(accountId: String): String =
    "selesai:" + lengthPrefixed(listOf(accountId))
fun downloadNotifyTag(accountId: String, jobId: Int): String =
    "unduh:" + lengthPrefixed(listOf(accountId, jobId.toString()))
/** Kunci cooldown per akun+sebab, length-prefix (id/sebab berisi
 *  pemisah tidak tabrakan). Pemanggil pakai buat nama file. */
fun notifyCooldownKey(accountId: String, cause: String): String =
    "cooldown:" + lengthPrefixed(listOf(accountId, cause))
fun downloadActionValid(intentAccount: String?, jobAccount: String,
                        intentJob: Int, jobId: Int,
                        intentGen: Int, currentGen: Int): Boolean =
    intentAccount == jobAccount && intentJob == jobId &&
        intentGen == currentGen
/** Cache verifikasi exit: 15 menit, proxy sama persis (hash),
 *  belum pernah terverifikasi / hash beda = verifikasi penuh.
 *  Load tetap lewat forwarder fail-closed. */
const val EXIT_CACHE_TTL_MS = 15L * 60_000L
fun exitCacheValid(verifiedAtMs: Long, nowMs: Long,
                   savedProxyHash: String,
                   currentProxyHash: String,
                   verifiedElapsedMs: Long = -1L,
                   nowElapsedMs: Long = -1L): Boolean =
    verifiedAtMs > 0L && savedProxyHash.isNotBlank() &&
        savedProxyHash == currentProxyHash &&
        nowMs - verifiedAtMs in 0..EXIT_CACHE_TTL_MS &&
        // Monotonik wajib: cap elapsed hilang/<=0 (format lama),
        // jam dinding mundur/maju, reboot (elapsed reset) =
        // hangus, verifikasi ulang. Tidak ada jalur wall saja.
        verifiedElapsedMs > 0L && nowElapsedMs > 0L &&
        nowElapsedMs - verifiedElapsedMs in 0..EXIT_CACHE_TTL_MS
fun exitCacheAgeLabel(ageMs: Long): String = when {
    ageMs < 60_000L -> "exit terverifikasi baru saja"
    else -> "exit terverifikasi ${ageMs / 60_000L} mnt lalu" }

/** Anti beruntun notif selesai: milestone->sibuk->idle cepat
 *  tidak menembak dua kali dalam semenit. */
fun notifyCooldownOk(lastNotifyElapsedMs: Long,
                     nowElapsedMs: Long): Boolean =
    lastNotifyElapsedMs <= 0L ||
        nowElapsedMs - lastNotifyElapsedMs >= 60_000L
/** Satu baris sebab gagal di home, bahasa pengguna. */
fun homeFailLine(labels: List<String>, statuses: List<String?>,
                 exits: List<String?>): String? {
    val parts = labels.indices.mapNotNull { i ->
        val sebab = when {
            exits.getOrNull(i) in listOf("proxy gagal", "diblokir") ->
                "jalur internet gagal"
            statuses.getOrNull(i) == "Mati" -> "sesi berakhir"
            statuses.getOrNull(i) == "Captcha" -> "kena captcha"
            else -> null
        }
        sebab?.let { "${labels[i]} · $it" }
    }
    return parts.takeIf { it.isNotEmpty() }?.let {
        "⚠ " + it.joinToString(", ") }
}
fun cacheChipLabel(alive: Int, total: Int): String =
    if (total <= 0) "Belum ada akun"
    else "Siap tanpa muat ulang: " +
        "${alive.coerceIn(0, total)}/$total akun"
fun quotaChipLabel(label: String?, percentLeft: Int?,
                   ageLabel: String?): String =
    if (label == null || percentLeft == null)
        "Kuota semua akun: belum terbaca"
    else "Kuota terendah $label $percentLeft%" +
        (ageLabel?.let { " · $it" } ?: "")
fun addAccountDirty(label: String, proxy: String): Boolean =
    label.isNotBlank() || proxy.isNotBlank()

/** Loop2: saran aman HP ini (bukan clamp, slider tetap menang). */
fun recommendedCacheMax(accountCount: Int, totalMemGb: Double): Int =
    if (accountCount <= 0) 0 else minOf(accountCount,
        slotCacheRamCap(totalMemGb)).coerceAtLeast(SLOT_CACHE_MIN)
/** Kode HTTP -> bahasa manusia buat UI (log boleh teknis). */
fun humanHttpLabel(code: Int): String = when (code) {
    401, 403 -> "Server menolak, mungkin sesi berakhir atau kena batas"
    404 -> "Halaman tidak ditemukan"
    408, 504 -> "Server terlalu lama menjawab, coba lagi"
    429 -> "Terlalu sering meminta, tunggu sebentar"
    in 500..599 -> "Server sedang bermasalah, coba lagi nanti"
    else -> "Permintaan gagal ($code)"
}
/** Marker renderer v3: "v3" + length-prefix(slot, akun,
 *  generasi, pid, elapsed, tokenProses). Token proses = waktu
 *  mulai proses unik (starttime /proc), bukan PID saja: PID
 *  dipakai ulang proses lain tokennya beda. Hidup hanya bila
 *  slot+akun+generasi cocok, PID = proses slot sekarang,
 *  elapsed tidak dari masa depan (reboot = elapsed reset,
 *  marker lama elapsed-nya > sekarang), dan token bila ada
 *  cocok dengan token proses yang jalan. Marker v2 lama
 *  (tanpa token) tetap dibaca, tapi elapsed masa depan
 *  ditolak juga. Format lain/korup = tidak hidup. */
fun rendererMarkerPid(content: String?): Int? =
    rendererMarkerFields(content)?.getOrNull(3)?.toIntOrNull()
        ?.takeIf { it > 0 }
/** Field marker v3 (length-prefix) / v2 (pemisah |), null korup. */
fun rendererMarkerFields(content: String?): List<String>? {
    val text = content?.trim().orEmpty()
    if (text.isEmpty()) return null
    if (text.startsWith("v3")) {
        val fields = parseLengthPrefixed(text.removePrefix("v3"))
            ?: return null
        return fields.takeIf { it.size == 6 }
    }
    val parts = text.split("|")
    if (parts.size < 6 || parts[0] != "v2") return null
    // v2: v2|slot|akun|generasi|pid|elapsed -> token kosong.
    return listOf(parts[1], parts[2], parts[3], parts[4],
        parts[5], "")
}
fun rendererMarkerAlive(content: String?, slot: Int, accountId: String,
                        generation: Int, runningPid: Int?,
                        expectedToken: String? = null,
                        nowElapsedMs: Long = -1L): Boolean {
    val f = rendererMarkerFields(content) ?: return false
    val elapsed = f[4].toLongOrNull() ?: return false
    return runningPid != null && runningPid > 0 &&
        f[0].toIntOrNull() == slot && f[1] == accountId &&
        f[2].toIntOrNull() == generation &&
        f[3].toIntOrNull() == runningPid && elapsed > 0L &&
        (nowElapsedMs <= 0L || elapsed <= nowElapsedMs) &&
        // Token ada di marker + token proses diketahui: wajib
        // sama. Token kosong (penulis lama) = cek PID+elapsed.
        (f[5].isEmpty() || expectedToken.isNullOrEmpty() ||
            f[5] == expectedToken)
}
fun rendererMarkerText(slot: Int, accountId: String,
                       generation: Int, pid: Int, elapsedMs: Long,
                       processToken: String = ""): String =
    "v3" + lengthPrefixed(listOf(slot.toString(), accountId,
        generation.toString(), pid.toString(), elapsedMs.toString(),
        processToken))
/** Token proses dari isi /proc/<pid>/stat: field starttime
 *  (ke-22), unik per inkarnasi proses walau PID dipakai ulang.
 *  comm di kurung bisa berisi spasi/kurung: parse sesudah
 *  kurung tutup terakhir. Null = tidak terbaca/korup. */
fun processTokenFromStat(statContent: String?): String? {
    val rest = statContent?.substringAfterLast(')', "")
        ?.trim().orEmpty()
    if (rest.isEmpty()) return null
    // Sesudah comm: field 3.. ; starttime field 22 = indeks 19.
    val start = rest.split(Regex("\\s+")).getOrNull(19)
        ?.toLongOrNull()?.takeIf { it > 0L } ?: return null
    return start.toString()
}
/** Field hash length-prefix: "a|b"+"c" tidak tabrakan "a"+"b|c",
 *  field kosong ("0:") beda dari field hilang (tidak ada). */
fun lengthPrefixed(fields: List<String>): String =
    fields.joinToString("") { "${it.length}:${it}" }
/** Kebalikan lengthPrefixed, null bila korup/terpotong/sisa. */
fun parseLengthPrefixed(text: String): List<String>? {
    val out = mutableListOf<String>()
    var i = 0
    while (i < text.length) {
        val colon = text.indexOf(':', i)
        if (colon <= i) return null
        val len = text.substring(i, colon).toIntOrNull()
            ?.takeIf { it >= 0 } ?: return null
        val start = colon + 1
        if (start + len > text.length) return null
        out += text.substring(start, start + len)
        i = start + len
    }
    return out
}
/** Antre buka tertunda hanya jalan bila akun masih ada,
 *  generasi assignment sama, belum kedaluwarsa. */
fun pendingOpenStillValid(accountExists: Boolean,
                          generationMatches: Boolean,
                          expired: Boolean): Boolean =
    accountExists && generationMatches && !expired
/** Eviksi hormati protected mutlak (call/upload/draf/pin/cek
 *  video): semua terlindungi = tidak ada korban, cap boleh
 *  terlampaui sementara, label jujur di pemanggil. */
fun slotEvictIdsProtected(order: List<String>, current: String,
                          protected: Set<String>, max: Int): List<String> {
    val keep = mutableSetOf(current)
    keep += order.filter { it in protected }
    for (id in order.asReversed()) {
        if (keep.size >= max) break
        keep += id
    }
    return order.filter { it !in keep }
}
/** Protected tidak terbatas jumlah, tapi umurnya dibatasi:
 *  marker busy (call/upload) basi >6 jam = prosesnya sudah
 *  mati di tengah, tidak melindungi selamanya. Draf composer
 *  dilindungi 30 hari (eviksi tidak menghapus draf, cuma
 *  menangguhkan slot). Pin pilihan user tidak kedaluwarsa
 *  (tidak lewat sini). mtime masa depan/jam mundur = segar. */
const val PROTECTED_BUSY_MAX_AGE_MS = 6L * 3_600_000L
const val PROTECTED_DRAFT_MAX_AGE_MS = 30L * 86_400_000L
fun protectedMarkerFresh(kind: String, modifiedMs: Long,
                         nowMs: Long): Boolean {
    if (modifiedMs <= 0L) return false
    val maxAge = when (kind) {
        "busy" -> PROTECTED_BUSY_MAX_AGE_MS
        "draft" -> PROTECTED_DRAFT_MAX_AGE_MS
        else -> return false
    }
    return nowMs - modifiedMs <= maxAge
}
/** Reconcile/persist assignment: isi sama persis = nol tulis
 *  (tidak sentuh mtime/file). Beda/kosong = tulis sekali. */
fun assignmentPersistNeeded(existingText: String?,
                            newText: String): Boolean =
    existingText != newText
/** Hysteresis trim: eviksi trim beruntun maks sekali/60 dtk,
 *  kecuali COMPLETE (80) yang selalu jalan. */
fun trimEvictAllowed(level: Int, lastTrimElapsedMs: Long,
                     nowElapsedMs: Long): Boolean =
    level >= 80 || lastTrimElapsedMs <= 0L ||
        nowElapsedMs - lastTrimElapsedMs >= 60_000L
/** Rute exit terverifikasi harus sama: label negara rute utama
 *  tidak dipakai saat yang sukses rute cadangan (atau sebaliknya). */
fun exitCacheRouteOk(savedRoute: String, currentRoute: String): Boolean =
    savedRoute.isNotBlank() && savedRoute == currentRoute
/** Watcher berhenti sesudah probe gagal/tanpa perubahan beruntun,
 *  bukan membabi buta sampai 60 menit. */
fun busyWatchShouldStop(failStreak: Int, unchangedStreak: Int): Boolean =
    failStreak >= 4 || unchangedStreak >= 40
/** Siklus sibuk persisten: tulis length-prefix, baca format
 *  baru + lama "cycleId|busySinceElapsed|busySinceWall". */
fun busyCycleText(cycleId: Long, busySinceElapsed: Long,
                  busySinceWall: Long): String =
    lengthPrefixed(listOf(cycleId.toString(),
        busySinceElapsed.toString(), busySinceWall.toString()))
fun busyCycleParse(content: String?): List<Long>? {
    val text = content?.trim().orEmpty()
    if (text.isEmpty()) return null
    val parts = parseLengthPrefixed(text)
        ?: text.split("|").takeIf { it.size >= 3 } ?: return null
    if (parts.size < 3) return null
    val vals = parts.take(3).map { it.toLongOrNull() ?: return null }
    return if (vals[0] > 0L) vals else null
}
/** Cooldown notif persisten: wall+elapsed, restart tidak reset.
 *  Beda akun/sebab = kunci file terpisah di pemanggil. */
fun notifyCooldownOkPersisted(lastWallMs: Long, lastElapsedMs: Long,
                              nowWallMs: Long, nowElapsedMs: Long): Boolean {
    if (lastWallMs <= 0L) return true
    val wallAge = nowWallMs - lastWallMs
    if (wallAge < 0L) return false
    if (lastElapsedMs > 0L && nowElapsedMs >= lastElapsedMs)
        return nowElapsedMs - lastElapsedMs >= 60_000L
    return wallAge >= 60_000L
}
/** Exit-cache ikat jaringan + versi app: ganti jaringan/update
 *  app = verifikasi ulang. Hash jaringan tanpa SSID mentah. */
fun exitCacheContextOk(savedNetHash: String, currentNetHash: String,
                       savedVersion: Int, currentVersion: Int): Boolean =
    savedNetHash.isNotBlank() && savedNetHash == currentNetHash &&
        savedVersion > 0 && savedVersion == currentVersion

/** Exit efektif akun: mode bersama meng-override exit per akun
 *  selama nyala (exit per akun tersimpan tidak diubah). Mode
 *  bersama nyala tapi belum diatur = ditahan fail-closed
 *  (proxy kosong strict), tidak jatuh ke internet biasa. */
fun effectiveAccount(a: Account, sharedOn: Boolean,
        shared: Account?): Account = when {
    !sharedOn -> a
    shared == null || shared.type == "none" ->
        a.copy(type = "wss", host = "", port = 0, user = "",
            pass = "", path = "/ws", backup = "", strict = true)
    else -> a.copy(type = shared.type, host = shared.host,
        port = shared.port, user = shared.user, pass = shared.pass,
        path = shared.path, backup = shared.backup, strict = true)
}
fun exitModeLabel(sharedOn: Boolean): String =
    if (sharedOn) "exit bersama" else "exit sendiri"
/** Kunci konfigurasi exit efektif buat fingerprint slot: ganti
 *  mode/exit bersama = kunci berubah = cache slot lama hangus. */
fun exitConfigKey(a: Account): String = lengthPrefixed(listOf(
    a.type, a.host, a.port.toString(), a.user, a.pass, a.path,
    a.backup, a.strict.toString()))

/** Desain DeepSeek 29 Des 2026, adaptasi state existing. */
const val PROXY_FAILED_LABEL = "Proxy gagal — keluar ditahan"
fun readyHeaderLabel(alive: Int, total: Int): String {
    val siap = alive.coerceIn(0, total.coerceAtLeast(0))
    return "$siap siap · ${total.coerceAtLeast(0) - siap} belum siap"
}
fun readySliderWarning(n: Int): String? = when {
    n >= 16 -> "⚠ $n akun siap: RAM/baterai sangat boros, sistem bisa menutup akun di latar."
    n >= 10 -> "⚠ $n akun siap: RAM/baterai boros, pantau HP panas/lambat."
    else -> null
}
fun densityCardMinDp(padat: Boolean): Int = if (padat) 54 else 70
fun densityAvatarDp(padat: Boolean): Int = if (padat) 32 else 40
fun accountMatchesQuery(label: String, group: String, query: String): Boolean {
    val q = query.trim()
    return q.isEmpty() || label.contains(q, true) || group.contains(q, true)
}

/** Batch .14 satu kesatuan: header jujur, slider jujur, seksi daftar. */
fun readyCountIntersect(aliveIds: Collection<String>, accountIds: List<String>): Int =
    accountIds.count { it in aliveIds }
fun sliderEffectiveMax(accountCount: Int): Int =
    minOf(SLOT_PROCESS_MAX, accountCount.coerceAtLeast(SLOT_CACHE_MIN))
fun clampStoredCache(stored: Int, accountCount: Int): Int =
    stored.coerceIn(SLOT_CACHE_MIN, sliderEffectiveMax(accountCount))
/** Tinggi kartu nyata termasuk quota: Nyaman 6+48+4+6+6=70,
 *  Padat 4+40+2+4+4=54 (≤60). Chrome home: header 56 + chip 48 +
 *  tombol 48 + filter 48 + 4 gap 6 = 224; 6 Nyaman 6*70+5*6=450;
 *  total 674 ≤ layar 740, muat satu layar tanpa scroll. */
fun cardHeightDp(padat: Boolean): Int = if (padat) 54 else 70
fun homeChromeDp(): Int = 8 + 48 + 48 + 48 + 48 + 5 * 6
fun sixComfortableFitDp(screenDp: Int = 740): Boolean =
    // + header seksi sticky 22dp + gap 6 (satu grup; multi-grup scroll)
    homeChromeDp() + 28 + 6 * cardHeightDp(false) + 5 * 6 <= screenDp
/** Seksi daftar: Disematkan di atas, sisanya per grup urutan tampil;
 *  akun pinned tidak dobel di grupnya. */
fun accountSections(idsPinned: List<Pair<String, Boolean>>,
                    groups: List<String>): List<Pair<String, List<String>>> {
    val pinned = idsPinned.filter { it.second }.map { it.first }
    val rest = idsPinned.indices.filter { !idsPinned[it].second }
    val out = mutableListOf<Pair<String, List<String>>>()
    if (pinned.isNotEmpty()) out += "Disematkan" to pinned
    rest.groupBy { groups[it] }.forEach { (g, idx) ->
        out += g to idx.map { idsPinned[it].first } }
    return out
}

/** Suffix direktori WebView sekali per proses: ""=pasang,
 *  sama=sudah (lanjut), beda=restart proses slot. */
fun dataSuffixDecision(installed: String, accountId: String): String =
    when { installed.isEmpty() -> "pasang"
        installed == accountId -> "sudah"; else -> "restart" }

/** Kirim log: default backend Vercel (tanpa auth user, jadi
 *  issue GitHub), user boleh ganti/kosongkan endpoint sendiri.
 *  Hanya https tanpa userinfo, tidak pernah IP tailnet pribadi. */
const val DEFAULT_LOG_ENDPOINT = "https://muse-control-log.vercel.app/api/log"

/** Host privat/lokal/tailnet/reserved: endpoint log publik dan
 *  target CONNECT tidak boleh menunjuk ke jaringan lokal HP.
 *  Nama satu label (intranet) dan .local/.lan/.home/.internal
 *  ikut ditolak. Murni, tanpa DNS (anti rebinding di lapis ini:
 *  nama publik yang resolve privat tetap urusan resolver). */
fun isPrivateOrLocalHost(rawHost: String?): Boolean {
    val host = rawHost?.trim()?.lowercase()
        ?.removePrefix("[")?.removeSuffix("]")
        ?.removeSuffix(".").orEmpty()
    if (host.isEmpty()) return true
    if (host == "localhost" || host.endsWith(".localhost") ||
        host.endsWith(".local") || host.endsWith(".lan") ||
        host.endsWith(".home") || host.endsWith(".internal") ||
        host.endsWith(".intranet") || host.endsWith(".corp"))
        return true
    // IPv6 loopback/unspecified/link-local/unique-local/multicast,
    // termasuk IPv4-mapped ::ffff:a.b.c.d.
    if (':' in host) {
        if (host == "::" || host == "::1") return true
        val mapped = host.substringAfterLast("::ffff:", "")
        if (mapped.isNotEmpty() && '.' in mapped)
            return isPrivateOrLocalHost(mapped)
        val first = host.substringBefore(':').toIntOrNull(16)
            ?: return true
        return first in 0xfe80..0xfebf || first in 0xfc00..0xfdff ||
            first in 0xff00..0xffff || first == 0x0100 ||
            host.startsWith("2001:db8:") || host.startsWith("2001:0db8:")
    }
    val parts = host.split('.')
    if (parts.size == 4 && parts.all { it.isNotEmpty() &&
            it.all(Char::isDigit) }) {
        val n = parts.map { it.toIntOrNull() ?: return true }
        if (n.any { it !in 0..255 }) return true
        val (a, b) = n[0] to n[1]
        return a == 0 || a == 10 || a == 127 || a >= 240 ||
            (a == 100 && b in 64..127) ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 192 && b == 0) ||
            (a == 198 && b in 18..19) ||
            (a == 198 && b == 51) ||
            (a == 203 && b == 0)
    }
    // Nama intranet satu label / label tidak valid = lokal.
    if ('.' !in host) return true
    return parts.any { it.isEmpty() || it.startsWith("-") ||
        it.endsWith("-") || !it.all { c -> c.isLetterOrDigit() || c == '-' } }
}

/** Target CONNECT forwarder: hanya 443 ke host publik.
 *  Port lain / privat / .local = SSRF ke jaringan lokal, tolak. */
fun connectTargetAllowed(host: String?, port: Int): Boolean =
    port == 443 && !isPrivateOrLocalHost(host)

/** ws polos (tanpa TLS) hanya ke upstream privat/lokal/tailnet;
 *  ws ke host publik membocorkan token+isi, wajib wss. */
fun plainWsAllowed(host: String?): Boolean = isPrivateOrLocalHost(host) &&
    !host.isNullOrBlank()

fun validDebugLogEndpoint(raw: String): Boolean = runCatching {
    val u = java.net.URI(raw.trim())
    u.scheme == "https" && !u.host.isNullOrBlank() &&
        u.userInfo == null && u.fragment == null &&
        (u.port == -1 || u.port == 443) &&
        !isPrivateOrLocalHost(u.host)
}.getOrDefault(false)
fun debugLogSendAllowed(userTap: Boolean, lines: Int, endpoint: String = ""): Boolean =
    userTap && lines > 0 && validDebugLogEndpoint(endpoint)
