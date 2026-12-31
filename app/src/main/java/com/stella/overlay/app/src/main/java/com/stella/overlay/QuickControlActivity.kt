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
        if (!StellaOverlayService.isRunning) {
            ContextCompat.startForegroundService(this, Intent(this, StellaOverlayService::class.java))
        } else if (StellaOverlayService.isScreenShareHidden || !StellaOverlayService.isVisible) {
            startService(Intent(this, StellaOverlayService::class.java).apply { action = StellaOverlayService.ACTION_RESTORE_ALL })
        } else {
            startService(Intent(this, StellaOverlayService::class.java).apply { action = StellaOverlayService.ACTION_TOGGLE_VISIBILITY })
        }
        onStartListening()
    }
}

class QuickControlActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Stella Controls"

        val dp = resources.displayMetrics.density
        val pad = (16 * dp).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        root.addView(TextView(this).apply { text = "Stella Quick Menu"; textSize = 18f; setPadding(0, 0, 0, (10 * dp).toInt()) })

        fun btn(label: String, onClick: () -> Unit) {
            root.addView(Button(this).apply {
                text = label; isAllCaps = false
                setOnClickListener { onClick(); finish() }
            })
        }
        fun send(action: String) {
            startService(Intent(this, StellaOverlayService::class.java).apply { this.action = action })
        }

        btn("Open Chatbox & Mic") { send(StellaOverlayService.ACTION_TOGGLE_CHAT) }
        btn(if (StellaStore.isLiveEyeEnabled(this)) "Live Eye: ON (Turn OFF)" else "Live Eye: OFF (Turn ON)") {
            send(StellaOverlayService.ACTION_TOGGLE_LIVE_EYE)
        }
        btn(if (StellaOverlayService.isMoveMode) "Lock Position (Finish Move/Resize)" else "Move & Resize Stella") {
            send(StellaOverlayService.ACTION_TOGGLE_MOVE_MODE)
        }
        btn(if (StellaOverlayService.isScreenShareHidden) "Restore Stella & Orb" else "Hide for Screen Share (Hide All)") {
            send(if (StellaOverlayService.isScreenShareHidden) StellaOverlayService.ACTION_RESTORE_ALL else StellaOverlayService.ACTION_HIDE_SCREEN_SHARE)
        }
        btn(if (StellaOverlayService.isVisible) "Hide Stella (Keep Orb)" else "Show Stella") {
            send(StellaOverlayService.ACTION_TOGGLE_VISIBILITY)
        }
        btn(if (StellaOverlayService.isPaused) "Resume Animation" else "Pause Animation Only") {
            send(StellaOverlayService.ACTION_TOGGLE_PAUSE)
        }
        btn(if (StellaOverlayService.touchThrough) "Turn Touch-Through OFF" else "Turn Touch-Through ON") {
            send(StellaOverlayService.ACTION_TOGGLE_TOUCH)
        }
        btn("Open Setup, API & Emotes") { startActivity(Intent(this, MainActivity::class.java)) }
        btn("Exit Stella Completely") { send(StellaOverlayService.ACTION_EXIT) }

        setContentView(ScrollView(this).apply { addView(root) })
    }
}
