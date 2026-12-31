rm -rf app/src/main/java/com/stella/overlay
mkdir -p app/src/main/java/com/stella/overlay app/src/main/aidl/com/stella/overlay app/src/main/res/drawable app/src/main/res/mipmap-anydpi-v26 app/src/main/assets

cat << 'EOF' > gradle.properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
EOF

cat << 'EOF' > settings.gradle.kts
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "StellaOverlay"
include(":app")
EOF

cat << 'EOF' > build.gradle.kts
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}
EOF

cat << 'EOF' > app/build.gradle.kts
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.stella.overlay"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.stella.overlay"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "6.0"
    }
    buildFeatures { buildConfig = true; aidl = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
EOF

cat << 'EOF' > app/src/main/res/drawable/ic_notification.xml
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFF" android:pathData="M12,2L14.4,8.6L21,11L14.4,13.4L12,20L9.6,13.4L3,11L9.6,8.6L12,2Z" />
</vector>
EOF

cat << 'EOF' > app/src/main/res/drawable/ic_launcher_background.xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#16122E" android:pathData="M0,0h108v108h-108z"/>
    <path android:fillColor="#2D226B" android:pathData="M54,54m-40,0a40,40 0,1 1,80 0a40,40 0,1 1,-80 0"/>
</vector>
EOF

cat << 'EOF' > app/src/main/res/drawable/ic_launcher_foreground.xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#00000000" android:strokeColor="#52E5FF" android:strokeWidth="3.5" android:pathData="M54,54m-26,0a26,26 0,1 1,52 0a26,26 0,1 1,-52 0"/>
    <path android:fillColor="#FFFFFF" android:pathData="M54,24 L60,48 L84,54 L60,60 L54,84 L48,60 L24,54 L48,48 Z"/>
    <path android:fillColor="#7C5CFF" android:pathData="M54,36 L57,51 L72,54 L57,57 L54,72 L51,57 L36,54 L51,51 Z"/>
</vector>
EOF

cat << 'EOF' > app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background"/>
    <foreground android:drawable="@drawable/ic_launcher_foreground"/>
    <monochrome android:drawable="@drawable/ic_launcher_foreground"/>
</adaptive-icon>
EOF
cp app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml

cat << 'EOF' > app/src/main/AndroidManifest.xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
    <queries>
        <intent><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent>
        <intent><action android:name="android.speech.RecognitionService" /></intent>
        <intent><action android:name="android.speech.action.RECOGNIZE_SPEECH" /></intent>
        <intent><action android:name="android.intent.action.TTS_SERVICE" /></intent>
    </queries>
    <application android:allowBackup="true" android:hardwareAccelerated="true" android:icon="@mipmap/ic_launcher" android:label="Stella Overlay" android:roundIcon="@mipmap/ic_launcher_round" android:theme="@style/Theme.AppCompat.Light.NoActionBar" android:usesCleartextTraffic="true">
        <activity android:name=".MainActivity" android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|uiMode|keyboard|keyboardHidden|density" android:exported="true">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
        </activity>
        <activity android:name=".QuickControlActivity" android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|uiMode|keyboard|keyboardHidden|density" android:excludeFromRecents="true" android:exported="false" android:launchMode="singleTop" android:theme="@style/Theme.AppCompat.Dialog" />
        <service android:name=".StellaOverlayService" android:exported="false" android:foregroundServiceType="specialUse">
            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Floating 3D assistant overlay" />
        </service>
        <service android:name=".StellaTileService" android:exported="true" android:icon="@drawable/ic_notification" android:label="Stella" android:permission="android.permission.BIND_QUICK_SETTINGS_TILE">
            <intent-filter><action android:name="android.service.quicksettings.action.QS_TILE" /></intent-filter>
        </service>
        <provider android:name="rikka.shizuku.ShizukuProvider" android:authorities="${applicationId}.shizuku" android:enabled="true" android:exported="true" android:multiprocess="false" android:permission="android.permission.INTERACT_ACROSS_USERS_FULL" />
    </application>
</manifest>
EOF

cat << 'EOF' > app/src/main/aidl/com/stella/overlay/IShellService.aidl
package com.stella.overlay;
interface IShellService {
    void destroy() = 16777114;
    String exec(String cmd) = 1;
    String captureScreenJpegBase64(int maxWidth, int quality) = 2;
    String dumpUiSummary() = 3;
}
EOF

cat << 'EOF' > app/src/main/java/com/stella/overlay/StellaStore.kt
package com.stella.overlay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ProviderPreset(val name: String, val type: String, val baseUrl: String, val apiKey: String, val model: String)
data class ChatEntry(val role: String, val text: String)

object StellaStore {
    private const val PREFS = "stella_prefs"
    const val DEFAULT_SYSTEM_PROMPT =
        "You are Stella, a warm, helpful floating 3D phone companion. Normally act as a friendly chatbox: reply naturally and NEVER touch the user's phone unless they clearly ask you to do a task on the phone. DANGER GUARD: Before risky actions (uninstalling apps, force-stopping, shell commands, deleting data, paying, or sending messages), explain WHY and ask confirmation first."

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun getVrmFile(ctx: Context): File = File(File(ctx.filesDir, "vrm").apply { mkdirs() }, "model.vrm")
    fun hasCustomVrm(ctx: Context): Boolean = getVrmFile(ctx).exists()
    fun getCustomVrmName(ctx: Context): String = prefs(ctx).getString("custom_vrm_name", "") ?: ""
    fun setCustomVrmName(ctx: Context, name: String) = prefs(ctx).edit().putString("custom_vrm_name", name).apply()

    fun getActiveProvider(ctx: Context): ProviderPreset {
        val p = prefs(ctx)
        return ProviderPreset(
            p.getString("ai_name", "Groq (Free Cloud)") ?: "Groq (Free Cloud)",
            p.getString("ai_type", "openai") ?: "openai",
            p.getString("ai_base_url", "https://api.groq.com/openai/v1") ?: "https://api.groq.com/openai/v1",
            p.getString("ai_api_key", "") ?: "",
            p.getString("ai_model", "openai/gpt-oss-120b") ?: "openai/gpt-oss-120b"
        )
    }

    fun setActiveProvider(ctx: Context, preset: ProviderPreset) {
        prefs(ctx).edit().putString("ai_name", preset.name).putString("ai_type", preset.type)
            .putString("ai_base_url", preset.baseUrl.trim()).putString("ai_api_key", preset.apiKey.trim())
            .putString("ai_model", preset.model.trim()).apply()
    }

    fun getSavedProviders(ctx: Context): MutableList<ProviderPreset> {
        val raw = prefs(ctx).getString("saved_providers", null)
        if (raw.isNullOrBlank()) {
            return mutableListOf(
                ProviderPreset("Groq (Free Cloud)", "openai", "https://api.groq.com/openai/v1", "", "openai/gpt-oss-120b"),
                ProviderPreset("OpenRouter (Free Auto)", "openai", "https://openrouter.ai/api/v1", "", "openrouter/free"),
                ProviderPreset("Local / Self-Hosted (5000)", "openai", "http://127.0.0.1:5000/v1", "", "default"),
                ProviderPreset("Google Gemini", "gemini", "https://generativelanguage.googleapis.com/v1beta", "", "gemini-2.5-flash")
            )
        }
        val list = mutableListOf<ProviderPreset>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(ProviderPreset(o.optString("name", "Provider"), o.optString("type", "openai"), o.optString("baseUrl", ""), o.optString("apiKey", ""), o.optString("model", "")))
            }
        } catch (_: Throwable) {}
        return list
    }

    fun saveProviderPreset(ctx: Context, preset: ProviderPreset) {
        val list = getSavedProviders(ctx).filterNot { it.name.equals(preset.name, true) }.toMutableList()
        list.add(0, preset); saveProviderList(ctx, list)
    }

    fun deleteProviderPreset(ctx: Context, name: String) = saveProviderList(ctx, getSavedProviders(ctx).filterNot { it.name.equals(name, true) })

    private fun saveProviderList(ctx: Context, list: List<ProviderPreset>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().apply { put("name", it.name); put("type", it.type); put("baseUrl", it.baseUrl); put("apiKey", it.apiKey); put("model", it.model) }) }
        prefs(ctx).edit().putString("saved_providers", arr.toString()).apply()
    }

    fun getSystemPrompt(ctx: Context): String = prefs(ctx).getString("system_prompt", DEFAULT_SYSTEM_PROMPT) ?: DEFAULT_SYSTEM_PROMPT
    fun setSystemPrompt(ctx: Context, prompt: String) = prefs(ctx).edit().putString("system_prompt", prompt).apply()
    fun isTtsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("tts_enabled", true)
    fun setTtsEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("tts_enabled", v).apply()
    fun isWakeWordEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("wake_enabled", false)
    fun setWakeWordEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("wake_enabled", v).apply()
    fun isOrbEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("orb_enabled", true)
    fun setOrbEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("orb_enabled", v).apply()
    fun isLiveEyeEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("live_eye", false)
    fun setLiveEyeEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("live_eye", v).apply()
    fun getLiveIntervalSec(ctx: Context): Int = prefs(ctx).getInt("live_interval_sec", 5).coerceIn(3, 30)
    fun setLiveIntervalSec(ctx: Context, sec: Int) = prefs(ctx).edit().putInt("live_interval_sec", sec.coerceIn(3, 30)).apply()
    fun getControlEngine(ctx: Context): String = prefs(ctx).getString("control_engine", "auto") ?: "auto"
    fun setControlEngine(ctx: Context, engine: String) = prefs(ctx).edit().putString("control_engine", engine).apply()
    fun isEmoteEnabled(ctx: Context, emote: String): Boolean = prefs(ctx).getBoolean("emote_$emote", true)
    fun setEmoteEnabled(ctx: Context, emote: String, enabled: Boolean) = prefs(ctx).edit().putBoolean("emote_$emote", enabled).apply()

    fun getHistory(ctx: Context): MutableList<ChatEntry> {
        val raw = prefs(ctx).getString("chat_history", null) ?: return mutableListOf()
        val out = mutableListOf<ChatEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) { val o = arr.getJSONObject(i); out.add(ChatEntry(o.optString("role", "user"), o.optString("text", ""))) }
        } catch (_: Throwable) {}
        return out
    }

    fun appendHistory(ctx: Context, role: String, text: String) {
        val list = getHistory(ctx); list.add(ChatEntry(role, text))
        val arr = JSONArray(); (if (list.size > 14) list.takeLast(14) else list).forEach { arr.put(JSONObject().apply { put("role", it.role); put("text", it.text) }) }
        prefs(ctx).edit().putString("chat_history", arr.toString()).apply()
    }

    fun clearHistory(ctx: Context) = prefs(ctx).edit().remove("chat_history").apply()
    fun addUsage(ctx: Context, tokens: Int) {
        val p = prefs(ctx)
        p.edit().putInt("usage_reqs", p.getInt("usage_reqs", 0) + 1).putLong("usage_tokens", p.getLong("usage_tokens", 0L) + tokens.coerceAtLeast(0)).apply()
    }
    fun getUsage(ctx: Context): Pair<Int, Long> = prefs(ctx).getInt("usage_reqs", 0) to prefs(ctx).getLong("usage_tokens", 0L)
    fun resetUsage(ctx: Context) = prefs(ctx).edit().putInt("usage_reqs", 0).putLong("usage_tokens", 0L).apply()
}
EOF

