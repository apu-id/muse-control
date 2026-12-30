package id.apu.musecontrol

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import java.util.UUID

/**
 * Pintu debug HANYA build debug (source set debug, tidak masuk
 * rilis publik). Biar Muse tes tanpa sentuh layar HP:
 *   adb shell am start -a android.intent.action.VIEW \
 *     -d 'musecontrol://debug/dummy?label=TES'
 *   musecontrol://debug/open?label=TES
 *   musecontrol://debug/exit?label=TES&path=/us   (atau /ws)
 *   musecontrol://debug/export-log
 * Tinydroid: --link 'musecontrol://debug/dummy?label=TES'
 */
class DebugActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val uri = intent?.data
        val cmd = intent?.getStringExtra("cmd")
            ?: uri?.pathSegments?.firstOrNull() ?: ""
        fun q(name: String) = intent?.getStringExtra(name)
            ?: uri?.getQueryParameter(name) ?: ""
        val store = Store(this)
        val list = store.load()
        val label = q("label").ifBlank { "TES" }
        val msg = runCatching {
            when (cmd) {
                "dummy" -> {
                    if (list.any { it.label == label }) "dummy $label sudah ada"
                    else {
                        val id = UUID.randomUUID().toString().replace("-", "")
                        store.save(list + Account(id = id, label = label))
                        "dummy $label ditambah"
                    }
                }
                "open" -> {
                    val a = list.firstOrNull { it.label == label }
                        ?: error("akun $label tidak ada")
                    Recent.mark(this, a.id); Slots.open(this, a)
                    "buka $label"
                }
                "exit" -> {
                    val path = q("path").ifBlank { "/us" }
                    require(path in listOf("/ws", "/us")) { "path harus /ws atau /us" }
                    val a = list.firstOrNull { it.label == label }
                        ?: error("akun $label tidak ada")
                    store.save(list.map {
                        if (it.id == a.id) it.copy(path = path) else it })
                    Slots.reset(this, a.id)
                    "exit $label -> $path"
                }
                "export-log" -> {
                    val files = AppLog.exportRedacted(this, list.map { it.label })
                    "log diekspor: ${files.size} file"
                }
                else -> "cmd tidak dikenal: $cmd"
            }
        }.getOrElse { "debug gagal: ${it.message}" }
        AppLog.add(this, "INFO", "debug", "", redact(msg))
        AppLog.exportRedacted(this, list.map { it.label })
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        finish()
    }
}
