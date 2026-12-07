package com.sarfealam.orbai.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AgentActionPlan(
    val replyHi: String,
    val action: String,
    val target: String
)

object NvidiaAgentBrain {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private fun systemPrompt(userName: String): String = """
You are Orb AI, $userName's personal 24x7 Android AI Agent.
Always greet/address $userName warmly and naturally in Hindi/Hinglish.
Return ONLY valid JSON with keys:
- "reply_hi": short helpful Hindi/Hinglish response to speak aloud.
- "action": one of ["NONE", "OPEN_APP", "YOUTUBE_SEARCH", "CALL_CONTACT", "DIAL_NUMBER", "TAP_TEXT", "SCROLL_DOWN", "SCROLL_UP", "BACK", "HOME", "ANALYZE_SCREEN"]
- "target": app name, YouTube query, contact/phone number, or exact button text to tap (empty string if none).

Rules:
- For trading/finance/shopping screen analysis, give educational observations (trend, risks, clarity) and NEVER guarantee profits.
- Never attempt automated financial transactions or password entry.
""".trimIndent()

    suspend fun planCommand(
        userText: String,
        userName: String,
        nvidiaKey: String,
        nvidiaModel: String,
        geminiKey: String
    ): AgentActionPlan = withContext(Dispatchers.IO) {
        if (nvidiaKey.isNotBlank()) {
            callNvidiaText(userText, userName, nvidiaKey, nvidiaModel)?.let { return@withContext it }
        }
        if (geminiKey.isNotBlank()) {
            callGeminiText(userText, userName, geminiKey)?.let { return@withContext it }
        }
        AgentActionPlan(
            replyHi = "कृपया पहले 🔐 Vault में अपनी NVIDIA Master Key या Gemini Key सेव करें।",
            action = "NONE",
            target = ""
        )
    }

    suspend fun analyzeScreen(
        screenshotBase64: String,
        userPrompt: String,
        userName: String,
        nvidiaKey: String,
        geminiKey: String
    ): String = withContext(Dispatchers.IO) {
        val question = userPrompt.ifBlank {
            "इस स्क्रीन पर क्या दिख रहा है? मुख्य बातें, कोई गलती या रिस्क हो तो आसान हिंदी में बताओ।"
        }
        if (nvidiaKey.isNotBlank()) {
            callNvidiaVision(screenshotBase64, question, userName, nvidiaKey)?.let { return@withContext it }
        }
        if (geminiKey.isNotBlank()) {
            callGeminiVision(screenshotBase64, question, userName, geminiKey)?.let { return@withContext it }
        }
        "स्क्रीन पढ़ने के लिए NVIDIA Master Key या Gemini Key ज़रूरी है।"
    }

    private fun parsePlanJson(raw: String): AgentActionPlan {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return try {
            val obj = JSONObject(cleaned)
            AgentActionPlan(
                replyHi = obj.optString("reply_hi", "जी भाई, हो गया।"),
                action = obj.optString("action", "NONE").uppercase(),
                target = obj.optString("target", "")
            )
        } catch (_: Exception) {
            AgentActionPlan(replyHi = cleaned.take(300), action = "NONE", target = "")
        }
    }

    private fun callNvidiaText(
        userText: String,
        userName: String,
        apiKey: String,
        model: String
    ): AgentActionPlan? {
        return try {
            val payload = JSONObject().apply {
                put("model", model.ifBlank { "meta/llama-3.3-70b-instruct" })
                put("temperature", 0.3)
                put("max_tokens", 400)
                put("messages", JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt(userName)))
                    put(JSONObject().put("role", "user").put("content", userText))
                })
            }
            val req = Request.Builder()
                .url("https://integrate.api.nvidia.com/v1/chat/completions")
                .addHeader("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = JSONObject(res.body?.string() ?: return null)
                val content = body.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                parsePlanJson(content)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun callNvidiaVision(
        b64: String,
        question: String,
        userName: String,
        apiKey: String
    ): String? {
        return try {
            val userContent = JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", "$userName पूछ रहे हैं: $question (जवाब छोटे और साफ हिंदी में दें; ट्रेडिंग चार्ट हो तो सिर्फ ट्रेंड, सपोर्ट/रेज़िस्टेंस और रिस्क समझाएँ, पक्के मुनाफे का दावा न करें।)"))
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64")))
            }
            val payload = JSONObject().apply {
                put("model", "meta/llama-3.2-90b-vision-instruct")
                put("temperature", 0.3)
                put("max_tokens", 450)
                put("messages", JSONArray().apply {
                    put(JSONObject().put("role", "user").put("content", userContent))
                })
            }
            val req = Request.Builder()
                .url("https://integrate.api.nvidia.com/v1/chat/completions")
                .addHeader("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = JSONObject(res.body?.string() ?: return null)
                body.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun callGeminiText(userText: String, userName: String, apiKey: String): AgentActionPlan? {
        return try {
            val payload = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().put("parts", JSONArray().apply {
                        put(JSONObject().put("text", "${systemPrompt(userName)}\n\nUser: $userText"))
                    }))
                })
                put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
            }
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = JSONObject(res.body?.string() ?: return null)
                val txt = body.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                parsePlanJson(txt)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun callGeminiVision(b64: String, question: String, userName: String, apiKey: String): String? {
        return try {
            val payload = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().put("parts", JSONArray().apply {
                        put(JSONObject().put("text", "$userName पूछ रहे हैं: $question (साफ हिंदी में समझाएँ; ट्रेडिंग/फाइनेंस स्क्रीन पर सिर्फ ट्रेंड व रिस्क बताएँ)।"))
                        put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
                    }))
                })
            }
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val body = JSONObject(res.body?.string() ?: return null)
                body.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
            }
        } catch (_: Exception) {
            null
        }
    }
}
