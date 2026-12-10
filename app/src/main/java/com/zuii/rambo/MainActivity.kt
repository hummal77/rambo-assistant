package com.zuii.rambo

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Rambo v2: Home / Brain / Settings tabs, black & red design. */
class MainActivity : Activity() {

    companion object {
        const val ACTION_BRIEFING = "com.zuii.rambo.BRIEFING"
    }

    private val main = Handler(Looper.getMainLooper())
    private fun dp(v: Int) = Ui.dp(this, v)
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    // tabs
    private lateinit var pages: List<View>
    private lateinit var cols: List<LinearLayout>
    private lateinit var navItems: List<LinearLayout>
    private var tab = 0

    // chat
    private lateinit var chatList: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var chatEt: EditText
    private lateinit var chatVoiceBtn: FrameLayout
    private var chatBusy = false

    // lock
    private var lockView: View? = null
    private var authing = false

    // home
    private lateinit var pill: TextView
    private lateinit var greeting: TextView
    private lateinit var dateLine: TextView
    private lateinit var wakeSwitch: Switch
    private lateinit var wakeSub: TextView
    private lateinit var infoRow: LinearLayout
    private lateinit var dashBox: LinearLayout
    private lateinit var recentBox: LinearLayout
    private lateinit var cmdEt: EditText
    private var ignoreSwitch = false

    // brain
    private lateinit var todoBox: LinearLayout
    private lateinit var factBox: LinearLayout
    private lateinit var reminderBox: LinearLayout
    private lateinit var msgBox: LinearLayout
    private lateinit var expenseBox: LinearLayout
    private lateinit var routineBox: LinearLayout

    // settings
    private lateinit var setupCount: TextView
    private lateinit var setup: List<SetupItem>
    private lateinit var nameEt: EditText
    private lateinit var cityEt: EditText
    private lateinit var keyEt: EditText
    private lateinit var groqEt: EditText
    private lateinit var elevenEt: EditText
    private lateinit var voiceIdEt: EditText
    private lateinit var modelEt: EditText
    private lateinit var langSp: Spinner
    private lateinit var musicSp: Spinner
    private lateinit var phoneVoiceSp: Spinner
    private lateinit var elevenVoiceSp: Spinner
    private lateinit var elevenBlock: LinearLayout
    private lateinit var voiceStatus: TextView
    private lateinit var sosEt: EditText
    private lateinit var busyEt: EditText
    private var phoneVoices: List<VoiceOption> = emptyList()
    private var elevenVoices: List<ElevenVoice> = emptyList()
    private var engine = "eleven"
    private var gender = "girl"

    private val langs = listOf(
        "en-IN" to "Urdu + English mix (recommended)",
        "ur-PK" to "Urdu (Pakistan)",
        "hi-IN" to "Hindi",
        "en-US" to "English only"
    )
    private val musics = listOf("youtube" to "YouTube", "ytmusic" to "YouTube Music", "spotify" to "Spotify")

    private class SetupItem(val icon: Int, val title: String, val sub: String, val done: () -> Boolean, val fix: () -> Unit) {
        var status: FrameLayout? = null
    }

    private fun runtimePerms(): Array<String> {
        val p = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
        return p.toTypedArray()
    }

