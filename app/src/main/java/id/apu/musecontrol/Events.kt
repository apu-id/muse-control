package id.apu.musecontrol

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Append-only log shared by all processes: time, account id, kind, value. */
object Events {
    fun add(c: Context, id: String, kind: String, value: String, at: String? = null) {
        val time = at ?: LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        AppLog.locked(c) {
            val f = File(c.filesDir, "events.log")
            f.appendText("$time\t$id\t$kind\t${value.replace(Regex("\\s"), " ")}\n")
            // Bounded: keep the latest state per account and the last 50 approvals.
            if (f.length() > 128 * 1024) {
                val rows = f.readLines().filter { it.split("\t").size == 4 }
                val state = rows.filter { it.split("\t")[2] != "approve" }
                    .associateBy { it.split("\t").let { p -> p[1] + p[2] } }.values
                val kept = state + rows.filter { it.split("\t")[2] == "approve" }.takeLast(50)
                f.writeText(kept.joinToString("") { it + "\n" })
            }
        }
        when (kind) {
            "status" -> AppLog.add(c, if (value == "Hidup") "INFO" else "WARN", "sesi", id, "status $value")
            "approve" -> AppLog.add(c, "INFO", "approve", id, "kartu approval diklik otomatis")
            "cookie" -> AppLog.add(c, if (value.startsWith("Gagal")) "ERROR" else "INFO", "sesi", id, value)
            "unlock" -> AppLog.add(c, if (value == "bisa") "INFO" else "WARN", "unlock", id, "cek video hasil: $value")
            "exit" -> AppLog.add(c, if (value == "proxy gagal" || value == "diblokir") "ERROR" else "INFO", "proxy", id,
                if (value == "proxy gagal") value else "exit $value")
        }
    }

    fun read(c: Context): List<List<String>> {
        val f = File(c.filesDir, "events.log")
        if (!f.exists()) return emptyList()
        // Baris/file korup: lewati yang rusak, kosong jujur kalau
        // tidak terbaca, jangan crash daftar akun.
        return runCatching {
            f.readLines().map { it.split("\t") }.filter { it.size == 4 }
        }.getOrDefault(emptyList())
    }
}
