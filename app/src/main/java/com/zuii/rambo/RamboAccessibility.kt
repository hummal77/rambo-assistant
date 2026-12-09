package com.zuii.rambo

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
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
        instance = null
        super.onDestroy()
    }
}
