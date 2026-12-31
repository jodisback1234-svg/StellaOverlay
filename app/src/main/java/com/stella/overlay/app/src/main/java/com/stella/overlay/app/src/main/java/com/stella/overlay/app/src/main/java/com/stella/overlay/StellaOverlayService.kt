package com.stella.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class StellaOverlayService : Service() {

    companion object {
        const val CHANNEL_ID = "stella_overlay_channel"
        const val NOTIF_ID = 4201
        const val EXTRA_URL = "extra_url"
        const val EXTRA_SCALE = "extra_scale"
        const val EXTRA_POSE = "extra_pose"

        const val ACTION_TOGGLE_TOUCH = "com.stella.overlay.TOGGLE_TOUCH"
        const val ACTION_TOGGLE_PAUSE = "com.stella.overlay.TOGGLE_PAUSE"
        const val ACTION_TOGGLE_CHAT = "com.stella.overlay.TOGGLE_CHAT"
        const val ACTION_TOGGLE_LIVE_EYE = "com.stella.overlay.TOGGLE_LIVE_EYE"
        const val ACTION_HIDE_SCREEN_SHARE = "com.stella.overlay.HIDE_SCREEN_SHARE"
        const val ACTION_RESTORE_ALL = "com.stella.overlay.RESTORE_ALL"
        const val ACTION_STOP_SPEECH = "com.stella.overlay.STOP_SPEECH"
        const val ACTION_TOGGLE_VISIBILITY = "com.stella.overlay.TOGGLE_VISIBILITY"
        const val ACTION_TOGGLE_MOVE_MODE = "com.stella.overlay.TOGGLE_MOVE_MODE"
        const val ACTION_REFRESH_SETTINGS = "com.stella.overlay.REFRESH_SETTINGS"
        const val ACTION_RESIZE = "com.stella.overlay.RESIZE"
        const val ACTION_POSE = "com.stella.overlay.POSE"
        const val ACTION_EXIT = "com.stella.overlay.EXIT"

        @Volatile var activeInstance: StellaOverlayService? = null
        @Volatile var isRunning = false
        @Volatile var touchThrough = false
        @Volatile var isPaused = false
        @Volatile var isVisible = true
        @Volatile var isMoveMode = false
        @Volatile var isChatOpen = false
        @Volatile var isScreenShareHidden = false
    }

    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var orbParams: WindowManager.LayoutParams
    private lateinit var container: FrameLayout
    private lateinit var moveFrame: FrameLayout
    private lateinit var chatRefs: ChatDrawerRefs
    private lateinit var orbView: TextView

    private var webView: WebView? = null
    private var controller: DeviceController? = null
    private var loadedUrl: String? = null
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var agentJob: Job? = null
    private var liveEyeJob: Job? = null

    @Volatile private var isSpeakingTts = false
    @Volatile private var isUserDictating = false
    @Volatile private var stopRequested = false
    private val prefs by lazy { getSharedPreferences("stella_prefs", MODE_PRIVATE) }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )

        val dm = resources.displayMetrics
        val dp = dm.density
        val winW = prefs.getInt("win_w", (280 * dp).toInt()).coerceIn((140 * dp).toInt(), dm.widthPixels)
        val winH = prefs.getInt("win_h", (410 * dp).toInt()).coerceIn((180 * dp).toInt(), dm.heightPixels)
        val winX = prefs.getInt("win_x", (dm.widthPixels - winW) / 2).coerceIn(0, (dm.widthPixels - 80).coerceAtLeast(0))
        val winY = prefs.getInt("win_y", (dm.heightPixels - winH - (40 * dp).toInt())).coerceIn(0, (dm.heightPixels - 80).coerceAtLeast(0))

        params = WindowManager.LayoutParams(
            winW, winH,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = winX; y = winY }

        container = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        val dc = DeviceController(this).also { controller = it; it.bindShizuku() }

        val wv = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    OverlayUiHelper.injectAnimPauseHook(view)
                    applyAnimPauseState()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest?) { request?.grant(request.resources) }
            }
            addJavascriptInterface(dc, "StellaBridge")
        }
        webView = wv
        container.addView(wv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        moveFrame = OverlayUiHelper.buildMoveResizeFrame(this, container, params, windowManager, prefs, dm.widthPixels, dm.heightPixels) {
            setMoveMode(false)
        }
        moveFrame.visibility = View.GONE
        container.addView(moveFrame, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        chatRefs = OverlayUiHelper.buildChatDrawer(
            this,
            onNewChat = { StellaStore.clearHistory(this) },
            onClose = { toggleChatDrawer(false) },
            onMic = { startSingleVoiceCommand() },
            onSend = { handleUserPrompt(it) }
        )
        chatRefs.root.visibility = View.GONE
        container.addView(chatRefs.root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        windowManager.addView(container, params)

        val orbSize = (44 * dp).toInt()
        orbParams = WindowManager.LayoutParams(
            orbSize, orbSize,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("orb_x", dm.widthPixels - orbSize - (12 * dp).toInt())
            y = prefs.getInt("orb_y", dm.heightPixels / 3)
        }
        orbView = OverlayUiHelper.buildOrbView(this, orbParams, windowManager, prefs, dm.widthPixels, dm.heightPixels) {
            startActivity(Intent(this, QuickControlActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }
        orbView.visibility = if (StellaStore.isOrbEnabled(this) && !isScreenShareHidden) View.VISIBLE else View.GONE
        windowManager.addView(orbView, orbParams)

        initTts()
        refreshLiveEyeLoop()
        scheduleWakeWordLoop()
    }

    private fun initTts() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { isSpeakingTts = true; mainHandler.post { playEmote("talk") } }
                    override fun onDone(id: String?) { isSpeakingTts = false; mainHandler.post { playEmote("idle"); scheduleWakeWordLoop() } }
                    @Deprecated("Deprecated") override fun onError(id: String?) { isSpeakingTts = false }
                    override fun onError(id: String?, code: Int) { isSpeakingTts = false }
                })
            }
        }
    }

    private fun speakReply(text: String) {
        if (!StellaStore.isTtsEnabled(this) || text.isBlank()) { playEmote("talk"); return }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "stella_${System.currentTimeMillis()}")
    }

    private fun playEmote(emote: String) {
        val key = when (emote.lowercase()) { "wave", "nod", "happy", "talk", "idle" -> emote.lowercase(); else -> "talk" }
        if (!StellaStore.isEmoteEnabled(this, key)) return
        webView?.evaluateJavascript("window.StellaOverlay?.playAnimation?.('$key')", null)
    }

    private fun appendChatLog(line: String) {
        val cur = chatRefs.logView.text.toString()
        val lines = (if (cur == "Say or type anything..." || cur == "New chat started.") emptyList() else cur.split("\n")) + line
        chatRefs.logView.text = lines.takeLast(8).joinToString("\n")
        chatRefs.scroll.post { chatRefs.scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun toggleChatDrawer(open: Boolean) {
        isChatOpen = open
        if (open) {
            isScreenShareHidden = false; isVisible = true; container.visibility = View.VISIBLE; touchThrough = false
            params.flags = (params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()) and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        chatRefs.root.visibility = if (open) View.VISIBLE else View.GONE
        windowManager.updateViewLayout(container, params)
        if (open) chatRefs.input.requestFocus()
        updateNotification()
    }

    suspend fun capturePreviewB64(): String = captureCleanScreen(720, 75).first

    private suspend fun captureCleanScreen(maxW: Int = 640, q: Int = 60): Pair<String, String> {
        val prevC = container.visibility; val prevO = orbView.visibility
        withContext(Dispatchers.Main) { container.visibility = View.INVISIBLE; orbView.visibility = View.INVISIBLE }
        delay(75)
        val res = withContext(Dispatchers.IO) {
            controller?.captureScreenBase64(maxW, q).orEmpty() to controller?.dumpUiSummary().orEmpty()
        }
        withContext(Dispatchers.Main) { container.visibility = prevC; orbView.visibility = prevO }
        return res
    }

    private fun handleUserPrompt(text: String) {
        agentJob?.cancel(); stopRequested = false
        appendChatLog("You: $text")
        StellaStore.appendHistory(this, "user", text)

        agentJob = scope.launch {
            val dm = resources.displayMetrics
            var stepPrompt = text; var step = 0
            while (step < 10 && !stopRequested) {
                step++
                val needsVision = StellaStore.isLiveEyeEnabled(this@StellaOverlayService) || step > 1 || looksLikePhoneTask(text)
                val cap = if (needsVision) captureCleanScreen() else ("" to "")
                val dec = withContext(Dispatchers.IO) {
                    AiClient.askStella(this@StellaOverlayService, stepPrompt, cap.first, cap.second, dm.widthPixels, dm.heightPixels, false)
                } ?: break

                if (dec.reply.isNotBlank()) {
                    appendChatLog("Stella: ${dec.reply}")
                    StellaStore.appendHistory(this@StellaOverlayService, "assistant", dec.reply)
                    speakReply(dec.reply)
                }
                playEmote(dec.emote)

                if (dec.actionType != null && !stopRequested) {
                    val res = withContext(Dispatchers.IO) { controller?.executeAction(dec.actionType, dec.actionArgs) ?: "ok" }
                    if (dec.done) break
                    delay(900)
                    stepPrompt = "Previous step '${dec.actionType}' result: $res. Original goal: $text. Continue or finish with done:true."
                } else break
            }
        }
    }

    private fun looksLikePhoneTask(t: String): Boolean {
        val l = t.lowercase()
        return listOf("open", "tap", "click", "scroll", "swipe", "screen", "see", "look", "turn on", "turn off",
            "wifi", "bluetooth", "torch", "flashlight", "uninstall", "close", "send", "type", "search", "settings", "banyu").any { l.contains(it) }
    }

    private fun refreshLiveEyeLoop() {
        liveEyeJob?.cancel()
        if (!StellaStore.isLiveEyeEnabled(this)) return
        liveEyeJob = scope.launch {
            while (StellaStore.isLiveEyeEnabled(this@StellaOverlayService)) {
                delay(StellaStore.getLiveIntervalSec(this@StellaOverlayService) * 1000L)
                if (agentJob?.isActive == true || isScreenShareHidden || !isVisible) continue
                val dm = resources.displayMetrics
                val cap = captureCleanScreen()
                if (cap.first.isBlank() && cap.second.isBlank()) continue
                val dec = withContext(Dispatchers.IO) {
                    AiClient.askStella(this@StellaOverlayService, "Live Eye: watch silently. Only reply briefly if something important changed, else reply \"\". Never run actions.",
                        cap.first, cap.second, dm.widthPixels, dm.heightPixels, true)
                }
                if (dec != null && dec.reply.isNotBlank()) { appendChatLog("Stella: ${dec.reply}"); speakReply(dec.reply) }
            }
        }
    }

    private fun scheduleWakeWordLoop() {
        if (!StellaStore.isWakeWordEnabled(this) || isSpeakingTts || isUserDictating || agentJob?.isActive == true) return
        mainHandler.post {
            try {
                if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this)
                recognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(t: Int, p: Bundle?) {}
                    override fun onPartialResults(p: Bundle?) { checkWakeText(p) }
                    override fun onResults(r: Bundle?) { if (!checkWakeText(r)) mainHandler.postDelayed({ scheduleWakeWordLoop() }, 600) }
                    override fun onError(e: Int) { mainHandler.postDelayed({ scheduleWakeWordLoop() }, 1500) }
                })
                recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true); putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                })
            } catch (_: Throwable) {}
        }
    }

    private fun checkWakeText(bundle: Bundle?): Boolean {
        val heard = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.lowercase()?.trim().orEmpty()
        val idx = heard.indexOf("stella"); if (idx < 0) return false
        isScreenShareHidden = false; isVisible = true; container.visibility = View.VISIBLE
        if (StellaStore.isOrbEnabled(this)) orbView.visibility = View.VISIBLE
        playEmote("wave"); updateNotification()
        val after = heard.substring(idx + 6).trim()
        if (after.length > 2) handleUserPrompt(after) else { speakReply("Yes? I'm listening."); startSingleVoiceCommand() }
        return true
    }

    private fun startSingleVoiceCommand() {
        isUserDictating = true
        try { recognizer?.cancel() } catch (_: Throwable) {}
        mainHandler.postDelayed({
            try {
                if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this)
                recognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(p: Bundle?) {}
                    override fun onEvent(t: Int, p: Bundle?) {}
                    override fun onResults(r: Bundle?) {
                        isUserDictating = false
                        val spoken = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        if (spoken.isNotEmpty()) handleUserPrompt(spoken)
                        scheduleWakeWordLoop()
                    }
                    override fun onError(e: Int) { isUserDictating = false; scheduleWakeWordLoop() }
                })
                recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                })
            } catch (_: Throwable) { isUserDictating = false }
        }, 250)
    }

    private fun applyAnimPauseState() = webView?.evaluateJavascript("window.__stellaSetAnimPaused && window.__stellaSetAnimPaused($isPaused)", null)

    private fun setMoveMode(enabled: Boolean) {
        isMoveMode = enabled
        if (enabled) {
            isScreenShareHidden = false; isVisible = true; container.visibility = View.VISIBLE; touchThrough = false
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            windowManager.updateViewLayout(container, params)
        }
        moveFrame.visibility = if (enabled) View.VISIBLE else View.GONE
        updateNotification()
    }
