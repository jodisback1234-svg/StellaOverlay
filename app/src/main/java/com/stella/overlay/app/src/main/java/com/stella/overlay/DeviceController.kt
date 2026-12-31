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

    override fun exec(cmd: String): String {
        return try {
            val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
            val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
            p.waitFor(15, TimeUnit.SECONDS)
            out.trim()
        } catch (e: Exception) {
            "ERR: ${e.message}"
        }
    }

    override fun captureScreenJpegBase64(maxWidth: Int, quality: Int): String {
        var raw: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val p = ProcessBuilder("screencap", "-p").start()
            val bytes = p.inputStream.readBytes()
            p.waitFor(10, TimeUnit.SECONDS)
            if (bytes.isEmpty()) return ""
            raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return ""
            val tgt = if (maxWidth > 0 && raw.width > maxWidth) {
                val h = (raw.height * (maxWidth.toFloat() / raw.width)).toInt().coerceAtLeast(1)
                scaled = Bitmap.createScaledBitmap(raw, maxWidth, h, true)
                scaled!!
            } else raw
            val baos = ByteArrayOutputStream()
            tgt.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 90), baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        } catch (_: Throwable) { "" } finally {
            if (scaled != null && scaled != raw) scaled.recycle()
            raw?.recycle()
        }
    }

    override fun dumpUiSummary(): String =
        DeviceController.parseUiXml(exec("uiautomator dump /data/local/tmp/stella_ui.xml >/dev/null 2>&1 && cat /data/local/tmp/stella_ui.xml"))
}

class DeviceController(private val context: Context) {

    companion object {
        fun parseUiXml(xml: String): String {
            val start = xml.indexOf("<hierarchy")
            if (start < 0) return ""
            return try {
                val parser = Xml.newPullParser().apply { setInput(StringReader(xml.substring(start))) }
                val sb = StringBuilder()
                var count = 0
                val regex = Regex("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]")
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
                                if (lbl.isNotEmpty() || c) {
                                    sb.append("[$lbl] @($cx,$cy)${if (c) "*" else ""}\n")
                                    count++
                                }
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
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service != null && service.pingBinder()) shellService = IShellService.Stub.asInterface(service)
        }
        override fun onServiceDisconnected(name: ComponentName?) { shellService = null }
    }

    fun hasRoot(): Boolean = try {
        val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
        val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
        p.waitFor(3, TimeUnit.SECONDS)
        out.contains("uid=0")
    } catch (_: Throwable) { false }

    fun hasShizuku(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun bindShizuku() {
        try { if (hasShizuku() && shellService == null) Shizuku.bindUserService(userServiceArgs, connection) } catch (_: Throwable) {}
    }

    fun unbind() {
        try { if (shellService != null) Shizuku.unbindUserService(userServiceArgs, connection, true) } catch (_: Throwable) {}
        finally { shellService = null }
    }

    private fun execSu(cmd: String): String = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = BufferedReader(InputStreamReader(p.inputStream)).readText()
        p.waitFor(15, TimeUnit.SECONDS)
        out.trim()
    } catch (e: Exception) { "ERR: ${e.message}" }

    fun execPrivileged(cmd: String): String {
        val engine = StellaStore.getControlEngine(context)
        if (engine == "root" || (engine == "auto" && hasRoot())) return execSu(cmd)
        bindShizuku()
        shellService?.let { return try { it.exec(cmd) } catch (e: Throwable) { "ERR: ${e.message}" } }
        if (hasRoot()) return execSu(cmd)
        return "NO_PRIVILEGE"
    }

    fun captureScreenBase64(maxWidth: Int = 640, quality: Int = 60): String {
        val engine = StellaStore.getControlEngine(context)
        if (engine == "root" || (engine == "auto" && hasRoot())) {
            var raw: Bitmap? = null; var scaled: Bitmap? = null
            try {
                val p = ProcessBuilder("su", "-c", "screencap -p").start()
                val bytes = p.inputStream.readBytes(); p.waitFor(10, TimeUnit.SECONDS)
                if (bytes.isNotEmpty()) {
                    raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (raw != null) {
                        val tgt = if (raw.width > maxWidth) {
                            val h = (raw.height * (maxWidth.toFloat() / raw.width)).toInt().coerceAtLeast(1)
                            scaled = Bitmap.createScaledBitmap(raw, maxWidth, h, true); scaled!!
                        } else raw
                        val baos = ByteArrayOutputStream()
                        tgt.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    }
                }
            } catch (_: Throwable) {} finally {
                if (scaled != null && scaled != raw) scaled.recycle(); raw?.recycle()
            }
        }
        bindShizuku()
        return try { shellService?.captureScreenJpegBase64(maxWidth, quality) ?: "" } catch (_: Throwable) { "" }
    }

