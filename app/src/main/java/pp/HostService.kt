package pp
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.os.*
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import java.io.*
import java.net.*
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class HostService : LifecycleService() {
    companion object { val state = androidx.compose.runtime.mutableStateOf("Stopped") }
    @Volatile private var level = 1
    @Volatile private var paused = false
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private var client: Socket? = null
    @Volatile private var link: Link? = null
    private var front = false
    @Volatile private var screen = false
    private val frames = Executors.newSingleThreadExecutor()
    private var lock: PowerManager.WakeLock? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (running) return START_NOT_STICKY
        notice("Waiting for your controller")
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pp:host").apply { acquire() }
        val prefs = getSharedPreferences("pp", 0)
        val key = prefs.getString("key", "")!!
        val relay = prefs.getString("relay", "")!!
        running = true
        thread {
            if (relay.isEmpty()) {
                val ss = ServerSocket(8765).also { server = it }
                while (running) try { ss.accept().use { serve(it, key.unhex()) } } catch (_: Exception) {}
            } else while (running) try {
                Socket().use { client = it; joinRelay(it, relay, "H", key, 240_000); serve(it, key.unhex()) }
            } catch (_: Exception) { Thread.sleep(3000) }
        }
        return START_NOT_STICKY
    }

    private fun serve(s: Socket, key: ByteArray) {
        var upload: OutputStream? = null
        try {
            client = s; s.sendBufferSize = 65536; s.tcpNoDelay = true
            val l = Link(s, key, true)
            var cmd = l.receive()          // proves the controller has the key
            link = l; notice("CAMERA LIVE: controller connected"); camera(true)
            while (true) {
                val (type, data) = cmd
                when (type) {
                    'U' -> upload = runCatching {
                        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val name = File(String(data)).name
                        var f = File(dir, name)
                        if (f.exists()) f = File(dir, "${System.currentTimeMillis()}-$name")
                        f.outputStream()
                    }.onFailure { l.send('M', "Upload failed: allow file access") }.getOrNull()
                    'F' -> upload?.write(data)
                    'D' -> { if (upload != null) l.send('M', "Uploaded to host Downloads"); upload?.close(); upload = null }
                    else -> handle(l, type, String(data))
                }
                cmd = l.receive()
            }
        } finally {
            upload?.close()
            if (link != null) { link = null; screen = false; paused = false; camera(false); if (running) notice("Waiting for your controller") }
        }
    }

    private fun handle(l: Link, type: Char, arg: String) {
        val root = Environment.getExternalStorageDirectory().canonicalFile
        val f = File(root, arg).canonicalFile
        require(f.path.startsWith(root.path))
        when (type) {
            'S' -> {
                val b = getSystemService(BatteryManager::class.java)
                l.send('S', "Battery|${b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%\nCharging|${if (b.isCharging) "Yes" else "No"}\n" +
                    "Free storage|${root.usableSpace shr 30} GB\nScreen control|${if (ScreenService.me != null) "Ready" else "Off"}\nPhone|${Build.MODEL}")
            }
            'C' -> { paused = false; front = !front; camera(true) }
            'Q' -> level = arg.toInt().coerceIn(0, 2)
            'P' -> { paused = true; screen = false; camera(false); notice("Standby: controller connected") }
            'V' -> {
                paused = false
                screen = arg == "1" && ScreenService.me != null
                if (arg == "1" && !screen) l.send('M', "Turn on PrivatePhone in Accessibility on the host")
                camera(true)
                if (screen) { notice("SCREEN SHARED: controller connected"); wake(); share(l) }
                else notice("CAMERA LIVE: controller connected")
            }
            'T' -> if (screen) { wake(); ScreenService.me?.gesture(arg) }
            'K' -> if (screen) ScreenService.me?.key(arg)
            'I' -> if (screen) ScreenService.me?.type(arg)
            'L' -> l.send('L', arg + "\n" + f.listFiles().orEmpty().sortedBy { it.name }
                .joinToString("\n") { it.name + if (it.isDirectory) "/" else "" })
            'G' -> if (f.isFile) {
                l.send('N', f.name + "\n" + f.length())
                f.inputStream().use { i ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = i.read(buf); if (n < 0) break; l.send('F', buf.copyOf(n)) }
                }
                l.send('E')
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun wake() = getSystemService(PowerManager::class.java).newWakeLock(
        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "pp:screen").acquire(120_000)

    private fun share(l: Link) = thread {
        var prev: ByteArray? = null
        while (screen && link === l) {
            ScreenService.me?.shot(frames, intArrayOf(360, 540, 720)[level], intArrayOf(35, 50, 65)[level]) { jpg ->
                if (screen && !jpg.contentEquals(prev)) try { l.send('J', jpg); prev = jpg } catch (_: Exception) {}
            }
            Thread.sleep(longArrayOf(1500, 700, 400)[level])
        }
    }

    private fun camera(on: Boolean) = ContextCompat.getMainExecutor(this).execute {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val p = future.get()
            p.unbindAll()
            if (on && link != null && !screen && !paused) {
                val a = ImageAnalysis.Builder().build()
                var last = 0L
                a.setAnalyzer(frames) { img ->
                    img.use {
                        val now = SystemClock.elapsedRealtime()
                        if (now - last >= longArrayOf(400, 150, 90)[level]) {
                            last = now
                            val raw = it.toBitmap()
                            val m = Matrix().apply { postRotate(it.imageInfo.rotationDegrees.toFloat()) }
                            val out = ByteArrayOutputStream()
                            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).compress(Bitmap.CompressFormat.JPEG, intArrayOf(30, 50, 65)[level], out)
                            try { link?.send('J', out.toByteArray()) } catch (_: Exception) {}
                        }
                    }
                }
                p.bindToLifecycle(this, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, a)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun notice(text: String) {
        state.value = text
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("pp", "Host", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "pp").setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("PrivatePhone").setContentText(text).setOngoing(true).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
    }

    override fun onDestroy() {
        state.value = "Stopped"; running = false; server?.close(); client?.close(); lock?.release(); frames.shutdown()
        super.onDestroy()
    }
}
