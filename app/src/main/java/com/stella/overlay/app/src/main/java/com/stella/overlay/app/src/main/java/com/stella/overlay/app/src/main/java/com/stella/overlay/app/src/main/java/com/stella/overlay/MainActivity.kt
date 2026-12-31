package com.stella.overlay

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Base64
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var urlInput: EditText
    private lateinit var overlayStatus: TextView
    private lateinit var notifStatus: TextView
    private lateinit var batteryStatus: TextView
    private lateinit var micStatus: TextView
    private lateinit var privStatus: TextView
    private lateinit var usageText: TextView

    private lateinit var providerNameInput: EditText
    private lateinit var baseUrlInput: EditText
    private lateinit var apiKeyInput: EditText
    private lateinit var modelInput: EditText
    private lateinit var systemPromptInput: EditText
    private lateinit var typeBtn: Button
    private lateinit var engineBtn: Button
    private lateinit var intervalBtn: Button

    private var currentType = "openai"
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var controller: DeviceController
    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshStatuses() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = DeviceController(this)
        Shizuku.addRequestPermissionResultListener(shizukuListener)

        val dp = resources.displayMetrics.density
        val pad = (18 * dp).toInt()
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad * 2) }

        fun title(txt: String) = layout.addView(TextView(this).apply {
            text = txt; textSize = 17f; setTextColor(Color.parseColor("#0F172A")); setPadding(0, (14 * dp).toInt(), 0, (4 * dp).toInt())
        })
        fun label(txt: String) = TextView(this).apply {
            text = txt; textSize = 12f; setTextColor(Color.parseColor("#334155")); setPadding(0, (6 * dp).toInt(), 0, (2 * dp).toInt()); layout.addView(this)
        }
        fun btn(txt: String, primary: Boolean = false, onClick: () -> Unit) = Button(this).apply {
            text = txt; isAllCaps = false
            if (primary) { setBackgroundColor(Color.parseColor("#2563EB")); setTextColor(Color.WHITE) }
            setOnClickListener { onClick() }; layout.addView(this)
        }

        layout.addView(TextView(this).apply { text = "Stella All-in-One Setup"; textSize = 22f; setTextColor(Color.parseColor("#0F172A")) })

        title("1. Permissions (HyperOS Checklist)")
        overlayStatus = label("Overlay: ...")
        btn("Allow Display Over Other Apps") {
            if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        notifStatus = label("Notifications: ...")
        btn("Allow Notifications") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
        batteryStatus = label("Battery: ...")
        btn("Set Battery to No Restrictions") {
            if (!(getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
        }
        micStatus = label("Microphone: ...")
        btn("Allow Microphone") { ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 102) }
        privStatus = label("Root / Shizuku: ...")
        btn("Allow Shizuku (Temp Root / ADB)") {
            try { if (Shizuku.pingBinder()) Shizuku.requestPermission(103) } catch (_: Throwable) {}
            refreshStatuses()
        }
        btn("Open App Info (HyperOS Autostart & Pop-ups)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        title("2. Control Engine & Vision Test")
        engineBtn = btn("Control Engine: ${StellaStore.getControlEngine(this).uppercase()}") {
            val next = when (StellaStore.getControlEngine(this)) { "auto" -> "root"; "root" -> "shizuku"; else -> "auto" }
            StellaStore.setControlEngine(this, next); engineBtn.text = "Control Engine: ${next.uppercase()}"
        }
        btn("Test What Stella Sees (Invisible Screenshot)") {
            Toast.makeText(this, "Capturing screen...", Toast.LENGTH_SHORT).show()
            scope.launch {
                val b64 = StellaOverlayService.activeInstance?.capturePreviewB64()
                    ?: withContext(Dispatchers.IO) { controller.captureScreenBase64(720, 75) }
                if (b64.isBlank()) {
                    Toast.makeText(this@MainActivity, "Capture failed — start Shizuku or Root first.", Toast.LENGTH_LONG).show()
                } else {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    val iv = ImageView(this@MainActivity).apply { setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)); adjustViewBounds = true }
                    AlertDialog.Builder(this@MainActivity).setTitle("What Stella Sees").setView(iv).setPositiveButton("OK", null).show()
                }
            }
        }

        title("3. AI Providers, Self-Hosted & Models")
        val active = StellaStore.getActiveProvider(this); currentType = active.type
        btn("Switch Saved Provider") {
            val list = StellaStore.getSavedProviders(this)
            val names = list.map { "${it.name} (${it.model})" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Saved Providers").setItems(names) { _, idx ->
                val p = list[idx]; currentType = p.type
                providerNameInput.setText(p.name); baseUrlInput.setText(p.baseUrl); apiKeyInput.setText(p.apiKey); modelInput.setText(p.model)
                typeBtn.text = "API Format: ${if (currentType == "gemini") "Google Gemini" else "OpenAI-Compatible / Local"}"
                StellaStore.setActiveProvider(this, p)
            }.setNegativeButton("Delete One") { _, _ ->
                AlertDialog.Builder(this).setTitle("Delete Provider").setItems(names) { _, d -> StellaStore.deleteProviderPreset(this, list[d].name) }.show()
            }.show()
        }

        label("Preset Name")
        providerNameInput = EditText(this).apply { setText(active.name); setSingleLine(true) }.also { layout.addView(it) }
        typeBtn = btn("API Format: ${if (currentType == "gemini") "Google Gemini" else "OpenAI-Compatible / Local"}") {
            currentType = if (currentType == "openai") "gemini" else "openai"
            typeBtn.text = "API Format: ${if (currentType == "gemini") "Google Gemini" else "OpenAI-Compatible / Local"}"
        }
        label("Base URL (e.g. http://127.0.0.1:5000/v1 or OpenRouter)")
        baseUrlInput = EditText(this).apply { setText(active.baseUrl); setSingleLine(true) }.also { layout.addView(it) }
        label("API Key (leave blank for local http://...:5000)")
        apiKeyInput = EditText(this).apply { setText(active.apiKey); setSingleLine(true) }.also { layout.addView(it) }
        label("Model Name")
        modelInput = EditText(this).apply { setText(active.model); setSingleLine(true) }.also { layout.addView(it) }

        btn("Fetch Available Models") {
            val tmp = ProviderPreset(providerNameInput.text.toString(), currentType, baseUrlInput.text.toString().trim(), apiKeyInput.text.toString().trim(), modelInput.text.toString().trim())
            Toast.makeText(this, "Fetching models...", Toast.LENGTH_SHORT).show()
            scope.launch {
                val models = withContext(Dispatchers.IO) { try { AiClient.fetchModels(tmp) } catch (_: Throwable) { emptyList() } }
                if (models.isEmpty()) Toast.makeText(this@MainActivity, "Could not fetch list — type model manually.", Toast.LENGTH_LONG).show()
                else AlertDialog.Builder(this@MainActivity).setTitle("Pick Model (${models.size})").setItems(models.toTypedArray()) { _, i -> modelInput.setText(models[i]) }.show()
            }
        }
        label("System Prompt (includes Danger Guard)")
        systemPromptInput = EditText(this).apply { setText(StellaStore.getSystemPrompt(this@MainActivity)); minLines = 3 }.also { layout.addView(it) }
        btn("Save & Activate Provider + Prompt", primary = true) {
            val p = ProviderPreset(providerNameInput.text.toString().ifBlank { "Custom" }, currentType, baseUrlInput.text.toString().trim(), apiKeyInput.text.toString().trim(), modelInput.text.toString().trim())
            StellaStore.setActiveProvider(this, p); StellaStore.saveProviderPreset(this, p); StellaStore.setSystemPrompt(this, systemPromptInput.text.toString())
            Toast.makeText(this, "Saved & Activated!", Toast.LENGTH_SHORT).show()
        }
        usageText = label("Usage: ...")
        btn("Reset Usage & Chat History") { StellaStore.resetUsage(this); StellaStore.clearHistory(this); refreshStatuses() }

        title("4. Behavior & Emote Toggles")
        fun sw(txt: String, checked: Boolean, onChange: (Boolean) -> Unit) = layout.addView(Switch(this).apply {
            text = txt; isChecked = checked
            setOnCheckedChangeListener { _, b ->
                onChange(b)
                if (StellaOverlayService.isRunning) startService(Intent(this@MainActivity, StellaOverlayService::class.java).apply { action = StellaOverlayService.ACTION_REFRESH_SETTINGS })
            }
        })
        sw("Voice Reply (TTS)", StellaStore.isTtsEnabled(this)) { StellaStore.setTtsEnabled(this, it) }
        sw("Hey Stella Wake Word (Mic)", StellaStore.isWakeWordEnabled(this)) { StellaStore.setWakeWordEnabled(this, it) }
        sw("Multi-Purpose Mini-Orb", StellaStore.isOrbEnabled(this)) { StellaStore.setOrbEnabled(this, it) }
        sw("Live Eye (Auto Screen Watch)", StellaStore.isLiveEyeEnabled(this)) { StellaStore.setLiveEyeEnabled(this, it) }

        intervalBtn = btn("Live Eye Interval: ${StellaStore.getLiveIntervalSec(this)}s") {
            val next = when (StellaStore.getLiveIntervalSec(this)) { 3 -> 5; 5 -> 10; else -> 3 }
            StellaStore.setLiveIntervalSec(this, next); intervalBtn.text = "Live Eye Interval: ${next}s"
        }
        label("Allowed Emotes When Talking:")
        listOf("talk" to "Talk Gesture", "wave" to "Wave", "nod" to "Head Nod", "happy" to "Happy / Smile", "idle" to "Idle Sway").forEach { (k, l) ->
            layout.addView(CheckBox(this).apply {
                text = l; isChecked = StellaStore.isEmoteEnabled(this@MainActivity, k)
                setOnCheckedChangeListener { _, b -> StellaStore.setEmoteEnabled(this@MainActivity, k, b) }
            })
        }

        title("5. Overlay URL & Launch")
        urlInput = EditText(this).apply { setText(StellaStore.getOverlayUrl(this@MainActivity)); setSingleLine(true) }.also { layout.addView(it) }
        val scaleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Small" to 0.72f, "Medium" to 1.0f, "Large" to 1.25f).forEach { (l, sc) ->
            scaleRow.addView(Button(this).apply {
                text = l; isAllCaps = false; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { startService(Intent(this@MainActivity, StellaOverlayService::class.java).apply { action = StellaOverlayService.ACTION_RESIZE; putExtra(StellaOverlayService.EXTRA_SCALE, sc) }) }
            })
        }
        layout.addView(scaleRow)
        btn("Start Floating Stella", primary = true) {
            val url = urlInput.text.toString().trim().ifEmpty { BuildConfig.STELLA_OVERLAY_URL }
            StellaStore.setOverlayUrl(this, url)
            if (!Settings.canDrawOverlays(this)) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))); return@btn }
            ContextCompat.startForegroundService(this, Intent(this, StellaOverlayService::class.java).apply { putExtra(StellaOverlayService.EXTRA_URL, url) })
            moveTaskToBack(true)
        }
        btn("Move / Resize Stella on Screen") { startService(Intent(this, StellaOverlayService::class.java).apply { action = StellaOverlayService.ACTION_TOGGLE_MOVE_MODE }); moveTaskToBack(true) }
        btn("Stop Stella Service") { stopService(Intent(this, StellaOverlayService::class.java)) }

        setContentView(ScrollView(this).apply { addView(layout) })
        refreshStatuses()
    }

    override fun onResume() { super.onResume(); refreshStatuses() }
    override fun onDestroy() { Shizuku.removeRequestPermissionResultListener(shizukuListener); super.onDestroy() }

    private fun refreshStatuses() {
        fun mark(tv: TextView, lbl: String, ok: Boolean, noTxt: String = "MISSING") {
            tv.text = "$lbl: ${if (ok) "GRANTED" else noTxt}"
            tv.setTextColor(Color.parseColor(if (ok) "#15803D" else "#B45309"))
        }
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        mark(overlayStatus, "Display over apps", Settings.canDrawOverlays(this))
        mark(notifStatus, "Notifications", Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        mark(batteryStatus, "Battery unrestricted", pm.isIgnoringBatteryOptimizations(packageName))
        mark(micStatus, "Microphone", ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        val hasRoot = controller.hasRoot(); val hasShizuku = controller.hasShizuku()
        mark(privStatus, "Root / Shizuku", hasRoot || hasShizuku, if (hasRoot) "ROOT READY" else if (hasShizuku) "SHIZUKU READY" else "NOT CONNECTED")
        val (reqs, toks) = StellaStore.getUsage(this)
        usageText.text = "Usage: $reqs requests · ~$toks tokens"
    }
}
