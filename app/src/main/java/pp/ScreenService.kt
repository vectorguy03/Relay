package pp
import android.accessibilityservice.*
import android.graphics.*
import android.os.Bundle
import android.view.Display
import android.view.accessibility.*
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

class ScreenService : AccessibilityService() {
    companion object { @Volatile var me: ScreenService? = null }
    override fun onServiceConnected() { me = this }
    override fun onDestroy() { me = null; super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun shot(ex: Executor, width: Int, quality: Int, done: (ByteArray) -> Unit) = takeScreenshot(Display.DEFAULT_DISPLAY, ex, object : TakeScreenshotCallback {
        override fun onSuccess(r: ScreenshotResult) {
            val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace) ?: return
            val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
            r.hardwareBuffer.close()
            val small = Bitmap.createScaledBitmap(soft, width, width * soft.height / soft.width, true)
            done(ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray())
        }
        override fun onFailure(code: Int) {}
    })

    fun gesture(arg: String) {
        val v = arg.split(",").map { it.toFloat() }
        val m = resources.displayMetrics
        val size = getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
        fun x(f: Float) = f.coerceIn(0f, 1f) * (size.width() - 1)
        fun y(f: Float) = f.coerceIn(0f, 1f) * (size.height() - 1)
        val p = Path().apply { moveTo(x(v[0]), y(v[1])); lineTo(x(v[2]), y(v[3])) }
        dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, v[4].toLong())).build(), null, null)
    }

    fun key(k: String) {
        performGlobalAction(when (k) { "back" -> GLOBAL_ACTION_BACK; "home" -> GLOBAL_ACTION_HOME; else -> GLOBAL_ACTION_RECENTS })
    }

    fun type(text: String) {
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
