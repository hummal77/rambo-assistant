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
}