override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val targetUrl = intent?.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() }
            ?: StellaStore.getOverlayUrl(this)
        if (loadedUrl != targetUrl) {
            loadedUrl = targetUrl
            webView?.loadUrl(targetUrl)
        }
        when (intent?.action) {
            ACTION_TOGGLE_TOUCH -> {
                touchThrough = !touchThrough
                if (touchThrough) {
                    isMoveMode = false
                    moveFrame.visibility = View.GONE
                    toggleChatDrawer(false)
                }
                params.flags = if (touchThrough) {
                    params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }
                windowManager.updateViewLayout(container, params)
                updateNotification()
            }
            ACTION_TOGGLE_PAUSE -> {
                isPaused = !isPaused
                applyAnimPauseState()
                updateNotification()
            }
            ACTION_TOGGLE_CHAT -> toggleChatDrawer(!isChatOpen)
            ACTION_TOGGLE_LIVE_EYE -> {
                StellaStore.setLiveEyeEnabled(this, !StellaStore.isLiveEyeEnabled(this))
                refreshLiveEyeLoop()
                updateNotification()
            }
            ACTION_HIDE_SCREEN_SHARE -> {
                isScreenShareHidden = true
                isVisible = false
                isMoveMode = false
                moveFrame.visibility = View.GONE
                toggleChatDrawer(false)
                container.visibility = View.GONE
                orbView.visibility = View.GONE
                updateNotification()
            }
            ACTION_RESTORE_ALL -> {
                isScreenShareHidden = false
                isVisible = true
                touchThrough = false
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                container.visibility = View.VISIBLE
                windowManager.updateViewLayout(container, params)
                orbView.visibility = if (StellaStore.isOrbEnabled(this)) View.VISIBLE else View.GONE
                updateNotification()
            }
            ACTION_STOP_SPEECH -> {
                stopRequested = true
                agentJob?.cancel()
                tts?.stop()
            }
            ACTION_TOGGLE_VISIBILITY -> {
                isVisible = !isVisible
                if (isVisible) isScreenShareHidden = false
                container.visibility = if (isVisible) View.VISIBLE else View.GONE
                if (!isVisible) toggleChatDrawer(false)
                updateNotification()
            }
            ACTION_TOGGLE_MOVE_MODE -> setMoveMode(!isMoveMode)
            ACTION_REFRESH_SETTINGS -> {
                orbView.visibility = if (StellaStore.isOrbEnabled(this) && !isScreenShareHidden) View.VISIBLE else View.GONE
                refreshLiveEyeLoop()
                scheduleWakeWordLoop()
            }
            ACTION_RESIZE -> {
                val scale = intent.getFloatExtra(EXTRA_SCALE, 1f).coerceIn(0.5f, 1.8f)
                val dm = resources.displayMetrics
                val dp = dm.density
                params.width = (280 * dp * scale).toInt().coerceIn((140 * dp).toInt(), dm.widthPixels)
                params.height = (410 * dp * scale).toInt().coerceIn((180 * dp).toInt(), dm.heightPixels)
                prefs.edit().putInt("win_w", params.width).putInt("win_h", params.height).apply()
                windowManager.updateViewLayout(container, params)
            }
            ACTION_POSE -> intent.getStringExtra(EXTRA_POSE)?.let { playEmote(it) }
            ACTION_EXIT -> stopSelf()
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Stella Overlay", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val openPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, QuickControlActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val exitPi = PendingIntent.getService(
            this, 1,
            Intent(this, StellaOverlayService::class.java).apply { action = ACTION_EXIT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val status = when {
            isScreenShareHidden -> "Hidden for screen share"
            !isVisible -> "Hidden"
            touchThrough -> "Touch-through ON"
            isPaused -> "Paused"
            StellaStore.isLiveEyeEnabled(this) -> "Live Eye active"
            else -> "Floating active"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Stella Overlay")
            .setContentText(status)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Exit", exitPi)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification())
    }

    override fun onDestroy() {
        activeInstance = null
        isRunning = false
        agentJob?.cancel()
        liveEyeJob?.cancel()
        scope.cancel()
        try { tts?.stop(); tts?.shutdown() } catch (_: Throwable) {}
        try { recognizer?.destroy() } catch (_: Throwable) {}
        try { windowManager.removeView(container) } catch (_: Throwable) {}
        try { windowManager.removeView(orbView) } catch (_: Throwable) {}
        try { webView?.destroy() } catch (_: Throwable) {}
        super.onDestroy()
    }
}
