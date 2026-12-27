package id.apu.musecontrol

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Append-only log shared by all processes: time, account id, kind, value. */
object Events {
    fun add(c: Context, id: String, kind: String, value: String) {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        File(c.filesDir, "events.log").appendText("$time\t$id\t$kind\t${value.replace(Regex("\\s"), " ")}\n")
    }

    fun read(c: Context): List<List<String>> {
        val f = File(c.filesDir, "events.log")
        if (!f.exists()) return emptyList()
        return f.readLines().map { it.split("\t") }.filter { it.size == 4 }
    }
}
