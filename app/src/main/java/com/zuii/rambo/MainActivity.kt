package com.zuii.rambo

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** Setup screen: settings, permissions, start/stop "Oye Rambo". */
class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var list: LinearLayout
    private lateinit var keyEt: EditText
    private lateinit var nameEt: EditText
    private lateinit var modelEt: EditText
    private lateinit var testEt: EditText
    private lateinit var langSp: Spinner
    private lateinit var musicSp: Spinner
    private lateinit var genderSp: Spinner
    private lateinit var voiceSp: Spinner
    private var voiceOpts: List<VoiceOption> = emptyList()
    private lateinit var permBtn: Button
    private lateinit var accBtn: Button
    private lateinit var overlayBtn: Button
    private lateinit var batteryBtn: Button
    private lateinit var exactBtn: Button
    private lateinit var wakeBtn: Button

    private val langs = listOf(
        "en-IN" to "Urdu + English mix (Roman) - recommended",
        "ur-PK" to "Urdu (Pakistan)",
        "hi-IN" to "Hindi",
        "en-US" to "English only"
    )
    private val genders = listOf(
        "girl" to "Girl (larki ki awaz)",
        "boy" to "Boy (larke ki tarah baat kare)"
    )
    private val musics = listOf(
        "youtube" to "YouTube",
        "ytmusic" to "YouTube Music",
        "spotify" to "Spotify"
    )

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

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        if (Prefs.wakeEnabled(this) && granted(Manifest.permission.RECORD_AUDIO) && WakeWordService.instance == null) {
            WakeWordService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (voiceOpts.isEmpty()) loadVoices()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    // ---------- UI helpers ----------
    private fun text(t: String, size: Float = 14f, color: String = "#C9CAD3", bold: Boolean = false, top: Int = 6): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(top), 0, dp(2))
        }.also { list.addView(it) }

    private fun section(t: String) = text(t, 13f, "#00E5FF", bold = true, top = 22)

    private fun input(hint: String, value: String, secret: Boolean = false): EditText =
        EditText(this).apply {
            this.hint = hint
            setText(value)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 15f
            setSingleLine(true)
            inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT
        }.also { list.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }

    private fun button(t: String, primary: Boolean = false, onClick: () -> Unit): Button =
        Button(this).apply {
            text = t
            isAllCaps = false
            textSize = 15f
            setTextColor(if (primary) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor(if (primary) "#00E5FF" else "#22222E"))
            }
            setOnClickListener { onClick() }
        }.also {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
            lp.topMargin = dp(8)
            list.addView(it, lp)
        }

    private fun spinner(items: List<Pair<String, String>>, current: String): Spinner =
        Spinner(this).apply {
            val ad = object : ArrayAdapter<String>(this@MainActivity, android.R.layout.simple_spinner_item, items.map { it.second }) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    super.getView(position, convertView, parent).also { (it as? TextView)?.setTextColor(Color.WHITE) }
            }
            ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            adapter = ad
            setSelection(items.indexOfFirst { it.first == current }.coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {}
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }.also { list.addView(it) }

    // ---------- Screen ----------
    private fun buildUi() {
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(40))
        }
        scroll.addView(list)
        setContentView(scroll)

        text("Rambo", 34f, "#FFFFFF", bold = true, top = 0)
        text("Your sasta Jarvis. Say \"Oye Rambo\", wait for the beep, then give your command.", 14f)

        button("Talk to Rambo now", primary = true) {
            save(); startActivity(Intent(this, AssistActivity::class.java))
        }
        wakeBtn = button("Start \"Oye Rambo\" listening") { toggleWake() }

        section("1. YOUR SETTINGS")
        text("Your name (Rambo will call you this)", 12f)
        nameEt = input("e.g. Hummal", Prefs.get(this, "user_name", ""))
        text("Gemini API key (free from aistudio.google.com/apikey)", 12f)
        keyEt = input("Paste key here", Prefs.apiKey(this), secret = true)
        button("Get a free Gemini key") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        }
        text("Language you speak", 12f)
        langSp = spinner(langs, Prefs.lang(this))
        text("Play songs on", 12f)
        musicSp = spinner(musics, Prefs.musicApp(this))
        text("Rambo talks as a", 12f)
        genderSp = spinner(genders, Prefs.get(this, "gender", "girl"))
        text("Rambo's voice (try each with Test voice, \"natural, online\" ones sound most real)", 12f)
        voiceSp = spinner(listOf("" to "Loading voices..."), "")
        button("Test voice") { testVoice() }
        text("No Hindi/Urdu voices? Phone Settings > search \"Text-to-speech\" > Preferred engine: Speech Services by Google > \u2699 > Install voice data > Hindi (and Urdu).", 12f, "#9CA3AF")
        text("AI model (leave as is unless it stops working)", 12f)
        modelEt = input(Prefs.DEFAULT_MODEL, Prefs.model(this))
        button("Save settings", primary = true) {
            save(); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }

        section("2. ONE-TIME PHONE SETUP (do all)")
        permBtn = button("Allow permissions") { requestPermissions(runtimePerms(), 1) }
        accBtn = button("Turn on Accessibility (WhatsApp auto-send)") {
            Toast.makeText(this, "Find \"Rambo WhatsApp helper\" (maybe under Installed apps) and turn it ON", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        text("Greyed out / \"Restricted setting\"? Tap below -> top-right ⋮ -> \"Allow restricted settings\", then try again.", 12f, "#9CA3AF")
        button("Open Rambo app info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        overlayBtn = button("Allow \"Display over other apps\"") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        batteryBtn = button("Don't let battery saver kill Rambo") {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        exactBtn = button("Allow exact reminders") {
            if (Build.VERSION.SDK_INT >= 31) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }

        section("3. TEST BY TYPING")
        testEt = input("e.g. kal subah 7 baje alarm laga do", "")
        button("Run command") {
            val t = testEt.text.toString().trim()
            if (t.isNotEmpty()) {
                save()
                AssistActivity.typedCommand = t
                startActivity(Intent(this, AssistActivity::class.java))
            }
        }

        section("THINGS YOU CAN SAY")
        text(
            "• Kal subah 7 baje ka alarm laga do\n" +
                "• 10 minute ka timer lagao\n" +
                "• Aadhe ghante baad yaad dilana k chai band karni hai\n" +
                "• Atif Aslam ka Tajdar-e-Haram chalao\n" +
                "• Instagram kholo\n" +
                "• WhatsApp pe Billa ko bolo k main aaj nahi aa raha\n" +
                "• Ammi ko call karo\n" +
                "• Torch on karo / volume full karo\n" +
                "• Germany yahan se kitni door hai?\n" +
                "• Battery kitni hai?",
            14f, "#E5E7EB"
        )
        text("Tip: you can also set Rambo as your phone's Digital assistant app (Settings > Apps > Default apps) so holding the home button opens it.", 12f, "#9CA3AF", top = 16)
    }

    private fun save() {
        Prefs.put(this, "user_name", nameEt.text.toString().trim())
        Prefs.put(this, "api_key", keyEt.text.toString().trim())
        Prefs.put(this, "model", modelEt.text.toString().trim().ifBlank { Prefs.DEFAULT_MODEL })
        Prefs.put(this, "lang", langs[langSp.selectedItemPosition.coerceIn(0, langs.size - 1)].first)
        Prefs.put(this, "music", musics[musicSp.selectedItemPosition.coerceIn(0, musics.size - 1)].first)
        Prefs.put(this, "gender", genders[genderSp.selectedItemPosition.coerceIn(0, genders.size - 1)].first)
        val vi = voiceSp.selectedItemPosition
        if (voiceOpts.isNotEmpty() && vi in voiceOpts.indices) {
            Prefs.put(this, "voice", voiceOpts[vi].name)
        }
        Speaker.applyVoice()
    }

    private fun loadVoices(tries: Int = 0) {
        if (!Speaker.isReady()) {
            if (tries < 20) main.postDelayed({ loadVoices(tries + 1) }, 500)
            return
        }
        voiceOpts = Speaker.voiceOptions()
        val labels = if (voiceOpts.isEmpty()) listOf("Default voice") else voiceOpts.map { it.label }
        val ad = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                super.getView(position, convertView, parent).also { (it as? TextView)?.setTextColor(Color.WHITE) }
        }
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        voiceSp.adapter = ad
        val saved = Prefs.voice(this)
        var idx = voiceOpts.indexOfFirst { it.name == saved }
        if (idx < 0) idx = 0   // list is sorted best-first, so 0 = most natural Hindi/Urdu voice
        voiceSp.setSelection(idx)
    }

    private fun testVoice() {
        save()
        val name = Prefs.userName(this)
        val girl = Prefs.isGirl(this)
        val line = when (Speaker.lang) {
            "hi" -> if (girl) "अस्सलाम ओ अलैकुम $name! मैं रैम्बो हूँ। बताइए, आज मैं आपकी क्या मदद कर सकती हूँ?"
                    else "अस्सलाम ओ अलैकुम $name! मैं रैम्बो हूँ। बताइए, आज मैं आपकी क्या मदद कर सकता हूँ?"
            "ur" -> if (girl) "السلام علیکم $name! میں ریمبو ہوں۔ بتائیے، آج میں آپ کی کیا مدد کر سکتی ہوں؟"
                    else "السلام علیکم $name! میں ریمبو ہوں۔ بتائیے، آج میں آپ کی کیا مدد کر سکتا ہوں؟"
            else -> "Assalam o Alaikum $name! Main Rambo hun. Batao, aaj main aap ki kya madad kar ${G.sakta(this)} hun?"
        }
        Speaker.speak(line)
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
                Toast.makeText(this, "Allow microphone first", Toast.LENGTH_SHORT).show()
                return
            }
            Prefs.setWakeEnabled(this, true)
            WakeWordService.start(this)
        }
        main.postDelayed({ refresh() }, 600)
    }

    private fun mark(b: Button, done: Boolean, todo: String, ok: String) {
        b.text = if (done) "✅  $ok" else todo
    }

    private fun refresh() {
        mark(permBtn, runtimePerms().all { granted(it) }, "Allow permissions", "Permissions allowed")
        mark(accBtn, RamboAccessibility.isEnabled(this), "Turn on Accessibility (WhatsApp auto-send)", "Accessibility on")
        mark(overlayBtn, Settings.canDrawOverlays(this), "Allow \"Display over other apps\"", "Display over apps allowed")
        val pm = getSystemService(PowerManager::class.java)
        mark(batteryBtn, pm.isIgnoringBatteryOptimizations(packageName), "Don't let battery saver kill Rambo", "Battery saver won't kill Rambo")
        val exactOk = Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        mark(exactBtn, exactOk, "Allow exact reminders", "Exact reminders allowed")
        wakeBtn.text = if (WakeWordService.instance != null) "🟢  Listening for \"Oye Rambo\" (tap to stop)"
        else "Start \"Oye Rambo\" listening"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }
}