    // =================================================================== lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Color.parseColor("#0E0E11")
        engine = Prefs.voiceEngine(this)
        gender = Prefs.get(this, "gender", "girl")
        buildUi()
        if (Prefs.wakeEnabled(this) && granted(Manifest.permission.RECORD_AUDIO) && WakeWordService.instance == null) {
            try { WakeWordService.start(this) } catch (_: Exception) {}
        }
        DailyReceiver.scheduleNext(this)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == ACTION_BRIEFING) {
            i.action = null
            main.postDelayed({ runTyped("Meri aaj ki morning briefing do: mausam, namaz, mere kaam aur reminders") }, 400)
        }
    }

    override fun onResume() {
        super.onResume()
        checkLock()
        refreshAll()
        if (phoneVoices.isEmpty()) loadPhoneVoices()
        if (elevenVoices.isEmpty() && Prefs.elevenKey(this).isNotBlank()) loadElevenVoices(silent = true)
        Feeds.refreshAsync(this) {
            Namaz.schedule(applicationContext)
            RamboWidget.refresh(applicationContext)
            main.post { if (!isFinishing) refreshInfo() }
        }
    }

    override fun onPause() {
        super.onPause()
        save()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !authing) unlocked = false
    }

    // ---------------------------------------------------------------- app lock (fingerprint / screen lock)
    private var unlocked = false

    @Suppress("DEPRECATION")
    private fun allowDeviceCredential(b: android.hardware.biometrics.BiometricPrompt.Builder) {
        b.setDeviceCredentialAllowed(true)
    }

    private fun checkLock() {
        if (!Prefs.appLock(this) || unlocked || Build.VERSION.SDK_INT < 28) {
            lockView?.visibility = View.GONE
            return
        }
        lockView?.visibility = View.VISIBLE
        if (authing) return
        authing = true
        val b = android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle("Unlock Rambo")
            .setSubtitle("Fingerprint ya phone ka screen lock")
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(
                android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else if (Build.VERSION.SDK_INT == 29) {
            allowDeviceCredential(b)
        } else {
            b.setNegativeButton("Cancel", mainExecutor) { _, _ -> authing = false; finish() }
        }
        try {
            b.build().authenticate(android.os.CancellationSignal(), mainExecutor,
                object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) {
                        authing = false
                        unlocked = true
                        lockView?.animate()?.alpha(0f)?.setDuration(250)?.withEndAction { lockView?.visibility = View.GONE; lockView?.alpha = 1f }?.start()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        authing = false
                        // no fingerprint / lock set up on this phone -> don't lock the user out
                        if (errorCode == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT ||
                            errorCode == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS ||
                            errorCode == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE
                        ) {
                            unlocked = true
                            lockView?.visibility = View.GONE
                        }
                    }
                })
        } catch (e: Exception) {
            authing = false
            unlocked = true
            lockView?.visibility = View.GONE
        }
    }

    private fun refreshAll() {
        refreshHome()
        refreshBrain()
        refreshSetup()
    }

    // =================================================================== skeleton

    private fun page(): Pair<ScrollView, LinearLayout> {
        val sv = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            isVerticalScrollBarEnabled = false
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(110))
        }
        sv.addView(col)
        return sv to col
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        // soft glow of the theme colour at the top of every screen
        root.addView(View(this).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = Ui.dpf(this@MainActivity, 340f)
                setGradientCenter(0.5f, 0f)
                colors = intArrayOf(Ui.alpha(Ui.RED, 46), Color.TRANSPARENT)
            }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(420)))

        val (homeSv, home) = page()
        val chat = buildChatPage()
        val (brainSv, brain) = page()
        val (setSv, settings) = page()
        pages = listOf(homeSv, chat, brainSv, setSv)
        cols = listOf(home, chatList, brain, settings)
        pages.forEach { root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }

        buildHome(home)
        buildBrain(brain)
        buildSettings(settings)

        // ---- bottom navigation (floating glass bar, 4 equal slots)
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2101014"))
                cornerRadius = Ui.dpf(this@MainActivity, 28f)
                setStroke(1, Ui.STROKE)
            }
            elevation = Ui.dpf(this@MainActivity, 16f)
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        val items = listOf(
            Triple(R.drawable.ic_home, "Home", 0),
            Triple(R.drawable.ic_chat_bubble, "Chat", 1),
            Triple(R.drawable.ic_bolt, "Brain", 2),
            Triple(R.drawable.ic_settings, "Settings", 3)
        )
        navItems = items.map { (ic, label, idx) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener { showTab(idx) }
            }
            // pill behind the icon (Material 3 style) - fixed size so every slot lines up
            val pillBox = FrameLayout(this).apply { tag = "pill" }
            pillBox.addView(Ui.icon(this, ic, Ui.MUTED, 22).apply { tag = "icon" },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            item.addView(pillBox, LinearLayout.LayoutParams(dp(58), dp(32)))
            item.addView(Ui.text(this, label, 11.5f, Ui.MUTED, Ui.BOLD).apply {
                tag = "label"
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            nav.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            item
        }
        root.addView(nav, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(14), 0, dp(14), dp(14))
        })

        // ---- lock screen (shown only if App lock is on)
        val lock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Ui.BG)
            isClickable = true
            visibility = View.GONE
            addView(OrbView(this@MainActivity, R.drawable.ic_lock), LinearLayout.LayoutParams(dp(170), dp(170)))
            addView(Ui.text(this@MainActivity, "Rambo is locked", 22f, Ui.TEXT, Ui.BOLD).apply { setPadding(0, dp(18), 0, dp(8)) })
            addView(Ui.primaryButton(this@MainActivity, "Unlock") { authing = false; checkLock() },
                LinearLayout.LayoutParams(dp(200), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        }
        lockView = lock
        root.addView(lock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        showTab(0)
    }

    private fun showTab(i: Int) {
        if (::pages.isInitialized && tab != i) save()
        tab = i
        pages.forEachIndexed { k, p -> p.visibility = if (k == i) View.VISIBLE else View.GONE }
        navItems.forEachIndexed { k, v ->
            val on = k == i
            v.findViewWithTag<android.widget.ImageView>("icon").imageTintList =
                android.content.res.ColorStateList.valueOf(if (on) Ui.RED else Ui.MUTED)
            v.findViewWithTag<TextView>("label").setTextColor(if (on) Ui.TEXT else Ui.MUTED)
            v.findViewWithTag<FrameLayout>("pill").background = if (on) Ui.rounded(this, Ui.RED_SOFT, 16) else null
        }
        when (i) {
            0 -> refreshHome()
            1 -> refreshChat()
            2 -> refreshBrain()
            3 -> refreshSetup()
        }
        // cards slide in, one after another
        if (i != 1) {
            val col = cols[i]
            for (k in 0 until col.childCount) {
                val v = col.getChildAt(k)
                v.alpha = 0f
                v.translationY = Ui.dpf(this, 18f)
                v.animate().alpha(1f).translationY(0f).setStartDelay(minOf(k, 12) * 28L).setDuration(260).start()
            }
        }
    }

    private fun header(col: LinearLayout, title: String, sub: String) {
        col.addView(Ui.text(this, title, 30f, Ui.TEXT, Ui.BOLD).apply { setPadding(dp(2), dp(10), 0, 0) })
        col.addView(Ui.text(this, sub, 14.5f, Ui.MUTED).apply { setPadding(dp(2), dp(6), 0, dp(4)) })
    }

    // =================================================================== CHAT

    private fun buildChatPage(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(96))
        }
        // header
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(14), dp(10))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.text(this, "Chat", 30f, Ui.TEXT, Ui.BOLD))
        titles.addView(Ui.text(this, "Type to Rambo. Commands work here too.", 13.5f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
        head.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        chatVoiceBtn = Ui.iconButton(this, R.drawable.ic_speaker, Ui.RED, Ui.RED_SOFT) {
            Prefs.putBool(this, "chat_voice", !Prefs.getBool(this, "chat_voice", false))
            updateChatVoiceBtn()
            Toast.makeText(this, if (Prefs.getBool(this, "chat_voice", false)) "Rambo will speak replies" else "Silent replies", Toast.LENGTH_SHORT).show()
        }
        head.addView(chatVoiceBtn)
        head.addView(Ui.iconButton(this, R.drawable.ic_trash, Ui.MUTED, Ui.SURFACE2) {
            Memory.clearChats(this); refreshChat()
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(8) })
        page.addView(head)

        chatScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true }
        chatList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(12))
        }
        chatScroll.addView(chatList)
        page.addView(chatScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // input bar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.SURFACE, 24, Ui.STROKE)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        bar.addView(Ui.iconButton(this, R.drawable.ic_eye, Ui.RED, Ui.RED_SOFT) {
            startActivity(Intent(this, VisionActivity::class.java).putExtra(VisionActivity.EXTRA_MODE, "camera"))
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        chatEt = EditText(this).apply {
            hint = "Message Rambo\u2026"
            setHintTextColor(Ui.DIM); setTextColor(Ui.TEXT); textSize = 15f; background = null
            maxLines = 4
            setPadding(dp(12), dp(8), dp(8), dp(8))
            imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setOnEditorActionListener { _, _, _ -> sendChat(); true }
        }
        bar.addView(chatEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(Ui.iconButton(this, R.drawable.ic_mic, Ui.RED, Ui.RED_SOFT) {
            save(); startActivity(Intent(this, AssistActivity::class.java))
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(6) })
        bar.addView(Ui.iconButton(this, R.drawable.ic_send, Color.WHITE, Ui.RED) { sendChat() },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        page.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(14), dp(4), dp(14), dp(8))
        })
        updateChatVoiceBtn()
        return page
    }

    private fun updateChatVoiceBtn() {
        if (!::chatVoiceBtn.isInitialized) return
        val on = Prefs.getBool(this, "chat_voice", false)
        (chatVoiceBtn.getChildAt(0) as? android.widget.ImageView)?.setImageResource(if (on) R.drawable.ic_speaker else R.drawable.ic_mute)
    }

    private fun bubble(text: String, mine: Boolean, time: Long?): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (mine) Gravity.END else Gravity.START
            setPadding(0, dp(5), 0, dp(5))
        }
        val tv = Ui.text(this, text, 15f, if (mine) Color.WHITE else Ui.TEXT).apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setLineSpacing(0f, 1.12f)
            setTextIsSelectable(true)
            background = if (mine) {
                GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.RED, Ui.RED_DARK)).apply {
                    val r = Ui.dpf(this@MainActivity, 20f); val s2 = Ui.dpf(this@MainActivity, 6f)
                    cornerRadii = floatArrayOf(r, r, r, r, s2, s2, r, r)
                }
            } else {
                GradientDrawable().apply {
                    setColor(Ui.SURFACE2)
                    val r = Ui.dpf(this@MainActivity, 20f); val s2 = Ui.dpf(this@MainActivity, 6f)
                    cornerRadii = floatArrayOf(r, r, r, r, r, r, s2, s2)
                    setStroke(1, Ui.STROKE)
                }
            }
        }
        wrap.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (mine) marginStart = dp(48) else marginEnd = dp(48)
        })
        if (time != null) {
            wrap.addView(Ui.text(this, SimpleDateFormat("h:mm a", Locale.US).format(Date(time)), 10.5f, Ui.DIM).apply {
                setPadding(dp(6), dp(3), dp(6), 0)
            })
        }
        return wrap
    }

    private fun refreshChat() {
        if (!::chatList.isInitialized) return
        chatList.removeAllViews()
        val chats = Memory.chats(this)
        if (chats.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(40), 0, 0)
            }
            empty.addView(OrbView(this, R.drawable.ic_chat_bubble), LinearLayout.LayoutParams(dp(140), dp(140)))
            empty.addView(Ui.text(this, "Kuch bhi poocho\u2026", 18f, Ui.TEXT, Ui.BOLD).apply { setPadding(0, dp(12), 0, dp(4)) })
            empty.addView(Ui.text(this, "\u201CGermany kitni door hai?\u201D  \u00B7  \u201CTo-do mein likho\u2026\u201D  \u00B7  \u201CEk joke sunao\u201D", 13f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
            })
            chatList.addView(empty)
        }
        chats.forEach { ch ->
            if (ch.heard.isNotBlank()) chatList.addView(bubble(ch.heard, true, null))
            if (ch.reply.isNotBlank()) chatList.addView(bubble(ch.reply, false, ch.at))
        }
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun sendChat() {
        val t = chatEt.text.toString().trim()
        if (t.isEmpty() || chatBusy) return
        chatEt.setText("")
        chatBusy = true
        save()
        chatList.addView(bubble(t, true, null))
        val typing = bubble("\u2022 \u2022 \u2022", false, null)
        chatList.addView(typing)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        val app = applicationContext
        Thread {
            val cmd = LocalParser.quick(t) ?: (if (t.split(" ").size <= 5) LocalParser.parse(t) else null) ?: try {
                Brain.think(app, t)
            } catch (e: Exception) {
                Command.say("Masla aa gaya: ${e.message}")
            }
            try { Actions.prepare(app, cmd) } catch (_: Exception) {}
            main.post {
                chatBusy = false
                if (isFinishing) return@post
                val res = try { Actions.execute(this, cmd) } catch (e: Exception) { Result("Masla: ${e.message}") }
                Memory.logChat(this, t, res.reply)
                refreshChat()
                if (Prefs.getBool(this, "chat_voice", false) && !res.quiet) Speaker.say(this, res.reply, res.speak)
            }
        }.start()
    }

    // =================================================================== HOME

    private fun buildHome(col: LinearLayout) {
        // top bar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.RED, Ui.RED_DARK))
                .apply { shape = GradientDrawable.OVAL }
            addView(Ui.icon(this@MainActivity, R.drawable.ic_bolt, Color.WHITE, 16),
                FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        }
        bar.addView(logo, LinearLayout.LayoutParams(dp(30), dp(30)))
        bar.addView(Ui.text(this, "RAMBO", 18f, Ui.TEXT, Ui.BLACK, 0.22f).apply { setPadding(dp(12), 0, 0, 0) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pill = Ui.pill(this)
        bar.addView(pill)
        col.addView(bar)

        greeting = Ui.text(this, "", 28f, Ui.TEXT, Ui.BOLD).apply { setPadding(dp(2), dp(24), 0, 0) }
        col.addView(greeting)
        dateLine = Ui.text(this, "", 14.5f, Ui.MUTED).apply { setPadding(dp(2), dp(6), 0, 0) }
        col.addView(dateLine)

        // hero
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = Ui.dpf(this@MainActivity, 260f)
                setGradientCenter(0.5f, 0.3f)
                colors = intArrayOf(Ui.HERO_TOP, Ui.HERO_MID, Ui.SURFACE)
                cornerRadius = Ui.dpf(this@MainActivity, 28f)
                setStroke(1, Ui.EDGE)
            }
            setPadding(dp(16), dp(18), dp(16), dp(16))
        }
        val orb = Avatars.create(this).apply {
            setOnClickListener { save(); startActivity(Intent(this@MainActivity, AssistActivity::class.java)) }
        }
        hero.addView(orb, LinearLayout.LayoutParams(dp(200), dp(200)))
        hero.addView(Ui.text(this, "TAP TO TALK", 12f, Ui.RED, Ui.BOLD, 0.25f).apply { setPadding(0, 0, 0, dp(16)) })
        wakeSub = Ui.text(this, "", 13f, Ui.MUTED)
        wakeSwitch = Ui.switch(this, false) { if (!ignoreSwitch) toggleWake() }
        val wakeRow = Ui.row(this, R.drawable.ic_wave, "Wake word", null, wakeSwitch).apply {
            background = Ui.rounded(this@MainActivity, Color.parseColor("#CC0E0E11"), 18, Ui.STROKE)
        }
        // put the subtitle under "Wake word"
        ((wakeRow.getChildAt(1) as LinearLayout)).addView(wakeSub)
        hero.addView(wakeRow, Ui.lp())
        col.addView(hero, Ui.lp().apply { topMargin = dp(20) })

        // live info cards
        col.addView(Ui.sectionLabel(this, "Today"))
        infoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(infoRow)

        // weekly dashboard
        col.addView(Ui.sectionLabel(this, "This week"))
        dashBox = Ui.card(this).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        col.addView(dashBox)

        // quick commands
        col.addView(Ui.sectionLabel(this, "Quick commands"))
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            Triple(R.drawable.ic_eye, "What's this?", "__vision__"),
            Triple(R.drawable.ic_image, "Explain my screen", "__screen__"),
            Triple(R.drawable.ic_sun, "Morning briefing", "Meri aaj ki morning briefing do"),
            Triple(R.drawable.ic_night, "Good night", "good night Rambo"),
            Triple(R.drawable.ic_chat, "Read messages", "Mere naye messages sunao"),
            Triple(R.drawable.ic_skip, "Next song", "agla gaana"),
            Triple(R.drawable.ic_alarm, "Alarm 7 AM", "kal subah 7 baje ka alarm laga do"),
            Triple(R.drawable.ic_call, "Missed calls", "kis ki missed call aayi thi?"),
            Triple(R.drawable.ic_news, "News", "Aaj ki taaza khabrein sunao"),
            Triple(R.drawable.ic_flash, "Torch", "torch on karo"),
            Triple(R.drawable.ic_bell, "Remind me", "10 minute baad yaad dilana k paani peena hai")
        ).forEach { (ic, label, cmd) ->
            chips.addView(Ui.chip(this, ic, label) {
                when (cmd) {
                    "__vision__" -> startActivity(Intent(this, VisionActivity::class.java).putExtra(VisionActivity.EXTRA_MODE, "camera"))
                    "__screen__" -> Toast.makeText(this, "Kisi bhi app mein \u201COye Rambo, meri screen samjhao\u201D bolo", Toast.LENGTH_LONG).show()
                    else -> runTyped(cmd)
                }
            },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        scroll.addView(chips)
        col.addView(scroll)

        // type box
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.SURFACE, 20, Ui.STROKE)
            setPadding(dp(16), dp(6), dp(6), dp(6))
        }
        cmdEt = EditText(this).apply {
            hint = "Type a command…"
            setHintTextColor(Ui.DIM)
            setTextColor(Ui.TEXT)
            textSize = 15f
            background = null
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> sendTyped(); true }
        }
        box.addView(cmdEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(Ui.iconButton(this, R.drawable.ic_send, Color.WHITE, Ui.RED) { sendTyped() },
            LinearLayout.LayoutParams(dp(46), dp(46)))
        col.addView(box, Ui.lp().apply { topMargin = dp(12) })

        // recent
        col.addView(Ui.sectionLabel(this, "Recent"))
        recentBox = Ui.card(this)
        col.addView(recentBox)
    }

    private fun infoCard(icon: Int, value: String, label: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.pressable(this@MainActivity, Ui.rounded(this@MainActivity, Ui.SURFACE, 20, Ui.STROKE), 20)
            setPadding(dp(14), dp(14), dp(12), dp(14))
            addView(Ui.icon(this@MainActivity, icon, Ui.RED, 20))
            addView(Ui.text(this@MainActivity, value, 19f, Ui.TEXT, Ui.BOLD).apply {
                setPadding(0, dp(10), 0, 0); maxLines = 1
            })
            addView(Ui.text(this@MainActivity, label, 12f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0); maxLines = 2 })
            setOnClickListener { onClick() }
        }

    private fun refreshInfo() {
        if (!::infoRow.isInitialized) return
        infoRow.removeAllViews()
        val w = Feeds.weather(this)
        val next = Feeds.nextPrayer(this)
        val usd = Feeds.usd(this)
        val cards = listOf(
            infoCard(if (w != null && w.desc.contains("Clear")) R.drawable.ic_sun else R.drawable.ic_cloud,
                if (w != null) "${w.temp}°" else "--", w?.let { "${it.desc} · ${it.max}°/${it.min}°" } ?: "Weather") {
                runTyped("Aaj aur kal ka mausam kaisa hai?")
            },
            infoCard(R.drawable.ic_moon, next?.name ?: "Namaz",
                next?.let { "${Feeds.fmt12(it.hhmm)} · ${until(it.atMillis)}" } ?: "Set city / location") {
                runTyped("Aaj ki namaz ki timings batao")
            },
            infoCard(R.drawable.ic_money, if (usd.isNotBlank()) "Rs ${usd.substringBefore(".")}" else "--", "1 US Dollar") {
                runTyped("Aaj dollar ka rate kya hai?")
            }
        )
        cards.forEachIndexed { i, v ->
            infoRow.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(10)
            })
        }
    }

    private fun refreshDash() {
        if (!::dashBox.isInitialized) return
        dashBox.removeAllViews()
        val week = Stats.week(this)
        val total = week.sumOf { it.count }
        val streak = Stats.streak(this)

        // headline: total + streak
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(Ui.text(this, total.toString(), 34f, Ui.TEXT, Ui.BOLD))
        t.addView(Ui.text(this, "commands in 7 days", 12.5f, Ui.MUTED))
        top.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(Ui.text(this, "\uD83D\uDD25 $streak day streak", 12.5f, Ui.RED, Ui.BOLD).apply {
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = Ui.rounded(this@MainActivity, Ui.RED_SOFT, 100)
        })
        dashBox.addView(top)

        // bar chart (one bar per day, today on the right)
        val maxV = maxOf(1, week.maxOf { it.count })
        val chart = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, dp(18), 0, 0)
        }
        week.forEachIndexed { i, d ->
            val colm = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            }
            val isToday = i == week.size - 1
            colm.addView(Ui.text(this, if (d.count > 0) d.count.toString() else "", 10.5f, if (isToday) Ui.TEXT else Ui.DIM, Ui.BOLD).apply {
                gravity = Gravity.CENTER
            })
            val h = dp(6) + (dp(84) * d.count / maxV)
            val bar = View(this).apply {
                background = if (d.count == 0) Ui.rounded(this@MainActivity, Ui.SURFACE2, 8)
                else GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(if (isToday) Ui.RED_DARK else Ui.mix(Ui.RED_DARK, Ui.SURFACE2, 0.45f), if (isToday) Ui.RED else Ui.mix(Ui.RED, Ui.SURFACE2, 0.4f))
                ).apply { cornerRadius = Ui.dpf(this@MainActivity, 8f) }
            }
            colm.addView(bar, LinearLayout.LayoutParams(dp(22), h).apply { topMargin = dp(4) })
            colm.addView(Ui.text(this, d.label, 11f, if (isToday) Ui.TEXT else Ui.MUTED, Ui.MEDIUM).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
            })
            chart.addView(colm, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // grow-in animation
            bar.scaleY = 0f
            bar.pivotY = h.toFloat()
            bar.animate().scaleY(1f).setStartDelay(i * 45L).setDuration(380).start()
        }
        dashBox.addView(chart, Ui.lp())

        // three small tiles
        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(16), 0, 0) }
        val topAct = Stats.topActions(this, 1).firstOrNull()
        val weekAgo = System.currentTimeMillis() - 7 * 24 * 60 * 60 * 1000L
        val spent = Expenses.all(this).filter { it.at > weekAgo }.sumOf { it.amount }
        val openTasks = Memory.todos(this).count { !it.done }
        fun tile(icon: Int, value: String, label: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.SURFACE2, 16)
            setPadding(dp(12), dp(12), dp(10), dp(12))
            addView(Ui.icon(this@MainActivity, icon, Ui.RED, 18))
            addView(Ui.text(this@MainActivity, value, 15f, Ui.TEXT, Ui.BOLD).apply { setPadding(0, dp(8), 0, 0); maxLines = 1 })
            addView(Ui.text(this@MainActivity, label, 11f, Ui.MUTED).apply { maxLines = 1 })
        }
        listOf(
            tile(R.drawable.ic_bolt, topAct?.let { Stats.nice(it.first) } ?: "\u2014", "Most used"),
            tile(R.drawable.ic_wallet, "Rs ${"%,d".format(spent)}", "Kharcha"),
            tile(R.drawable.ic_list, openTasks.toString(), "Open tasks")
        ).forEachIndexed { i, v ->
            tiles.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        dashBox.addView(tiles, Ui.lp())
    }

    private fun until(at: Long): String {
        val m = ((at - System.currentTimeMillis()) / 60000).coerceAtLeast(0)
        return if (m >= 60) "in ${m / 60}h ${m % 60}m" else "in ${m}m"
    }

    private fun refreshHome() {
        if (!::greeting.isInitialized) return
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (h) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
        val n = Prefs.get(this, "user_name", "").trim()
        greeting.text = if (n.isBlank()) "$part." else "$part,\n$n."
        dateLine.text = SimpleDateFormat("EEEE, d MMMM", Locale.US).format(Date()) + "  ·  Say “Oye Rambo”"
        val on = WakeWordService.instance != null
        Ui.setPill(this, pill, on)
        ignoreSwitch = true
        wakeSwitch.isChecked = on
        ignoreSwitch = false
        wakeSub.text = if (on) "Listening for “Oye Rambo”" else "Off — turn on for hands-free"
        refreshInfo()
        refreshDash()

        recentBox.removeAllViews()
        val chats = Memory.chats(this).takeLast(5).reversed()
        if (chats.isEmpty()) {
            recentBox.addView(Ui.emptyText(this, "No conversations yet. Tap the core and say something."))
        } else {
            val df = SimpleDateFormat("h:mm a", Locale.US)
            chats.forEachIndexed { i, ch ->
                if (i > 0) recentBox.addView(View(this).apply { setBackgroundColor(Ui.STROKE) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(14); marginEnd = dp(14) })
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = Ui.pressable(this@MainActivity, Ui.rounded(this@MainActivity, Color.TRANSPARENT, 16), 16)
                    setOnClickListener { runTyped(ch.heard) }
                }
                val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                top.addView(Ui.text(this, "“${ch.heard}”", 14.5f, Ui.TEXT, Ui.MEDIUM).apply { maxLines = 2 },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                top.addView(Ui.text(this, df.format(Date(ch.at)), 11f, Ui.DIM).apply { setPadding(dp(8), dp(2), 0, 0) })
                item.addView(top)
                item.addView(Ui.text(this, ch.reply, 13f, Ui.MUTED).apply { setPadding(0, dp(4), 0, 0); maxLines = 3 })
                recentBox.addView(item)
            }
        }
    }

    private fun runTyped(t: String) {
        save()
        AssistActivity.typedCommand = t
        startActivity(Intent(this, AssistActivity::class.java))
    }

    private fun sendTyped() {
        val t = cmdEt.text.toString().trim()
        if (t.isNotEmpty()) {
            cmdEt.setText("")
            runTyped(t)
        }
    }

    // =================================================================== BRAIN

    private fun addRow(onAdd: (String) -> Unit, hint: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(6), dp(6))
        }
        val et = Ui.input(this, hint, "").apply { imeOptions = EditorInfo.IME_ACTION_DONE }
        fun go() {
            val t = et.text.toString().trim()
            if (t.isNotEmpty()) { et.setText(""); onAdd(t) }
        }
        et.setOnEditorActionListener { _, _, _ -> go(); true }
        row.addView(et, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.iconButton(this, R.drawable.ic_plus, Color.WHITE, Ui.RED) { go() },
            LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) })
        return row
    }

    private fun buildBrain(col: LinearLayout) {
        header(col, "Brain", "Rambo ki diary: kaam, yaad rakhi baatein, reminders aur messages.")

        col.addView(Ui.sectionLabel(this, "To-do"))
        val todoCard = Ui.card(this)
        todoCard.addView(addRow({ Memory.addTodo(this, it); refreshBrain() }, "Add a task…"))
        todoBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        todoCard.addView(todoBox)
        col.addView(todoCard)

        col.addView(Ui.sectionLabel(this, "Rambo remembers"))
        val factCard = Ui.card(this)
        factCard.addView(addRow({ Memory.remember(this, it); refreshBrain() }, "e.g. Bike ki chabi drawer mein hai"))
        factBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        factCard.addView(factBox)
        col.addView(factCard)

        col.addView(Ui.sectionLabel(this, "Upcoming reminders"))
        reminderBox = Ui.card(this)
        col.addView(reminderBox)

        col.addView(Ui.sectionLabel(this, "Kharche (this month)"))
        expenseBox = Ui.card(this)
        col.addView(expenseBox)

        col.addView(Ui.sectionLabel(this, "Routines"))
        val rCard = Ui.card(this)
        routineBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rCard.addView(routineBox)
        // new routine form
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(8)) }
        val rName = Ui.input(this, "Routine name, e.g. Gym mode", "")
        val rSteps = Ui.input(this, "Commands, one per line:\ngaana chalao workout\n45 minute ka timer\nDND on karo", "").apply {
            setSingleLine(false); minLines = 3; maxLines = 8
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        form.addView(rName)
        form.addView(rSteps, Ui.lp().apply { topMargin = dp(8) })
        form.addView(Ui.ghostButton(this, "+  Save routine") {
            val n = rName.text.toString().trim()
            val st = rSteps.text.toString().split("\n").map { it.trim() }.filter { it.isNotBlank() }
            if (n.isBlank() || st.isEmpty()) {
                Toast.makeText(this, "Naam aur kam az kam ek command likho", Toast.LENGTH_SHORT).show()
            } else {
                Routines.saveCustom(this, n, st)
                rName.setText(""); rSteps.setText("")
                Toast.makeText(this, "Saved. Ab bolo: \u201C$n\u201D", Toast.LENGTH_LONG).show()
                refreshBrain()
            }
        }, Ui.lp().apply { topMargin = dp(8) })
        rCard.addView(form)
        col.addView(rCard)

        col.addView(Ui.sectionLabel(this, "Recent messages"))
        msgBox = Ui.card(this)
        col.addView(msgBox)

        col.addView(Ui.ghostButton(this, "Clear conversation history") {
            Memory.clearChats(this); refreshHome()
            Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show()
        }, Ui.lp().apply { topMargin = dp(22) })
    }

    private fun refreshBrain() {
        if (!::todoBox.isInitialized) return
        // to-dos
        todoBox.removeAllViews()
        val todos = Memory.todos(this)
        if (todos.isEmpty()) todoBox.addView(Ui.emptyText(this, "Koi kaam nahi. Bolo: “To-do mein likho assignment submit karna hai”"))
        todos.forEachIndexed { i, t ->
            val check = FrameLayout(this).apply {
                background = if (t.done) GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.RED) }
                else GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(2), Ui.DIM) }
                if (t.done) addView(Ui.icon(this@MainActivity, R.drawable.ic_check, Color.WHITE, 14),
                    FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
                setOnClickListener { Memory.toggleTodo(this@MainActivity, i); refreshBrain() }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(6), dp(4), dp(6))
            }
            row.addView(check, LinearLayout.LayoutParams(dp(24), dp(24)))
            row.addView(Ui.text(this, t.text, 15f, if (t.done) Ui.DIM else Ui.TEXT).apply {
                setPadding(dp(14), 0, dp(8), 0)
                if (t.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                setOnClickListener { Memory.toggleTodo(this@MainActivity, i); refreshBrain() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Ui.iconButton(this, R.drawable.ic_trash, Ui.DIM, null) { Memory.removeTodo(this, i); refreshBrain() })
            todoBox.addView(row)
        }

        // facts
        factBox.removeAllViews()
        val facts = Memory.facts(this)
        if (facts.isEmpty()) factBox.addView(Ui.emptyText(this, "Bolo: “Yaad rakho meri bike ki chabi drawer mein hai”"))
        facts.forEachIndexed { i, f ->
            factBox.addView(Ui.row(this, R.drawable.ic_bolt, f, null,
                Ui.iconButton(this, R.drawable.ic_trash, Ui.DIM, null) { Memory.removeFact(this, i); refreshBrain() }))
        }

        // reminders
        reminderBox.removeAllViews()
        val rems = Reminders.items(this)
        if (rems.isEmpty()) reminderBox.addView(Ui.emptyText(this, "Koi reminder nahi. Bolo: “1 ghante baad yaad dilana…”"))
        val df = SimpleDateFormat("EEE, h:mm a", Locale.US)
        rems.forEach { r ->
            reminderBox.addView(Ui.row(this, R.drawable.ic_bell, r.text, df.format(Date(r.at)),
                Ui.iconButton(this, R.drawable.ic_trash, Ui.DIM, null) { Reminders.cancel(this, r.id); refreshBrain() }))
        }
        val next = Feeds.nextPrayer(this)
        if (next != null && Prefs.namazOn(this)) {
            reminderBox.addView(Ui.row(this, R.drawable.ic_moon, "${next.name} namaz",
                "${Feeds.fmt12(next.hhmm)} · reminder ${Prefs.namazBefore(this)} min pehle", null))
        }

        // expenses
        expenseBox.removeAllViews()
        val month = Expenses.thisMonth(this)
        val total = month.sumOf { it.amount }
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(6)) }
        head.addView(Ui.text(this, "Rs ${"%,d".format(total)}", 30f, Ui.TEXT, Ui.BOLD))
        head.addView(Ui.text(this, SimpleDateFormat("MMMM", Locale.US).format(Date()) + " total  \u00B7  bolo: \u201C500 ka petrol dala\u201D", 12.5f, Ui.MUTED))
        expenseBox.addView(head)
        val cats = Expenses.byCategory(month)
        cats.forEach { (cat, amt) ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            top.addView(Ui.text(this, cat.replaceFirstChar { it.uppercase() }, 13.5f, Ui.TEXT, Ui.MEDIUM),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            top.addView(Ui.text(this, "Rs ${"%,d".format(amt)}", 13.5f, Ui.MUTED))
            row.addView(top)
            val track = FrameLayout(this).apply { background = Ui.rounded(this@MainActivity, Ui.SURFACE2, 100) }
            val fill = View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Ui.RED_DARK, Ui.RED)).apply {
                    cornerRadius = Ui.dpf(this@MainActivity, 100f)
                }
            }
            track.addView(fill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
            row.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)).apply { topMargin = dp(6) })
            track.post {
                val w = (track.width * (amt.toFloat() / maxOf(1, total))).toInt()
                fill.layoutParams = FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            expenseBox.addView(row)
        }
        val recentExp = month.takeLast(6).reversed()
        if (recentExp.isEmpty()) expenseBox.addView(Ui.emptyText(this, "Is mahine koi kharcha nahi likha."))
        val ef = SimpleDateFormat("d MMM", Locale.US)
        recentExp.forEach { e ->
            expenseBox.addView(Ui.row(this, R.drawable.ic_wallet, "Rs ${"%,d".format(e.amount)}  \u00B7  ${e.category}",
                "${e.note.ifBlank { "\u2014" }}  \u00B7  ${ef.format(Date(e.at))}",
                Ui.iconButton(this, R.drawable.ic_trash, Ui.DIM, null) { Expenses.remove(this, e); refreshBrain() }))
        }

        // routines
        routineBox.removeAllViews()
        routineBox.addView(Ui.row(this, R.drawable.ic_night, "Good night", "Gaana band, DND, brightness kam, subah 7 ka alarm", null) {
            runTyped("good night Rambo")
        })
        routineBox.addView(Ui.row(this, R.drawable.ic_sun, "Good morning", "DND band, auto brightness, briefing", null) {
            runTyped("good morning Rambo, aaj ka din kaisa hai")
        })
        routineBox.addView(Ui.row(this, R.drawable.ic_car, "Driving mode", "Auto-reply on, messages parh ke sunaye", null) {
            runTyped("driving mode on karo")
        })
        Routines.custom(this).forEach { (n, st) ->
            routineBox.addView(Ui.row(this, R.drawable.ic_routine, n, st.joinToString("  \u2192  ").take(90),
                Ui.iconButton(this, R.drawable.ic_trash, Ui.DIM, null) { Routines.deleteCustom(this, n); refreshBrain() }) {
                runTyped(n)
            })
        }

        // messages
        msgBox.removeAllViews()
        if (!MessageListener.isEnabled(this)) {
            msgBox.addView(Ui.row(this, R.drawable.ic_chat, "Turn on message reading",
                "Settings → “Read & reply to messages”", null) { showTab(2) })
        } else {
            val msgs = MessageListener.recentMessages().take(6)
            if (msgs.isEmpty()) msgBox.addView(Ui.emptyText(this, "Abhi koi naya message nahi."))
            val tf = SimpleDateFormat("h:mm a", Locale.US)
            msgs.forEach { m ->
                msgBox.addView(Ui.row(this, if (m.app == "SMS") R.drawable.ic_chat else R.drawable.ic_call,
                    m.sender, "${m.text.take(90)}  ·  ${tf.format(Date(m.at))}", null) {
                    runTyped("${m.sender} ko reply karo: ")
                })
            }
        }
    }

    // =================================================================== SETTINGS

    private fun buildSettings(col: LinearLayout) {
        header(col, "Settings", "Setup, features, brain aur awaz.")

        val label = Ui.sectionLabel(this, "Phone setup", "")
        setupCount = label.findViewWithTag("right")
        col.addView(label)
        setup = listOf(
            SetupItem(R.drawable.ic_mic, "Permissions", "Mic, contacts, calls, SMS, location, notifications",
                { runtimePerms().all { granted(it) } }, { requestPermissions(runtimePerms(), 1) }),
            SetupItem(R.drawable.ic_access, "WhatsApp send + Spotify play", "Accessibility → Rambo WhatsApp helper → ON (also screenshot/lock)",
                { RamboAccessibility.isEnabled(this) }, {
                    Toast.makeText(this, "Turn ON \"Rambo WhatsApp helper\"", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }),
            SetupItem(R.drawable.ic_chat, "Read & reply to messages", "Notification access → Rambo messages → ON",
                { MessageListener.isEnabled(this) }, {
                    Toast.makeText(this, "Turn ON \"Rambo\" / \"Rambo messages\"", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }),
            SetupItem(R.drawable.ic_lock, "Unlock restricted settings", "If a switch is greyed out: ⋮ → Allow restricted settings",
                { RamboAccessibility.isEnabled(this) && MessageListener.isEnabled(this) }, {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }),
            SetupItem(R.drawable.ic_layers, "Pop up over other apps", "So “Oye Rambo” works from anywhere",
                { Settings.canDrawOverlays(this) }, {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }),
            SetupItem(R.drawable.ic_night, "Do Not Disturb control", "For Good night routine & \u201CDND on karo\u201D",
                { getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted }, {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }),
            SetupItem(R.drawable.ic_sun, "Brightness control", "Modify system settings → allow",
                { Settings.System.canWrite(this) }, {
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                }),
            SetupItem(R.drawable.ic_battery, "Keep Rambo awake", "Battery saver won’t stop him",
                { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }, {
                    try {
                        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }),
            SetupItem(R.drawable.ic_alarm, "Exact reminders", "Reminders & namaz alerts ring on time",
                { Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }, {
                    if (Build.VERSION.SDK_INT >= 31) {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    }
                })
        )
        val setupCard = Ui.card(this)
        setup.forEachIndexed { i, item ->
            if (i > 0) setupCard.addView(Ui.divider(this))
            val status = FrameLayout(this)
            item.status = status
            setupCard.addView(Ui.row(this, item.icon, item.title, item.sub, status.apply {
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            }) { item.fix() })
        }
        col.addView(setupCard)

        buildLook(col)
        buildFeatures(col)
        buildProfile(col)
        buildVoice(col)

        col.addView(Ui.primaryButton(this, "Save settings") {
            save(); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }, Ui.lp().apply { topMargin = dp(22) })
        col.addView(Ui.text(this, "Rambo v${BuildConfig.VERSION_NAME}", 12f, Ui.DIM).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(22), 0, 0)
        })
    }

    private fun buildLook(col: LinearLayout) {
        col.addView(Ui.sectionLabel(this, "Look & personality"))
        val card = Ui.card(this).apply { setPadding(dp(14), dp(14), dp(14), dp(16)) }
        card.addView(Ui.text(this, "Theme colour", 13f, Ui.MUTED, Ui.MEDIUM))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(4))
        }
        Ui.THEMES.forEach { (id, hex) ->
            val c = Color.parseColor(hex)
            val sel = Prefs.theme(this) == id
            val sw = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (sel) Ui.alpha(c, 60) else Color.TRANSPARENT)
                    setStroke(dp(2), if (sel) c else Color.TRANSPARENT)
                }
                val dot = View(this@MainActivity).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.mix(c, Color.WHITE, 0.3f), Ui.mix(c, Color.BLACK, 0.35f)))
                        .apply { shape = GradientDrawable.OVAL }
                }
                addView(dot, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
                setOnClickListener {
                    if (!sel) {
                        save()
                        Prefs.put(this@MainActivity, "theme", id)
                        RamboAccessibility.instance?.resetBubble()
                        recreate()
                    }
                }
            }
            row.addView(sw, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(10) })
        }
        card.addView(row)
        card.addView(Ui.text(this, "Rambo\u2019s look", 13f, Ui.MUTED, Ui.MEDIUM).apply { setPadding(0, dp(16), 0, dp(10)) })
        card.addView(Ui.segmented(this, listOf("face" to "Face", "photo" to "Photo", "video" to "Video", "3d" to "3D \u2728", "core" to "Core"),
            Prefs.get(this, "avatar", "face")) {
            when {
                it == "photo" && !Avatar.has(this) -> pickAvatar()
                it == "video" && !Avatars.hasVideo(this) -> {
                    Toast.makeText(this, "Pehle neeche se \u201CFace pack\u201D chuno", Toast.LENGTH_LONG).show()
                }
                it == "3d" && !Avatar3D.hasModel(this) -> pickVrm()
                else -> { Prefs.put(this, "avatar", it); save(); recreate() }
            }
        })
        card.addView(Ui.ghostButton(this, (if (Avatar3D.hasModel(this)) "\u2713 " else "") + "\u2728  3D model (.vrm)") { pickVrm() },
            Ui.lp().apply { topMargin = dp(10) })
        card.addView(Ui.text(this, "3D = VRoid Studio wali larki. Har harf pe hont, palkein, saans, sar hilana, khushi/udaasi. File sirf phone pe rehti hai.",
            12f, Ui.DIM).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) })
        card.addView(Ui.text(this, "3D camera", 12f, Ui.MUTED).apply { setPadding(dp(4), 0, 0, dp(6)) })
        card.addView(Ui.segmented(this, listOf("0.8" to "Door", "1" to "Normal", "1.25" to "Qareeb"), Prefs.get(this, "av3d_zoom", "1")) {
            Prefs.put(this, "av3d_zoom", it); save(); RamboAccessibility.instance?.resetBubble(); recreate()
        })
        card.addView(Ui.ghostButton(this, (if (Avatars.hasPack(this)) "\u2713 " else "") + "\uD83D\uDC44  Face pack (lip-sync .zip)") { pickPack() },
            Ui.lp().apply { topMargin = dp(10) })
        card.addView(Ui.text(this, "Face pack = larki ki idle video + us ke asli munh ki shapes. Rambo jo harf bolega, hont wohi shape banayenge (ElevenLabs ke saath har harf ka exact time). File sirf phone pe rehti hai.",
            12f, Ui.DIM).apply { setPadding(dp(4), dp(8), dp(4), 0) })
        val vids = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        vids.addView(Ui.ghostButton(this, (if (Avatars.idleFile(this).exists()) "\u2713 " else "") + "Idle video") { pickVideo(78) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) })
        vids.addView(Ui.ghostButton(this, (if (Avatars.talkFile(this).exists()) "\u2713 " else "") + "Talking video") { pickVideo(79) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5) })
        card.addView(vids)
        card.addView(Ui.text(this, "Video: 2 chhoti AI videos (5\u201315 sec) usi larki ki. Idle = munh band, saans/palak. Talking = bolti hui. Rambo jab bolega talking video chalegi, chup hone pe idle. Videos sirf phone pe rehti hain.",
            12f, Ui.DIM).apply { setPadding(dp(4), dp(8), dp(4), 0) })
        card.addView(Ui.ghostButton(this, "\uD83D\uDCF7  Choose Rambo\u2019s photo") { pickAvatar() },
            Ui.lp().apply { topMargin = dp(10) })
        card.addView(Ui.text(this, "Ek saaf, seedhi photo chuno jis mein chehra saamne ho. Rambo us ki aankhen jhapkayega aur bolte waqt munh hilayega. Photo sirf phone pe rehti hai.",
            12f, Ui.DIM).apply { setPadding(dp(4), dp(8), dp(4), 0) })
        card.addView(Ui.text(this, "Rambo\u2019s personality", 13f, Ui.MUTED, Ui.MEDIUM).apply { setPadding(0, dp(16), 0, dp(10)) })
        card.addView(Ui.segmented(this, listOf("dost" to "Dost", "serious" to "Serious", "funny" to "Funny", "motivational" to "Coach"),
            Prefs.persona(this)) { Prefs.put(this, "persona", it) })
        col.addView(card)
    }

    private fun buildFeatures(col: LinearLayout) {
        col.addView(Ui.sectionLabel(this, "Features"))
        val card = Ui.card(this)
        fun toggle(icon: Int, title: String, sub: String, key: String, value: Boolean, after: (() -> Unit)? = null) {
            card.addView(Ui.row(this, icon, title, sub, Ui.switch(this, value) {
                Prefs.putBool(this, key, it); after?.invoke()
            }))
        }
        card.addView(Ui.row(this, R.drawable.ic_mic, "Wake word sensitivity",
            "Strict = fewer false starts (say \u201COye Rambo\u201D clearly). While videos/music play it\u2019s always strict.", null))
        card.addView(Ui.segmented(this, listOf("strict" to "Strict", "normal" to "Normal", "sensitive" to "Sensitive"),
            Prefs.wakeSens(this)) { Prefs.put(this, "wake_sens", it) },
            Ui.lp().apply { marginStart = dp(64); marginEnd = dp(10); bottomMargin = dp(8) })
        toggle(R.drawable.ic_wave, "Conversation mode", "After a reply, keep listening for your next sentence",
            "f_conv", Prefs.conversation(this))
        toggle(R.drawable.ic_speaker, "Jarvis sounds & vibration", "Little sci-fi chimes when Rambo wakes, listens and finishes",
            "f_fx", Prefs.getBool(this, "f_fx", true)) { if (Prefs.getBool(this, "f_fx", true)) SoundFx.done(this) }
        toggle(R.drawable.ic_mute, "Interrupt Rambo", "Say \u201CStop\u201D or \u201CWait\u201D (or tap) while he talks",
            "f_interrupt", Prefs.getBool(this, "f_interrupt", true))
        toggle(R.drawable.ic_chat, "Announce new messages", "Off = sirf poochne pe batayega (\u201Ckiska msg aya?\u201D)",
            "f_announce", Prefs.announce(this))
        toggle(R.drawable.ic_call, "Call announcer", "\u201CBilla ki call aa rahi hai\u201D + Utha lo / Kaat do",
            "f_calls", Prefs.callAnnounce(this))
        toggle(R.drawable.ic_car, "Busy auto-reply", "Replies on WhatsApp for you (not in groups). Message below \u2193",
            "busy", Prefs.busyOn(this))
        busyEt = Ui.input(this, "Abhi busy hun, thori der mein reply karta hun.", Prefs.get(this, "busy_msg", ""))
        card.addView(busyEt, Ui.lp().apply { marginStart = dp(64); marginEnd = dp(10); bottomMargin = dp(8) })
        toggle(R.drawable.ic_layers, "Floating bubble", "Small Rambo on every screen. Long-press it to hide. (needs the helper switch)",
            "f_bubble", Prefs.bubbleOn(this)) { RamboAccessibility.instance?.updateBubble() }
        toggle(R.drawable.ic_lock, "App lock", "Fingerprint / screen lock to open Rambo",
            "f_lock", Prefs.appLock(this)) { unlocked = true }
        toggle(R.drawable.ic_battery, "Battery alerts", "Low battery and full charge (while listening)",
            "f_battery", Prefs.batteryAlerts(this))
        toggle(R.drawable.ic_moon, "Namaz reminders", "Hanafi timings for your location",
            "f_namaz", Prefs.namazOn(this)) { Namaz.schedule(this) }
        card.addView(Ui.segmented(this, listOf("0" to "On time", "5" to "5 min", "10" to "10 min", "15" to "15 min"),
            Prefs.namazBefore(this).toString()) {
            Prefs.put(this, "namaz_before", it); Namaz.schedule(this)
        }, Ui.lp().apply { marginStart = dp(64); marginEnd = dp(10); bottomMargin = dp(8) })
        toggle(R.drawable.ic_sun, "Morning briefing", "A notification each morning: weather, namaz, tasks",
            "f_brief", Prefs.briefOn(this)) { DailyReceiver.scheduleNext(this) }
        card.addView(Ui.segmented(this, listOf("6" to "6 AM", "7" to "7 AM", "8" to "8 AM", "9" to "9 AM"),
            Prefs.briefHour(this).toString()) {
            Prefs.put(this, "brief_hour", it); DailyReceiver.scheduleNext(this)
        }, Ui.lp().apply { marginStart = dp(64); marginEnd = dp(10); bottomMargin = dp(8) })
        col.addView(card)
    }

    private fun field(card: LinearLayout, iconRes: Int, label: String, view: View, first: Boolean = false) {
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), if (first) dp(10) else dp(18), dp(8), dp(8))
        }
        head.addView(Ui.icon(this, iconRes, Ui.RED, 16))
        head.addView(Ui.text(this, label, 13f, Ui.MUTED, Ui.MEDIUM).apply { setPadding(dp(8), 0, 0, 0) })
        card.addView(head)
        card.addView(view, Ui.lp().apply { marginStart = dp(6); marginEnd = dp(6) })
    }

    private fun link(t: String, url: String): TextView = Ui.text(this, t, 13f, Ui.RED, Ui.BOLD).apply {
        setPadding(dp(10), dp(10), dp(10), dp(4))
        setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun buildProfile(col: LinearLayout) {
        col.addView(Ui.sectionLabel(this, "Profile & brain"))
        val card = Ui.card(this).apply { setPadding(dp(10), dp(6), dp(10), dp(16)) }
        nameEt = Ui.input(this, "Your name", Prefs.get(this, "user_name", ""))
        field(card, R.drawable.ic_person, "Your name (Rambo calls you this)", nameEt, first = true)
        cityEt = Ui.input(this, "e.g. Multan", Prefs.city(this))
        field(card, R.drawable.ic_nav, "Your city (for weather & namaz if GPS is off)", cityEt)
        keyEt = Ui.input(this, "Paste Gemini key", Prefs.apiKey(this), secret = true)
        field(card, R.drawable.ic_key, "Gemini API key (main brain, free)", keyEt)
        card.addView(link("Get a free Gemini key →", "https://aistudio.google.com/apikey"))
        groqEt = Ui.input(this, "Paste Groq key (gsk_…)", Prefs.groqKey(this), secret = true)
        field(card, R.drawable.ic_key, "Groq API key (backup brain, free, optional)", groqEt)
        card.addView(link("Get a free Groq key →", "https://console.groq.com/keys"))
        sosEt = Ui.input(this, "e.g. Abu, Ammi, 03001234567", Prefs.sosContacts(this))
        field(card, R.drawable.ic_sos, "SOS emergency contacts (\u201CRambo help!\u201D sends them your location by SMS)", sosEt)
        langSp = Ui.spinner(this, langs.map { it.second })
        langSp.setSelection(langs.indexOfFirst { it.first == Prefs.lang(this) }.coerceAtLeast(0))
        field(card, R.drawable.ic_globe, "Language you speak", langSp)
        musicSp = Ui.spinner(this, musics.map { it.second })
        musicSp.setSelection(musics.indexOfFirst { it.first == Prefs.musicApp(this) }.coerceAtLeast(0))
        field(card, R.drawable.ic_music, "Play songs on", musicSp)
        modelEt = Ui.input(this, Prefs.DEFAULT_MODEL, Prefs.model(this))
        field(card, R.drawable.ic_bolt, "AI model (leave as is)", modelEt)
        col.addView(card)
    }

    private fun buildVoice(col: LinearLayout) {
        col.addView(Ui.sectionLabel(this, "Voice"))
        val card = Ui.card(this).apply { setPadding(dp(10), dp(6), dp(10), dp(16)) }

        field(card, R.drawable.ic_person, "Rambo talks as a", Ui.segmented(this,
            listOf("girl" to "Girl", "boy" to "Boy"), gender) { gender = it; save() }, first = true)

        field(card, R.drawable.ic_wave, "Voice engine", Ui.segmented(this,
            listOf("eleven" to "Real (ElevenLabs)", "phone" to "Phone voice"), engine) {
            engine = it; save(); elevenBlock.visibility = if (it == "eleven") View.VISIBLE else View.GONE
        })

        elevenBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        elevenEt = Ui.input(this, "Paste ElevenLabs key (sk_…)", Prefs.elevenKey(this), secret = true)
        field(elevenBlock, R.drawable.ic_key, "ElevenLabs API key", elevenEt)
        elevenBlock.addView(link("Get a free ElevenLabs key →", "https://elevenlabs.io/app/settings/api-keys"))
        elevenVoiceSp = Ui.spinner(this, listOf("Paste key, then tap Load voices"))
        field(elevenBlock, R.drawable.ic_mic, "Real voice (“free ✓” ones work on the free plan)", elevenVoiceSp)
        elevenBlock.addView(Ui.ghostButton(this, "Load my ElevenLabs voices") { save(); loadElevenVoices(silent = false) },
            Ui.lp().apply { topMargin = dp(10); marginStart = dp(6); marginEnd = dp(6) })
        voiceIdEt = Ui.input(this, "Optional: paste a Voice ID", Prefs.get(this, "eleven_voice_manual", ""))
        field(elevenBlock, R.drawable.ic_edit, "Or Voice ID (leave empty to use the list)", voiceIdEt)
        elevenBlock.visibility = if (engine == "eleven") View.VISIBLE else View.GONE
        card.addView(elevenBlock)

        phoneVoiceSp = Ui.spinner(this, listOf("Loading voices…"))
        field(card, R.drawable.ic_chat, "Backup phone voice (offline / when credits run out)", phoneVoiceSp)

        card.addView(Ui.ghostButton(this, "▶  Test voice") { testVoice() },
            Ui.lp().apply { topMargin = dp(14); marginStart = dp(6); marginEnd = dp(6) })
        voiceStatus = Ui.text(this, "", 13f, Ui.MUTED).apply {
            setPadding(dp(10), dp(12), dp(10), 0)
            setTextIsSelectable(true)
        }
        card.addView(voiceStatus)
        col.addView(card)
    }

    private fun refreshSetup() {
        if (!::setup.isInitialized) return
        var done = 0
        setup.forEach { item ->
            val ok = try { item.done() } catch (e: Exception) { false }
            if (ok) done++
            val s = item.status ?: return@forEach
            s.removeAllViews()
            if (ok) {
                s.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.RED) }
                s.addView(Ui.icon(this, R.drawable.ic_check, Color.WHITE, 16), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            } else {
                s.background = null
                s.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.MUTED, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }
        }
        setupCount.text = "$done / ${setup.size} DONE"
        setupCount.setTextColor(if (done == setup.size) Ui.RED else Ui.MUTED)
    }

    // =================================================================== logic

    private fun save() {
        if (!::nameEt.isInitialized || !::voiceIdEt.isInitialized || !::sosEt.isInitialized || !::busyEt.isInitialized) return
        Prefs.put(this, "user_name", nameEt.text.toString().trim())
        Prefs.put(this, "city", cityEt.text.toString().trim())
        Prefs.put(this, "api_key", keyEt.text.toString().trim())
        Prefs.put(this, "groq_key", groqEt.text.toString().trim())
        Prefs.put(this, "sos_contacts", sosEt.text.toString().trim())
        Prefs.put(this, "busy_msg", busyEt.text.toString().trim())
        Prefs.put(this, "eleven_key", elevenEt.text.toString().trim())
        Prefs.put(this, "model", modelEt.text.toString().trim().ifBlank { Prefs.DEFAULT_MODEL })
        Prefs.put(this, "lang", langs[langSp.selectedItemPosition.coerceIn(0, langs.size - 1)].first)
        Prefs.put(this, "music", musics[musicSp.selectedItemPosition.coerceIn(0, musics.size - 1)].first)
        Prefs.put(this, "gender", gender)
        Prefs.put(this, "voice_engine", engine)
        val pv = phoneVoiceSp.selectedItemPosition
        if (phoneVoices.isNotEmpty() && pv in phoneVoices.indices) Prefs.put(this, "voice", phoneVoices[pv].name)
        val manual = voiceIdEt.text.toString().trim()
        Prefs.put(this, "eleven_voice_manual", manual)
        val ev = elevenVoiceSp.selectedItemPosition
        if (manual.isNotBlank()) Prefs.put(this, "eleven_voice", manual)
        else if (elevenVoices.isNotEmpty() && ev in elevenVoices.indices) Prefs.put(this, "eleven_voice", elevenVoices[ev].id)
        Speaker.applyVoice()
    }

    private fun loadPhoneVoices(tries: Int = 0) {
        if (!Speaker.isReady()) {
            if (tries < 20) main.postDelayed({ loadPhoneVoices(tries + 1) }, 500)
            return
        }
        phoneVoices = Speaker.voiceOptions()
        Ui.setLabels(this, phoneVoiceSp, if (phoneVoices.isEmpty()) listOf("Default voice") else phoneVoices.map { it.label })
        val idx = phoneVoices.indexOfFirst { it.name == Prefs.voice(this) }
        phoneVoiceSp.setSelection(if (idx < 0) 0 else idx)
    }

    private fun loadElevenVoices(silent: Boolean) {
        if (Prefs.elevenKey(this).isBlank()) {
            if (!silent) Toast.makeText(this, "Paste your ElevenLabs key first", Toast.LENGTH_SHORT).show()
            return
        }
        Ui.setLabels(this, elevenVoiceSp, listOf("Loading voices…"))
        val app = applicationContext
        Thread {
            var list: List<ElevenVoice> = emptyList()
            val msg = try {
                list = Eleven.voices(app); "ok"
            } catch (e: HttpError) {
                Eleven.explain(e)
            } catch (e: Exception) {
                "Internet check karo"
            }
            main.post {
                if (isFinishing) return@post
                elevenVoices = list
                if (msg != "ok" || elevenVoices.isEmpty()) {
                    Ui.setLabels(this, elevenVoiceSp, listOf(if (msg == "ok") "No voices found" else msg))
                    if (!silent) Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    return@post
                }
                Ui.setLabels(this, elevenVoiceSp, elevenVoices.map {
                    val tag = if (it.category == "premade") "  ·  free ✓" else "  ·  ${it.category.ifBlank { "library" }}"
                    (if (it.gender.isNotBlank()) "${it.name}  ·  ${it.gender}" else it.name) + tag
                })
                val idx = elevenVoices.indexOfFirst { it.id == Prefs.elevenVoice(this) }
                elevenVoiceSp.setSelection(if (idx < 0) 0 else idx)
                if (!silent) Toast.makeText(this, "${elevenVoices.size} voices loaded", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun testVoice() {
        save()
        val name = Prefs.userName(this)
        val girl = Prefs.isGirl(this)
        val roman = "Assalam o Alaikum $name. Main Rambo hun. Batao, aaj main aap ki kya madad kar ${G.sakta(this)} hun?"
        val hindi = if (girl) "अस्सलाम ओ अलैकुम $name, मैं रैम्बो हूँ। बताइए, आज मैं आपकी क्या मदद कर सकती हूँ?"
        else "अस्सलाम ओ अलैकुम $name, मैं रैम्बो हूँ। बताइए, आज मैं आपकी क्या मदद कर सकता हूँ?"
        val urdu = if (girl) "السلام علیکم $name، میں ریمبو ہوں۔ بتائیے، آج میں آپ کی کیا مدد کر سکتی ہوں؟"
        else "السلام علیکم $name، میں ریمبو ہوں۔ بتائیے، آج میں آپ کی کیا مدد کر سکتا ہوں؟"
        val natural = if (Eleven.enabled(this) || Speaker.lang == "hi") hindi else if (Speaker.lang == "ur") urdu else null
        val real = Eleven.enabled(this)
        voiceStatus.setTextColor(Ui.MUTED)
        voiceStatus.text = when {
            !real && Prefs.voiceEngine(this) == "eleven" -> "Real voice OFF: ElevenLabs key khali hai"
            !real -> "Phone voice chal rahi hai (Voice engine = Phone voice)"
            else -> "ElevenLabs se awaz mangwa raha hun…"
        }
        Speaker.say(this, roman, natural) {
            if (!real) return@say
            if (Speaker.lastRealOk) {
                voiceStatus.setTextColor(Ui.RED)
                voiceStatus.text = "✅ Real voice chal gayi (ElevenLabs)"
            } else {
                voiceStatus.setTextColor(Ui.TEXT)
                voiceStatus.text = "❌ Real voice fail, backup chali.\n" + Speaker.lastRealError.ifBlank { "Wajah nahi mili" }
            }
        }
    }

    private fun toggleWake() {
        save()
        val running = WakeWordService.instance
        if (running != null) {
            Prefs.setWakeEnabled(this, false)
            running.stopSelf()
        } else {
            if (!granted(Manifest.permission.RECORD_AUDIO)) {
                requestPermissions(runtimePerms(), 1)
                Toast.makeText(this, "Allow the microphone first", Toast.LENGTH_SHORT).show()
                main.postDelayed({ refreshHome() }, 300)
                return
            }
            Prefs.setWakeEnabled(this, true)
            WakeWordService.start(this)
        }
        main.postDelayed({ refreshHome() }, 700)
    }

    private fun pickVideo(code: Int) {
        try {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("video/*"), code)
        } catch (e: Exception) {
            Toast.makeText(this, "Gallery nahi khuli", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickVrm() {
        try {
            val i = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(i, 81)
        } catch (e: Exception) {
            Toast.makeText(this, "Files nahi khuli", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickPack() {
        try {
            val i = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            startActivityForResult(i, 80)
        } catch (e: Exception) {
            Toast.makeText(this, "Files nahi khuli", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickAvatar() {
        try {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 77)
        } catch (e: Exception) {
            Toast.makeText(this, "Gallery nahi khuli", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 81 && resultCode == RESULT_OK) {
            val vuri = data?.data ?: return
            Toast.makeText(this, "3D model lag raha hai\u2026", Toast.LENGTH_SHORT).show()
            val app = applicationContext
            Thread {
                val err = Avatar3D.import(app, vuri)
                main.post {
                    if (isFinishing) return@post
                    if (err != null) { Toast.makeText(this, err, Toast.LENGTH_LONG).show(); return@post }
                    Toast.makeText(this, "3D Rambo set \u2713", Toast.LENGTH_LONG).show()
                    save()
                    Prefs.put(this, "avatar", "3d")
                    RamboAccessibility.instance?.resetBubble()
                    recreate()
                }
            }.start()
            return
        }
        if (requestCode == 80 && resultCode == RESULT_OK) {
            val zuri = data?.data ?: return
            Toast.makeText(this, "Face pack lag raha hai\u2026", Toast.LENGTH_SHORT).show()
            val app = applicationContext
            Thread {
                val ok = try { Avatars.importPack(app, zuri) } catch (e: Exception) { false }
                main.post {
                    if (isFinishing) return@post
                    if (!ok) {
                        Toast.makeText(this, "Yeh sahi face pack nahi hai (Rambo_face.zip chuno)", Toast.LENGTH_LONG).show(); return@post
                    }
                    Toast.makeText(this, "Face pack set \u2713 Ab hont har harf pe hilenge \uD83D\uDC44", Toast.LENGTH_LONG).show()
                    save()
                    Prefs.put(this, "avatar", "video")
                    RamboAccessibility.instance?.resetBubble()
                    recreate()
                }
            }.start()
            return
        }
        if ((requestCode == 78 || requestCode == 79) && resultCode == RESULT_OK) {
            val vuri = data?.data ?: return
            val dest = if (requestCode == 78) Avatars.idleFile(this) else Avatars.talkFile(this)
            Toast.makeText(this, "Video copy ho rahi hai\u2026", Toast.LENGTH_SHORT).show()
            val app = applicationContext
            Thread {
                val ok = try {
                    app.contentResolver.openInputStream(vuri)?.use { input ->
                        java.io.FileOutputStream(dest).use { out -> input.copyTo(out) }
                    } != null
                } catch (e: Exception) { false }
                main.post {
                    if (isFinishing) return@post
                    if (!ok) {
                        Toast.makeText(this, "Video copy nahi hui", Toast.LENGTH_SHORT).show(); return@post
                    }
                    Toast.makeText(this, if (requestCode == 78) "Idle video set \u2713" else "Talking video set \u2713", Toast.LENGTH_SHORT).show()
                    save()
                    if (Avatars.hasVideo(this)) Prefs.put(this, "avatar", "video")
                    RamboAccessibility.instance?.resetBubble()
                    recreate()
                }
            }.start()
            return
        }
        if (requestCode != 77 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Toast.makeText(this, "Chehra dhoond raha hun\u2026", Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread {
            val res = try { if (Avatar.setFromUri(app, uri)) "ok" else "noface" } catch (e: Exception) { "err" }
            main.post {
                if (isFinishing) return@post
                when (res) {
                    "ok" -> Toast.makeText(this, "Chehra mil gaya! Rambo ab aap ki photo hai \uD83D\uDE0E", Toast.LENGTH_LONG).show()
                    "noface" -> Toast.makeText(this, "Chehra saaf nahi mila: photo lag gayi, lekin aankhen/munh nahi hilenge. Seedhi photo try karo.", Toast.LENGTH_LONG).show()
                    else -> {
                        Toast.makeText(this, "Photo load nahi hui", Toast.LENGTH_SHORT).show()
                        return@post
                    }
                }
                save()
                Prefs.put(this, "avatar", "photo")
                RamboAccessibility.instance?.resetBubble()
                recreate()
            }
        }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshSetup()
        Feeds.refreshAsync(this) { main.post { if (!isFinishing) refreshInfo() } }
    }
}
