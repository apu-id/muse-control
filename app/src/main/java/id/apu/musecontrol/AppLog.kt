package id.apu.musecontrol

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Safety net only: callers must pass fixed messages, never URLs, exception messages or user data. */
fun redact(text: String): String = text
    .replace(Regex("\\s+"), " ")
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
                current(c).appendText("$time\t$level\t$tag\t${account.ifEmpty { "-" }}\t${redact(message)}\n")
            }
        }
    }

    fun read(c: Context): List<LogLine> = locked(c) {
        listOf(old(c), current(c)).filter { it.exists() }.flatMap { it.readLines() }
            .map { it.split("\t") }.filter { it.size == 5 }.map { LogLine(it[0], it[1], it[2], it[3], it[4]) }
    }

    /** Clears everything, or only one account's lines. */
    fun clear(c: Context, account: String) = locked(c) {
        for (f in listOf(old(c), current(c))) {
            if (!f.exists()) continue
            if (account.isEmpty()) f.delete()
            else f.writeText(f.readLines().filter { it.split("\t").getOrNull(3) != account }.joinToString("") { it + "\n" })
        }
    }
}
