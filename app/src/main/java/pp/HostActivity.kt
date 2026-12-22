package pp
import android.Manifest.permission.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.net.*
import java.security.SecureRandom

class HostActivity : ComponentActivity() {
    private var tick by mutableStateOf(0)
    override fun onResume() { super.onResume(); tick++ }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val prefs = getSharedPreferences("pp", 0)
        var code by mutableStateOf(prefs.getString("code", "")!!)
        if (code.isEmpty()) Thread {
            val r = SecureRandom()
            val c = (1..12).map { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] }.joinToString("").chunked(4).joinToString("-")
            prefs.edit().putString("key", deriveKey(c)).putString("code", c).apply()
            code = c
        }.start()
        setContent { Look {
            val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
                if (checkSelfPermission(CAMERA) == 0 && code.isNotEmpty()) startForegroundService(Intent(this, HostService::class.java))
                tick++
            }
            val now = tick
            val ips = remember(now) {
                NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp }.flatMap { n ->
                    n.inetAddresses.toList().filter { it is Inet6Address && it.address[0].toInt() and 0xE0 == 0x20 }
                        .map { (if (n.name.startsWith("wlan")) "Wi-Fi" else "Mobile / other") to it.hostAddress!!.substringBefore('%') }
                }
            }
            val pkg = Uri.parse("package:$packageName")
            val running = HostService.state.value != "Stopped"
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(14.dp)) {
                Header("Host", HostService.state.value, running)
                Button({
                    if (running) stopService(Intent(this@HostActivity, HostService::class.java))
                    else ask.launch(arrayOf(CAMERA, POST_NOTIFICATIONS))
                }, Modifier.fillMaxWidth().height(60.dp), enabled = code.isNotEmpty()) { Text(if (running) "Stop hosting" else "Start hosting") }
                Panel("Pairing code") { Text(code.ifEmpty { "Creating…" }, style = MaterialTheme.typography.headlineSmall) }
                Panel("IPv6 address") {
                    if (ips.isEmpty()) Text("No public IPv6 address right now")
                    ips.forEach { (name, ip) ->
                        Text("$name\n$ip")
                        FilledTonalButton({ getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ip", ip)) }) { Text("Copy") }
                    }
                    TextButton({ tick++ }) { Text("Refresh") }
                }
                Panel("Relay (optional)") {
                    var relay by remember { mutableStateOf(prefs.getString("relay", "")!!) }
                    OutlinedTextField(relay, { relay = it.trim(); prefs.edit().putString("relay", relay).apply() },
                        Modifier.fillMaxWidth(), label = { Text("server:port, blank = direct") }, enabled = !running)
                }
                Panel("Setup") {
                    val checks = remember(now) { listOf(
                        Triple(Environment.isExternalStorageManager(), "File access", Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)),
                        Triple(Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains(packageName) == true,
                            "Screen control", Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
                        Triple(getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
                            "Unrestricted battery", Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))) }
                    checks.forEach { (done, name, intent) ->
                        OutlinedButton({ startActivity(intent) }, Modifier.fillMaxWidth()) { Text((if (done) "✓  " else "Allow  ") + name) }
                    }
                }
            }
        } }
    }
}
