package id.apu.musecontrol

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ReleaseInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    val shaUrl: String?,
)

/** "v0.6.4-beta" -> [0,6,4]; suffixes ignored, missing parts are 0. */
fun versionParts(v: String): List<Int> =
    v.trim().removePrefix("v").substringBefore('-').substringBefore('+')
        .split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }

/** >0 if a is newer than b, <0 if older, 0 if same. */
fun compareVersions(a: String, b: String): Int {
    val x = versionParts(a); val y = versionParts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = (x.getOrElse(i) { 0 }) - (y.getOrElse(i) { 0 })
        if (d != 0) return d
    }
    return 0
}

/** Anti-downgrade: hanya rilis yang benar-benar lebih baru yang boleh jalan. */
fun isNewerRelease(release: String, current: String): Boolean =
    compareVersions(release, current) > 0

/** Ambil hash dari isi file .sha256 ("<hex>  nama.apk"); null bila tidak valid. */
fun parseSha256(text: String): String? =
    text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()
        ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

/** Allowlist host updater: API + asset rilis GitHub saja.
 *  Redirect ke host lain ditolak, bukan diikuti diam-diam. */
fun updaterUrlAllowed(raw: String): Boolean = runCatching {
    val u = java.net.URI(raw.trim())
    u.scheme == "https" && u.userInfo == null &&
        (u.port == -1 || u.port == 443) &&
        u.host?.lowercase() in setOf(
            "api.github.com", "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com")
}.getOrDefault(false)

const val UPDATER_MAX_JSON_BYTES = 1_048_576L
const val UPDATER_MAX_SHA_BYTES = 4_096L
const val UPDATER_MAX_APK_BYTES = 104_857_600L

object Updater {
    private const val API = "https://api.github.com/repos/apu-id/muse-control/releases/latest"

    fun currentVersion(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "0" }
            .getOrDefault("0")

    private fun get(url: String): HttpURLConnection {
        require(updaterUrlAllowed(url)) { "url updater di luar allowlist GitHub" }
        var current = url
        repeat(6) { hop ->
            val conn = URL(current).openConnection() as HttpURLConnection
            // Redirect manual: tiap hop divalidasi allowlist lagi.
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.setRequestProperty("User-Agent", "MuseControl")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val code = conn.responseCode
            if (code !in 300..399) return conn
            val loc = conn.getHeaderField("Location")
            runCatching { conn.disconnect() }
            require(!loc.isNullOrBlank() && hop < 5) { "redirect updater tidak valid" }
            current = URL(URL(current), loc).toString()
            require(updaterUrlAllowed(current)) {
                "redirect updater ke host di luar allowlist ditolak" }
        }
        error("redirect updater kebanyakan")
    }

    private fun readCapped(conn: HttpURLConnection, cap: Long): String {
        require(conn.contentLengthLong <= cap) { "respons updater kebesaran" }
        val out = java.io.ByteArrayOutputStream()
        conn.inputStream.use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                require(out.size() + n <= cap) { "respons updater kebesaran" }
                out.write(buf, 0, n)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** Blocking; call from a background thread. Null = no release / no APK asset. */
    fun fetchLatest(): ReleaseInfo? {
        val conn = get(API)
        val json = try {
            if (conn.responseCode == 404) return null
            require(conn.responseCode == 200) { "http ${conn.responseCode}" }
            JSONObject(readCapped(conn, UPDATER_MAX_JSON_BYTES))
        } finally {
            runCatching { conn.disconnect() }
        }
        val tag = json.optString("tag_name")
        if (tag.isBlank()) return null
        val assets = json.optJSONArray("assets") ?: return null
        var apk: JSONObject? = null
        var sha: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val name = a.optString("name")
            if (name.endsWith(".apk", true)) apk = a
            if (name.endsWith(".sha256", true)) sha = a.optString("browser_download_url")
        }
        val a = apk ?: return null
        require(updaterUrlAllowed(a.optString("browser_download_url")) &&
            (sha == null || updaterUrlAllowed(sha))) {
            "asset rilis di luar allowlist GitHub" }
        require(a.optLong("size") in 1..UPDATER_MAX_APK_BYTES) {
            "ukuran APK rilis tidak masuk akal" }
        return ReleaseInfo(
            version = tag.removePrefix("v"),
            notes = json.optString("body").trim(),
            apkUrl = a.optString("browser_download_url"),
            apkSize = a.optLong("size"),
            shaUrl = sha,
        )
    }

