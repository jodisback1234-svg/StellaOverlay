cat << 'EOF' > app/src/main/java/com/stella/overlay/AiClient.kt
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

data class AiDecision(val reply: String, val emote: String, val actionType: String?, val actionArgs: JSONObject, val done: Boolean)

object AiClient {
    private const val TOOL_RULES =
        "\n\nRESPONSE FORMAT (STRICT JSON ONLY, NO MARKDOWN FENCES):\n" +
        "{\"reply\":\"short natural reply\",\"emote\":\"talk|wave|nod|happy|idle\",\"action\":null,\"done\":true}\n" +
        "If just chatting, keep \"action\":null and \"done\":true. Only when asked to control the phone, set \"done\":false (or true on final step) and \"action\":{\"type\":\"...\",\"args\":{...}}.\n" +
        "Allowed types: open_app (app or package_name), open_url (url), tap (x,y), double_tap (x,y), long_press (x,y), swipe (x1,y1,x2,y2,duration), text (text), home, back, recents, notifications, wifi_on, wifi_off, bluetooth_on, bluetooth_off, flashlight_on, flashlight_off, lock_screen, volume_up, volume_down, force_stop (package_name), clear_cache (package_name), uninstall_app (package_name), shell (cmd), wait (ms)."

    fun fetchModels(preset: ProviderPreset): List<String> {
        val base = preset.baseUrl.trimEnd('/')
        val urlStr = if (preset.type == "gemini") "$base/models?key=${preset.apiKey}" else if (base.endsWith("/models")) base else "$base/models"
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 10000; readTimeout = 12000
            if (preset.type != "gemini" && preset.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${preset.apiKey}")
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.let { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) return emptyList()
        val out = mutableListOf<String>()
        val json = JSONObject(body)
        if (preset.type == "gemini") {
            val arr = json.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) { val n = arr.getJSONObject(i).optString("name").removePrefix("models/"); if (n.isNotBlank()) out.add(n) }
        } else {
            val arr = json.optJSONArray("data") ?: json.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i); val id = item?.optString("id")?.ifBlank { item.optString("name") } ?: arr.optString(i)
                if (id.isNotBlank()) out.add(id)
            }
        }
        return out.distinct().sorted()
    }

    suspend fun askStella(ctx: Context, userText: String, screenshotBase64: String, uiSummary: String, screenW: Int, screenH: Int, silentLive: Boolean): AiDecision? {
        val preset = StellaStore.getActiveProvider(ctx)
        if (preset.baseUrl.isBlank()) return if (silentLive) null else AiDecision("No API URL set. Open Setup and add Groq or OpenRouter.", "nod", null, JSONObject(), true)
        val sysPrompt = StellaStore.getSystemPrompt(ctx) + TOOL_RULES + "\nScreen size: ${screenW}x${screenH}."
        val history = StellaStore.getHistory(ctx)
        var includeImage = screenshotBase64.isNotBlank()
        var attempt = 0; var lastError = ""
        while (attempt < 2) {
            attempt++
            val res = try {
                val img = if (includeImage) screenshotBase64 else ""
                if (preset.type == "gemini") callGemini(ctx, preset, sysPrompt, history, userText, img, uiSummary)
                else callOpenAi(ctx, preset, sysPrompt, history, userText, img, uiSummary)
            } catch (t: Throwable) { 500 to (t.message ?: "Network error") }
            if (res.first in 200..299 && res.second.isNotBlank()) return parseDecision(res.second)
            lastError = "HTTP ${res.first}: ${res.second.take(140)}"
            if (res.first == 400 && includeImage) includeImage = false else if (res.first in 500..599) delay(700L) else break
        }
        return if (silentLive) null else AiDecision("API error ($lastError). Check your key or model in Setup.", "nod", null, JSONObject(), true)
    }

    private fun extractErr(body: String): String = try {
        JSONObject(body).optJSONObject("error")?.optString("message")?.ifBlank { body } ?: body
    } catch (_: Throwable) { body }

    private fun callOpenAi(ctx: Context, preset: ProviderPreset, sysPrompt: String, history: List<ChatEntry>, userText: String, b64: String, uiSummary: String): Pair<Int, String> {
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
            setRequestProperty("HTTP-Referer", "https://github.com/jodisback1234-svg/StellaOverlay")
            setRequestProperty("X-Title", "StellaOverlay")
            if (preset.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${preset.apiKey}")
        }
        OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.let { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) return code to extractErr(body)
        val root = JSONObject(body)
        val tokens = root.optJSONObject("usage")?.optInt("total_tokens", 0) ?: 0
        StellaStore.addUsage(ctx, if (tokens > 0) tokens else if (b64.isNotBlank()) 350 else 120)
        return code to root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "")
    }

    private fun callGemini(ctx: Context, preset: ProviderPreset, sysPrompt: String, history: List<ChatEntry>, userText: String, b64: String, uiSummary: String): Pair<Int, String> {
        val base = preset.baseUrl.trimEnd('/')
        val model = preset.model.ifBlank { "gemini-2.5-flash" }
        val endpoint = "$base/models/$model:generateContent?key=${preset.apiKey}"
        val contents = JSONArray()
        history.forEach { contents.put(JSONObject().put("role", if (it.role == "assistant") "model" else "user").put("parts", JSONArray().put(JSONObject().put("text", it.text)))) }
        val promptText = if (uiSummary.isNotBlank()) "$userText\n\nVisible UI elements:\n$uiSummary" else userText
        val parts = JSONArray().apply {
            put(JSONObject().put("text", promptText))
            if (b64.isNotBlank()) put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
        }
        contents.put(JSONObject().put("role", "user").put("parts", parts))
        val payload = JSONObject().put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sysPrompt)))).put("contents", contents)
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 12000; readTimeout = 30000; setRequestProperty("Content-Type", "application/json")
        }
        OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.let { BufferedReader(InputStreamReader(it)).readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) return code to extractErr(body)
        val root = JSONObject(body)
        val tokens = root.optJSONObject("usageMetadata")?.optInt("totalTokenCount", 0) ?: 0
        StellaStore.addUsage(ctx, if (tokens > 0) tokens else if (b64.isNotBlank()) 350 else 120)
        return code to root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).optString("text", "")
    }

    private fun parseDecision(raw: String): AiDecision {
        val fence = "\u0060\u0060\u0060"
        val clean = raw.trim().removePrefix("${fence}json").removePrefix(fence).removeSuffix(fence).trim()
        val start = clean.indexOf('{'); val end = clean.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val o = JSONObject(clean.substring(start, end + 1)); val act = o.optJSONObject("action")
                return AiDecision(o.optString("reply", ""), o.optString("emote", "talk"), act?.optString("type")?.takeIf { it.isNotBlank() && it != "null" }, act?.optJSONObject("args") ?: JSONObject(), o.optBoolean("done", act == null))
            } catch (_: Throwable) {}
        }
        return AiDecision(clean, "talk", null, JSONObject(), true)
    }
}
EOF

