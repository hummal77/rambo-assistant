package com.zuii.rambo

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.AssetManager
import android.graphics.drawable.Icon
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream

/**
 * Always-on ear. Listens OFFLINE (nothing leaves the phone) for "Oye Rambo",
 * then opens AssistActivity which hears the real command.
 */
class WakeWordService : Service() {

    companion object {
        @Volatile var instance: WakeWordService? = null
        const val ACTION_STOP = "com.zuii.rambo.STOP"
        private const val NOTIF_ID = 1

        // Words the offline model may hear when you say "Oye Rambo"
        private val GRAMMAR = listOf("oh rambo", "hey rambo", "rambo", "ram bo", "rainbow", "rambo rambo", "[unk]")
        private val KEYWORDS = listOf("rambo", "ram bo", "rainbow")

        fun start(c: Context) {
            c.startForegroundService(Intent(c, WakeWordService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var speech: SpeechService? = null
    @Volatile private var paused = false
    private val resumeLoop = object : Runnable {
        override fun run() {
            if (!paused) return
            if (Speaker.isSpeaking() || AssistActivity.alive) {
                main.postDelayed(this, 500)
            } else {
                paused = false
                startListening()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            goForeground("Say \"Oye Rambo\"")
        } catch (e: Exception) {
            // Android blocked starting the mic in background (e.g. auto-restart). Wait for user to open the app.
            stopSelf()
            return
        }
        instance = this
        try { registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Exception) {}
        updateNotif("Loading voice model (first time takes a few seconds)...")
        Thread {
            try {
                val dir = ModelInstaller.ensure(this)
                model = Model(dir.absolutePath)
                main.post {
                    updateNotif("Say \"Oye Rambo\"")
                    if (!paused) startListening()
                }
            } catch (e: Exception) {
                main.post { updateNotif("Voice model missing/broken: ${e.message}") }
            }
        }.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.setWakeEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun goForeground(text: String) {
        val n = buildNotif(text)
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun buildNotif(text: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val talk = PendingIntent.getActivity(
            this, 0, Intent(this, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), flags
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_stat_rambo)
        return Notification.Builder(this, Notifs.CH_WAKE)
            .setSmallIcon(R.drawable.ic_stat_rambo)
            .setContentTitle("Rambo is listening")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(talk)
            .addAction(Notification.Action.Builder(icon, "Talk", talk).build())
            .addAction(Notification.Action.Builder(icon, "Stop", stop).build())
            .build()
    }

    private fun updateNotif(text: String) {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotif(text))
        } catch (_: Exception) {}
    }

    private fun startListening() {
        val m = model ?: return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            updateNotif("Microphone permission needed - open Rambo app")
            return
        }
        stopListening()
        try {
            val rec = Recognizer(m, 16000.0f, JSONArray(GRAMMAR).toString())
            recognizer = rec
            val s = SpeechService(rec, 16000.0f)
            speech = s
            s.startListening(listener)
        } catch (e: Exception) {
            updateNotif("Mic busy, retrying...")
            main.postDelayed({ if (!paused) startListening() }, 3000)
        }
    }

    private fun stopListening() {
        try { speech?.stop() } catch (_: Exception) {}
        try { speech?.shutdown() } catch (_: Exception) {}
        speech = null
        try { recognizer?.close() } catch (_: Exception) {}
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {}
        override fun onResult(hypothesis: String?) = checkHeard(hypothesis)
        override fun onFinalResult(hypothesis: String?) = checkHeard(hypothesis)
        override fun onError(exception: Exception?) {
            main.postDelayed({ if (!paused) startListening() }, 2000)
        }
        override fun onTimeout() {
            if (!paused) startListening()
        }
    }

    private fun checkHeard(hypothesis: String?) {
        val text = try { JSONObject(hypothesis ?: "{}").optString("text", "") } catch (e: Exception) { "" }
        if (text.isNotBlank() && KEYWORDS.any { text.contains(it) }) onWake()
    }

    private fun onWake() {
        if (paused) return
        pause()
        try {
            startActivity(Intent(this, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
        // If Android silently blocked the popup, start listening again.
        main.postDelayed({ if (paused && !AssistActivity.alive) resume() }, 5000)
    }

    /** Release the mic so the command recognizer can use it. */
    fun pause() {
        paused = true
        main.removeCallbacks(resumeLoop)
        stopListening()
    }

    /** Start listening for "Oye Rambo" again once Rambo has finished talking. */
    fun resume() {
        if (!paused) return
        main.removeCallbacks(resumeLoop)
        main.postDelayed(resumeLoop, 400)
    }

    // Battery alerts: "battery 15% reh gayi hai" / "full charge ho gaya"
    private var warnedLow = false
    private var warnedFull = false
    private var firstBattery = true
    private val battery = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!Prefs.batteryAlerts(c)) return
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            val pct = level * 100 / scale
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            val name = Prefs.userName(c)
            if (firstBattery) {
                // the first event is just the current state: don't announce it
                firstBattery = false
                warnedLow = pct <= 15
                warnedFull = pct >= 100
                return
            }
            if (!charging && pct <= 15 && !warnedLow) {
                warnedLow = true
                Speaker.say(c, "$name, battery $pct percent reh gayi hai. Charger laga lo.", null)
            }
            if (charging) warnedLow = false
            if (charging && pct >= 100 && !warnedFull) {
                warnedFull = true
                Speaker.say(c, "$name, phone full charge ho gaya hai.", null)
            }
            if (!charging) warnedFull = false
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(battery) } catch (_: Exception) {}
        instance = null
        main.removeCallbacksAndMessages(null)
        stopListening()
        try { model?.close() } catch (_: Exception) {}
        model = null
        super.onDestroy()
    }
}

/** Copies the offline voice model out of the APK the first time. */
object ModelInstaller {
    fun ensure(c: Context): File {
        val dir = File(c.filesDir, "vosk-model")
        val marker = File(dir, ".installed-small-en-us-0.15")
        if (marker.exists()) return dir
        dir.deleteRecursively()
        val top = c.assets.list("vosk-model")
        if (top == null || top.isEmpty()) throw IllegalStateException("vosk-model not found in APK")
        copy(c.assets, "vosk-model", dir)
        marker.createNewFile()
        return dir
    }

    private fun copy(am: AssetManager, path: String, dest: File) {
        val kids = am.list(path) ?: emptyArray()
        if (kids.isEmpty()) {
            dest.parentFile?.mkdirs()
            am.open(path).use { input -> FileOutputStream(dest).use { input.copyTo(it) } }
        } else {
            dest.mkdirs()
            for (k in kids) copy(am, "$path/$k", File(dest, k))
        }
    }
}