    /**
     * Blocking download with progress 0f..1f (-1f = unknown).
     * Anti-downgrade: rilis lebih tua/sama ditolak sebelum unduh.
     * Bila asset .sha256 ada, verifikasi WAJIB: gagal ambil/hash tidak
     * cocok = berhenti, file parsial dihapus, installer tidak dibuka.
     */
    fun download(c: Context, r: ReleaseInfo, onProgress: (Float) -> Unit,
                 cancelled: () -> Boolean = { false },
                 registerCancel: ((() -> Unit) -> Unit) = {}): File {
        val current = currentVersion(c)
        require(updaterUrlAllowed(r.apkUrl) &&
            (r.shaUrl == null || updaterUrlAllowed(r.shaUrl))) {
            "url updater di luar allowlist GitHub" }
        require(r.apkSize in 0..UPDATER_MAX_APK_BYTES) {
            "ukuran APK rilis kebesaran" }
        require(isNewerRelease(r.version, current)) {
            "downgrade-ditolak: rilis ${r.version} tidak lebih baru dari $current"
        }
        val safeVersion = r.version.replace(Regex("[^A-Za-z0-9._+-]"), "_").ifBlank { "latest" }
        val dir = File(c.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "muse-control-$safeVersion.apk")
        val tmp = File(dir, "download.part")
        try {
            // Loop13 batal atomik: cek sebelum konek, tiap
            // potongan, sebelum verifikasi hash, dan sebelum
            // rename/installer. Batal = parsial dibuang di
            // catch, tidak ada resume tanpa ketukan baru.
            require(!cancelled()) { "dibatalkan-user" }
            // Loop14 batal disconnect socket segera: pemanggil
            // menyimpan aksi ini, ketuk Batal memutus koneksi
            // aktif (bukan nunggu read timeout antar potongan).
            // Satu state terminal menang: cek cancelled tetap
            // sebelum hash/rename, parsial dibuang di catch.
            fun track(conn: HttpURLConnection): HttpURLConnection {
                registerCancel { runCatching { conn.disconnect() } }
                if (cancelled()) {
                    runCatching { conn.disconnect() }
                    require(false) { "dibatalkan-user" } }
                return conn
            }
            val shaUrl = requireNotNull(r.shaUrl) {
                "sha256-tidak-tersedia: rilis tanpa file .sha256 ditolak"
            }
            val conn = track(get(r.apkUrl))
            var done = 0L
            try {
                require(conn.responseCode == 200) { "http ${conn.responseCode}" }
                require(conn.contentLengthLong <= UPDATER_MAX_APK_BYTES) {
                    "APK unduhan kebesaran" }
                val total = if (r.apkSize > 0) r.apkSize else conn.contentLengthLong
                conn.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            require(!cancelled()) { "dibatalkan-user" }
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            require(done <= UPDATER_MAX_APK_BYTES) {
                                "APK unduhan kebesaran" }
                            output.write(buf, 0, n)
                            onProgress(if (total > 0) done.toFloat() / total else -1f)
                        }
                    }
                }
            } finally {
                runCatching { conn.disconnect() }
            }
            require(!cancelled()) { "dibatalkan-user" }
            if (r.apkSize > 0) require(done == r.apkSize) { "ukuran unduhan tidak cocok" }
            require(!cancelled()) { "dibatalkan-user" }
            val shaConn = track(get(shaUrl))
            val expected = try {
                require(shaConn.responseCode == 200) {
                    "sha256-gagal-diambil: http ${shaConn.responseCode}, update berhenti"
                }
                parseSha256(readCapped(shaConn, UPDATER_MAX_SHA_BYTES))
            } finally {
                runCatching { shaConn.disconnect() }
            }
            require(expected != null) { "sha256-tidak-valid, update berhenti" }
            val digest = MessageDigest.getInstance("SHA-256")
            tmp.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    // Loop15 batal tahap hash: cek tiap
                    // potongan, bukan sesudah hash penuh.
                    require(!cancelled()) { "dibatalkan-user" }
                    val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
            }
            require(!cancelled()) { "dibatalkan-user" }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(expected == actual) {
                "sha256-tidak-cocok: APK tidak sesuai rilis, update berhenti"
            }
            require(!cancelled()) { "dibatalkan-user" }
            if (out.exists()) out.delete()
            require(tmp.renameTo(out)) { "gagal menyimpan APK" }
            // Loop15 batal sesudah rename: terminal batal
            // menang, APK yatim dibuang di catch, installer
            // tidak dibuka pemanggil.
            require(!cancelled()) { "dibatalkan-user" }
            return out
        } catch (e: Exception) {
            tmp.delete()
            if (cancelled()) out.delete()
            throw e
        }
    }

    fun canInstall(c: Context): Boolean = c.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(c: Context) {
        c.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(c: Context, apk: File) {
        val uri = FileProvider.getUriForFile(c, "id.apu.musecontrol.logs", apk)
        c.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
