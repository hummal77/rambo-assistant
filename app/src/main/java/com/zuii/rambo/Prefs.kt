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
}

/** Urdu verbs change with gender: "kar raha hun" (boy) vs "kar rahi hun" (girl). */
object G {
    fun raha(c: Context) = if (Prefs.isGirl(c)) "rahi" else "raha"
    fun dunga(c: Context) = if (Prefs.isGirl(c)) "dungi" else "dunga"
    fun sakta(c: Context) = if (Prefs.isGirl(c)) "sakti" else "sakta"
}