cat << 'EOF' > app/src/main/java/com/stella/overlay/DeviceController.kt
package com.stella.overlay

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.IBinder
import android.util.Base64
import android.util.Log
import android.util.Xml
import android.webkit.JavascriptInterface
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.StringReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

class ShellUserService : IShellService.Stub() {
    override fun destroy() = exitProcess(0)
    override fun exec(cmd: String): String = try {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
        p.waitFor(15, TimeUnit.SECONDS); out.trim()
    } catch (e: Exception) { "ERR: ${e.message}" }

    override fun captureScreenJpegBase64(maxWidth: Int, quality: Int): String {
        var raw: Bitmap? = null; var scaled: Bitmap? = null
        return try {
            val p = ProcessBuilder("screencap", "-p").start()
            val bytes = p.inputStream.readBytes(); p.waitFor(10, TimeUnit.SECONDS)
            if (bytes.isEmpty()) return ""
            raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return ""
            val tgt = if (maxWidth > 0 && raw.width > maxWidth) {
                val h = (raw.height * (maxWidth.toFloat() / raw.width)).toInt().coerceAtLeast(1)
                scaled = Bitmap.createScaledBitmap(raw, maxWidth, h, true); scaled!!
            } else raw
            val baos = ByteArrayOutputStream()
            tgt.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 90), baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        } catch (_: Throwable) { "" } finally {
            if (scaled != null && scaled != raw) scaled.recycle(); raw?.recycle()
        }
    }

    override fun dumpUiSummary(): String =
        DeviceController.parseUiXml(exec("uiautomator dump /data/local/tmp/stella_ui.xml >/dev/null 2>&1 && cat /data/local/tmp/stella_ui.xml"))
}

