package com.zuii.rambo

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A voice the user can pick in settings. */
data class VoiceOption(val name: String, val label: String, val lang: String)

/** Rambo's voice (Android / Google text-to-speech). */
object Speaker {
    private var tts: TextToSpeech? = null
    private var app: Context? = null
    @Volatile private var ready = false
    @Volatile private var failed = false
    @Volatile var lang: String = "en"   // language of the active voice: "hi", "ur" or "en"
        private set
    private val pending = mutableListOf<Pair<String, (() -> Unit)?>>()
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    // Google's most natural Hindi/Urdu voices first (the "-network" ones are the real-sounding ones).
    private val preferred = listOf(
        "hi-in-x-hia-network", "hi-in-x-hic-network", "hi-in-x-hia-local", "hi-in-x-hic-local",
        "ur-pk-x-cfn-network", "ur-pk-x-urm-network"
    )

    fun isReady() = ready

    @Volatile private var realBusy = false

    // ---- live loudness of Rambo's own voice (0..1), used to move the avatar's mouth in sync
    @Volatile var level = 0f
        private set
    @Volatile var levelLive = false
        private set
    private var viz: Visualizer? = null
    @Volatile private var peak = 0.05f

    private fun watch(sessionId: Int) {
        unwatch()
        if (sessionId == 0) return
        try {
            val v = Visualizer(sessionId)
            v.captureSize = Visualizer.getCaptureSizeRange()[0].coerceAtLeast(128)
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vis: Visualizer?, wave: ByteArray?, rate: Int) {
                    val w = wave ?: return
                    var sum = 0.0
                    for (b in w) {
                        val x = ((b.toInt() and 0xFF) - 128) / 128.0
                        sum += x * x
                    }
                    val rms = kotlin.math.sqrt(sum / w.size).toFloat()
                    // normalise against the recent loudest part, so the mouth closes between syllables
                    peak = maxOf(rms, peak * 0.985f, 0.05f)
                    val target = ((rms - 0.025f) / (peak - 0.025f)).coerceIn(0f, 1f)
                    // fast open, slightly slower close: looks like real speech
                    level += (target - level) * (if (target > level) 0.75f else 0.35f)
                }
                override fun onFftDataCapture(vis: Visualizer?, fft: ByteArray?, rate: Int) {}
            }, Visualizer.getMaxCaptureRate(), true, false)
            v.enabled = true
            viz = v
            levelLive = true
        } catch (e: Exception) {
            levelLive = false
        }
    }

    private fun unwatch() {
        try { viz?.enabled = false } catch (_: Exception) {}
        try { viz?.release() } catch (_: Exception) {}
        viz = null
        levelLive = false
        level = 0f
    }
    /** Why the last ElevenLabs attempt failed ("" = it worked). Shown on Test voice. */
    @Volatile var lastRealError = ""
    @Volatile var lastRealOk = false
    private var player: MediaPlayer? = null
    @Volatile private var sayToken = 0L

    /** Which script the AI should write the spoken text in: ElevenLabs and Hindi voices read Devanagari best. */
    fun scriptLang(c: Context): String = if (Eleven.enabled(c)) "hi" else lang

    /**
     * Main way Rambo talks. Uses the real ElevenLabs voice when it's set up,
     * otherwise (or if it fails / credits run out) the phone's own voice.
     * display = Roman Urdu text, natural = same text in Hindi/Urdu script (may be null).
     */
    fun say(c: Context, display: String, natural: String?, onDone: (() -> Unit)? = null) {
        say(c, display, natural, false, onDone)
    }

    /** phoneOnly = true: always use the free phone voice (for frequent things, to save ElevenLabs credits). */
    fun say(c: Context, display: String, natural: String?, phoneOnly: Boolean, onDone: (() -> Unit)? = null) {
        val app = c.applicationContext
        if (display.isBlank() && natural.isNullOrBlank()) {
            onDone?.let { main.post(it) }
            return
        }
        val phoneText = if (!natural.isNullOrBlank() && (lang == "hi" || lang == "ur") && looksLike(natural, lang)) natural else display
        if (phoneOnly || !Eleven.enabled(app)) {
            speak(phoneText, onDone)
            return
        }
        stop()
        lastRealOk = false
        lastRealError = ""
        val token = System.nanoTime()
        sayToken = token
        realBusy = true
        val text = natural?.takeIf { it.isNotBlank() } ?: display
        Thread {
            val file = try {
                Eleven.synth(app, text).also { lastRealError = "" }
            } catch (e: HttpError) {
                lastRealError = Eleven.explain(e); null
            } catch (e: Exception) {
                lastRealError = "ElevenLabs: ${e.message ?: "internet check karo"}"; null
            }
            main.post {
                if (sayToken != token) return@post  // something newer started talking
                if (file == null) {
                    realBusy = false
                    speak(phoneText, onDone)
                    return@post
                }
                try {
                    val mp = MediaPlayer()
                    player = mp
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    // Pass the file itself (not its path): the phone's media player runs in another
                    // process and often isn't allowed to open files inside the app's private folder.
                    java.io.FileInputStream(file).use { fis -> mp.setDataSource(fis.fd) }
                    mp.setOnCompletionListener {
                        unwatch()
                        it.release(); if (player === it) player = null
                        file.delete(); realBusy = false
                        onDone?.invoke()
                    }
                    mp.setOnErrorListener { p, what, extra ->
                        lastRealError = "Awaz aa gayi thi lekin phone pe play nahi hui (player error $what/$extra)"
                        p.release(); if (player === p) player = null
                        file.delete(); realBusy = false
                        speak(phoneText, onDone)
                        true
                    }
                    mp.prepare()
                    watch(mp.audioSessionId)
                    mp.start()
                    lastRealError = ""
                    lastRealOk = true
                } catch (e: Exception) {
                    lastRealError = "Awaz aa gayi thi lekin play nahi hui: ${e.message}"
                    realBusy = false
                    file.delete()
                    speak(phoneText, onDone)
                }
            }
        }.start()
    }

    private fun looksLike(t: String, l: String): Boolean = when (l) {
        "hi" -> t.any { it in '\u0900'..'\u097F' }
        "ur" -> t.any { it in '\u0600'..'\u06FF' }
        else -> true
    }

    fun init(c: Context) {
        if (tts != null) return
        app = c.applicationContext
        tts = TextToSpeech(c.applicationContext) { status ->
            val engine = tts
            if (status == TextToSpeech.SUCCESS && engine != null) {
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = fire(utteranceId)
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = fire(utteranceId)
                    override fun onError(utteranceId: String?, errorCode: Int) = fire(utteranceId)
                })
                ready = true
                applyVoice()
            } else {
                failed = true
            }
            val queued = synchronized(pending) { pending.toList().also { pending.clear() } }
            queued.forEach { speak(it.first, it.second) }
        }
    }

    private fun usable(v: Voice): Boolean =
        !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)

    private fun allVoices(): List<Voice> = try {
        tts?.voices?.filter { usable(it) } ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    /** Picks the voice saved in settings, or the best natural Hindi/Urdu voice. */
    fun applyVoice() {
        val engine = tts ?: return
        val c = app ?: return
        if (!ready) return
        val voices = allVoices()
        val wanted = Prefs.voice(c)
        val chosen: Voice? =
            voices.firstOrNull { it.name == wanted }
                ?: preferred.firstNotNullOfOrNull { n -> voices.firstOrNull { it.name.equals(n, true) } }
                ?: voices.filter { it.locale.language == "hi" }.maxByOrNull { score(it) }
                ?: voices.filter { it.locale.language == "ur" }.maxByOrNull { score(it) }
        try {
            if (chosen != null) {
                engine.voice = chosen
                lang = chosen.locale.language
            } else {
                val r = engine.setLanguage(Locale("en", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) engine.setLanguage(Locale.US)
                lang = "en"
            }
        } catch (_: Exception) {}
        engine.setSpeechRate(1.0f)
        engine.setPitch(1.0f)
    }

    private fun score(v: Voice): Int =
        v.quality + (if (v.isNetworkConnectionRequired) 1000 else 0) + (if (v.name.contains("network")) 500 else 0)

    /** Voices to show in settings: Hindi, Urdu and Indian English. */
    fun voiceOptions(): List<VoiceOption> {
        val langName = mapOf("hi" to "Hindi/Urdu", "ur" to "Urdu", "en" to "English (India)")
        val list = allVoices().filter {
            it.locale.language == "hi" || it.locale.language == "ur" ||
                (it.locale.language == "en" && it.locale.country == "IN")
        }.sortedWith(compareBy({ order(it.locale.language) }, { -score(it) }, { it.name }))
        val counters = HashMap<String, Int>()
        return list.map { v ->
            val l = v.locale.language
            val n = (counters[l] ?: 0) + 1
            counters[l] = n
            val kind = if (v.isNetworkConnectionRequired || v.name.contains("network")) "natural, online" else "offline"
            VoiceOption(v.name, "${langName[l] ?: l} voice $n ($kind)", l)
        }
    }

    private fun order(l: String) = when (l) { "hi" -> 0; "ur" -> 1; else -> 2 }

    private fun fire(id: String?) {
        if (id == null) return
        main.post { if (!isSpeaking()) unwatch() }
        val cb = callbacks.remove(id) ?: return
        main.post(cb)
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        val engine = tts
        if (failed || text.isBlank()) {
            onDone?.let { main.post(it) }
            return
        }
        if (engine == null || !ready) {
            synchronized(pending) { pending.add(text to onDone) }
            return
        }
        val id = UUID.randomUUID().toString()
        if (onDone != null) callbacks[id] = onDone
        val clean = text.replace(Regex("[*#_`]"), "")
        val params = Bundle()
        try {
            val am = app?.getSystemService(AudioManager::class.java)
            val sid = am?.generateAudioSessionId() ?: 0
            if (sid > 0) {
                params.putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, sid)
                watch(sid)
            }
        } catch (_: Exception) {}
        val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, id)
        if (res != TextToSpeech.SUCCESS) fire(id)
    }

    fun isSpeaking(): Boolean = realBusy || try { tts?.isSpeaking == true } catch (e: Exception) { false }

    fun stop() {
        unwatch()
        sayToken = 0L
        realBusy = false
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { tts?.stop() } catch (_: Exception) {}
        val cbs = callbacks.values.toList()
        callbacks.clear()
        cbs.forEach { main.post(it) }
    }
}