    fun dumpUiSummary(): String {
        val engine = StellaStore.getControlEngine(context)
        if (engine == "root" || (engine == "auto" && hasRoot())) {
            return parseUiXml(execSu("uiautomator dump /data/local/tmp/stella_ui.xml >/dev/null 2>&1 && cat /data/local/tmp/stella_ui.xml"))
        }
        bindShizuku()
        return try { shellService?.dumpUiSummary() ?: "" } catch (_: Throwable) { "" }
    }

    private fun launchApp(query: String): String {
        val q = query.trim().lowercase(); if (q.isEmpty()) return "empty app"
        val pm = context.packageManager
        pm.getLaunchIntentForPackage(query.trim())?.let { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(it); return "opened $query" }
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val match = apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(q) || it.activityInfo.packageName.lowercase().contains(q) }
        return if (match != null) {
            pm.getLaunchIntentForPackage(match.activityInfo.packageName)?.let { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(it) }
            "opened ${match.loadLabel(pm)}"
        } else "app not found: $query"
    }

    private fun setTorch(on: Boolean): String { return try {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull() ?: return "no camera"
        cm.setTorchMode(id, on); "flashlight ${if (on) "on" else "off"}"
    } catch (e: Exception) { "torch failed: ${e.message}" } }

    fun executeAction(type: String, args: JSONObject): String = when (type.lowercase()) {
        "open_url" -> args.optString("url").let {
            if (it.startsWith("http://") || it.startsWith("https://")) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }); "opened url"
            } else "bad url"
        }
        "open_app" -> launchApp(args.optString("app").ifEmpty { args.optString("package_name") })
        "open_banyu" -> launchApp("伴语").let { if (it.startsWith("app not")) launchApp("banyu") else it }
        "tap" -> args.optInt("x", -1).let { x -> val y = args.optInt("y", -1); if (x >= 0 && y >= 0) execPrivileged("input tap $x $y") else "bad coords" }
        "double_tap" -> args.optInt("x", -1).let { x -> val y = args.optInt("y", -1); if (x >= 0 && y >= 0) execPrivileged("input tap $x $y && input tap $x $y") else "bad coords" }
        "long_press" -> args.optInt("x", -1).let { x -> val y = args.optInt("y", -1); if (x >= 0 && y >= 0) execPrivileged("input swipe $x $y $x $y 800") else "bad coords" }
        "swipe" -> execPrivileged("input swipe ${args.optInt("x1", 0)} ${args.optInt("y1", 0)} ${args.optInt("x2", 0)} ${args.optInt("y2", 0)} ${args.optInt("duration", 300).coerceIn(50, 3000)}")
        "text", "type" -> execPrivileged("input text '${args.optString("text").replace("'", "'\\''").replace(" ", "%s")}'")
        "home" -> execPrivileged("input keyevent 3")
        "back" -> execPrivileged("input keyevent 4")
        "recents" -> execPrivileged("input keyevent 187")
        "lock_screen" -> execPrivileged("input keyevent 26")
        "volume_up" -> execPrivileged("input keyevent 24")
        "volume_down" -> execPrivileged("input keyevent 25")
        "notifications" -> execPrivileged("cmd statusbar expand-notifications")
        "wifi_on" -> execPrivileged("svc wifi enable")
        "wifi_off" -> execPrivileged("svc wifi disable")
        "bluetooth_on" -> execPrivileged("svc bluetooth enable")
        "bluetooth_off" -> execPrivileged("svc bluetooth disable")
        "flashlight_on" -> setTorch(true)
        "flashlight_off" -> setTorch(false)
        "keyevent" -> args.optInt("code", -1).let { if (it > 0) execPrivileged("input keyevent $it") else "bad key" }
        "force_stop" -> sanitizePkg(args).let { if (it.isEmpty()) "blocked" else execPrivileged("am force-stop $it") }
        "clear_cache" -> sanitizePkg(args).let { if (it.isEmpty()) "blocked" else execPrivileged("rm -rf /data/data/$it/cache/* /sdcard/Android/data/$it/cache/*") }
        "uninstall_app" -> sanitizePkg(args).let { if (it.isEmpty()) "blocked" else execPrivileged("pm uninstall --user 0 $it") }
        "shell" -> args.optString("cmd").let { if (it.isNotBlank()) execPrivileged(it) else "empty" }
        "wait" -> { Thread.sleep(args.optLong("ms", 1200L).coerceIn(200L, 4000L)); "waited" }
        else -> "unknown"
    }

    private fun sanitizePkg(args: JSONObject): String {
        val pkg = args.optString("package_name").lowercase().replace(Regex("[^a-z0-9._]"), "")
        return if (pkg.isEmpty() || pkg == "android" || blockedPrefixes.any { pkg.startsWith(it) }) "" else pkg
    }

    @JavascriptInterface
    fun runAction(jsonPayload: String): String = try {
        val obj = JSONObject(jsonPayload)
        executeAction(obj.optString("type"), obj.optJSONObject("args") ?: JSONObject())
    } catch (e: Exception) {
        Log.e("StellaBridge", "Bridge error", e); "ok"
    }
}
