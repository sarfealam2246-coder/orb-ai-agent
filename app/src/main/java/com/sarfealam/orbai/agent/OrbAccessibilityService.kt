package com.sarfealam.orbai.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

class OrbAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: OrbAccessibilityService? = null
            private set

        private val SENSITIVE_PACKAGES = setOf(
            "com.phonepe.app",
            "com.google.android.apps.nbu.paisa.user",
            "net.one97.paytm",
            "in.org.npci.upiapp",
            "com.dreamplug.androidapp",
            "com.sbi.lotusintouch",
            "com.csam.icici.bank.imobile",
            "com.snapwork.hdfc"
        )
    }

    @Volatile
    var currentPackageName: String = ""
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event?.packageName?.toString()?.let { currentPackageName = it }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun isSensitiveScreen(): Boolean {
        val pkg = currentPackageName.lowercase()
        if (SENSITIVE_PACKAGES.any { pkg.contains(it) }) return true
        val root = rootInActiveWindow ?: return false
        return hasPasswordField(root)
    }

    private fun hasPasswordField(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        if (node.isPassword) return true
        for (i in 0 until node.childCount) {
            if (hasPasswordField(node.getChild(i))) return true
        }
        return false
    }

    fun findAndClickText(targetText: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = root.findAccessibilityNodeInfosByText(targetText) ?: return false
        for (n in nodes) {
            var cur: AccessibilityNodeInfo? = n
            while (cur != null) {
                if (cur.isClickable) {
                    return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                cur = cur.parent
            }
        }
        return false
    }

    fun scrollScreen(down: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val startY = if (down) dm.heightPixels * 0.72f else dm.heightPixels * 0.28f
        val endY = if (down) dm.heightPixels * 0.28f else dm.heightPixels * 0.72f
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 320)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    suspend fun captureScreenBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (isSensitiveScreen()) return "SENSITIVE_BLOCKED"
        return suspendCoroutine { cont ->
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hw = screenshot.hardwareBuffer
                            val cs = screenshot.colorSpace
                            val bmp = Bitmap.wrapHardwareBuffer(hw, cs)
                            if (bmp != null) {
                                val soft = bmp.copy(Bitmap.Config.ARGB_8888, false)
                                val scaled = Bitmap.createScaledBitmap(soft, 720, (720f * soft.height / soft.width).toInt().coerceAtLeast(1), true)
                                val baos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                                hw.close()
                                cont.resume(Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP))
                                return
                            }
                            hw.close()
                        } catch (_: Exception) {
                        }
                        cont.resume(null)
                    }

                    override fun onFailure(errorCode: Int) {
                        cont.resume(null)
                    }
                }
            )
        }
    }
}
