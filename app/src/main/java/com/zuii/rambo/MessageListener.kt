package com.zuii.rambo

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class Msg(val app: String, val sender: String, val text: String, val at: Long)

/**
 * Reads new WhatsApp / SMS notifications so Rambo can announce them
 * ("Billa ka WhatsApp: kahan ho?") and reply by voice without opening WhatsApp.
 * Messages stay on the phone; they are only kept in memory while the app runs.
 */
class MessageListener : NotificationListenerService() {

    companion object {
        private val APPS = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp",
            "com.google.android.apps.messaging" to "SMS",
            "com.samsung.android.messaging" to "SMS",
            "com.android.mms" to "SMS",
            "org.telegram.messenger" to "Telegram"
        )
        private val recent = ArrayDeque<Msg>()
        private val replyActions = HashMap<String, Notification.Action>() // sender -> WhatsApp "Reply"
        private val lastAnnounced = HashMap<String, Long>()
        @Volatile var lastSender: String = ""

        fun isEnabled(c: Context): Boolean {
            val flat = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
            val me = ComponentName(c, MessageListener::class.java)
            return flat.split(':').any { it.equals(me.flattenToString(), true) || it.equals(me.flattenToShortString(), true) }
        }

        fun recentMessages(): List<Msg> = synchronized(recent) { recent.toList().reversed() }

        fun clear() = synchronized(recent) { recent.clear() }

        private fun bestSender(name: String): String? {
            if (name.isBlank()) return lastSender.ifBlank { null }
            val keys = synchronized(recent) { replyActions.keys.toList() + recent.map { it.sender } }.distinct()
            return keys.maxByOrNull { Fuzzy.score(name, it) }?.takeIf { Fuzzy.score(name, it) >= 55 }
        }

        /** Replies straight from the notification (no need to open WhatsApp). */
        fun reply(c: Context, toName: String, text: String): String? {
            val sender = bestSender(toName) ?: return null
            val action = synchronized(recent) { replyActions[sender] } ?: return null
            val inputs = action.remoteInputs ?: return null
            return try {
                val intent = Intent()
                val bundle = Bundle()
                inputs.forEach { bundle.putCharSequence(it.resultKey, text) }
                RemoteInput.addResultsToIntent(inputs, intent, bundle)
                action.actionIntent.send(c, 0, intent)
                sender
            } catch (e: PendingIntent.CanceledException) {
                null
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        val appName = APPS[n.packageName] ?: return
        val notif = n.notification ?: return
        if (notif.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = notif.extras ?: return
        val sender = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim() ?: return
        if (sender.isBlank() || text.isBlank()) return
        // Skip WhatsApp's own summaries like "5 new messages" / "Checking for new messages"
        if (Regex("^\\d+ (new )?messages?").containsMatchIn(text.lowercase()) || text.contains("Checking for new messages")) return
        if (sender == "WhatsApp" || sender == "WhatsApp Business") return

        val action = notif.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
        synchronized(recent) {
            if (recent.any { it.sender == sender && it.text == text }) return
            recent.addLast(Msg(appName, sender, text, System.currentTimeMillis()))
            while (recent.size > 25) recent.removeFirst()
            if (action != null) replyActions[sender] = action
        }
        lastSender = sender
        // never auto-reply into group chats
        val isGroup = ex.getBoolean("android.isGroupConversation", false) || sender.contains(":") || sender.contains("@")
        if (!isGroup) autoReply(appName, sender, action)
        announce(appName, sender, text)
    }

    private val lastAuto = HashMap<String, Long>()

    /** Busy / driving mode: reply once (per person, per 30 min) straight from the notification. */
    private fun autoReply(appName: String, sender: String, action: Notification.Action?) {
        val c = applicationContext
        if (!Prefs.busyOn(c) || appName != "WhatsApp" || action == null) return
        val now = System.currentTimeMillis()
        if (now - (lastAuto[sender] ?: 0L) < 30 * 60 * 1000L) return
        val inputs = action.remoteInputs ?: return
        try {
            val intent = Intent()
            val bundle = Bundle()
            val msg = Prefs.busyMsg(c) + " \u2014 ${Prefs.userName(c)} ka assistant Rambo"
            inputs.forEach { bundle.putCharSequence(it.resultKey, msg) }
            RemoteInput.addResultsToIntent(inputs, intent, bundle)
            action.actionIntent.send(c, 0, intent)
            lastAuto[sender] = now
        } catch (_: Exception) {}
    }

    private fun announce(appName: String, sender: String, text: String) {
        val c = applicationContext
        if (!Prefs.announce(c)) return
        val now = System.currentTimeMillis()
        val last = lastAnnounced[sender] ?: 0L
        if (now - last < 20000) return  // don't read out every message of a fast chat
        lastAnnounced[sender] = now
        if (Speaker.isSpeaking() || AssistActivity.alive) return
        val short = if (text.length > 140) text.take(140) + "…" else text
        Speaker.init(c)
        // phone voice: messages can be frequent, this saves your ElevenLabs credits
        Speaker.say(c, "$sender ka $appName: $short", null, true)
    }
}
