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
fun avatarCandidateKind(text: String): String = avatarStateOf(text) ?: "biasa"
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
               account: String, query: String, detail: Boolean): Boolean {
    if (!detail && line.level == "DEBUG") return false
    if (level != "Semua" && line.level != level) return false
    if (category != "Semua" && line.tag != category) return false
    if (account.isNotEmpty() && line.account != account) return false
    if (query.isNotBlank() && !line.message.contains(query, true) &&
        !line.tag.contains(query, true)) return false
    return true
}
val LOG_CATEGORIES = listOf("Semua", "slot", "proxy", "avatar", "quota",
    "unlock", "halaman", "sesi")
