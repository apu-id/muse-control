package id.apu.musecontrol

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** type is "none", "socks5", "http", "ws" or "wss". path only for ws/wss. */
data class Account(
    val id: String, val label: String, val type: String = "none",
    val host: String = "", val port: Int = 0, val user: String = "", val pass: String = "",
    val quota: String = "", val reset: String = "",
    val group: String = "Bebas", val pinned: Boolean = false,
    val backup: String = "",
    val strict: Boolean = false, val path: String = "/ws"
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("label", label).put("type", type)
        .put("host", host).put("port", port).put("user", user).put("pass", pass).put("quota", quota).put("reset", reset).put("group", group).put("pinned", pinned).put("backup", backup).put("strict", strict).put("path", path)
    companion object {
        fun from(o: JSONObject) = Account(o.getString("id"), o.getString("label"), o.getString("type"),
            o.getString("host"), o.getInt("port"), o.getString("user"), o.getString("pass"),
            o.optString("quota"), o.optString("reset"),
            o.optString("group", "Bebas"), o.optBoolean("pinned"),
            o.optString("backup"), o.optBoolean("strict"), o.optString("path", "/ws"))
    }
}

/** Account list, AES-GCM encrypted with a Keystore key. Used by the main process only. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("mc", null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder("mc", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }

    fun sealText(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(text.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun openText(raw: String): String {
        val bytes = Base64.decode(raw, Base64.NO_WRAP)
        require(bytes.size >= 28) { "ciphertext terlalu pendek" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(c.doFinal(bytes, 12, bytes.size - 12))
    }

    fun load(): List<Account> {
        // Prefs korup (tipe salah dll): kosong jujur, bukan crash.
        val raw = runCatching { prefs.getString("data", null) }
            .getOrNull() ?: return emptyList()
        // Migrasi upgrade: format lama akun polos JSON tetap dibaca,
        // lalu langsung disimpan ulang terenkripsi. Sealed rusak =
        // kosong jujur, bukan crash (sesi WebView per akun tidak
        // disentuh migrasi ini).
        val text = when (legacyFormatKind(raw)) {
            "akun-polos-lama", "json-lama" -> raw
            else -> runCatching { openText(raw) }.getOrNull() ?: return emptyList()
        }
        val arr = runCatching {
            if (text.trimStart().startsWith("{"))
                JSONObject(text).optJSONArray("accounts") ?: JSONArray()
            else JSONArray(text)
        }.getOrNull() ?: return emptyList()
        // Satu entri korup tidak menjatuhkan semua akun: entri
        // rusak dilewati, yang valid tetap dipakai; semua rusak =
        // kosong jujur. Sesi WebView per akun tidak disentuh.
        val list = (0 until arr.length()).mapNotNull { i ->
            runCatching { Account.from(arr.getJSONObject(i)) }.getOrNull()
        }.filter { safeAccountKey(it.id) }
        if (legacyFormatKind(raw) != "sealed") runCatching { save(list) }
        return list
    }

    /** true = ada data tersimpan yang tidak bisa dibaca utuh (dekripsi/JSON/entri rusak). */
    fun unreadable(): Boolean = prefs.contains("data") && runCatching {
        val raw = prefs.getString("data", null)!!
        val text = when (legacyFormatKind(raw)) {
            "akun-polos-lama", "json-lama" -> raw
            else -> openText(raw)
        }
        val arr = if (text.trimStart().startsWith("{"))
            JSONObject(text).getJSONArray("accounts") else JSONArray(text)
        for (i in 0 until arr.length())
            require(safeAccountKey(Account.from(arr.getJSONObject(i)).id))
    }.isFailure

    fun save(list: List<Account>) {
        // Jangan hilangkan data lama yang tidak terbaca, tapi deduplikasi
        // agar SharedPreferences tidak membengkak jika save() dipanggil berulang.
        if (unreadable()) {
            val rawCorrupt = prefs.all["data"]?.toString().orEmpty()
            if (rawCorrupt.isNotEmpty() && prefs.getString("data_rusak_last", null) != rawCorrupt) {
                prefs.edit().putString("data_rusak_last", rawCorrupt).commit()
            }
        }
        prefs.edit().putString("data", sealText(JSONArray(list.map { it.json() }).toString())).commit()
    }
}

/** Exit bersama: satu proxy utama+cadangan buat semua akun.
 *  Tersimpan terenkripsi sama seperti akun; exit per akun
 *  tidak disentuh, matikan mode = balik ke exit per akun. */
object SharedExit {
    fun load(context: Context): Pair<Boolean, Account?> {
        val prefs = context.getSharedPreferences("accounts",
            Context.MODE_PRIVATE)
        val on = prefs.getBoolean("shared_exit_on", false)
        val raw = prefs.getString("shared_exit", null)
        val shared = raw?.let {
            runCatching {
                Account.from(JSONObject(Store(context).openText(it)))
            }.getOrNull()
        }
        return on to shared
    }
    fun save(context: Context, on: Boolean, shared: Account?) {
        val e = context.getSharedPreferences("accounts",
            Context.MODE_PRIVATE).edit()
            .putBoolean("shared_exit_on", on)
        if (shared != null) e.putString("shared_exit",
            Store(context).sealText(shared.json().toString()))
        e.commit()
    }
    fun effective(context: Context, a: Account): Account {
        val (on, shared) = load(context)
        return effectiveAccount(a, on, shared)
    }
}