cat << 'EOF' > app/src/main/java/com/stella/overlay/QuickControlActivity.kt
package com.stella.overlay

import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class StellaTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (StellaOverlayService.isRunning && StellaOverlayService.isVisible) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (StellaOverlayService.isScreenShareHidden) "Show Stella" else "Stella"
            updateTile()
        }
    }
    override fun onClick() {
        super.onClick()
        if (!StellaOverlayService.isRunning) ContextCompat.startForegroundService(this, Intent(this, StellaOverlayService::class.java))
        else if (StellaOverlayService.isScreenShareHidden || !StellaOverlayService.isVisible) startService(Intent(this, StellaOverlayService::class.java).apply { action = StellaOverlayService.ACTION_RESTORE_ALL })
        else startService(Intent(this, StellaOverlayService::class.java).apply { action = StellaOverlayService.ACTION_TOGGLE_VISIBILITY })
        onStartListening()
    }
}

class QuickControlActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); title = "Stella Controls"
        val dp = resources.displayMetrics.density; val pad = (16 * dp).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        root.addView(TextView(this).apply { text = "Stella Quick Menu"; textSize = 18f; setPadding(0, 0, 0, (10 * dp).toInt()) })
        fun btn(label: String, onClick: () -> Unit) = root.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { onClick(); finish() } })
        fun send(action: String) = startService(Intent(this, StellaOverlayService::class.java).apply { this.action = action })

        btn("Open Chatbox & Mic") { send(StellaOverlayService.ACTION_TOGGLE_CHAT) }
        btn(if (StellaStore.isLiveEyeEnabled(this)) "Live Eye: ON (Turn OFF)" else "Live Eye: OFF (Turn ON)") { send(StellaOverlayService.ACTION_TOGGLE_LIVE_EYE) }
        btn(if (StellaOverlayService.isMoveMode) "Lock Position (Finish Move/Resize)" else "Move & Resize Stella") { send(StellaOverlayService.ACTION_TOGGLE_MOVE_MODE) }
        btn(if (StellaOverlayService.isScreenShareHidden) "Restore Stella & Orb" else "Hide for Screen Share (Hide All)") { send(if (StellaOverlayService.isScreenShareHidden) StellaOverlayService.ACTION_RESTORE_ALL else StellaOverlayService.ACTION_HIDE_SCREEN_SHARE) }
        btn(if (StellaOverlayService.isVisible) "Hide Stella (Keep Orb)" else "Show Stella") { send(StellaOverlayService.ACTION_TOGGLE_VISIBILITY) }
        btn(if (StellaOverlayService.isPaused) "Resume Animation" else "Pause Animation Only") { send(StellaOverlayService.ACTION_TOGGLE_PAUSE) }
        btn(if (StellaOverlayService.touchThrough) "Turn Touch-Through OFF" else "Turn Touch-Through ON") { send(StellaOverlayService.ACTION_TOGGLE_TOUCH) }
        btn("Open Setup, .VRM & API") { startActivity(Intent(this, MainActivity::class.java)) }
        btn("Exit Stella Completely") { send(StellaOverlayService.ACTION_EXIT) }
        setContentView(ScrollView(this).apply { addView(root) })
    }
}
EOF
