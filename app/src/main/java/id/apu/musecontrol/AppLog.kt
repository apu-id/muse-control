package id.apu.musecontrol

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Safety net only: callers must pass fixed messages, never URLs, exception messages or user data. */
fun redact(text: String): String = text
    .replace(Regex("\\s+"), " ")
    // URL utuh (host+path+query bisa bawa token/label): samarkan semua.
    .replace(Regex("(?i)\\b[a-z][a-z0-9+.-]*://[^\\s]+"), "***")
    // IPv6 bracket + bare (termasuk ::ffff:a.b.c.d, fe80::1%wlan0).
    .replace(Regex("\\[[0-9a-fA-F:]+(?:%[A-Za-z0-9_.-]+)?\\](?::\\d+)?"), "***")
    .replace(Regex("(?i)\\b(?:[0-9a-f]{0,4}:){2,7}[0-9a-f]{0,4}(?:%[a-z0-9_.-]+)?\\b"), "***")
    // Path absolut filesystem Android/Linux.
    .replace(Regex("(?:/(?:data|storage|sdcard|home|Users|var|etc|proc|sys|mnt|media|tmp|root|opt|usr)/[^\\s:]+)"), "/***")
    // Hostname publik/privat telanjang (proxy host, .local, tailnet).
    .replace(Regex("(?i)\\b(?:[a-z0-9-]+\\.)+(?:com|net|org|io|ai|id|dev|app|co|me|info|xyz|site|online|cloud|local|lan|home|internal|ts\\.net)(?::\\d+)?(?:/[^\\s]*)?"), "***")
    // Email, JWT, Bearer/Basic, header cookie/authorization utuh.
    .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "***@***")
    .replace(Regex("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+"), "***")
    .replace(Regex("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._+/=-]+"), "$1 ***")
    .replace(Regex("(?i)\\b(cookie|set-cookie|authorization)\\s*:\\s*[^ ]+(\\s*[^ ]+)*"), "$1: ***")
    .replace(Regex("://[^/@ ]+@"), "://***@")
    // Semua parameter query URL, bukan cuma k=.
    .replace(Regex("([?&][A-Za-z0-9_-]+=)[^& ]+"), "$1***")
    .replace(Regex("(?i)(password|passwd|pass|token(?!Len)|login(?!Len)|cookie|otp|secret|authorization|session|sid|api[_-]?key|access[_-]?token|refresh[_-]?token) ?[=:].*"), "$1=***")
    .replace(Regex("[A-Za-z0-9_+/=.\\-]{32,}"), "***")
    .replace(Regex("\\b\\d{6,8}\\b"), "***")
    // IP pribadi/publik tidak masuk log detail.
    .replace(Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?\\b"), "***")

/** Label akun dikenal disamarkan di ekspor/kirim/salin: label bisa
 *  nama/email orang, log publik tidak boleh membawanya. Terpanjang
 *  dulu biar label mirip tidak sisa sebagian. */
fun redactKnownLabels(text: String, labels: Collection<String>): String {
    var out = text
    for (label in labels.map { it.trim() }.filter { it.length >= 2 }
            .distinct().sortedByDescending { it.length })
        out = out.replace(label, "***", ignoreCase = true)
    return out
}

data class LogLine(val time: String, val level: String, val tag: String, val account: String, val message: String)

/** Shared by all processes. Two files of at most MAX bytes each. */
object AppLog {
    const val MAX = 256 * 1024
    const val ROTATION_INFO = "maks 2 file x 256 KB (app.log + app.log.1), file lama tertimpa saat rotasi"
    private fun current(c: Context) = File(c.filesDir, "app.log")
    private fun old(c: Context) = File(c.filesDir, "app.log.1")

    @Synchronized
    fun <T> locked(c: Context, block: () -> T): T =
        RandomAccessFile(File(c.filesDir, "log.lock"), "rw").use { f -> f.channel.lock().use { block() } }

    /** Salt hash identitas per-install: dibuat sekali acak, disimpan
     *  di filesDir privat, tidak pernah masuk log/ekspor. Tanpa ini
     *  hash id terprediksi bisa ditebak kamus dari log ekspor. */
    @Volatile private var saltCache = ""
    fun identitySalt(c: Context): String {
        if (saltCache.isNotEmpty()) return saltCache
        // Lock file yang sama dengan log: proses slot/main tidak
        // bikin salt beda-beda balapan.
        return runCatching { locked(c) {
            if (saltCache.isNotEmpty()) return@locked saltCache
            val f = File(c.filesDir, "identity_salt")
            val existing = runCatching { f.readText().trim() }
                .getOrDefault("")
            if (existing.length >= 32) {
                saltCache = existing; return@locked existing }
            val bytes = ByteArray(32)
            java.security.SecureRandom().nextBytes(bytes)
            val made = bytes.joinToString("") { "%02x".format(it) }
            runCatching { f.writeText(made) }
            saltCache = made
            made
        } }.getOrDefault("")
    }
    fun identityKey(c: Context, account: String): String =
        identityKeyForLog(account, identitySalt(c))

    // Label akun dikenal (didaftarkan UI/slot): disamarkan saat
    // log ditulis, bukan cuma saat ekspor. Label = data user.
    private val knownLabels =
        java.util.Collections.synchronizedSet(mutableSetOf<String>())
    fun noteLabel(label: String) {
        val l = label.trim()
        if (l.length >= 2) knownLabels.add(l)
    }

    @Volatile private var lastKey = ""
    @Volatile private var lastAt = 0L
    fun add(c: Context, level: String, tag: String, account: String, message: String) {
        // Dedup: onPageFinished dobel host sama <2 dtk = satu baris.
        val key = "$level|$tag|$account|$message"
        val nowMs = System.currentTimeMillis()
        if (key == lastKey && nowMs - lastAt < 2_000) return
        lastKey = key; lastAt = nowMs
        runCatching {
            locked(c) {
                val f = current(c)
                if (f.length() > MAX) { old(c).delete(); f.renameTo(old(c)) }
                val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"))
                // Kunci identitas mentah tidak masuk file log: hash pendek saja.
                val labels = synchronized(knownLabels) {
                    knownLabels.toList() }
                current(c).appendText("$time\t$level\t$tag\t${identityKey(c, account)}\t${redact(redactKnownLabels(message, labels))}\n")
            }
        }
    }

    fun read(c: Context): List<LogLine> = runCatching { locked(c) {
        listOf(old(c), current(c)).filter { it.exists() }.flatMap {
            runCatching { it.readLines() }.getOrDefault(emptyList()) }
            .map { it.split("\t") }.filter { it.size == 5 }
            .map { LogLine(it[0], it[1], it[2], it[3], it[4]) }
    } }.getOrDefault(emptyList())

    /** Clears everything, or only one account's lines. */
    fun clear(c: Context, account: String) = locked(c) {
        for (f in listOf(old(c), current(c))) {
            if (!f.exists()) continue
            if (account.isEmpty()) f.delete()
            else f.writeText(f.readLines().filter {
                    val stored = it.split("\t").getOrNull(3)
                    stored != account &&
                        stored != identityKeyForLog(account) &&
                        stored != identityKey(c, account)
                }.joinToString("") { it + "\n" })
        }
    }

    /** Ekspor log teredaksi ke file yang bisa diambil Muse sendiri:
     *  externalFilesDir (kebaca root SSH HP: Android/data/<pkg>/files/)
     *  + /sdcard/Computer (folder share Tinydroid) kalau ada.
     *  Isi sama seperti ekspor LogPanel: hash identitas, label
     *  dikenal disamarkan, redact lapis kedua. Tanpa token/cookie. */
    fun exportRedacted(c: Context, labels: Collection<String>): List<File> {
        val text = redactKnownLabels(read(c).joinToString("\n") {
            "${it.time} ${it.level} [${it.tag}] ${logAccountDisplay(it.account)} ${redact(it.message)}"
        }, labels)
        val targets = mutableListOf<File>()
        c.getExternalFilesDir(null)?.let { targets += File(it, "muse-control-log.txt") }
        File("/sdcard/Computer").takeIf { it.isDirectory }
            ?.let { targets += File(it, "muse-control-log.txt") }
        return targets.filter { runCatching {
            it.parentFile?.mkdirs(); it.writeText(text); true
        }.getOrDefault(false) }
    }
}
