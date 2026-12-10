package com.zuii.rambo

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Presses WhatsApp's Send button — but ONLY for ~15 seconds right after Rambo
 * opened a chat with your message. It never reads or touches anything else.
 */
class RamboAccessibility : AccessibilityService() {

    companion object {
        @Volatile var instance: RamboAccessibility? = null
        @Volatile private var armedAt = 0L

        @Volatile private var musicArmedAt = 0L

        fun armSend() {
            armedAt = System.currentTimeMillis()
        }

        /** Spotify opens the search but doesn't start playing, so we tap the top result's Play button. */
        fun armMusic() {
            musicArmedAt = System.currentTimeMillis()
        }

        fun isEnabled(c: Context): Boolean {
            if (instance != null) return true
            val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            val me = ComponentName(c, RamboAccessibility::class.java)
            return list.split(':').any {
                it.equals(me.flattenToString(), true) || it.equals(me.flattenToShortString(), true)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Ui.applyTheme(this)
        updateBubble()
    }

    // ---------------------------------------------------------------- screen capture (Android 11+)
    fun captureScreen(app: Context, question: String) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        val bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        result.hardwareBuffer.close()
                        if (bmp == null) return
                        VisionActivity.pendingBitmap = bmp
                        app.startActivity(
                            Intent(app, VisionActivity::class.java)
                                .putExtra(VisionActivity.EXTRA_MODE, "screen")
                                .putExtra(VisionActivity.EXTRA_Q, question)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {}
                }

                override fun onFailure(errorCode: Int) {
                    Speaker.say(app, "Screenshot nahi ho saka.", null, true)
                }
            })
        } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- floating bubble
    private var bubble: View? = null

    /** Re-creates the bubble (e.g. after changing theme or avatar). */
    fun resetBubble() {
        bubble?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (_: Exception) {} }
        bubble = null
        Ui.applyTheme(this)
        updateBubble()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun updateBubble() {
        val wm = getSystemService(WindowManager::class.java)
        if (!Prefs.bubbleOn(this)) {
            bubble?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            bubble = null
            return
        }
        if (bubble != null) return
        val size = Ui.dp(this, 58)
        val orb = Avatars.create(this)
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = Prefs.get(this@RamboAccessibility, "bubble_x", "0").toIntOrNull() ?: 0
            y = Prefs.get(this@RamboAccessibility, "bubble_y", "600").toIntOrNull() ?: 600
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false; var downAt = 0L
        orb.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false; downAt = System.currentTimeMillis()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true
                    lp.x = startX + dx; lp.y = startY + dy
                    try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (System.currentTimeMillis() - downAt > 700) {
                            Prefs.putBool(this, "f_bubble", false)
                            Toast.makeText(this, "Rambo bubble hidden (Settings se wapas on karo)", Toast.LENGTH_SHORT).show()
                            updateBubble()
                        } else {
                            startActivity(Intent(this, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    } else {
                        // snap to the nearest side
                        val screenW = resources.displayMetrics.widthPixels
                        lp.x = if (lp.x + size / 2 < screenW / 2) 0 else screenW - size
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                        Prefs.put(this, "bubble_x", lp.x.toString())
                        Prefs.put(this, "bubble_y", lp.y.toString())
                    }
                }
            }
            true
        }
        try {
            wm.addView(orb, lp)
            bubble = orb
        } catch (_: Exception) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkgName = event?.packageName?.toString() ?: return
        if (pkgName == "com.spotify.music") {
            spotifyAutoPlay()
            return
        }
        if (armedAt == 0L) return
        if (System.currentTimeMillis() - armedAt > 15000) {
            armedAt = 0L; return
        }
        val pkg = event?.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return
        val root = rootInActiveWindow ?: return

        val btn: AccessibilityNodeInfo? =
            root.findAccessibilityNodeInfosByViewId("$pkg:id/send")?.firstOrNull()
                ?: root.findAccessibilityNodeInfosByText("Send")?.firstOrNull {
                    it.contentDescription?.toString().equals("Send", ignoreCase = true)
                }
        var node = btn
        while (node != null && !node.isClickable) node = node.parent
        if (node != null && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            armedAt = 0L
        }
    }

    private fun spotifyAutoPlay() {
        if (musicArmedAt == 0L) return
        if (System.currentTimeMillis() - musicArmedAt > 15000) {
            musicArmedAt = 0L; return
        }
        val root = rootInActiveWindow ?: return
        val btn = findPlay(root, 0) ?: return
        var node: AccessibilityNodeInfo? = btn
        while (node != null && !node.isClickable) node = node.parent
        if (node != null && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            musicArmedAt = 0L
        }
    }

    /** First visible button whose label is "Play" (Spotify's top-result / track play button). */
    private fun findPlay(n: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 40) return null
        val d = n.contentDescription?.toString()?.trim()?.lowercase() ?: ""
        if (n.isVisibleToUser && (d == "play" || d.startsWith("play ")) &&
            !d.contains("pause") && !d.contains("shuffle")
        ) return n
        for (i in 0 until n.childCount) {
            val ch = n.getChild(i) ?: continue
            val r = findPlay(ch, depth + 1)
            if (r != null) return r
        }
        return null
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        bubble?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (_: Exception) {} }
        bubble = null
        instance = null
        super.onDestroy()
    }
}
