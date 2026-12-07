package com.sarfealam.orbai.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.sarfealam.orbai.MainActivity
import com.sarfealam.orbai.R
import com.sarfealam.orbai.ai.NvidiaAgentBrain
import com.sarfealam.orbai.security.SecureVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class OrbForegroundService : Service() {

    private var windowManager: WindowManager? = null
    private var orbView: View? = null
    private var tts: TextToSpeech? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1001, buildNotification())
        initTts()
        if (Settings.canDrawOverlays(this)) {
            attachFloatingOrb()
        }
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("hi", "IN")
            }
        }
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "orb_speak")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                "orb_ai_channel",
                "Orb AI 24x7 Agent",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "orb_ai_channel")
            .setContentTitle("Orb AI Agent सक्रिय है")
            .setContentText("टैप करें खोलने के लिए • Orb दबाकर स्क्रीन पूछें")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun attachFloatingOrb() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        orbView = LayoutInflater.from(this).inflate(R.layout.overlay_orb, null)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 320
        }

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var downTime = 0L

        orbView?.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downTime = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX - (event.rawX - touchX).toInt()
                    params.y = initY + (event.rawY - touchY).toInt()
                    windowManager?.updateViewLayout(orbView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val elapsed = System.currentTimeMillis() - downTime
                    val moved = kotlin.math.abs(event.rawX - touchX) + kotlin.math.abs(event.rawY - touchY)
                    if (moved < 20) {
                        if (elapsed > 550) {
                            analyzeCurrentScreenFromOrb()
                        } else {
                            val vault = SecureVault(this)
                            speak("जी ${vault.userName}, मैं सुन रहा हूँ!")
                            val open = Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                putExtra("auto_listen", true)
                            }
                            startActivity(open)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        windowManager?.addView(orbView, params)
    }

    private fun analyzeCurrentScreenFromOrb() {
        val acc = OrbAccessibilityService.instance
        if (acc == null) {
            Toast.makeText(this, "पहले Accessibility चालू करें", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Orb AI स्क्रीन देख रहा है...", Toast.LENGTH_SHORT).show()
        serviceScope.launch {
            val b64 = acc.captureScreenBase64()
            if (b64 == "SENSITIVE_BLOCKED") {
                speak("यह बैंकिंग या पासवर्ड स्क्रीन है, सुरक्षा के लिए इसे नहीं पढ़ूँगा।")
                return@launch
            }
            if (b64.isNullOrBlank()) {
                speak("स्क्रीन कैप्चर नहीं हो पाया, कृपया Android 11+ और Accessibility चेक करें।")
                return@launch
            }
            val vault = SecureVault(this@OrbForegroundService)
            val ans = NvidiaAgentBrain.analyzeScreen(
                b64,
                "इस स्क्रीन पर क्या चल रहा है? मुख्य बात और सही-गलत सलाह हिंदी में बताओ।",
                vault.userName,
                vault.nvidiaApiKey,
                vault.geminiApiKey
            )
            Toast.makeText(this@OrbForegroundService, ans, Toast.LENGTH_LONG).show()
            speak(ans)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        orbView?.let { windowManager?.removeView(it) }
        tts?.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
