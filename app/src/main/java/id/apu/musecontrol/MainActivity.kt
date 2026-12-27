package id.apu.musecontrol

import android.os.Bundle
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
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val store = Store(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    var list by remember { mutableStateOf(store.load()) }
                    var label by remember { mutableStateOf("") }
                    var proxy by remember { mutableStateOf("") }
                    var error by remember { mutableStateOf("") }
                    Column(Modifier.systemBarsPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
                        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Label akun") })
                        OutlinedTextField(proxy, { proxy = it }, Modifier.fillMaxWidth(),
                            label = { Text("Proxy (kosong = tanpa)") },
                            placeholder = { Text("socks5://user:pass@host:port") })
                        Button({
                            val a = parse(label, proxy.trim())
                            if (a == null) error = "Label atau format proxy salah"
                            else { list = list + a; store.save(list); label = ""; proxy = ""; error = "" }
                        }) { Text("Tambah") }
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                        list.forEach { a ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Column(Modifier.weight(1f).clickable { Slots.open(this@MainActivity, a) }) {
                                    Text(a.label, style = MaterialTheme.typography.titleMedium)
                                    Text(if (a.type == "none") "Tanpa proxy" else "${a.type} ${a.host}:${a.port}")
                                }
                                TextButton({ list = list - a; store.save(list) }) { Text("Hapus") }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun parse(label: String, proxy: String): Account? {
        if (label.isBlank()) return null
        val id = UUID.randomUUID().toString().replace("-", "")
        if (proxy.isEmpty()) return Account(id, label.trim())
        val m = Regex("^(socks5|http)://(?:([^:@]+):([^@]*)@)?([^:/@]+):(\\d{1,5})$").find(proxy) ?: return null
        val (type, user, pass, host, port) = m.destructured
        if (port.toInt() !in 1..65535) return null
        return Account(id, label.trim(), type, host, port.toInt(), user, pass)
    }
}
