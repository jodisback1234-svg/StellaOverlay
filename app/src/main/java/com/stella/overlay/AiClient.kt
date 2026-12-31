package com.stella.overlay

import android.content.Context
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AiDecision(
    val reply: String,
    val emote: String,
    val actionType: String?,
    val actionArgs: JSONObject,
    val done: Boolean
)

object AiClient {

    private const val TOOL_RULES =
        "\n\nRESPONSE FORMAT (STRICT JSON ONLY, NO MARKDOWN FENCES):\n" +
        "{\"reply\":\"short natural reply\",\"emote\":\"talk|wave|nod|happy|idle\",\"action\":null,\"done\":true}\n" +
        "If the user is just chatting or asking a question, keep \"action\":null and \"done\":true.\n" +
        "Only when the user asks you to control the phone, set \"done\":false (or true on final step) and \"action\":{\"type\":\"...\",\"args\":{...}}.\n" +
        "Allowed action types: open_app (args: app or package_name), open_url (url), tap (x,y), double_tap (x,y), long_press (x,y), " +
        "swipe (x1,y1,x2,y2,duration), text (text), home, back, recents, notifications, wifi_on, wifi_off, bluetooth_on, bluetooth_off, " +
        "flashlight_on, flashlight_off, lock_screen, volume_up, volume_down, force_stop (package_name), clear_cache (package_name), " +
        "uninstall_app (package_name), shell (cmd), wait (ms)."

    fun fetchModels(preset: ProviderPreset): List<String> {
        val base = preset.baseUrl.trimEnd('/')
        val urlStr = if (preset.type == "gemini") "$base/models?key=${preset.apiKey}"
        else if (base.endsWith("/models")) base else "$base/models"

        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 10000; readTimeout = 12000
            if (preset.type != "gemini" && preset.apiKey.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${preset.apiKey}")
            }
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.let { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) return emptyList()

        val out = mutableListOf<String>()
        val json = JSONObject(body)
        if (preset.type == "gemini") {
            val arr = json.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val name = arr.getJSONObject(i).optString("name").removePrefix("models/")
                if (name.isNotBlank()) out.add(name)
            }
        } else {
            val arr = json.optJSONArray("data") ?: json.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)
                val id = item?.optString("id")?.ifBlank { item.optString("name") } ?: arr.optString(i)
                if (id.isNotBlank()) out.add(id)
            }
        }
        return out.distinct().sorted()
    }

    suspend fun askStella(
        ctx: Context,
        userText: String,
        screenshotBase64: String,
        uiSummary: String,
        screenW: Int,
        screenH: Int,
        silentLive: Boolean
    ): AiDecision? {
        val preset = StellaStore.getActiveProvider(ctx)
        val sysPrompt = StellaStore.getSystemPrompt(ctx) + TOOL_RULES + "\nScreen size: ${screenW}x${screenH}."
        val history = StellaStore.getHistory(ctx)

        var includeImage = screenshotBase64.isNotBlank()
        var attempt = 0
        while (attempt < 3) {
            attempt++
            val res = try {
                val img = if (includeImage) screenshotBase64 else ""
                if (preset.type == "gemini") callGemini(ctx, preset, sysPrompt, history, userText, img, uiSummary)
                else callOpenAi(ctx, preset, sysPrompt, history, userText, img, uiSummary)
            } catch (_: Throwable) { 500 to "" }

            if (res.first in 200..299 && res.second.isNotBlank()) return parseDecision(res.second)
            if (res.first == 400 && includeImage) includeImage = false else delay(attempt * 1000L)
        }
        if (silentLive) return null
        return AiDecision("Hmm, my link hiccupped for a second. Check my provider settings or try again.", "nod", null, JSONObject(), true)
    }

    private fun callOpenAi(
        ctx: Context, preset: ProviderPreset, sysPrompt: String, history: List<ChatEntry>,
        userText: String, b64: String, uiSummary: String
    ): Pair<Int, String> {
        val base = preset.baseUrl.trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val msgs = JSONArray().apply { put(JSONObject().put("role", "system").put("content", sysPrompt)) }
        history.forEach { msgs.put(JSONObject().put("role", if (it.role == "assistant") "assistant" else "user").put("content", it.text)) }

        val promptText = if (uiSummary.isNotBlank()) "$userText\n\nVisible UI elements:\n$uiSummary" else userText
        if (b64.isNotBlank()) {
            val contentArr = JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", promptText))
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64")))
            }
            msgs.put(JSONObject().put("role", "user").put("content", contentArr))
        } else msgs.put(JSONObject().put("role", "user").put("content", promptText))

        val payload = JSONObject().put("model", preset.model.ifBlank { "default" }).put("messages", msgs).put("temperature", 0.4)
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 12000; readTimeout = 30000
            setRequestProperty("Content-Type", "application/json")
            if (preset.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${preset.apiKey}")
        }
        OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.let { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) return code to ""

        val root = JSONObject(body)
        val tokens = root.optJSONObject("usage")?.optInt("total_tokens", 0) ?: 0
        StellaStore.addUsage(ctx, if (tokens > 0) tokens else if (b64.isNotBlank()) 350 else 120)
        return code to root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "")
    }

    private fun callGemini(
        ctx: Context, preset: ProviderPreset, sysPrompt: String, history: List<ChatEntry>,
        userText: String, b64: String, uiSummary: String
    ): Pair<Int, String> {
        val base = preset.baseUrl.trimEnd('/')
        val model = preset.model.ifBlank { "gemini-2.5-flash" }
        val endpoint = "$base/models/$model:generateContent?key=${preset.apiKey}"

        val contents = JSONArray()
        history.forEach {
            contents.put(JSONObject().put("role", if (it.role == "assistant") "model" else "user")
                .put("parts", JSONArray().put(JSONObject().put("text", it.text))))
        }
        val promptText = if (uiSummary.isNotBlank()) "$userText\n\nVisible UI elements:\n$uiSummary" else userText
        val parts = JSONArray().apply {
            put(JSONObject().put("text", promptText))
            if (b64.isNotBlank()) put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
        }
        contents.put(JSONObject().put("role", "user").put("parts", parts))

        val payload = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sysPrompt))))
            .put("contents", contents)

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 12000; readTimeout = 30000
            setRequestProperty("Content-Type", "application/json")
        }
        OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.let { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) return code to ""

        val root = JSONObject(body)
        val tokens = root.optJSONObject("usageMetadata")?.optInt("totalTokenCount", 0) ?: 0
        StellaStore.addUsage(ctx, if (tokens > 0) tokens else if (b64.isNotBlank()) 350 else 120)
        return code to root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            .getJSONArray("parts").getJSONObject(0).optString("text", "")
    }

    private fun parseDecision(raw: String): AiDecision {
        val fence = "\u0060\u0060\u0060"
        val clean = raw.trim().removePrefix("${fence}json").removePrefix(fence).removeSuffix(fence).trim()
        val start = clean.indexOf('{'); val end = clean.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val o = JSONObject(clean.substring(start, end + 1))
                val act = o.optJSONObject("action")
                return AiDecision(
                    reply = o.optString("reply", ""),
                    emote = o.optString("emote", "talk"),
                    actionType = act?.optString("type")?.takeIf { it.isNotBlank() && it != "null" },
                    actionArgs = act?.optJSONObject("args") ?: JSONObject(),
                    done = o.optBoolean("done", act == null)
                )
            } catch (_: Throwable) {}
        }
        return AiDecision(clean, "talk", null, JSONObject(), true)
    }
}
