package id.apu.musecontrol

import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.input.PasswordVisualTransformation
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var locked by mutableStateOf(false)
    private var tick by mutableIntStateOf(0)
    private var stoppedAt = 0L

    private fun flag(name: String) = File(filesDir, name)
    private fun setFlag(name: String, on: Boolean) {
        if (on) flag(name).createNewFile() else flag(name).delete()
        tick++
    }

    private fun unlock() {
        BiometricPrompt.Builder(this).setTitle("Muse Control").setDeviceCredentialAllowed(true).build()
            .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { locked = false }
            })
    }

    override fun onStart() {
        super.onStart()
        if (flag("lock").exists() && stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > 60000) locked = true
    }
    override fun onStop() { stoppedAt = SystemClock.elapsedRealtime(); super.onStop() }
    override fun onResume() { super.onResume(); tick++ }

    private var cookieFor = ""

    private fun move(list: List<Account>, a: Account, step: Int): List<Account> {
        val i = list.indexOfFirst { it.id == a.id }
        var j = i + step
        while (j in list.indices && list[j].pinned != a.pinned) j += step
        if (i < 0 || j !in list.indices) return list
        return list.toMutableList().also { java.util.Collections.swap(it, i, j) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        locked = flag("lock").exists()
        val store = Store(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    if (locked) Column(Modifier.systemBarsPadding().padding(16.dp)) {
                        Button({ unlock() }) { Text("Buka kunci") }
                    } else Main(store)
                }
            }
        }
    }

    @Composable
    private fun Main(store: Store) {
        var list by remember { mutableStateOf(store.load()) }
        var label by remember { mutableStateOf("") }
        var proxy by remember { mutableStateOf("") }
        var phrase by remember { mutableStateOf("") }
        var message by remember { mutableStateOf("") }
        var editing by remember { mutableStateOf<Account?>(null) }
        val events = remember(tick) { Events.read(this) }

        var query by remember { mutableStateOf("") }
        var filter by remember { mutableStateOf("Semua") }
        val cookies = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && cookieFor.isNotEmpty()) message = runCatching {
                val text = contentResolver.openInputStream(uri)!!.use { String(it.readNBytesCompat(1_000_000)) }
                val parsed = parseCookies(text, System.currentTimeMillis() / 1000)
                require(parsed.first.isNotEmpty())
                val arr = JSONArray(parsed.first.map { JSONArray(listOf(it.first, it.second)) })
                flag("cookies_$cookieFor").writeText(store.sealText(arr.toString()))
                Slots.reset(this@MainActivity, cookieFor)
                "Cookie: ${parsed.first.size} siap, ${parsed.second} dilewati. Buka akunnya, lalu hapus file cookie."
            }.getOrDefault("Tidak ada cookie yang valid di file itu")
        }
        val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri != null) message = runCatching {
                contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                Backups.enable(this@MainActivity, uri, phrase)
                "Backup harian aktif"
            }.getOrDefault("Lokasi ini tidak bisa dipakai untuk backup")
        }
        fun update(new: List<Account>) { list = new; store.save(new) }
        fun transfer(uri: Uri?, export: Boolean) {
            if (uri == null) return
            message = runCatching {
                if (export) {
                    val data = JSONArray(list.map { it.json() }).toString().toByteArray()
                    contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Vault.seal(data, phrase.toCharArray())) }
                    "Ekspor selesai"
                } else {
                    val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val arr = JSONArray(String(Vault.open(bytes, phrase.toCharArray())))
                    val new = List(arr.length()) { Account.from(arr.getJSONObject(it)) }
                    require(new.all { it.id.matches(Regex("[0-9a-f]{32}")) })
                    update((new + list).distinctBy { it.id })
                    "Impor: ${new.size} akun"
                }
            }.getOrDefault("Gagal: passphrase salah atau file rusak")
        }
        val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { transfer(it, true) }
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { transfer(it, false) }

        Column(Modifier.systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Label akun") })
            OutlinedTextField(proxy, { proxy = it }, Modifier.fillMaxWidth(),
                label = { Text("Proxy (kosong = tanpa)") }, placeholder = { Text("socks5://user:pass@host:port") })
            Button({
                val p = parseProxy(proxy.trim())
                if (label.isBlank() || p == null) message = "Label atau format proxy salah"
                else {
                    val id = UUID.randomUUID().toString().replace("-", "")
                    update(list + Account(id, label.trim(), p.type, p.host, p.port, p.user, p.pass))
                    label = ""; proxy = ""; message = ""
                }
            }) { Text("Tambah") }
            Text(message)

            val auto = remember(tick) { flag("auto_on").exists() }
            val lock = remember(tick) { flag("lock").exists() }
            Row { Switch(auto, { setFlag("auto_on", it) }); Text("  Auto-approve global") }
            Row { Switch(lock, { setFlag("lock", it) }); Text("  Kunci aplikasi") }

            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Cari akun") })
            Row {
                listOf("Semua", "Utama", "Farm", "Bebas").forEach { g ->
                    TextButton({ filter = g }) { Text(if (filter == g) "[$g]" else g) }
                }
            }
            list.filter { (filter == "Semua" || it.group == filter) && it.label.contains(query.trim(), ignoreCase = true) }
                .sortedByDescending { it.pinned }.forEach { a ->
                val status = events.lastOrNull { it[1] == a.id && it[2] == "status" }
                val due = runCatching { !LocalDate.parse(a.reset).isAfter(LocalDate.now()) }.getOrDefault(false)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.weight(1f).clickable { Slots.open(this@MainActivity, a) }) {
                        Text((if (a.pinned) "📌 " else "") + a.label + " · " + a.group, style = MaterialTheme.typography.titleMedium)
                        events.lastOrNull { it[1] == a.id && it[2] == "cookie" }?.let { Text("${it[3]} (${it[0]})") }
                        Text(if (status == null) "Belum dicek" else "${status[3]} (${status[0]})")
                        Text("Kuota manual: ${a.quota.ifEmpty { "-" }}%, reset ${a.reset.ifEmpty { "-" }}")
                        if (due) Text("Jadwal reset sudah lewat, perbarui kuota", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton({ editing = a }) { Text("Atur") }
                }
            }

            OutlinedTextField(phrase, { phrase = it }, Modifier.fillMaxWidth(),
                label = { Text("Passphrase (min. 10)") }, visualTransformation = PasswordVisualTransformation())
            Row {
                TextButton({ exporter.launch("muse-control.mcv") }, enabled = phrase.length >= 10) { Text("Ekspor") }
                TextButton({ importer.launch(arrayOf("*/*")) }, enabled = phrase.isNotEmpty()) { Text("Impor") }
            }
            Row {
                TextButton({ backup.launch("muse-control-backup.mcv") }, enabled = phrase.length >= 10) { Text("Aktifkan backup harian") }
                TextButton({ Backups.disable(this@MainActivity); message = "Backup harian mati" }) { Text("Matikan") }
            }
            Text(remember(tick) { Backups.status(this@MainActivity) })
            Text("Log auto-approve")
            events.filter { it[2] == "approve" }.takeLast(20).reversed().forEach { Text("${it[0]}  ${it[3]}") }
        }

        editing?.let { a ->
            var quota by remember(a.id) { mutableStateOf(a.quota) }
            var reset by remember(a.id) { mutableStateOf(a.reset) }
            var name by remember(a.id) { mutableStateOf(a.label) }
            var group by remember(a.id) { mutableStateOf(a.group) }
            var pinned by remember(a.id) { mutableStateOf(a.pinned) }
            val auto = remember(tick) { flag("auto_${a.id}").exists() }
            AlertDialog(onDismissRequest = { editing = null },
                title = { Text(a.label) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        OutlinedTextField(name, { name = it }, label = { Text("Label") })
                        Row {
                            listOf("Utama", "Farm", "Bebas").forEach { g ->
                                TextButton({ group = g }) { Text(if (group == g) "[$g]" else g) }
                            }
                        }
                        Row { Switch(pinned, { pinned = it }); Text("  Pin di atas") }
                        Row {
                            TextButton({ update(move(list, a, -1)) }) { Text("Naik") }
                            TextButton({ update(move(list, a, 1)) }) { Text("Turun") }
                        }
                        TextButton({ cookieFor = a.id; editing = null; cookies.launch(arrayOf("*/*")) }) { Text("Impor cookie") }
                        OutlinedTextField(quota, { quota = it }, label = { Text("Kuota % (manual)") })
                        OutlinedTextField(reset, { reset = it }, label = { Text("Reset (YYYY-MM-DD)") })
                        Row { Switch(auto, { setFlag("auto_${a.id}", it) }); Text("  Auto-approve akun ini") }
                        TextButton({ update(list.filter { it.id != a.id }); flag("cookies_${a.id}").delete(); Slots.reset(this@MainActivity, a.id); setFlag("auto_${a.id}", false); editing = null }) { Text("Hapus akun") }
                    }
                },
                confirmButton = {
                    TextButton({
                        update(list.map { if (it.id == a.id) it.copy(label = name.trim().ifEmpty { it.label }, group = group, pinned = pinned,
                            quota = quota.trim(), reset = reset.trim()) else it })
                        editing = null
                    }) { Text("Simpan") }
                })
        }
    }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        require(out.size() + n <= max)
        out.write(buffer, 0, n)
    }
}
