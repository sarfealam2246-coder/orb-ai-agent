package com.sarfealam.orbai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.sarfealam.orbai.agent.OrbAccessibilityService
import com.sarfealam.orbai.agent.OrbForegroundService
import com.sarfealam.orbai.agent.PhoneActionExecutor
import com.sarfealam.orbai.ai.NvidiaAgentBrain
import com.sarfealam.orbai.databinding.ActivityMainBinding
import com.sarfealam.orbai.security.SecureVault
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var vault: SecureVault
    private var tts: TextToSpeech? = null
    private var greetedOnce = false

    private val nvidiaModels = listOf(
        "meta/llama-3.3-70b-instruct",
        "qwen/qwen2.5-72b-instruct",
        "deepseek-ai/deepseek-r1",
        "mistralai/mistral-large-2-instruct"
    )

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                binding.etCommand.setText(spoken)
                runAgentCommand(spoken)
            }
        }
    }

    private val runtimePermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateStatusIndicators()
        requestIgnoreBatteryOptimization()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        vault = SecureVault(this)
        setupModelSpinner()
        loadVaultFields()
        initTtsAndWelcome()
        setupListeners()
        updateStatusIndicators()

        if (intent?.getBooleanExtra("auto_listen", false) == true) {
            startVoiceInput()
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatusIndicators()
    }

    private fun setupModelSpinner() {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, nvidiaModels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spNvidiaModel.adapter = adapter
    }

    private fun loadVaultFields() {
        binding.etUserName.setText(vault.userName)
        binding.etNvidiaKey.setText(vault.nvidiaApiKey)
        binding.etGeminiKey.setText(vault.geminiApiKey)
        val idx = nvidiaModels.indexOf(vault.nvidiaModel)
        if (idx >= 0) binding.spNvidiaModel.setSelection(idx)
    }

    private fun buildGreeting(): String {
        val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val timeWord = when {
            hr < 12 -> "सुप्रभात"
            hr < 17 -> "नमस्ते"
            else -> "शुभ संध्या"
        }
        return "$timeWord ${vault.userName}! Orb AI 24×7 तैयार है।"
    }

    private fun initTtsAndWelcome() {
        val greeting = buildGreeting()
        binding.tvGreeting.text = greeting
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("hi", "IN")
                if (!greetedOnce) {
                    greetedOnce = true
                    speakOut(greeting)
                }
            }
        }
    }

    private fun speakOut(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "orb_main_tts")
    }

    private fun setupListeners() {
        binding.btnVoiceMic.setOnClickListener { startVoiceInput() }
        binding.btnRunCommand.setOnClickListener {
            val txt = binding.etCommand.text.toString().trim()
            if (txt.isNotBlank()) runAgentCommand(txt)
        }
        binding.btnAnalyzeScreenNow.setOnClickListener { runScreenCopilot() }

        binding.btnPermAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.btnPermOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            } else {
                Toast.makeText(this, "Floating Orb Overlay पहले से On है!", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnPermRuntime.setOnClickListener {
            val perms = mutableListOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CONTACTS
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            runtimePermLauncher.launch(perms.toTypedArray())
        }

        binding.btnToggle24x7.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "पहले Floating Orb (Overlay) परमिशन On करें", Toast.LENGTH_SHORT).show()
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
                return@setOnClickListener
            }
            val svc = Intent(this, OrbForegroundService::class.java)
            ContextCompat.startForegroundService(this, svc)
            Toast.makeText(this, "24×7 Floating Orb चालू हो गया!", Toast.LENGTH_SHORT).show()
            speakOut("24 घंटे वाला फ्लोटिंग ऑर्ब चालू हो गया है ${vault.userName}।")
        }

        binding.btnSaveVault.setOnClickListener {
            vault.userName = binding.etUserName.text.toString()
            vault.nvidiaApiKey = binding.etNvidiaKey.text.toString()
            vault.geminiApiKey = binding.etGeminiKey.text.toString()
            vault.nvidiaModel = nvidiaModels[binding.spNvidiaModel.selectedItemPosition]
            val g = buildGreeting()
            binding.tvGreeting.text = g
            updateStatusIndicators()
            Toast.makeText(this, "🔐 AES-256 Vault में सुरक्षित सेव हो गया!", Toast.LENGTH_SHORT).show()
            speakOut("चाबियाँ सुरक्षित सेव हो गई हैं, $g")
        }
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "बोलो ${vault.userName}...")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "इस फोन में Google Speech उपलब्ध नहीं है", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setLoopStep(step: Int) {
        val blue = Color.parseColor("#3B82F6")
        val green = Color.parseColor("#10B981")
        val dim = Color.parseColor("#71717A")
        binding.stepPlan.setTextColor(if (step == 1) blue else green)
        binding.stepExec.setTextColor(if (step == 2) blue else if (step > 2) green else dim)
        binding.stepVerify.setTextColor(if (step == 3) green else dim)
    }

    private fun runAgentCommand(command: String) {
        setLoopStep(1)
        binding.tvResponse.text = "सोच रहा हूँ..."
        lifecycleScope.launch {
            val plan = NvidiaAgentBrain.planCommand(
                command,
                vault.userName,
                vault.nvidiaApiKey,
                vault.nvidiaModel,
                vault.geminiApiKey
            )
            setLoopStep(2)
            if (plan.action == "ANALYZE_SCREEN") {
                runScreenCopilot(command)
                return@launch
            }
            val actionResult = PhoneActionExecutor.execute(this@MainActivity, plan)
            val finalReply = if (plan.action == "NONE") plan.replyHi else "${plan.replyHi}\n→ $actionResult"
            setLoopStep(3)
            binding.tvResponse.text = finalReply
            speakOut(plan.replyHi)
        }
    }

    private fun runScreenCopilot(customQuestion: String = "") {
        val acc = OrbAccessibilityService.instance
        if (acc == null) {
            binding.tvResponse.text = "स्क्रीन पढ़ने के लिए पहले Accessibility चालू करें।"
            speakOut("कृपया पहले Accessibility परमिशन चालू करें।")
            return
        }
        setLoopStep(1)
        binding.tvResponse.text = "स्क्रीन पढ़ रहा हूँ..."
        lifecycleScope.launch {
            val b64 = acc.captureScreenBase64()
            if (b64 == "SENSITIVE_BLOCKED") {
                binding.tvResponse.text = "🔒 बैंकिंग या पासवर्ड स्क्रीन पर सुरक्षा कारण से स्क्रीन कैप्चर बंद रहता है।"
                return@launch
            }
            if (b64.isNullOrBlank()) {
                binding.tvResponse.text = "स्क्रीन कैप्चर नहीं हो पाया (Android 11+ आवश्यक है)।"
                return@launch
            }
            setLoopStep(2)
            val answer = NvidiaAgentBrain.analyzeScreen(
                b64,
                customQuestion,
                vault.userName,
                vault.nvidiaApiKey,
                vault.geminiApiKey
            )
            setLoopStep(3)
            binding.tvResponse.text = answer
            speakOut(answer)
        }
    }

    private fun updateStatusIndicators() {
        val hasKey = vault.nvidiaApiKey.isNotBlank() || vault.geminiApiKey.isNotBlank()
        val hasAcc = OrbAccessibilityService.instance != null
        val hasOverlay = Settings.canDrawOverlays(this)

        binding.tvLoopBadge.text = if (hasKey && hasAcc) "● ACTIVE" else "● SETUP"
        binding.tvLoopBadge.setTextColor(
            Color.parseColor(if (hasKey && hasAcc) "#10B981" else "#F59E0B")
        )
        binding.btnPermAccessibility.text = if (hasAcc) "✅ Screen & Touch Control (Connected)" else "⚙️ Screen & Touch Control (Accessibility)"
        binding.btnPermOverlay.text = if (hasOverlay) "✅ 24×7 Floating Orb (Connected)" else "⚙️ 24×7 Floating Orb (Overlay)"
    }

    private fun requestIgnoreBatteryOptimization() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
