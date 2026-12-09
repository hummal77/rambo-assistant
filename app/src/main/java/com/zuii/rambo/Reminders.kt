package com.zuii.rambo

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/** "30 minute baad yaad dilana k ammi ko call karni hai" -> notification + Rambo says it out loud. */
object Reminders {
    private const val KEY = "reminders"

    fun fromCommand(c: Context, cmd: Command): Result {
        val text = cmd.s("text").ifBlank { "Reminder" }
        val now = System.currentTimeMillis()
        var at = -1L
        val secs = cmd.i("remind_in_seconds", -1)
        if (secs > 0) {
            at = now + secs * 1000L
        } else {
            val s = cmd.s("remind_at")
            if (s.length >= 16) {
                try {
                    at = LocalDateTime.parse(s.take(16)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                } catch (_: Exception) {}
            }
        }
        if (at < 0) return Result("Kab yaad dilaun?", listenAgain = true)
        if (at < now) return Result("Woh time to guzar chuka hai. Dobara time batao.", listenAgain = true)
        schedule(c, at, text)
        return Result(cmd.reply.ifBlank { "Theek hai, yaad dila ${G.dunga(c)}." })
    }

    fun schedule(c: Context, at: Long, text: String) {
        val id = ((at / 1000) % 100000).toInt() * 31 + (text.hashCode() and 0xFFF)
        val list = load(c)
        list.put(JSONObject().put("id", id).put("at", at).put("text", text))
        save(c, list)
        setAlarm(c, id, at, text)
    }

    private fun setAlarm(c: Context, id: Int, at: Long, text: String) {
        val am = c.getSystemService(AlarmManager::class.java)
        val i = Intent(c, ReminderReceiver::class.java).putExtra("id", id).putExtra("text", text)
        val pi = PendingIntent.getBroadcast(
            c, id, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun remove(c: Context, id: Int) {
        val list = load(c)
        val out = JSONArray()
        for (k in 0 until list.length()) {
            val o = list.getJSONObject(k)
            if (o.optInt("id") != id) out.put(o)
        }
        save(c, out)
    }

    data class Item(val id: Int, val at: Long, val text: String)

    fun items(c: Context): List<Item> {
        val list = load(c)
        val now = System.currentTimeMillis()
        return (0 until list.length()).mapNotNull { k ->
            val o = list.optJSONObject(k) ?: return@mapNotNull null
            Item(o.optInt("id"), o.optLong("at"), o.optString("text"))
        }.filter { it.at > now }.sortedBy { it.at }
    }

    /** (time label, text) of reminders still to come. */
    fun upcoming(c: Context): List<Pair<String, String>> {
        val df = java.text.SimpleDateFormat("EEE h:mm a", java.util.Locale.US)
        return items(c).map { df.format(java.util.Date(it.at)) to it.text }
    }

    fun cancel(c: Context, id: Int) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            c, id, Intent(c, ReminderReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
        remove(c, id)
    }

    /** Shared helper: exact alarm if allowed, otherwise a close-enough one. */
    fun setAt(c: Context, at: Long, pi: PendingIntent) {
        val am = c.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** After a reboot, alarms are wiped by Android, so put them back. */
    fun rescheduleAll(c: Context) {
        val now = System.currentTimeMillis()
        val list = load(c)
        val keep = JSONArray()
        for (k in 0 until list.length()) {
            val o = list.getJSONObject(k)
            val at = o.optLong("at")
            if (at > now - 10 * 60 * 1000) {
                keep.put(o)
                setAlarm(c, o.optInt("id"), maxOf(at, now + 5000), o.optString("text"))
            }
        }
        save(c, keep)
    }

    private fun load(c: Context): JSONArray = try {
        JSONArray(Prefs.get(c, KEY, "[]"))
    } catch (e: Exception) {
        JSONArray()
    }

    private fun save(c: Context, a: JSONArray) = Prefs.put(c, KEY, a.toString())
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: "Reminder"
        val id = intent.getIntExtra("id", 0)
        Reminders.remove(c, id)

        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(c, Notifs.CH_REMIND)
            .setSmallIcon(R.drawable.ic_stat_rambo)
            .setContentTitle("Rambo reminder")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            c.getSystemService(NotificationManager::class.java).notify(id, n)
        } catch (_: Exception) {}

        val pending = goAsync()
        val done = AtomicBoolean(false)
        val finish: () -> Unit = { if (done.compareAndSet(false, true)) pending.finish() }
        Speaker.init(c.applicationContext)
        Speaker.speak("${Prefs.userName(c)}, reminder: $text") { finish() }
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 9000)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        Reminders.rescheduleAll(c)
        Namaz.schedule(c)
        DailyReceiver.scheduleNext(c, refreshSoon = true)
        if (Prefs.wakeEnabled(c)) {
            // Android doesn't allow the mic to start by itself after boot, so ask for one tap.
            val pi = PendingIntent.getActivity(
                c, 2, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(c, Notifs.CH_INFO)
                .setSmallIcon(R.drawable.ic_stat_rambo)
                .setContentTitle("Rambo is sleeping")
                .setContentText("Tap to wake him up so he can hear \"Oye Rambo\"")
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            try {
                c.getSystemService(NotificationManager::class.java).notify(7, n)
            } catch (_: Exception) {}
        }
    }
}
