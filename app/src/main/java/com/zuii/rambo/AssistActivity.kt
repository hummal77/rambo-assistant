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
import android.view.ViewGroup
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
        /** Name of the person calling right now (call announcer), or null. */
        @Volatile var callFrom: String? = null
        @Volatile var current: AssistActivity? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null
    private var closing = false
    private var busy = false

    private lateinit var orb: RamboFace
    private lateinit var timing: TextView
    private lateinit var callRow: LinearLayout
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var replyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        alive = true
        current = this
        if (Build.VERSION.SDK_INT < 27) {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        buildUi()
        WakeWordService.instance?.pause()
        // Found the phone? Stop the "find my phone" ringing.
        if (PhoneCtl.isRinging()) PhoneCtl.stopRinging(this)
        Feeds.refreshAsync(this)
        start()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        closing = false
        if (!busy) start()
    }

    /** Called when the phone stops ringing. */
    fun callOver() {
        if (callMode) main.post { close() }
    }

    private var callMode = false

    private fun showCall(name: String) {
        callMode = true
        callRow.visibility = View.VISIBLE
        status.text = "INCOMING CALL"
        heard.text = name
        replyView.text = "\u201CUtha lo\u201D ya \u201CKaat do\u201D bolo"
        main.postDelayed({ if (!closing) listen() }, 1800)
    }

    private fun callDecision(answer: Boolean) {
        val r = PhoneCtl.answerCall(this, answer)
        callFrom = null
        callMode = false
        if (!r.quiet) replyView.text = r.reply
        main.postDelayed({ close() }, if (r.quiet) 200 else 1500)
    }

    private fun start() {
        val caller = callFrom
        if (caller != null) {
            showCall(caller)
            return
        }
        val typed = typedCommand
        typedCommand = null
        if (!typed.isNullOrBlank()) handle(typed) else main.postDelayed({ listen() }, 250)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun buildUi() {
        window.navigationBarColor = Color.parseColor("#0E0E11")
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#B3000000"))
        root.setOnClickListener { close() }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(12), dp(24), dp(30))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Ui.HERO_MID, Color.parseColor("#0E0E11"), Color.parseColor("#0E0E11"))
            ).apply {
                val r = dp(32).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(1, Ui.EDGE)
            }
            isClickable = true
            setOnClickListener {
                if (Speaker.isSpeaking()) interrupt()      // tap while Rambo talks = stop and listen
                else if (!busy) listen()
            }
        }

        // grab handle
        card.addView(View(this).apply {
            background = Ui.rounded(this@AssistActivity, Color.parseColor("#3A3A42"), 100)
        }, LinearLayout.LayoutParams(dp(42), dp(5)).apply { bottomMargin = dp(10) })

        // header: RAMBO + close
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(Ui.text(this, "RAMBO", 13f, Ui.TEXT, Ui.BLACK, 0.3f),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        timing = Ui.text(this, "", 11f, Ui.RED, Ui.BOLD, 0.08f).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = Ui.rounded(this@AssistActivity, Ui.RED_SOFT, 100)
            visibility = View.GONE
        }
        header.addView(timing)
        header.addView(Ui.icon(this, R.drawable.ic_close, Ui.MUTED, 22).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(8) }
            setOnClickListener { Speaker.stop(); close() }
        })
        card.addView(header, Ui.lp())

        val face = Avatars.create(this)
        orb = face as RamboFace
        card.addView(face, LinearLayout.LayoutParams(dp(200), dp(200)).apply { topMargin = dp(4) })

        status = Ui.text(this, "", 12f, Ui.RED, Ui.BOLD, 0.22f).apply { gravity = Gravity.CENTER }
        heard = Ui.text(this, "", 21f, Ui.TEXT, Ui.BOLD).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        replyView = Ui.text(this, "", 16.5f, Color.parseColor("#D4D4D8")).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), 0)
            setLineSpacing(0f, 1.15f)
        }
        card.addView(status, Ui.lp())
        card.addView(heard, Ui.lp())
        card.addView(replyView, Ui.lp())
        callRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(18), 0, 0)
        }
        callRow.addView(Ui.ghostButton(this, "Kaat do") { callDecision(false) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        callRow.addView(Ui.primaryButton(this, "Utha lo") { callDecision(true) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        card.addView(callRow, Ui.lp())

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
        WakeWordService.instance?.stopBargeIn()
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
        timing.visibility = View.GONE
        orb.mode = OrbView.Mode.LISTENING
        status.text = "HAAN ${Prefs.userName(this).uppercase()}, BOLO"
        beep()
        try {
            r.startListening(i)
        } catch (e: Exception) {
            status.text = "Mic start nahi hua: ${e.message}"
            main.postDelayed({ close() }, 2000)
        }
    }

    private fun beep() {
        if (Prefs.getBool(this, "f_fx", true)) {
            SoundFx.listen(this)
            return
        }
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            main.postDelayed({ tg.release() }, 300)
        } catch (_: Exception) {}
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            status.text = "SUN ${G.raha(this@AssistActivity).uppercase()} HUN\u2026"
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            orb.setLevel(rmsdB.coerceIn(0f, 10f) / 10f)
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            orb.setLevel(0f)
            orb.mode = OrbView.Mode.THINKING
        }
        override fun onError(error: Int) {
            if (busy) return
            orb.react(false)
            if (callMode) {
                main.postDelayed({ if (!closing && callMode) listen() }, 500)
                return
            }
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

    private var lastHeard = ""
    private var interrupted = false

    /** Stop talking right now and listen to the user instead. */
    private fun interrupt() {
        interrupted = true
        WakeWordService.instance?.stopBargeIn()
        Speaker.stop()
        SoundFx.interrupt(this)
        main.postDelayed({ if (!closing) listen() }, 250)
    }

    private val failWords = Regex("nahi mil|nahi hai|nahi hui|nahi ho|masla|permission|galat|ghalat|nahi chal|fail|error", RegexOption.IGNORE_CASE)
    private fun looksFailed(reply: String) = failWords.containsMatchIn(reply) && reply.length < 160

    private fun handle(text: String) {
        if (callMode) {
            val t = text.lowercase()
            when {
                Regex("\\b(utha|uthao|answer|haan|han|yes|receive|pick|accept|sun)").containsMatchIn(t) -> callDecision(true)
                Regex("\\b(kaat|kat|reject|nahi|nhi|no|cut|band|busy|decline)").containsMatchIn(t) -> callDecision(false)
                else -> main.postDelayed({ if (!closing) listen() }, 300)
            }
            return
        }
        lastHeard = text
        busy = true
        heard.text = "“$text”"
        status.text = "SOCH ${G.raha(this).uppercase()} HUN\u2026"
        orb.mode = OrbView.Mode.THINKING
        SoundFx.think(this)
        val app = applicationContext
        val t0 = System.currentTimeMillis()
        Thread {
            // Short, simple commands (torch, timer, "YouTube kholo") run instantly without the internet.
            val words = text.trim().split(Regex("\\s+")).size
            val quick = LocalParser.quick(text) ?: if (words <= 5) LocalParser.parse(text) else null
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
        Memory.logChat(this, lastHeard, res.reply)
        val steps = res.steps
        if (!steps.isNullOrEmpty()) {
            runRoutine(res.reply, steps)
            return
        }
        status.text = ""
        timing.text = "\u26A1 %.1fs".format(ms / 1000.0)
        timing.visibility = View.VISIBLE
        replyView.text = res.reply
        busy = false
        if (res.quiet) {
            // Music is starting: no talking over it, close right away.
            main.postDelayed({ close() }, 300)
            return
        }
        // little reaction: smile + "ding" when a task worked, sad face when it didn't
        val failed = looksFailed(res.reply)
        if (failed) {
            SoundFx.error(this); orb.react(false)
        } else if (cmd.action != "answer") {
            SoundFx.done(this); orb.react(true)
        }
        if (!failed) main.postDelayed({ if (!closing && Speaker.isSpeaking()) orb.mode = OrbView.Mode.SPEAKING }, 650)
        else orb.mode = OrbView.Mode.SAD
        if (cmd.action == "answer") orb.mode = OrbView.Mode.SPEAKING
        interrupted = false
        if (Prefs.getBool(this, "f_interrupt", true)) {
            WakeWordService.instance?.startBargeIn { if (!closing && Speaker.isSpeaking()) interrupt() }
        }
        Speaker.say(this, res.reply, res.speak) {
            WakeWordService.instance?.stopBargeIn()
            if (interrupted) return@say
            if (!closing) orb.mode = OrbView.Mode.IDLE
            // Conversation mode: keep listening for a follow-up without "Oye Rambo" again.
            val followUp = res.listenAgain || Prefs.conversation(this)
            if (followUp && !res.launched && !closing) listen()
            else if (!res.launched) close()
        }
        if (res.launched) main.postDelayed({ close() }, 500)
    }

    /** Runs a custom routine: each line is a normal command, done one after another. */
    private fun runRoutine(title: String, steps: List<String>) {
        busy = true
        orb.mode = OrbView.Mode.THINKING
        status.text = "ROUTINE CHAL RAHI HAI\u2026"
        replyView.text = title
        val app = applicationContext
        Thread {
            val done = mutableListOf<String>()
            for ((n, step) in steps.withIndex()) {
                main.post { if (!isFinishing) heard.text = "${n + 1}/${steps.size}: $step" }
                val cmd = LocalParser.quick(step) ?: LocalParser.parse(step) ?: try {
                    Brain.think(app, step)
                } catch (e: Exception) {
                    Command.say("")
                }
                try { Actions.prepare(app, cmd) } catch (_: Exception) {}
                val latch = java.util.concurrent.CountDownLatch(1)
                main.post {
                    try {
                        if (!isFinishing) {
                            val r = Actions.execute(this, cmd)
                            if (r.reply.isNotBlank()) done.add(r.reply)
                        }
                    } catch (_: Exception) {
                    } finally {
                        latch.countDown()
                    }
                }
                latch.await(10, java.util.concurrent.TimeUnit.SECONDS)
                Thread.sleep(500)
            }
            main.post {
                busy = false
                val summary = "$title ${steps.size} kaam ho gaye."
                Memory.logChat(app, lastHeard, summary)
                if (isFinishing || isDestroyed) {
                    Speaker.say(app, summary, null)
                    return@post
                }
                status.text = ""
                replyView.text = summary
                orb.mode = OrbView.Mode.SPEAKING
                Speaker.say(this, summary, null) { close() }
            }
        }.start()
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
        if (current === this) current = null
        main.removeCallbacksAndMessages(null)
        WakeWordService.instance?.resume()
        super.onDestroy()
    }
}
