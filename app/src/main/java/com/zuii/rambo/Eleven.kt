package com.zuii.rambo

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ElevenVoice(val id: String, val name: String, val gender: String, val category: String)

/** ElevenLabs: very human-sounding voices (free plan ~10 min of speech per month). */
object Eleven {
    private const val BASE = "https://api.elevenlabs.io/v1"
    private val models = listOf("eleven_flash_v2_5", "eleven_turbo_v2_5", "eleven_multilingual_v2")

    fun enabled(c: Context) = Prefs.voiceEngine(c) == "eleven" && Prefs.elevenKey(c).isNotBlank()

    /** Turns an ElevenLabs error into a short, clear Roman Urdu message. */
    fun explain(e: HttpError): String {
        val raw = e.body.replace(Regex("\\s+"), " ").take(160)
        return friendly(e) + "\n(HTTP ${e.code}: $raw)"
    }

    private fun friendly(e: HttpError): String {
        val b = e.body
        val status = try {
            val d = JSONObject(b).optJSONObject("detail")
            (d?.optString("status") ?: "") + " " + (d?.optString("message") ?: "")
        } catch (x: Exception) { b }
        val s = status.lowercase()
        return when {
            s.contains("free_users_not_allowed") || s.contains("library") ->
                "Yeh Voice Library ki awaz hai: free plan pe app mein nahi chalti. List se 'premade' awaz chuno (ya ElevenLabs Starter plan lo)"
            s.contains("missing_permissions") || s.contains("permission") ->
                "Key mein permission nahi: ElevenLabs pe key edit karo, 'Voices: Read' + 'Text to Speech' ON karo"
            s.contains("unusual_activity") || s.contains("unusual activity") ->
                "ElevenLabs ne free account rok diya (VPN band karo, ya naya account try karo)"
            s.contains("quota") || s.contains("credits") -> "ElevenLabs ke free credits khatam ho gaye"
            s.contains("invalid_api_key") || e.code == 401 -> "Key ghalat hai. Dobara copy karke paste karo (aage peeche space na ho)"
            else -> "ElevenLabs error ${e.code}: ${status.trim().take(120)}"
        }
    }

    /** Your ElevenLabs voices (premade + ones you added from the Voice Library). Girls first. */
    fun voices(c: Context): List<ElevenVoice> {
        val key = Prefs.elevenKey(c)
        if (key.isBlank()) return emptyList()
        val conn = URL("$BASE/voices").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.setRequestProperty("xi-api-key", key)
            val code = conn.responseCode
            if (code !in 200..299) throw HttpError(code, conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val arr = json.optJSONArray("voices") ?: return emptyList()
            val out = mutableListOf<ElevenVoice>()
            for (i in 0 until arr.length()) {
                val v = arr.getJSONObject(i)
                val gender = v.optJSONObject("labels")?.optString("gender", "") ?: ""
                out.add(ElevenVoice(v.optString("voice_id"), v.optString("name"), gender.lowercase(), v.optString("category", "")))
            }
            return out.sortedWith(compareBy({ if (it.gender == "female") 0 else 1 }, { it.name }))
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Turns text into an mp3 file + the exact timing of every letter (for lip-sync).
     * Throws on any problem (caller falls back to the phone voice).
     */
    fun synth(c: Context, text: String): Pair<File, List<VisKey>?> {
        val key = Prefs.elevenKey(c)
        var voice = Prefs.elevenVoice(c)
        if (voice.isBlank()) {
            voice = voices(c).firstOrNull()?.id ?: throw IllegalStateException("no ElevenLabs voices")
            Prefs.put(c, "eleven_voice", voice)
        }
        val hasDevanagari = text.any { it in 'ऀ'..'ॿ' }
        val tryModels = listOf(Prefs.get(c, "eleven_model")).filter { it.isNotBlank() } + models
        var last: Exception? = null
        for (m in tryModels.distinct()) {
            try {
                val f = request(c, key, voice, m, text, hasDevanagari)
                if (Prefs.get(c, "eleven_model") != m) Prefs.put(c, "eleven_model", m)
                return f
            } catch (e: HttpError) {
                last = e
                // 400/404/422 = this model isn't available -> try the next one. Anything else: give up.
                if (e.code !in listOf(400, 404, 422)) throw e
            }
        }
        throw last ?: IllegalStateException("ElevenLabs failed")
    }

    private fun request(c: Context, key: String, voice: String, model: String, text: String, hindi: Boolean): Pair<File, List<VisKey>?> {
        // Calm, steady delivery: "!" makes ElevenLabs voices shout, and low stability makes them over-act.
        val calm = text.replace("!", ".").replace("\u0964\u0964", "\u0964").trim()
        val body = JSONObject()
            .put("text", calm)
            .put("model_id", model)
            .put(
                "voice_settings", JSONObject()
                    .put("stability", 0.72)
                    .put("similarity_boost", 0.75)
                    .put("style", 0.0)
                    .put("use_speaker_boost", true)
            )
        if (hindi && model != "eleven_multilingual_v2") body.put("language_code", "hi")
        if (Prefs.get(c, "eleven_ts", "1") == "1") {
            try {
                return timed(c, key, voice, body)
            } catch (e: HttpError) {
                // timing endpoint not available for this key/model: remember, use the plain one
                if (e.code in listOf(404, 405, 422)) Prefs.put(c, "eleven_ts", "0") else throw e
            } catch (e: org.json.JSONException) {
                Prefs.put(c, "eleven_ts", "0")
            }
        }

        val conn = URL("$BASE/text-to-speech/$voice?output_format=mp3_44100_128").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 7000
            conn.readTimeout = 20000
            conn.doOutput = true
            conn.setRequestProperty("xi-api-key", key)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "audio/mpeg")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw HttpError(code, conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "")
            }
            val f = File(c.cacheDir, "rambo_voice_${System.nanoTime()}.mp3")
            conn.inputStream.use { input -> f.outputStream().use { input.copyTo(it) } }
            return f to null
        } finally {
            conn.disconnect()
        }
    }

    /** Same voice, but ElevenLabs also says when each letter is spoken -> the avatar's lips follow exactly. */
    private fun timed(c: Context, key: String, voice: String, body: JSONObject): Pair<File, List<VisKey>?> {
        val conn = URL("$BASE/text-to-speech/$voice/with-timestamps?output_format=mp3_44100_128").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 7000
            conn.readTimeout = 25000
            conn.doOutput = true
            conn.setRequestProperty("xi-api-key", key)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw HttpError(code, conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val audio = android.util.Base64.decode(json.getString("audio_base64"), android.util.Base64.DEFAULT)
            val f = File(c.cacheDir, "rambo_voice_${System.nanoTime()}.mp3")
            f.writeBytes(audio)
            val al = json.optJSONObject("alignment") ?: json.optJSONObject("normalized_alignment")
            val track = al?.let {
                val ch = it.getJSONArray("characters")
                val st = it.getJSONArray("character_start_times_seconds")
                val en = it.getJSONArray("character_end_times_seconds")
                Lips.track(
                    List(ch.length()) { i -> ch.getString(i) },
                    List(st.length()) { i -> st.getDouble(i) },
                    List(en.length()) { i -> en.getDouble(i) }
                )
            }
            return f to track
        } finally {
            conn.disconnect()
        }
    }
}
