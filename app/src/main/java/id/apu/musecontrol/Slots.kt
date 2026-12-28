package id.apu.musecontrol

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process

/** Six process slots, least recently used one is recycled. */
object Slots {
    private val classes = listOf(Slot0::class.java, Slot1::class.java, Slot2::class.java,
        Slot3::class.java, Slot4::class.java, Slot5::class.java)
    private val used = LinkedHashMap<Int, String>(6, 0.75f, true)
    private var clean = false

    private fun kill(context: Context, suffix: String) {
        val am = context.getSystemService(ActivityManager::class.java)
        am.runningAppProcesses?.filter { it.processName.contains(suffix) }?.forEach { Process.killProcess(it.pid) }
    }

    /** Stops the slot of one account so it starts fresh next time. */
    fun reset(context: Context, id: String) {
        if (!clean) { kill(context, ":slot"); clean = true; return }
        val slot = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == id }?.key ?: return
        kill(context, ":slot$slot")
        used.remove(slot)
        AppLog.add(context, "INFO", "slot", id, "slot $slot dihentikan")
    }

    /** Kills one account's slot but keeps the assignment, so the next open restarts that same task. */
    fun stop(context: Context, id: String) {
        if (!clean) { kill(context, ":slot"); clean = true; return }
        val slot = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == id }?.key ?: return
        kill(context, ":slot$slot")
        AppLog.add(context, "INFO", "slot", id, "slot $slot dihentikan")
    }

    fun open(context: Context, a: Account, unlock: Boolean = false, usage: Boolean = false,
             refreshAvatar: Boolean = false) {
        // After a main-process restart the slot contents are unknown, so reset them all.
        if (!clean) { kill(context, ":slot"); clean = true }
        val data = a.copy(quota = "", reset = "", group = "", pinned = false).json().toString()
        val same = used.entries.firstOrNull { Account.from(org.json.JSONObject(it.value)).id == a.id }
        var slot = same?.key
        val reuse = same?.value == data
        if (slot == null) slot = (0..5).firstOrNull { it !in used } ?: used.keys.first()
        if (!reuse) {
            val evicted = used[slot]?.let { Account.from(org.json.JSONObject(it)).id }
            if (evicted != null) AppLog.add(context, "INFO", "slot", evicted, "slot $slot didaur ulang")
            kill(context, ":slot$slot")
        }
        AppLog.add(context, "INFO", "slot", a.id, "buka slot $slot " + if (reuse) "(pakai ulang)" else "(baru)")
        used[slot] = data
        val intent = Intent(context, classes[slot]).putExtra("account", Account(a.id, a.label).json().toString())
            .putExtra("unlock", unlock).putExtra("usage", usage)
            .putExtra("refreshAvatar", refreshAvatar).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!reuse) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        Handler(Looper.getMainLooper()).postDelayed({ context.startActivity(intent) }, if (reuse) 0L else 300L)
    }
}
