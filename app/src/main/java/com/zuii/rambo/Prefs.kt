package com.zuii.rambo

import android.content.Context

/** All of Rambo's settings, saved on the phone only. */
object Prefs {
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

    private fun sp(c: Context) = c.getSharedPreferences("rambo", Context.MODE_PRIVATE)

    fun get(c: Context, k: String, d: String = ""): String = sp(c).getString(k, d) ?: d
    fun put(c: Context, k: String, v: String) = sp(c).edit().putString(k, v).apply()
    fun getBool(c: Context, k: String, d: Boolean = false) = sp(c).getBoolean(k, d)
    fun putBool(c: Context, k: String, v: Boolean) = sp(c).edit().putBoolean(k, v).apply()

    fun apiKey(c: Context) = get(c, "api_key").trim()
    fun userName(c: Context) = get(c, "user_name", "Boss").trim().ifBlank { "Boss" }
    fun model(c: Context) = get(c, "model", DEFAULT_MODEL).trim().ifBlank { DEFAULT_MODEL }
    fun lang(c: Context) = get(c, "lang", "en-IN")
    fun musicApp(c: Context) = get(c, "music", "youtube")
    fun countryCode(c: Context) = get(c, "cc", "92").filter { it.isDigit() }.ifBlank { "92" }
    fun wakeEnabled(c: Context) = getBool(c, "wake", false)
    fun setWakeEnabled(c: Context, v: Boolean) = putBool(c, "wake", v)

    /** TTS voice name chosen in settings ("" = pick the best Hindi/Urdu voice automatically). */
    fun voice(c: Context) = get(c, "voice", "")
    /** Rambo talks as a girl by default (feminine Urdu verbs: "kar rahi hun"). */
    fun isGirl(c: Context) = get(c, "gender", "girl") == "girl"

    /** "eleven" = ElevenLabs real voice (falls back to phone voice), "phone" = Android voice only. */
    fun voiceEngine(c: Context) = get(c, "voice_engine", "eleven")
    fun elevenKey(c: Context) = get(c, "eleven_key").trim()
    fun elevenVoice(c: Context) = get(c, "eleven_voice")

    // ---- v2 features (all on by default except the morning briefing)
    fun city(c: Context) = get(c, "city").trim()
    fun groqKey(c: Context) = get(c, "groq_key").trim()
    fun conversation(c: Context) = getBool(c, "f_conv", true)
    /** Speak new messages by itself? Off by default: Rambo tells only when asked ("kiska msg aya?"). */
    fun announce(c: Context) = getBool(c, "f_announce", false)
    fun namazOn(c: Context) = getBool(c, "f_namaz", true)
    fun namazBefore(c: Context) = (get(c, "namaz_before", "10").toIntOrNull() ?: 10).coerceIn(0, 60)
    fun briefOn(c: Context) = getBool(c, "f_brief", false)
    fun briefHour(c: Context) = (get(c, "brief_hour", "8").toIntOrNull() ?: 8).coerceIn(4, 12)
    fun batteryAlerts(c: Context) = getBool(c, "f_battery", true)
    /** Wake word sensitivity: "strict", "normal" or "sensitive". */
    fun wakeSens(c: Context) = get(c, "wake_sens", "normal")

    // ---- v3
    fun theme(c: Context) = get(c, "theme", "crimson")
    fun persona(c: Context) = get(c, "persona", "dost")
    fun translatorLang(c: Context) = get(c, "translator", "")       // "" = off
    fun busyOn(c: Context) = getBool(c, "busy", false)
    fun busyMsg(c: Context) = get(c, "busy_msg", "").ifBlank { "Abhi busy hun, thori der mein reply karta hun." }
    fun callAnnounce(c: Context) = getBool(c, "f_calls", true)
    fun bubbleOn(c: Context) = getBool(c, "f_bubble", false)
    fun appLock(c: Context) = getBool(c, "f_lock", false)
    fun sosContacts(c: Context) = get(c, "sos_contacts", "")
}

/** Urdu verbs change with gender: "kar raha hun" (boy) vs "kar rahi hun" (girl). */
object G {
    fun raha(c: Context) = if (Prefs.isGirl(c)) "rahi" else "raha"
    fun dunga(c: Context) = if (Prefs.isGirl(c)) "dungi" else "dunga"
    fun sakta(c: Context) = if (Prefs.isGirl(c)) "sakti" else "sakta"
}
