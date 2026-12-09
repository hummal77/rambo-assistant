package com.zuii.rambo

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Rambo's voice (Android text-to-speech). */
object Speaker {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var failed = false
    private val pending = mutableListOf<Pair<String, (() -> Unit)?>>()
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun init(c: Context) {
        if (tts != null) return
        tts = TextToSpeech(c.applicationContext) { status ->
            val engine = tts
            if (status == TextToSpeech.SUCCESS && engine != null) {
                val r = engine.setLanguage(Locale("en", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.US)
                }
                engine.setSpeechRate(1.05f)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = fire(utteranceId)
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = fire(utteranceId)
                    override fun onError(utteranceId: String?, errorCode: Int) = fire(utteranceId)
                })
                ready = true
            } else {
                failed = true
            }
            val queued = synchronized(pending) { pending.toList().also { pending.clear() } }
            queued.forEach { speak(it.first, it.second) }
        }
    }

    private fun fire(id: String?) {
        if (id == null) return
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
        val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id)
        if (res != TextToSpeech.SUCCESS) fire(id)
    }

    fun isSpeaking(): Boolean = try { tts?.isSpeaking == true } catch (e: Exception) { false }

    fun stop() {
        try { tts?.stop() } catch (_: Exception) {}
        val cbs = callbacks.values.toList()
        callbacks.clear()
        cbs.forEach { main.post(it) }
    }
}
