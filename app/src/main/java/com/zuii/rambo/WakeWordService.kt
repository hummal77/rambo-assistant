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

        // "Decoy" words: random talk / videos get matched to these instead of being forced onto "rambo".
        private val DECOYS = listOf(
            "hello", "hi", "okay", "yes", "no", "yeah", "the", "a", "and", "to", "is", "it", "you", "i", "me", "my",
            "what", "this", "that", "one", "two", "go", "come", "man", "baby", "love", "right", "now", "time", "good",
            "oh", "hey", "ram", "bomb", "rumble", "ramble", "robot", "random", "mumbo", "jumbo", "combo", "limbo",
            "bumble", "number", "remember", "bro", "run", "rome", "mobile", "problem", "mama", "papa", "camera", "drama"
        )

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
        try { registerReceiver(calls, IntentFilter("android.intent.action.PHONE_STATE")) } catch (_: Exception) {}
        updateNotif("Loading voice model (first time takes a few seconds)...")
        Thread {
            try {
                val dir = ModelInstaller.ensure(this)
                model = Model(dir.absolutePath)
                // Is "rambo" in this small offline model's dictionary? If not, listen for "rainbow"/"ram bo" instead.
                hasRambo = try {
                    val words = File(dir, "graph/words.txt")
                    if (words.exists()) words.useLines { lines -> lines.any { it.startsWith("rambo ") } } else true
                } catch (e: Exception) { true }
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
            val phrases = (if (hasRambo) listOf("hey rambo", "oh rambo", "rambo", "rainbow")
            else listOf("hey ram bo", "oh ram bo", "ram bo", "hey rainbow", "oh rainbow", "rainbow")) + DECOYS + "[unk]"
            val rec = Recognizer(m, 16000.0f, JSONArray(phrases.distinct()).toString())
            try { rec.setWords(true) } catch (_: Exception) {}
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

    @Volatile private var hasRambo = true

    /**
     * Only wake up when the model is really sure it heard "Rambo".
     * Confidence needed depends on the sensitivity setting, and is stricter while
     * music / Instagram / YouTube is playing (their sound also reaches the mic).
     */
    private fun checkHeard(hypothesis: String?) {
        val json = try { JSONObject(hypothesis ?: "{}") } catch (e: Exception) { return }
        val arr = json.optJSONArray("result") ?: run {
            // no per-word info (older engine): fall back to plain text, strict words only
            val t = json.optString("text", "")
            if (t.split(" ").contains(if (hasRambo) "rambo" else "rainbow") && Prefs.wakeSens(this) == "sensitive") onWake()
            return
        }
        val words = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { it.optString("word") to it.optDouble("conf", 0.0) }
        if (words.isEmpty()) return

        val sens = Prefs.wakeSens(this)
        var need = when (sens) { "strict" -> 0.93; "sensitive" -> 0.70; else -> 0.85 }
        var needPrefix = sens == "strict"
        val am = getSystemService(android.media.AudioManager::class.java)
        if (am.isMusicActive) {
            need = maxOf(need, 0.95)
            needPrefix = true          // while media plays you must say "Oye/Hey Rambo", not just "Rambo"
        }
        for (i in words.indices) {
            val (w, conf) = words[i]
            val prev = if (i > 0) words[i - 1] else null
            val hit = if (hasRambo) {
                w == "rambo" && conf >= need
            } else {
                (w == "rainbow" && conf >= need) ||
                    (w == "bo" && conf >= need && prev != null && prev.first == "ram" && prev.second >= need)
            }
            if (!hit) continue
            // the word just before the name ("ram bo" counts as one name)
            val startIdx = if (w == "bo") i - 1 else i
            val before = if (startIdx > 0) words[startIdx - 1] else null
            val prefixOk = !needPrefix ||
                (before != null && (before.first == "hey" || before.first == "oh") && before.second >= 0.6)
            if (prefixOk) {
                onWake(); return
            }
        }
    }

    private fun onWake() {
        if (paused) return
        pause()
        SoundFx.wake(this)
        try {
            startActivity(Intent(this, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
        // If Android silently blocked the popup, start listening again.
        main.postDelayed({ if (paused && !AssistActivity.alive) resume() }, 5000)
    }

    // ---------------------------------------------------------------- barge-in (interrupt Rambo by voice)
    private var bargeRec: Recognizer? = null
    private var bargeSpeech: SpeechService? = null
    private var bargeHit: (() -> Unit)? = null

    /**
     * While Rambo is talking, listen (offline) for "stop" or "wait".
     * Your phone's own speaker is filtered by a high confidence bar.
     */
    fun startBargeIn(onHit: () -> Unit) {
        val m = model ?: return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        stopBargeIn()
        bargeHit = onHit
        try {
            val phrases = listOf("stop", "wait", "rambo", "hey rambo", "oh rambo", "stop rambo", "okay stop") + DECOYS + "[unk]"
            val rec = Recognizer(m, 16000.0f, JSONArray(phrases.distinct()).toString())
            try { rec.setWords(true) } catch (_: Exception) {}
            bargeRec = rec
            val sp = SpeechService(rec, 16000.0f)
            bargeSpeech = sp
            sp.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {}
                override fun onResult(hypothesis: String?) = checkBarge(hypothesis)
                override fun onFinalResult(hypothesis: String?) = checkBarge(hypothesis)
                override fun onError(exception: Exception?) {}
                override fun onTimeout() {}
            })
        } catch (_: Exception) {
            stopBargeIn()
        }
    }

    private fun checkBarge(hypothesis: String?) {
        val arr = try { JSONObject(hypothesis ?: "{}").optJSONArray("result") } catch (e: Exception) { null } ?: return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val w = o.optString("word")
            // only "stop" / "wait": Rambo's own voice says "Rambo" sometimes, so that word isn't used here
            if ((w == "stop" || w == "wait") && o.optDouble("conf", 0.0) >= 0.88) {
                val cb = bargeHit
                stopBargeIn()
                if (cb != null) main.post { cb() }
                return
            }
        }
    }

    fun stopBargeIn() {
        bargeHit = null
        try { bargeSpeech?.stop() } catch (_: Exception) {}
        try { bargeSpeech?.shutdown() } catch (_: Exception) {}
        bargeSpeech = null
        try { bargeRec?.close() } catch (_: Exception) {}
        bargeRec = null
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

    // Call announcer: "Billa ki call aa rahi hai" + pop-up with Utha lo / Kaat do
    private var announcedCall = false
    private val calls = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(c: Context, i: Intent) {
            val state = i.getStringExtra("state") ?: return
            if (state == "RINGING") {
                val number = i.getStringExtra("incoming_number") ?: return  // the 2nd broadcast has the number
                if (announcedCall || !Prefs.callAnnounce(c)) return
                announcedCall = true
                val name = PhoneCtl.nameFor(c, number) ?: "Unknown number"
                Speaker.say(c, "$name ki call aa rahi hai", null, true)
                AssistActivity.callFrom = name
                main.postDelayed({
                    try {
                        startActivity(Intent(c, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                }, 1500)
            } else {
                announcedCall = false
                AssistActivity.callFrom = null
                AssistActivity.current?.callOver()
            }
        }
    }

    override fun onDestroy() {
        stopBargeIn()
        try { unregisterReceiver(battery) } catch (_: Exception) {}
        try { unregisterReceiver(calls) } catch (_: Exception) {}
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
