package com.zuii.rambo

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

class RamboApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifs.createChannels(this)
        // v5.0: new messages are no longer spoken by themselves (only when asked)
        if (!Prefs.getBool(this, "mig_announce5", false)) {
            Prefs.putBool(this, "f_announce", false)
            Prefs.putBool(this, "mig_announce5", true)
        }
        Speaker.init(this)
    }
}

object Notifs {
    const val CH_WAKE = "wake"
    const val CH_REMIND = "reminders"
    const val CH_INFO = "info"

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_WAKE, "Rambo listening", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_INFO, "Rambo info", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val remind = NotificationChannel(CH_REMIND, "Reminders", NotificationManager.IMPORTANCE_HIGH)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        remind.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), attrs)
        remind.enableVibration(true)
        nm.createNotificationChannel(remind)
    }
}