class DeviceController(private val context: Context) {
    companion object {
        @Volatile private var cachedRoot: Boolean? = null
        fun parseUiXml(xml: String): String {
            val start = xml.indexOf("<hierarchy"); if (start < 0) return ""
            return try {
                val parser = Xml.newPullParser().apply { setInput(StringReader(xml.substring(start))) }
                val sb = StringBuilder(); var count = 0; val regex = Regex("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]")
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT && count < 50) {
                    if (ev == XmlPullParser.START_TAG && parser.name == "node") {
                        val t = parser.getAttributeValue(null, "text")?.trim().orEmpty()
                        val d = parser.getAttributeValue(null, "content-desc")?.trim().orEmpty()
                        val c = parser.getAttributeValue(null, "clickable") == "true"
                        val b = parser.getAttributeValue(null, "bounds").orEmpty()
                        if ((t.isNotEmpty() || d.isNotEmpty() || c) && b.isNotEmpty()) {
                            val m = regex.find(b)
                            if (m != null) {
                                val cx = (m.groupValues[1].toInt() + m.groupValues[3].toInt()) / 2
                                val cy = (m.groupValues[2].toInt() + m.groupValues[4].toInt()) / 2
                                val lbl = (t.ifEmpty { d }).take(40)
                                if (lbl.isNotEmpty() || c) { sb.append("[$lbl] @($cx,$cy)${if (c) "*" else ""}\n"); count++ }
                            }
                        }
                    }
                    ev = parser.next()
                }
                sb.toString().trim()
            } catch (_: Throwable) { "" }
        }
    }

    private val blockedPrefixes = listOf("com.android.", "com.miui.", "com.xiaomi.", "com.google.android.gms", "com.mediatek.", "com.qualcomm.")
    @Volatile private var shellService: IShellService? = null
    private val userServiceArgs = Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellUserService::class.java.name))
        .daemon(false).processNameSuffix("shell").debuggable(BuildConfig.DEBUG).version(BuildConfig.VERSION_CODE)
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) { if (service != null && service.pingBinder()) shellService = IShellService.Stub.asInterface(service) }
        override fun onServiceDisconnected(name: ComponentName?) { shellService = null }
    }

    fun hasRoot(forceRefresh: Boolean = false): Boolean {
        if (!forceRefresh) cachedRoot?.let { return it }
        val ok = try {
            val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            if (!p.waitFor(1200, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); false }
            else BufferedReader(InputStreamReader(p.inputStream)).readText().contains("uid=0")
        } catch (_: Throwable) { false }
        cachedRoot = ok; return ok
    }

    fun hasShizuku(): Boolean = try { Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (_: Throwable) { false }
    fun bindShizuku() { try { if (hasShizuku() && shellService == null) Shizuku.bindUserService(userServiceArgs, connection) } catch (_: Throwable) {} }
    fun unbind() { try { if (shellService != null) Shizuku.unbindUserService(userServiceArgs, connection, true) } catch (_: Throwable) {} finally { shellService = null } }

    private fun execSu(cmd: String): String = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = BufferedReader(InputStreamReader(p.inputStream)).readText(); p.waitFor(15, TimeUnit.SECONDS); out.trim()
    } catch (e: Exception) { "ERR: ${e.message}" }

    fun execPrivileged(cmd: String): String {
        val engine = StellaStore.getControlEngine(context)
        if (engine == "root") return execSu(cmd)
        if (hasShizuku()) {
            bindShizuku(); shellService?.let { return try { it.exec(cmd) } catch (e: Throwable) { "ERR: ${e.message}" } }
            if (engine == "shizuku") return "SHIZUKU_NOT_BOUND"
        }
        return if (engine == "auto" && hasRoot()) execSu(cmd) else "NO_PRIVILEGE"
    }

    fun captureScreenBase64(maxWidth: Int = 640, quality: Int = 60): String {
        val engine = StellaStore.getControlEngine(context)
        if (engine != "root" && hasShizuku()) {
            bindShizuku()
            try { val r = shellService?.captureScreenJpegBase64(maxWidth, quality); if (!r.isNullOrBlank()) return r } catch (_: Throwable) {}
            if (engine == "shizuku") return ""
        }
        if (engine == "root" || (engine == "auto" && hasRoot())) {
            var raw: Bitmap? = null; var scaled: Bitmap? = null
            try {
                val p = ProcessBuilder("su", "-c", "screencap -p").start()
                val bytes = p.inputStream.readBytes(); p.waitFor(10, TimeUnit.SECONDS)
                if (bytes.isNotEmpty()) {
                    raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (raw != null) {
                        val tgt = if (raw.width > maxWidth) { val h = (raw.height * (maxWidth.toFloat() / raw.width)).toInt().coerceAtLeast(1); scaled = Bitmap.createScaledBitmap(raw, maxWidth, h, true); scaled!! } else raw
                        val baos = ByteArrayOutputStream(); tgt.compress(Bitmap.CompressFormat.JPEG, quality, baos); return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    }
                }
            } catch (_: Throwable) {} finally { if (scaled != null && scaled != raw) scaled.recycle(); raw?.recycle() }
        }
        return ""
    }

    fun dumpUiSummary(): String {
        val engine = StellaStore.getControlEngine(context)
        if (engine != "root" && hasShizuku()) {
            bindShizuku(); try { val s = shellService?.dumpUiSummary(); if (!s.isNullOrBlank()) return s } catch (_: Throwable) {}
            if (engine == "shizuku") return ""
        }
        if (engine == "root" || (engine == "auto" && hasRoot())) {
            return parseUiXml(execSu("uiautomator dump /data/local/tmp/stella_ui.xml >/dev/null 2>&1 && cat /data/local/tmp/stella_ui.xml"))
        }
        return ""
    }

    private fun launchApp(query: String): String {
        val q = query.trim().lowercase(); if (q.isEmpty()) return "empty app"; val pm = context.packageManager
        pm.getLaunchIntentForPackage(query.trim())?.let { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(it); return "opened $query" }
        val match = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .firstOrNull { it.loadLabel(pm).toString().lowercase().contains(q) || it.activityInfo.packageName.lowercase().contains(q) }
        return if (match != null) {
            pm.getLaunchIntentForPackage(match.activityInfo.packageName)?.let { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(it) }
            "opened ${match.loadLabel(pm)}"
        } else "app not found: $query"
    }

    private fun setTorch(
