package id.apu.musecontrol

import android.content.Context
import android.net.Uri
import androidx.work.*
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Daily encrypted backup to a user-chosen file; the passphrase is kept sealed by Keystore. */
object Backups {
    private fun prefs(c: Context) = c.getSharedPreferences("backup", Context.MODE_PRIVATE)

    fun enable(c: Context, uri: Uri, phrase: String) {
        prefs(c).edit().putString("uri", uri.toString()).putString("phrase", Store(c).sealText(phrase)).apply()
        val work = PeriodicWorkRequest.Builder(BackupWorker::class.java, 1, TimeUnit.DAYS).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, work)
    }

    fun disable(c: Context) {
        WorkManager.getInstance(c).cancelUniqueWork("backup")
        prefs(c).edit().clear().apply()
    }

    fun status(c: Context): String = prefs(c).getString("last", null) ?: "Belum ada backup otomatis"

    fun run(c: Context): Boolean {
        val p = prefs(c)
        val uri = p.getString("uri", null) ?: return true
        val ok = runCatching {
            val store = Store(c)
            // Format sama dengan ekspor manual: + quota/hasil cek/avatar,
            // tanpa cookie/sesi login.
            // Data tak terbaca: gagal, jangan timpa backup lama dengan list kosong.
            check(!store.unreadable())
            val data = Transfer.build(c, store.load())
            val sealed = Vault.seal(data, store.openText(p.getString("phrase", null)!!).toCharArray())
            c.contentResolver.openOutputStream(Uri.parse(uri), "wt")!!.use { it.write(sealed) }
        }.isSuccess
        AppLog.add(c, if (ok) "INFO" else "ERROR", "backup", "", if (ok) "backup berhasil" else "backup gagal")
        p.edit().putString("last", "Backup ${if (ok) "berhasil" else "gagal"}: ${LocalDateTime.now().withNano(0)}").apply()
        return ok
    }
}

class BackupWorker(c: Context, params: WorkerParameters) : Worker(c, params) {
    override fun doWork(): Result = if (Backups.run(applicationContext)) Result.success() else Result.retry()
}
