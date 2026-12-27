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

            list.forEach { a ->
                val status = events.lastOrNull { it[1] == a.id && it[2] == "status" }
                val due = runCatching { !LocalDate.parse(a.reset).isAfter(LocalDate.now()) }.getOrDefault(false)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.weight(1f).clickable { Slots.open(this@MainActivity, a) }) {
                        Text(a.label, style = MaterialTheme.typography.titleMedium)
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
            Text("Log auto-approve")
            events.filter { it[2] == "approve" }.takeLast(20).reversed().forEach { Text("${it[0]}  ${it[3]}") }
        }

        editing?.let { a ->
            var quota by remember(a.id) { mutableStateOf(a.quota) }
            var reset by remember(a.id) { mutableStateOf(a.reset) }
            val auto = remember(tick) { flag("auto_${a.id}").exists() }
            AlertDialog(onDismissRequest = { editing = null },
                title = { Text(a.label) },
                text = {
                    Column {
                        OutlinedTextField(quota, { quota = it }, label = { Text("Kuota % (manual)") })
                        OutlinedTextField(reset, { reset = it }, label = { Text("Reset (YYYY-MM-DD)") })
                        Row { Switch(auto, { setFlag("auto_${a.id}", it) }); Text("  Auto-approve akun ini") }
                        TextButton({ update(list - a); setFlag("auto_${a.id}", false); editing = null }) { Text("Hapus akun") }
                    }
                },
                confirmButton = {
                    TextButton({
                        update(list.map { if (it.id == a.id) it.copy(quota = quota.trim(), reset = reset.trim()) else it })
                        editing = null
                    }) { Text("Simpan") }
                })
        }
    }
}
