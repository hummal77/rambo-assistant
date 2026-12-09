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

        fun armSend() {
            armedAt = System.currentTimeMillis()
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

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
