package com.zuii.rambo

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** The little "Rambo is listening" panel that pops up from the bottom. */
class AssistActivity : Activity() {

    companion object {
        @Volatile var alive = false
        /** Text typed in the main screen's test box (only our own app can set this). */
        @Volatile var typedCommand: String? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null
    private var closing = false
    private var busy = false

    private lateinit var orb: View
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var replyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alive = true
        if (Build.VERSION.SDK_INT < 27) {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        buildUi()
        WakeWordService.instance?.pause()
        start()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        closing = false
        if (!busy) start()
    }

    private fun start() {
        val typed = typedCommand
        typedCommand = null
        if (!typed.isNullOrBlank()) handle(typed) else main.postDelayed({ listen() }, 250)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun buildUi() {
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#99000000"))
        root.setOnClickListener { close() }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(22), dp(24), dp(34))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#17171F"))
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            isClickable = true
            setOnClickListener { if (!busy) listen() }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        orb = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#00E5FF"), Color.parseColor("#8B5CF6"))
            ).apply { shape = GradientDrawable.OVAL }
        }
        header.addView(orb, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) })
        header.addView(TextView(this).apply {
            text = "Rambo"
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        })
        card.addView(header)

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 14f
            setPadding(0, dp(10), 0, 0)
        }
        heard = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 19f
            setPadding(0, dp(10), 0, 0)
        }
        replyView = TextView(this).apply {
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 17f
            setPadding(0, dp(12), 0, 0)
        }
        card.addView(status)
        card.addView(heard)
        card.addView(replyView)

        root.addView(card, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ))
        setContentView(root)
    }

    private fun listen() {
        if (closing) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "Microphone permission chahiye. Rambo app khol ke permission do."
            main.postDelayed({ close() }, 2500)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "Phone mein Google speech service nahi mili (Google app install/update karo)."
            main.postDelayed({ close() }, 3000)
            return
        }
        sr?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        sr = r
        r.setRecognitionListener(listener)
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.lang(this))
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            // Stop listening sooner after you finish speaking
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
        heard.text = ""
        replyView.text = ""
        status.text = "Haan ${Prefs.userName(this)}, bolo..."
        beep()
        try {
            r.startListening(i)
        } catch (e: Exception) {
            status.text = "Mic start nahi hua: ${e.message}"
            main.postDelayed({ close() }, 2000)
        }
    }

    private fun beep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            main.postDelayed({ tg.release() }, 300)
        } catch (_: Exception) {}
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            status.text = "Sun ${G.raha(this@AssistActivity)} hun..."
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            val s = 1f + (rmsdB.coerceIn(0f, 10f) / 10f) * 0.7f
            orb.scaleX = s
            orb.scaleY = s
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            status.text = "..."
            orb.scaleX = 1f; orb.scaleY = 1f
        }
        override fun onError(error: Int) {
            if (busy) return
            status.text = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Kuch sunai nahi diya."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Internet ka masla hai."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mic permission nahi hai."
                else -> "Sunne mein masla hua (code $error)."
            }
            main.postDelayed({ if (!busy) close() }, 1500)
        }
        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (text.isNullOrBlank()) {
                status.text = "Kuch sunai nahi diya."
                main.postDelayed({ close() }, 1200)
            } else {
                handle(text)
            }
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!p.isNullOrBlank()) heard.text = p
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handle(text: String) {
        busy = true
        heard.text = "“$text”"
        status.text = "Soch ${G.raha(this)} hun..."
        val app = applicationContext
        val t0 = System.currentTimeMillis()
        Thread {
            // Short, simple commands (torch, timer, "YouTube kholo") run instantly without the internet.
            val words = text.trim().split(Regex("\\s+")).size
            val quick = if (words <= 5) LocalParser.parse(text) else null
            val cmd = quick ?: try {
                Brain.think(app, text)
            } catch (e: Exception) {
                Command.say("Masla aa gaya: ${e.message}")
            }
            try { Actions.prepare(app, cmd) } catch (_: Exception) {}
            val ms = System.currentTimeMillis() - t0
            main.post { finishCommand(cmd, ms) }
        }.start()
    }

    private fun finishCommand(cmd: Command, ms: Long) {
        if (isFinishing || isDestroyed) return
        val res = Actions.execute(this, cmd)
        status.text = "\u26A1 %.1fs".format(ms / 1000.0)
        replyView.text = res.reply
        busy = false
        Speaker.speak(res.speak ?: res.reply) {
            if (res.listenAgain && !res.launched && !closing) listen()
            else if (!res.launched) close()
        }
        if (res.launched) main.postDelayed({ close() }, 500)
    }

    private fun close() {
        if (closing) return
        closing = true
        try { sr?.destroy() } catch (_: Exception) {}
        sr = null
        finish()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !busy) close()
    }

    override fun onDestroy() {
        closing = true
        try { sr?.destroy() } catch (_: Exception) {}
        sr = null
        alive = false
        main.removeCallbacksAndMessages(null)
        WakeWordService.instance?.resume()
        super.onDestroy()
    }
}
