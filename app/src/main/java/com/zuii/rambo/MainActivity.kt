package com.zuii.rambo

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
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
import java.util.Calendar

/** Home + settings screen (black & red design). */
class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout

    private lateinit var pill: TextView
    private lateinit var greeting: TextView
    private lateinit var wakeSwitch: Switch
    private lateinit var wakeSub: TextView
    private lateinit var setupCount: TextView
    private lateinit var nameEt: EditText
    private lateinit var keyEt: EditText
    private lateinit var elevenEt: EditText
    private lateinit var voiceIdEt: EditText
    private lateinit var voiceStatus: TextView
    private lateinit var modelEt: EditText
    private lateinit var cmdEt: EditText
    private lateinit var langSp: Spinner
    private lateinit var musicSp: Spinner
    private lateinit var phoneVoiceSp: Spinner
    private lateinit var elevenVoiceSp: Spinner
    private lateinit var elevenBlock: LinearLayout
    private var phoneVoices: List<VoiceOption> = emptyList()
    private var elevenVoices: List<ElevenVoice> = emptyList()
    private var engine = "eleven"
    private var gender = "girl"
    private var ignoreSwitch = false

    private val langs = listOf(
        "en-IN" to "Urdu + English mix (recommended)",
        "ur-PK" to "Urdu (Pakistan)",
        "hi-IN" to "Hindi",
        "en-US" to "English only"
    )
    private val musics = listOf("youtube" to "YouTube", "ytmusic" to "YouTube Music", "spotify" to "Spotify")

    private class SetupItem(val icon: Int, val title: String, val sub: String, val done: () -> Boolean, val fix: () -> Unit) {
        var status: FrameLayout? = null
        var badge: FrameLayout? = null
    }
    private lateinit var setup: List<SetupItem>

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun runtimePerms(): Array<String> {
        val p = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS)
        return p.toTypedArray()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        engine = Prefs.voiceEngine(this)
        gender = Prefs.get(this, "gender", "girl")
        buildUi()
        if (Prefs.wakeEnabled(this) && granted(Manifest.permission.RECORD_AUDIO) && WakeWordService.instance == null) {
            WakeWordService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (phoneVoices.isEmpty()) loadPhoneVoices()
        if (elevenVoices.isEmpty() && Prefs.elevenKey(this).isNotBlank()) loadElevenVoices(silent = true)
    }

    override fun onPause() {
        super.onPause()
        save()
    }

    // ------------------------------------------------------------------ UI

    private fun add(v: View, lp: LinearLayout.LayoutParams = Ui.lp()) = root.addView(v, lp)

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            isVerticalScrollBarEnabled = false
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(48))
        }
        scroll.addView(root)
        setContentView(scroll)

        buildTopBar()
        buildHero()
        buildQuickCommands()
        buildTypeBox()
        buildSetup()
        buildProfile()
        buildVoice()
        add(Ui.primaryButton(this, "Save settings") {
            save(); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }, Ui.lp().apply { topMargin = dp(22) })
        buildExamples()
        add(Ui.text(this, "Rambo v${BuildConfig.VERSION_NAME}", 12f, Ui.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, 0)
        })
    }

    private fun buildTopBar() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.RED, Ui.RED_DARK)
            ).apply { shape = GradientDrawable.OVAL }
            addView(Ui.icon(this@MainActivity, R.drawable.ic_bolt, Color.WHITE, 16),
                FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        }
        bar.addView(logo, LinearLayout.LayoutParams(dp(30), dp(30)))
        bar.addView(Ui.text(this, "RAMBO", 18f, Ui.TEXT, Ui.BLACK, 0.22f).apply {
            setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pill = Ui.pill(this)
        bar.addView(pill)
        add(bar)

        greeting = Ui.text(this, "", 28f, Ui.TEXT, Ui.BOLD).apply { setPadding(dp(2), dp(26), 0, 0) }
        add(greeting)
        add(Ui.text(this, "Say “Oye Rambo” or tap the core.", 15f, Ui.MUTED).apply {
            setPadding(dp(2), dp(6), 0, 0)
        })
        updateGreeting()
    }

    private fun updateGreeting() {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (h) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
        val n = Prefs.get(this, "user_name", "").trim()
        greeting.text = if (n.isBlank()) "$part." else "$part,\n$n."
    }

    private fun buildHero() {
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = Ui.dpf(this@MainActivity, 260f)
                setGradientCenter(0.5f, 0.3f)
                colors = intArrayOf(Color.parseColor("#3D0A12"), Color.parseColor("#17080A"), Ui.SURFACE)
                cornerRadius = Ui.dpf(this@MainActivity, 28f)
                setStroke(1, Color.parseColor("#3A1A1F"))
            }
            setPadding(dp(16), dp(22), dp(16), dp(16))
        }
        val orb = OrbView(this).apply {
            setOnClickListener { save(); startActivity(Intent(this@MainActivity, AssistActivity::class.java)) }
        }
        hero.addView(orb, LinearLayout.LayoutParams(dp(210), dp(210)))
        hero.addView(Ui.text(this, "TAP TO TALK", 12f, Ui.RED, Ui.BOLD, 0.25f).apply {
            setPadding(0, dp(2), 0, dp(18))
        })

        // Wake word row
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@MainActivity, Color.parseColor("#CC0E0E11"), 18, Ui.STROKE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        row.addView(Ui.iconBadge(this, R.drawable.ic_wave))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        texts.addView(Ui.text(this, "Wake word", 16f, Ui.TEXT, Ui.BOLD))
        wakeSub = Ui.text(this, "", 13f, Ui.MUTED)
        texts.addView(wakeSub)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        wakeSwitch = Switch(this).apply {
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Ui.MUTED))
            trackTintList = ColorStateList(states, intArrayOf(Ui.RED, Ui.SURFACE2))
            setOnCheckedChangeListener { _, _ -> if (!ignoreSwitch) toggleWake() }
        }
        row.addView(wakeSwitch)
        hero.addView(row, Ui.lp())
        add(hero, Ui.lp().apply { topMargin = dp(22) })
    }

    private fun runTyped(t: String) {
        save()
        AssistActivity.typedCommand = t
        startActivity(Intent(this, AssistActivity::class.java))
    }

    private fun buildQuickCommands() {
        add(Ui.sectionLabel(this, "Quick commands"))
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val items = listOf(
            Triple(R.drawable.ic_alarm, "Alarm 7 AM", "kal subah 7 baje ka alarm laga do"),
            Triple(R.drawable.ic_music, "Play a song", "koi acha sa Pakistani gana chalao"),
            Triple(R.drawable.ic_flash, "Torch", "torch on karo"),
            Triple(R.drawable.ic_globe, "How far is Germany?", "Germany yahan se kitni door hai?"),
            Triple(R.drawable.ic_battery, "Battery", "battery kitni hai?"),
            Triple(R.drawable.ic_bell, "Remind me", "10 minute baad yaad dilana k paani peena hai")
        )
        items.forEach { (ic, label, cmd) ->
            row.addView(Ui.chip(this, ic, label) { runTyped(cmd) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                })
        }
        scroll.addView(row)
        add(scroll)
    }

    private fun buildTypeBox() {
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
        val send = FrameLayout(this).apply {
            background = Ui.pressable(this@MainActivity,
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.RED) }, 100)
            addView(Ui.icon(this@MainActivity, R.drawable.ic_send, Color.WHITE, 20),
                FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            setOnClickListener { sendTyped() }
        }
        box.addView(send, LinearLayout.LayoutParams(dp(46), dp(46)))
        add(box, Ui.lp().apply { topMargin = dp(12) })
    }

    private fun sendTyped() {
        val t = cmdEt.text.toString().trim()
        if (t.isNotEmpty()) {
            cmdEt.setText("")
            runTyped(t)
        }
    }

    private fun buildSetup() {
        val label = Ui.sectionLabel(this, "Phone setup", "")
        setupCount = label.findViewWithTag("right")
        add(label)
        setup = listOf(
            SetupItem(R.drawable.ic_mic, "Permissions", "Mic, contacts, calls, location, notifications",
                { runtimePerms().all { granted(it) } }, { requestPermissions(runtimePerms(), 1) }),
            SetupItem(R.drawable.ic_access, "WhatsApp send + Spotify play", "Accessibility → Rambo WhatsApp helper → ON",
                { RamboAccessibility.isEnabled(this) }, {
                    Toast.makeText(this, "Turn ON \"Rambo WhatsApp helper\"", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }),
            SetupItem(R.drawable.ic_lock, "Unlock restricted settings", "If Accessibility is greyed out: ⋮ → Allow restricted settings",
                { RamboAccessibility.isEnabled(this) }, {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }),
            SetupItem(R.drawable.ic_layers, "Pop up over other apps", "So “Oye Rambo” works from anywhere",
                { Settings.canDrawOverlays(this) }, {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }),
            SetupItem(R.drawable.ic_battery, "Keep Rambo awake", "Battery saver won’t stop him",
                { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }, {
                    try {
                        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }),
            SetupItem(R.drawable.ic_alarm, "Exact reminders", "Reminders ring right on time",
                { Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }, {
                    if (Build.VERSION.SDK_INT >= 31) {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    }
                })
        )
        val card = Ui.card(this)
        setup.forEachIndexed { i, item ->
            if (i > 0) card.addView(Ui.divider(this))
            card.addView(setupRow(item))
        }
        add(card)
    }

    private fun setupRow(item: SetupItem): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(12), dp(10), dp(12))
        background = Ui.pressable(this@MainActivity, Ui.rounded(this@MainActivity, Color.TRANSPARENT, 16), 16)
        val badge = Ui.iconBadge(this@MainActivity, item.icon)
        item.badge = badge
        addView(badge)
        val texts = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
        }
        texts.addView(Ui.text(this@MainActivity, item.title, 15f, Ui.TEXT, Ui.BOLD))
        texts.addView(Ui.text(this@MainActivity, item.sub, 12.5f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
        addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val status = FrameLayout(this@MainActivity)
        item.status = status
        addView(status, LinearLayout.LayoutParams(dp(28), dp(28)))
        setOnClickListener { item.fix() }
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

    private fun buildProfile() {
        add(Ui.sectionLabel(this, "Profile & brain"))
        val card = Ui.card(this).apply { setPadding(dp(10), dp(6), dp(10), dp(16)) }
        nameEt = Ui.input(this, "Your name", Prefs.get(this, "user_name", ""))
        field(card, R.drawable.ic_person, "Your name (Rambo calls you this)", nameEt, first = true)
        keyEt = Ui.input(this, "Paste Gemini key", Prefs.apiKey(this), secret = true)
        field(card, R.drawable.ic_key, "Gemini API key (the brain, free)", keyEt)
        card.addView(link("Get a free Gemini key →", "https://aistudio.google.com/apikey"))
        langSp = Ui.spinner(this, langs.map { it.second })
        langSp.setSelection(langs.indexOfFirst { it.first == Prefs.lang(this) }.coerceAtLeast(0))
        field(card, R.drawable.ic_globe, "Language you speak", langSp)
        musicSp = Ui.spinner(this, musics.map { it.second })
        musicSp.setSelection(musics.indexOfFirst { it.first == Prefs.musicApp(this) }.coerceAtLeast(0))
        field(card, R.drawable.ic_music, "Play songs on", musicSp)
        modelEt = Ui.input(this, Prefs.DEFAULT_MODEL, Prefs.model(this))
        field(card, R.drawable.ic_bolt, "AI model (leave as is)", modelEt)
        add(card)
    }

    private fun buildVoice() {
        add(Ui.sectionLabel(this, "Voice"))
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
        field(elevenBlock, R.drawable.ic_mic, "Real voice", elevenVoiceSp)
        elevenBlock.addView(Ui.ghostButton(this, "Load my ElevenLabs voices") { save(); loadElevenVoices(silent = false) },
            Ui.lp().apply { topMargin = dp(10); marginStart = dp(6); marginEnd = dp(6) })
        voiceIdEt = Ui.input(this, "Optional: paste a Voice ID", Prefs.get(this, "eleven_voice_manual", ""))
        field(elevenBlock, R.drawable.ic_edit, "Or Voice ID (ElevenLabs \u2192 voice \u2192 \u22EF \u2192 Copy voice ID)", voiceIdEt)
        elevenBlock.visibility = if (engine == "eleven") View.VISIBLE else View.GONE
        card.addView(elevenBlock)

        phoneVoiceSp = Ui.spinner(this, listOf("Loading voices…"))
        field(card, R.drawable.ic_chat, "Backup phone voice (used offline / when credits run out)", phoneVoiceSp)

        card.addView(Ui.ghostButton(this, "▶  Test voice") { testVoice() },
            Ui.lp().apply { topMargin = dp(14); marginStart = dp(6); marginEnd = dp(6) })
        voiceStatus = Ui.text(this, "", 13f, Ui.MUTED).apply {
            setPadding(dp(10), dp(12), dp(10), 0)
            setTextIsSelectable(true)
        }
        card.addView(voiceStatus)
        add(card)
    }

    private fun buildExamples() {
        add(Ui.sectionLabel(this, "Things you can say"))
        val card = Ui.card(this).apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
        listOf(
            "Kal subah 7 baje ka alarm laga do",
            "Aadhe ghante baad yaad dilana k chai band karni hai",
            "Atif Aslam ka gana chalao",
            "Instagram kholo",
            "WhatsApp pe Billa ko bolo k main aaj nahi aa raha",
            "Ammi ko call karo",
            "Torch on karo / volume full karo",
            "Germany yahan se kitni door hai?"
        ).forEach { s ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { runTyped(s) }
            }
            row.addView(View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.RED) }
            }, LinearLayout.LayoutParams(dp(6), dp(6)))
            row.addView(Ui.text(this, "“$s”", 14.5f, Ui.TEXT).apply { setPadding(dp(14), 0, 0, 0) })
            card.addView(row)
        }
        add(card)
    }

    // ------------------------------------------------------------------ logic

    private fun save() {
        if (!::nameEt.isInitialized) return
        Prefs.put(this, "user_name", nameEt.text.toString().trim())
        Prefs.put(this, "api_key", keyEt.text.toString().trim())
        Prefs.put(this, "eleven_key", elevenEt.text.toString().trim())
        Prefs.put(this, "model", modelEt.text.toString().trim().ifBlank { Prefs.DEFAULT_MODEL })
        Prefs.put(this, "lang", langs[langSp.selectedItemPosition.coerceIn(0, langs.size - 1)].first)
        Prefs.put(this, "music", musics[musicSp.selectedItemPosition.coerceIn(0, musics.size - 1)].first)
        Prefs.put(this, "gender", gender)
        Prefs.put(this, "voice_engine", engine)
        val pv = phoneVoiceSp.selectedItemPosition
        if (phoneVoices.isNotEmpty() && pv in phoneVoices.indices) Prefs.put(this, "voice", phoneVoices[pv].name)
        val ev = elevenVoiceSp.selectedItemPosition
        val manual = voiceIdEt.text.toString().trim()
        Prefs.put(this, "eleven_voice_manual", manual)
        if (manual.isNotBlank()) Prefs.put(this, "eleven_voice", manual)
        else if (elevenVoices.isNotEmpty() && ev in elevenVoices.indices) Prefs.put(this, "eleven_voice", elevenVoices[ev].id)
        Speaker.applyVoice()
        updateGreeting()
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
                    val tag = if (it.category == "premade") "  ·  free ✓" else "  ·  library"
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
        Toast.makeText(this, if (Eleven.enabled(this)) "Getting real voice…" else "Playing…", Toast.LENGTH_SHORT).show()
        val real = Eleven.enabled(this)
        voiceStatus.setTextColor(Ui.MUTED)
        voiceStatus.text = when {
            !real && Prefs.voiceEngine(this) == "eleven" -> "Real voice OFF: ElevenLabs key khali hai"
            !real -> "Phone voice chal rahi hai (Voice engine = Phone voice)"
            else -> "ElevenLabs se awaz mangwa raha hun\u2026  (voice: ${Prefs.elevenVoice(this).ifBlank { "auto" }})"
        }
        Speaker.say(this, roman, natural) {
            if (!real) return@say
            if (Speaker.lastRealOk) {
                voiceStatus.setTextColor(Ui.RED)
                voiceStatus.text = "\u2705 Real voice chal gayi (ElevenLabs, model ${Prefs.get(this, "eleven_model")})"
            } else {
                voiceStatus.setTextColor(Ui.TEXT)
                voiceStatus.text = "\u274C Real voice fail, backup chali.\n" + Speaker.lastRealError.ifBlank { "Wajah nahi mili" } +
                    "\n\nYeh text long-press karke copy kar sakte ho."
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
                main.postDelayed({ refresh() }, 300)
                return
            }
            Prefs.setWakeEnabled(this, true)
            WakeWordService.start(this)
        }
        main.postDelayed({ refresh() }, 700)
    }

    private fun refresh() {
        val on = WakeWordService.instance != null
        Ui.setPill(this, pill, on)
        ignoreSwitch = true
        wakeSwitch.isChecked = on
        ignoreSwitch = false
        wakeSub.text = if (on) "Listening for “Oye Rambo”" else "Off — turn on to use hands-free"

        var done = 0
        setup.forEach { item ->
            val ok = try { item.done() } catch (e: Exception) { false }
            if (ok) done++
            val s = item.status ?: return@forEach
            s.removeAllViews()
            if (ok) {
                s.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.RED) }
                s.addView(Ui.icon(this, R.drawable.ic_check, Color.WHITE, 16),
                    FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            } else {
                s.background = null
                s.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.MUTED, 22),
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }
        }
        setupCount.text = "$done / ${setup.size} DONE"
        setupCount.setTextColor(if (done == setup.size) Ui.RED else Ui.MUTED)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }
}
