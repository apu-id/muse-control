package id.apu.musecontrol

/**
 * Chooses between at most two proxies. There is no direct route: if both fail, the call throws.
 * It switches only when the active proxy also fails a health probe and the other one works.
 */
class Failover(private val count: Int, private val onSwitch: (Int) -> Unit) {
    @Volatile var active = 0
        private set

    fun <T> run(probe: (Int) -> Boolean, attempt: (Int) -> T): T {
        val first = active
        val error = try { return attempt(first) } catch (e: Exception) { e }
        // A healthy proxy means the target itself failed, so keep the current exit.
        if (count < 2 || probe(first)) throw error
        val other = 1 - first
        val result = attempt(other)
        synchronized(this) { if (active == first) { active = other; onSwitch(other) } }
        return result
    }
}
