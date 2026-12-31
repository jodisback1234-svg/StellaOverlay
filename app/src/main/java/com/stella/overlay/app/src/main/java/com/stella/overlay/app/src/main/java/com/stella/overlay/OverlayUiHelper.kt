package com.stella.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

data class ChatDrawerRefs(
    val root: LinearLayout,
    val logView: TextView,
    val scroll: ScrollView,
    val input: EditText
)

object OverlayUiHelper {

    @SuppressLint("ClickableViewAccessibility")
    fun buildMoveResizeFrame(
        ctx: Context,
        container: View,
        params: WindowManager.LayoutParams,
        wm: WindowManager,
        prefs: SharedPreferences,
        screenW: Int,
        screenH: Int,
        onDone: () -> Unit
    ): FrameLayout {
        val dp = ctx.resources.displayMetrics.density
        val frame = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A2563EB"))
                setStroke((2 * dp).toInt(), Color.parseColor("#60A5FA"))
                cornerRadius = 14 * dp
            }
        }
        val topBar = FrameLayout(ctx).apply {
            setBackgroundColor(Color.parseColor("#CC1E293B"))
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
        }
        topBar.addView(
            TextView(ctx).apply { text = "Drag to move"; setTextColor(Color.WHITE); textSize = 12f },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL)
        )
        topBar.addView(
            TextView(ctx).apply {
                text = "Done"; setTextColor(Color.parseColor("#93C5FD")); textSize = 13f
                setOnClickListener { onDone() }
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL)
        )

        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        frame.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = params.x; sy = params.y; tx = ev.rawX; ty = ev.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (sx + (ev.rawX - tx).toInt()).coerceIn(0, (screenW - 80).coerceAtLeast(0))
                    params.y = (sy + (ev.rawY - ty).toInt()).coerceIn(0, (screenH - 80).coerceAtLeast(0))
                    wm.updateViewLayout(container, params); true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putInt("win_x", params.x).putInt("win_y", params.y).apply(); true
                }
                else -> false
            }
        }
        frame.addView(topBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val handle = TextView(ctx).apply {
            text = "⤢"; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Color.parseColor("#CC2563EB")); cornerRadius = 12 * dp }
        }
        var sw = 0; var sh = 0; var rx = 0f; var ry = 0f
        handle.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sw = params.width; sh = params.height; rx = ev.rawX; ry = ev.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    params.width = (sw + (ev.rawX - rx).toInt()).coerceIn((140 * dp).toInt(), screenW)
                    params.height = (sh + (ev.rawY - ry).toInt()).coerceIn((180 * dp).toInt(), screenH)
                    wm.updateViewLayout(container, params); true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putInt("win_w", params.width).putInt("win_h", params.height).apply(); true
                }
                else -> false
            }
        }
        frame.addView(handle, FrameLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt(), Gravity.BOTTOM or Gravity.END))
        return frame
    }

    @SuppressLint("ClickableViewAccessibility")
    fun buildOrbView(
        ctx: Context,
        orbParams: WindowManager.LayoutParams,
        wm: WindowManager,
        prefs: SharedPreferences,
        screenW: Int,
        screenH: Int,
        onTap: () -> Unit
    ): TextView {
        val dp = ctx.resources.displayMetrics.density
        val size = (44 * dp).toInt()
        val orb = TextView(ctx).apply {
            text = "✦"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC2563EB"))
                setStroke((2 * dp).toInt(), Color.parseColor("#BFDBFE"))
            }
        }
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        orb.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = orbParams.x; sy = orbParams.y; tx = ev.rawX; ty = ev.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - tx).toInt(); val dy = (ev.rawY - ty).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    orbParams.x = (sx + dx).coerceIn(0, (screenW - size).coerceAtLeast(0))
                    orbParams.y = (sy + dy).coerceIn(0, (screenH - size).coerceAtLeast(0))
                    wm.updateViewLayout(orb, orbParams); true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) prefs.edit().putInt("orb_x", orbParams.x).putInt("orb_y", orbParams.y).apply() else onTap()
                    true
                }
                else -> false
            }
        }
        return orb
    }

    fun buildChatDrawer(
        ctx: Context,
        onNewChat: () -> Unit,
        onClose: () -> Unit,
        onMic: () -> Unit,
        onSend: (String) -> Unit
    ): ChatDrawerRefs {
        val dp = ctx.resources.displayMetrics.density
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60F172A"))
                cornerRadius = 14 * dp
                setStroke((1 * dp).toInt(), Color.parseColor("#475569"))
            }
        }
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(TextView(ctx).apply {
            text = "Stella Chat"; setTextColor(Color.WHITE); textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        lateinit var logView: TextView
        header.addView(Button(ctx).apply {
            text = "New"; isAllCaps = false
            setOnClickListener { onNewChat(); logView.text = "New chat started." }
        })
        header.addView(Button(ctx).apply { text = "✕"; setOnClickListener { onClose() } })
        box.addView(header)

        logView = TextView(ctx).apply {
            setTextColor(Color.parseColor("#E2E8F0")); textSize = 12f
            text = StellaStore.getHistory(ctx).takeLast(4)
                .joinToString("\n") { "${if (it.role == "user") "You" else "Stella"}: ${it.text}" }
                .ifBlank { "Say or type anything..." }
        }
        val scroll = ScrollView(ctx).apply {
            addView(logView)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (95 * dp).toInt())
        }
        box.addView(scroll)

        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val input = EditText(ctx).apply {
            hint = "Ask Stella..."; setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE); textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(input)
        row.addView(Button(ctx).apply { text = "🎤"; setOnClickListener { onMic() } })
        row.addView(Button(ctx).apply {
            text = "Send"; isAllCaps = false
            setOnClickListener {
                val msg = input.text.toString().trim()
                if (msg.isNotEmpty()) { input.setText(""); onSend(msg) }
            }
        })
        box.addView(row)
        return ChatDrawerRefs(box, logView, scroll, input)
    }

    fun injectAnimPauseHook(view: WebView?) {
        val js = """
            (function(){
                if(window.__stellaRafPatched) return;
                window.__stellaRafPatched=true; window.__stellaAnimPaused=false;
                const orig=window.requestAnimationFrame.bind(window), q=[];
                window.requestAnimationFrame=function(cb){ if(window.__stellaAnimPaused){q.push(cb);return -1;} return orig(cb); };
                window.__stellaSetAnimPaused=function(p){
                    window.__stellaAnimPaused=!!p;
                    if(window.StellaOverlay&&typeof window.StellaOverlay.setPaused==='function'){try{window.StellaOverlay.setPaused(!!p);}catch(e){}}
                    if(!p&&q.length){q.splice(0,q.length).forEach(fn=>orig(fn));}
                };
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }
}
