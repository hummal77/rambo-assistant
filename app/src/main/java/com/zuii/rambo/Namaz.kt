package com.zuii.rambo

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

/** Namaz reminders: "Asr ki namaz 10 minute mein hai". Re-planned every night with fresh times. */
object Namaz {
    private const val BASE_ID = 9100

    fun schedule(c: Context) {
        val app = c.applicationContext
        val am = app.getSystemService(android.app.AlarmManager::class.java)
        val list = Feeds.prayers(app)
        val before = Prefs.namazBefore(app) * 60 * 1000L
        val now = System.currentTimeMillis()
        Feeds.PRAYERS.forEachIndexed { i, name ->
            val pi = PendingIntent.getBroadcast(
                app, BASE_ID + i,
                Intent(app, PrayerReceiver::class.java).putExtra("name", name),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
            if (!Prefs.namazOn(app)) return@forEachIndexed
            val p = list.firstOrNull { it.name == name } ?: return@forEachIndexed
            val at = p.atMillis - before
            if (at > now) {
                pi.let {
                    val fresh = PendingIntent.getBroadcast(
                        app, BASE_ID + i,
                        Intent(app, PrayerReceiver::class.java).putExtra("name", name).putExtra("time", p.hhmm),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    Reminders.setAt(app, at, fresh)
                }
            }
        }
    }
}

class PrayerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val name = intent.getStringExtra("name") ?: return
        val time = Feeds.fmt12(intent.getStringExtra("time") ?: "")
        val mins = Prefs.namazBefore(c)
        val roman = if (mins > 0) "$name ki namaz $mins minute mein hai, $time pe." else "$name ki namaz ka waqt ho gaya hai."
        val natural = if (mins > 0) "$name की नमाज़ $mins मिनट में है।" else "$name की नमाज़ का वक़्त हो गया है।"

        val n = Notification.Builder(c, Notifs.CH_REMIND)
            .setSmallIcon(R.drawable.ic_stat_rambo)
            .setContentTitle("🕌 $name")
            .setContentText(roman)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 3, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        try { c.getSystemService(NotificationManager::class.java).notify(4000 + name.hashCode() % 100, n) } catch (_: Exception) {}

        val pending = goAsync()
        val done = AtomicBoolean(false)
        val finish: () -> Unit = { if (done.compareAndSet(false, true)) pending.finish() }
        Speaker.init(c.applicationContext)
        Speaker.say(c, roman, natural) { finish() }
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 9500)
    }
}

/** Runs every night (fresh namaz times) and in the morning (briefing notification). */
class DailyReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REFRESH = "com.zuii.rambo.REFRESH"
        const val ACTION_BRIEF = "com.zuii.rambo.BRIEF"

        fun scheduleNext(c: Context, refreshSoon: Boolean = false) {
            val app = c.applicationContext
            // nightly refresh at 00:10 (or in 2 minutes after a reboot)
            val r = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 10); set(Calendar.SECOND, 0)
            }
            val refreshAt = if (refreshSoon) System.currentTimeMillis() + 2 * 60 * 1000L else r.timeInMillis
            Reminders.setAt(app, refreshAt, pi(app, ACTION_REFRESH, 9200))

            val briefPi = pi(app, ACTION_BRIEF, 9201)
            if (Prefs.briefOn(app)) {
                val b = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, Prefs.briefHour(app)); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                    if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                }
                Reminders.setAt(app, b.timeInMillis, briefPi)
            } else {
                app.getSystemService(android.app.AlarmManager::class.java).cancel(briefPi)
            }
        }

        private fun pi(c: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            c, code, Intent(c, DailyReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onReceive(c: Context, intent: Intent) {
        val app = c.applicationContext
        when (intent.action) {
            ACTION_REFRESH -> {
                val pending = goAsync()
                Thread {
                    try {
                        Feeds.refreshAll(app)
                        Namaz.schedule(app)
                    } catch (_: Exception) {
                    } finally {
                        scheduleNext(app)
                        pending.finish()
                    }
                }.start()
            }
            ACTION_BRIEF -> {
                val open = PendingIntent.getActivity(
                    app, 9202, Intent(app, MainActivity::class.java).setAction(MainActivity.ACTION_BRIEFING),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val n = Notification.Builder(app, Notifs.CH_REMIND)
                    .setSmallIcon(R.drawable.ic_stat_rambo)
                    .setContentTitle("Good morning, ${Prefs.userName(app)} ☀️")
                    .setContentText("Tap for today's briefing: weather, namaz, tasks & reminders")
                    .setAutoCancel(true)
                    .setContentIntent(open)
                    .build()
                try { app.getSystemService(NotificationManager::class.java).notify(4100, n) } catch (_: Exception) {}
                scheduleNext(app)
            }
        }
    }
}
