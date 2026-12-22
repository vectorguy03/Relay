package pp
import android.content.ContentValues
import android.graphics.BitmapFactory
import android.os.*
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import java.io.OutputStream
import java.net.*
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class ControllerActivity : ComponentActivity() {
    private var status by mutableStateOf("Not connected")
    private var info by mutableStateOf(listOf<List<String>>())
    private var progress by mutableStateOf<Float?>(null)
    private var frame by mutableStateOf<android.graphics.Bitmap?>(null)
    private var screen by mutableStateOf(false)
    private var recording by mutableStateOf<OutputStream?>(null)
    private var picking = false
    private val picker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        picking = false
        val l = link
        if (uri != null && l != null) thread {
            try {
                val name = contentResolver.query(uri, null, null, null, null)?.use {
                    it.moveToFirst(); it.getString(it.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME))
                } ?: "upload"
                status = "Uploading $name"
                l.send('U', name)
                contentResolver.openInputStream(uri)!!.use { i ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = i.read(buf); if (n < 0) break; l.send('F', buf.copyOf(n)) }
                }
                l.send('D')
            } catch (e: Exception) { status = "Upload failed"; socket?.close() }
        }
    }

    private fun record() {
        val old = recording
        if (old != null) { recording = null; runCatching { old.close() }; status = "Recording saved to Downloads"; return }
        val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, "cctv-${System.currentTimeMillis()}.mjpeg") }
        recording = contentResolver.openOutputStream(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!)
    }

    private var online by mutableStateOf(false)
    private var tab by mutableStateOf(0)
    private var level by mutableStateOf(1)
    private var used by mutableStateOf(0L)
    private var paused by mutableStateOf(false)
    private var dir by mutableStateOf("")
    private var files by mutableStateOf(listOf<String>())
    @Volatile private var run = 0
    @Volatile private var link: Link? = null
    @Volatile private var socket: Socket? = null
    private val io = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("ctl", 0) }

    private fun cmd(t: Char, a: String = "") = io.execute { try { link?.send(t, a) } catch (_: Exception) {} }

    private fun connect() {
        val me = ++run
        socket?.close()
        val input = prefs.getString("host", "")!!
        val key = prefs.getString("key", "")!!
        val relay = prefs.getString("relay", "")!!
        if ((input.isEmpty() && relay.isEmpty()) || key.length != 64) return
        thread {
            while (me == run) {
                var out: OutputStream? = null
                var size = 1L
                var got = 0L
                try {
                    status = "Connecting…"
                    Socket().use { s ->
                        socket = s; s.tcpNoDelay = true
                        if (relay.isEmpty()) s.connect(InetSocketAddress(input, 8765), 8000)
                        else joinRelay(s, relay, "C", key, 15000)
                        val l = Link(s, key.unhex(), false)
                        link = l; l.send('S'); l.send('L', dir); l.send('Q', level.toString())
                        if (paused) l.send('P') else if (screen) l.send('V', "1")
                        thread { while (link === l && me == run) { Thread.sleep(5000); cmd('S') } }
                                                while (me == run) {
                            val (t, d) = l.receive()
                            online = true
                            when (t) {
                                'J' -> frame = BitmapFactory.decodeByteArray(d, 0, d.size).also { used += d.size; runCatching { recording?.write(d) } }
                                'S' -> { status = "Connected"; info = String(d).split("\n").map { it.split("|") } }
                                'M' -> status = String(d)
                                'L' -> String(d).split("\n").let { dir = it[0]; files = it.drop(1).filter { n -> n.isNotEmpty() } }
                                'N' -> {
                                    val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, String(d).substringBefore("\n")) }
                                    out = contentResolver.openOutputStream(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!)
                                    size = String(d).substringAfter("\n").toLong().coerceAtLeast(1); got = 0; progress = 0f
                                    status = "Downloading"
                                }
                                'F' -> { out?.write(d); got += d.size; progress = got.toFloat() / size }
                                'E' -> { out?.close(); out = null; progress = null; status = "Saved to Downloads" }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (me == run) status = "Can't connect (${e.message}). Retrying…"
                } finally { out?.close(); progress = null; online = false }
                if (me == run) Thread.sleep(3000)
            }
        }
    }

    override fun onStart() { super.onStart(); if (!picking) connect() }
    override fun onStop() {
        if (!picking) { run++; socket?.close(); if (recording != null) record() }
        super.onStop()
    }

    private fun show(screenMode: Boolean) {
        paused = false; screen = screenMode; frame = null
        cmd('V', if (screenMode) "1" else "0")
    }

    @Composable private fun Live() = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        var text by remember { mutableStateOf("") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!screen && !paused, { show(false) }, { Text("Camera") }, enabled = online)
            FilterChip(screen, { show(true) }, { Text("Screen") }, enabled = online)
            FilterChip(paused, { paused = true; screen = false; frame = null; cmd('P') }, { Text("Standby") }, enabled = online)
        }
        Card(Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                val f = frame
                if (f == null) Text(if (!online) "Not connected" else if (paused) "Standby" else "Loading…")
                else Image(f.asImageBitmap(), "Live view", Modifier.aspectRatio(f.width.toFloat() / f.height)
                    .pointerInput(Unit) {
                        fun send(a: Offset, ms: Int) { if (screen) cmd('T',
                            "${a.x / size.width},${a.y / size.height},${a.x / size.width},${a.y / size.height},$ms") }
                        detectTapGestures(onTap = { send(it, 60) }, onLongPress = { send(it, 800) })
                    }
                    .pointerInput(Unit) {
                        var a = Offset.Zero
                        var z = Offset.Zero
                        detectDragGestures(onDragStart = { a = it; z = it }, onDragEnd = {
                            if (screen) cmd('T', "${a.x / size.width},${a.y / size.height},${z.x / size.width},${z.y / size.height},300")
                        }) { change, _ -> z = change.position }
                    })
            }
        }
        FilledTonalButton({ record() }, enabled = online || recording != null) { Text(if (recording != null) "Stop recording" else "Record") }
        if (screen) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, label) in listOf("back" to "Back", "home" to "Home", "recents" to "Recent"))
                    FilledTonalButton({ cmd('K', k) }, enabled = online) { Text(label) }
            }
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Type on host") }, singleLine = true,
                shape = RoundedCornerShape(20.dp), trailingIcon = { TextButton({ cmd('I', text); text = "" }) { Text("Send") } })
        } else if (!paused) FilledTonalButton({ cmd('C') }, enabled = online) { Text("Flip camera") }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (prefs.getString("host", "")!!.isEmpty()) tab = 2
        setContent { Look {
            var host by remember { mutableStateOf(prefs.getString("host", "")!!) }
            var code by remember { mutableStateOf(prefs.getString("code", "")!!) }
            var busy by remember { mutableStateOf(false) }
            var relay by remember { mutableStateOf(prefs.getString("relay", "")!!) }
            Scaffold(Modifier.imePadding(), bottomBar = {
                NavigationBar {
                    listOf(Icons.Default.PlayArrow to "Live", Icons.Default.List to "Files", Icons.Default.Settings to "Connect")
                        .forEachIndexed { i, (icon, name) ->
                            NavigationBarItem(tab == i, { tab = i }, { Icon(icon, name) }, label = { Text(name) })
                        }
                }
            }) { pad ->
                Column(Modifier.padding(pad).padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Header("PrivatePhone", status, online)
                    progress?.let { p -> LinearProgressIndicator({ p }, Modifier.fillMaxWidth()) }
                    when (tab) {
                        0 -> Live()
                        1 -> {
                            FilledTonalButton({ cmd('L', dir.substringBeforeLast('/', "")) }, enabled = online) { Text("Up  /$dir") }
                            FilledTonalButton({ picking = true; picker.launch("*/*") }, enabled = online) { Text("Upload a file") }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(files) { n ->
                                    Card(Modifier.fillMaxWidth().clickable(enabled = online) {
                                        val path = listOf(dir, n.removeSuffix("/")).filter { it.isNotEmpty() }.joinToString("/")
                                        cmd(if (n.endsWith("/")) 'L' else 'G', path)
                                    }, shape = RoundedCornerShape(18.dp)) {
                                        Text((if (n.endsWith("/")) "📁  " else "📄  ") + n, Modifier.padding(16.dp))
                                    }
                                }
                            }
                        }
                        else -> Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
                            Panel("Home phone") {
                                OutlinedTextField(host, { host = it }, Modifier.fillMaxWidth(), label = { Text("IPv6 address") })
                                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("Pairing code") }, singleLine = true)
                                OutlinedTextField(relay, { relay = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Relay server:port (optional)") })
                                Button({
                                    if (code.count { it.isLetterOrDigit() } != 12) status = "Code must be 12 characters"
                                    else {
                                        busy = true; status = "Preparing…"
                                        thread {
                                            prefs.edit().putString("host", host.trim().removeSurrounding("[", "]"))
                                                .putString("relay", relay).putString("code", code).putString("key", deriveKey(code)).apply()
                                            runOnUiThread { busy = false; tab = 0; connect() }
                                        }
                                    }
                                }, Modifier.fillMaxWidth().height(56.dp), enabled = !busy) { Text("Connect") }
                            }
                            if (info.isNotEmpty()) Panel("Status") { info.forEach { Text(it.joinToString(": ")) } }
                            Panel("Video quality") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("Saver", "Balanced", "Smooth").forEachIndexed { i, n ->
                                        FilterChip(level == i, { level = i; cmd('Q', "$i") }, { Text(n) })
                                    }
                                }
                                Text("Received: ${used / 1_000_000} MB")
                            }
                        }
                    }
                }
            }
        } }
    }
}
