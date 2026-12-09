package com.zuii.rambo

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.Settings
import android.view.KeyEvent

/** v2 phone controls: music keys, screenshot/lock, maps, settings panels, brightness, find-my-phone, missed calls. */
object PhoneCtl {
    private val main = Handler(Looper.getMainLooper())
    private var ringing: Ringtone? = null
    private var savedAlarmVol = -1

    // ---------------------------------------------------------------- music keys (works with Spotify, YouTube, ...)
    fun media(c: Context, control: String): Result {
        val am = c.getSystemService(AudioManager::class.java)
        val (code, say) = when (control) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT to "Agla gaana"
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS to "Pichla gaana"
            "pause", "stop" -> KeyEvent.KEYCODE_MEDIA_PAUSE to "Ruk gaya"
            "play", "resume" -> KeyEvent.KEYCODE_MEDIA_PLAY to "Chal gaya"
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "Theek hai"
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return Result(say, quiet = true)
    }

    // ---------------------------------------------------------------- screenshot / lock (need the Rambo helper switch)
    fun global(c: Context, what: String): Result {
        val svc = RamboAccessibility.instance
            ?: return Result("Iske liye Settings mein 'WhatsApp send + Spotify play' (Accessibility) ON karo.")
        if (Build.VERSION.SDK_INT < 28) return Result("Yeh feature Android 9 se purane phone pe nahi chalta.")
        val action = if (what == "lock") AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
        else AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
        // wait for Rambo's pop-up to close first, so it isn't in the screenshot
        main.postDelayed({ svc.performGlobalAction(action) }, 900)
        return Result(if (what == "lock") "Phone lock kar diya." else "Screenshot le liya.", launched = true, quiet = true)
    }

    // ---------------------------------------------------------------- maps
    fun navigate(a: Activity, dest: String): Result {
        if (dest.isBlank()) return Result("Kahan jana hai?", listenAgain = true)
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)))
            .setPackage("com.google.android.apps.maps").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            a.startActivity(nav)
        } catch (e: Exception) {
            a.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return Result("$dest ka raasta shuru kar diya.", launched = true)
    }

    // ---------------------------------------------------------------- settings panels
    fun openSettings(a: Activity, panel: String): Result {
        val q = panel.lowercase()
        val intent = when {
            q.contains("wifi") || q.contains("wi-fi") ->
                if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
            q.contains("bluetooth") -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            q.contains("data") || q.contains("internet") || q.contains("mobile") ->
                if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_WIRELESS_SETTINGS)
            q.contains("hotspot") -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
            q.contains("location") || q.contains("gps") -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            q.contains("display") || q.contains("bright") || q.contains("screen") -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            q.contains("sound") || q.contains("volume") || q.contains("ring") ->
                if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_VOLUME) else Intent(Settings.ACTION_SOUND_SETTINGS)
            q.contains("battery") -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            q.contains("airplane") || q.contains("flight") -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            q.contains("storage") -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        a.startActivity(intent)
        return Result("Settings khol di.", launched = true, quiet = true)
    }

    // ---------------------------------------------------------------- brightness
    fun brightness(c: Context, state: String, level: Int, reply: String): Result {
        if (!Settings.System.canWrite(c)) {
            c.startActivity(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${c.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return Result("Pehle Rambo ko 'Modify system settings' ki ijazat do, phir dobara bolo.", launched = true)
        }
        val cr = c.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val cur = try { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) } catch (e: Exception) { 128 }
        val v = when (state) {
            "max" -> 255
            "min" -> 10
            "up" -> cur + 60
            "down" -> cur - 60
            "auto" -> {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                return Result(reply.ifBlank { "Auto brightness on." })
            }
            else -> if (level in 0..100) level * 255 / 100 else cur
        }.coerceIn(5, 255)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, v)
        return Result(reply.ifBlank { "Brightness set kar di." })
    }

    // ---------------------------------------------------------------- find my phone
    fun findPhone(c: Context): Result {
        stopRinging(c)
        val am = c.getSystemService(AudioManager::class.java)
        savedAlarmVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
        am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val r = RingtoneManager.getRingtone(c, uri) ?: return Result("Main yahan hun!")
        r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
        r.play()
        ringing = r
        main.postDelayed({ stopRinging(c) }, 20000)
        return Result("Main yahan hun! Main yahan hun!", quiet = true)
    }

    fun stopRinging(c: Context) {
        try { ringing?.stop() } catch (_: Exception) {}
        ringing = null
        if (savedAlarmVol >= 0) {
            try {
                c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVol, 0)
            } catch (_: Exception) {}
            savedAlarmVol = -1
        }
    }

    fun isRinging() = ringing != null

    // ---------------------------------------------------------------- missed calls
    fun missedCalls(c: Context): Result {
        if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return Result("Call log ki permission nahi hai. Rambo app → Settings → Permissions dobara allow karo.")
        }
        val since = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        val names = mutableListOf<String>()
        c.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.DATE),
            "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} > ?",
            arrayOf(CallLog.Calls.MISSED_TYPE.toString(), since.toString()),
            "${CallLog.Calls.DATE} DESC"
        )?.use { cur ->
            while (cur.moveToNext() && names.size < 6) {
                val n = cur.getString(0)?.takeIf { it.isNotBlank() } ?: cur.getString(1) ?: "Unknown"
                val t = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(cur.getLong(2)))
                names.add("$n ($t)")
            }
        }
        if (names.isEmpty()) return Result("Pichle 24 ghante mein koi missed call nahi.")
        return Result("${names.size} missed calls: " + names.joinToString(", ") + ".")
    }

    // ---------------------------------------------------------------- messages
    fun readMessages(c: Context, from: String): Result {
        if (!MessageListener.isEnabled(c)) {
            return Result("Messages sunane ke liye Settings mein 'Read messages' (Notification access) ON karo.")
        }
        var list = MessageListener.recentMessages()
        if (from.isNotBlank()) list = list.filter { Fuzzy.score(from, it.sender) >= 55 }
        if (list.isEmpty()) return Result(if (from.isBlank()) "Koi naya message nahi aaya." else "$from ka koi naya message nahi.")
        val top = list.take(4)
        return Result(top.joinToString(". ") { "${it.sender} ka ${it.app}: ${it.text.take(120)}" } + ".")
    }

    fun replyMessage(a: Activity, to: String, text: String): Result {
        if (text.isBlank()) return Result("Kya reply karun?", listenAgain = true)
        val sent = MessageListener.reply(a, to, text)
        if (sent != null) return Result("$sent ko reply bhej diya: $text")
        // no notification to reply to -> normal WhatsApp send
        val name = to.ifBlank { MessageListener.lastSender }
        if (name.isBlank()) return Result("Kis ko reply karun?", listenAgain = true)
        return WhatsApp.send(a, name, text)
    }
}
