package com.zuii.rambo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One thing Rambo should do, as decided by the brain. */
class Command(val json: JSONObject) {
    val action: String get() = json.optString("action", "answer").trim().lowercase()
    val reply: String get() = json.optString("reply", "").trim()
    val listenAgain: Boolean get() = json.optBoolean("listen_again", false)
    fun s(k: String): String = json.optString(k, "").trim()
    fun i(k: String, d: Int): Int = json.optInt(k, d)

    companion object {
        fun say(text: String, listenAgain: Boolean = false) = Command(
            JSONObject().put("action", "answer").put("reply", text).put("listen_again", listenAgain)
        )
    }
}

class HttpError(val code: Int, val body: String) : Exception("HTTP $code")

/** The brain: sends what you said to Gemini (free tier) and gets back an action as JSON. */
object Brain {
    private val history = ArrayDeque<Pair<String, String>>() // (user text, model json)

    fun think(c: Context, text: String): Command {
        val key = Prefs.apiKey(c)
        val groq = Prefs.groqKey(c)
        if (key.isBlank() && groq.isBlank()) {
            return LocalParser.parse(text)
                ?: Command.say("Pehle Rambo app ki settings mein Gemini API key daal do, phir main sab kuch kar ${G.sakta(c)} hun.")
        }
        val system = systemPrompt(c, text)
        var lastErr = ""
        if (key.isNotBlank()) {
            // The model that worked last time goes first, so we don't waste time on models that fail.
            val models = listOf(Prefs.get(c, "working_model"), Prefs.model(c), "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-2.5-flash-lite", "gemini-3.5-flash", "gemini-2.5-flash")
                .filter { it.isNotBlank() }.distinct()
            for (m in models) {
                try {
                    val raw = callGemini(key, m, system, text)
                    val obj = extractJson(raw)
                    remember(text, obj.toString())
                    if (Prefs.get(c, "working_model") != m) Prefs.put(c, "working_model", m)
                    return Command(obj)
                } catch (e: HttpError) {
                    val b = e.body
                    if (b.contains("API_KEY_INVALID") || b.contains("API key not valid") || e.code == 401) {
                        lastErr = "Gemini key galat"
                        break
                    }
                    lastErr = "HTTP ${e.code}"
                    if (Prefs.get(c, "working_model") == m) Prefs.put(c, "working_model", "")
                    // 404 = model name not available, 429 = free limit hit, 5xx = busy -> try next model
                } catch (e: IOException) {
                    lastErr = "internet"
                    break
                } catch (e: Exception) {
                    lastErr = e.message ?: e.javaClass.simpleName
                }
            }
        }
        // Backup brain: Groq (free), if a key is set
        if (groq.isNotBlank() && lastErr != "internet") {
            try {
                val obj = extractJson(Groq.call(c, groq, system, history.toList(), text))
                remember(text, obj.toString())
                return Command(obj)
            } catch (e: Exception) {
                lastErr += " / Groq: " + (if (e is HttpError) "HTTP ${e.code}" else (e.message ?: "error"))
            }
        }
        if (lastErr == "internet") {
            return LocalParser.parse(text)
                ?: Command.say("Internet nahi chal raha. Simple kaam jaise alarm, torch, app kholna main phir bhi kar ${G.sakta(c)} hun.")
        }
        if (lastErr == "Gemini key galat") {
            return Command.say("Gemini API key galat lag rahi hai. Rambo app mein key check karo.")
        }
        return LocalParser.parse(text)
            ?: Command.say("Abhi dimagh connect nahi ho raha ($lastErr). Thori der baad try karo.")
    }

    private fun remember(user: String, model: String) {
        history.addLast(user to model)
        while (history.size > 4) history.removeFirst()
    }

    private fun systemPrompt(c: Context, userText: String): String {
        val name = Prefs.userName(c)
        val now = SimpleDateFormat("EEEE, yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val tz = TimeZone.getDefault().id
        val where = Where.describe(c)
        val battery = try { Device.batteryPercent(c) } catch (e: Exception) { -1 }
        val girl = Prefs.isGirl(c)
        val gender = if (girl) {
            "Rambo speaks as a GIRL: always use feminine Urdu verb forms for yourself (main kar rahi hun, laga deti hun, bata dungi, kar sakti hun)."
        } else {
            "Rambo speaks as a boy: use masculine Urdu verb forms for yourself (main kar raha hun, laga deta hun, bata dunga)."
        }
        val speakRule = when (Speaker.scriptLang(c)) {
            "hi" -> "Also add \"speak\": the SAME reply written in Devanagari (Hindi script) so a Hindi voice can read it naturally. Use everyday Urdu/Hindustani words (not heavy Sanskrit Hindi). Keep English words and names as they are said, e.g. \"अलार्म\", \"WhatsApp\" -> \"व्हाट्सऐप\". Digits are fine."
            "ur" -> "Also add \"speak\": the SAME reply written in Urdu script so an Urdu voice can read it naturally."
            else -> ""
        }
        return """
You are Rambo, a smart, friendly voice assistant living on $name's Android phone (a cheap Jarvis).
$name speaks Urdu/Hindi mixed with English. The text you get is a speech transcript and may be in Roman Urdu, Urdu script, Hindi (Devanagari) or English, with recognition mistakes. Understand all of them.

Pick exactly ONE action and reply with ONLY a JSON object (no markdown, no code fences).
Always include "action" and "reply". Add only the fields that action needs.

Actions:
- "set_alarm": "hour" (0-23), "minute" (0-59), optional "label". "subah 7 baje" -> 7:00, "shaam 5" -> 17:00, "raat 10" -> 22:00, "dopahar 2" -> 14:00. If am/pm is unclear choose the next time that makes sense from now.
- "set_timer": "seconds".
- "set_reminder": "text" (what to remind, short) and EITHER "remind_in_seconds" (for "10 minute baad") OR "remind_at" as local time "YYYY-MM-DDTHH:mm" computed from the current time below.
- "play_music": "query" = song / artist in English letters, as you would type into YouTube (e.g. "Pasoori Ali Sethi").
- "open_app": "app" = the app's name as shown on the phone, in English (e.g. "WhatsApp", "Camera", "Instagram", "Calculator", "Settings").
- "whatsapp_message": "contact" = name in English letters as it is probably saved (e.g. "Billa", "Ammi", "Abu"), "message" = the exact text to send, written from $name's point of view in the same language style he used (Roman Urdu if he spoke Urdu). Turn indirect speech into the message itself: "Billa ko bolo k main aaj nahi aa raha" -> message "Main aaj nahi aa raha".
- "call": "contact".
- "flashlight": "state" = "on" or "off".
- "volume": "state" = "up", "down", "max", "mute" or "set" (with "level" 0-100).
- "stop": he says stop / cancel / bas / kuch nahi / chup.
- "media": "control" = "next", "previous", "pause" or "play" (agla gaana, pichla, ruko, dobara chalao).
- "screenshot": take a screenshot.   - "lock_phone": lock the phone.
- "navigate": "destination" = place in English letters (e.g. "Lahore", "Emporium Mall Lahore", "nearest petrol pump").
- "open_settings": "panel" = wifi, bluetooth, internet, hotspot, location, display, sound, battery, airplane or storage.
- "brightness": "state" = "up", "down", "max", "min", "auto" or "set" (with "level" 0-100).
- "find_phone": "Rambo kahan ho", "mera phone dhoondo" (phone rings loudly).
- "missed_calls": who called / missed calls.
- "read_messages": read new messages; optional "contact" to only read one person's messages.
- "reply_message": "contact" (empty = the last person who messaged), "message" = the reply text from his point of view.
- "remember": "fact" = the thing to remember, written as a clear short note in his words (e.g. "Bike ki chabi drawer mein hai").
- "forget": "fact" = words of the note to delete.
- "add_todo": "task".   - "done_todo": "task" (mark it done).
- For a morning briefing / "aaj ka din kaisa hai": use "answer" and cover weather, next namaz, open tasks and reminders from the info below.
- "answer": questions, facts, maths, distances, jokes, advice, chit-chat, anything else. Put the full answer in "reply".

"reply" is what Rambo says out loud in a calm, warm, friendly tone (no exclamation marks, no shouting, no ALL CAPS): short and natural (1-2 short sentences for actions, up to 4 for answers), in Roman Urdu mixed with simple English, Latin letters ONLY (no Urdu/Hindi script, no emojis, no markdown, no lists). Sometimes call him "$name". Write numbers as digits.
For distance questions use his location below and give the approximate straight-line distance in km (and roughly how long by air if useful).
$gender
$speakRule
Set "listen_again": true ONLY if you asked him a question and need his answer (e.g. missing time or missing message).

Current local time: $now ($tz)
His location: $where
Phone battery: ${if (battery >= 0) "$battery%" else "unknown"}
${Feeds.contextFor(c, userText)}${Memory.contextFor(c)}
If something he asks is in the info above (weather, namaz, dollar, news, his notes, tasks), answer from it. Never invent live numbers you don't have.
""".trim()
    }

    private fun callGemini(key: String, model: String, system: String, text: String): String {
        val contents = JSONArray()
        for ((u, m) in history) {
            contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", u))))
            contents.put(JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", m))))
        }
        contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text))))

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json").put("temperature", 0.3)
            )

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 7000
            conn.readTimeout = 20000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw HttpError(code, resp)

            val root = JSONObject(resp)
            val parts = root.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                if (p.optBoolean("thought", false)) continue
                sb.append(p.optString("text", ""))
            }
            return sb.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun extractJson(raw: String): JSONObject {
        val s = raw.replace("```json", "").replace("```", "").trim()
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start < 0 || end <= start) return JSONObject().put("action", "answer").put("reply", s.take(400))
        return JSONObject(s.substring(start, end + 1))
    }
}

/** Tiny offline fallback for basic commands when there is no internet / no API key. */
object LocalParser {
    // "play / bajao / sunao" always mean music; "chalao / lagao" only when a song word is there too
    // (so "torch chalao" or "Instagram chalao" don't turn into songs).
    private val strongVerb = Regex("\\b(play|bajao|baja|sunao|suna)\\b")
    private val weakVerb = Regex("\\b(chalao|chala|chalado|lagao|laga)\\b")
    private val songWord = Regex("\\b(song|songs|gana|gaana|gaane|gane|music|naat|qawwali|nasheed|track)\\b")
    private val otherIntent = Regex("\\b(whatsapp|msg|message|bolo|bol|call|alarm|timer|yaad|remind|video|torch|flash|light|volume|kholo|open)\\b")
    private val filler = setOf(
        "oye", "oy", "hey", "rambo", "play", "chalao", "chala", "chalado", "do", "de", "dein", "bajao", "baja",
        "sunao", "suna", "lagao", "laga", "song", "songs", "gana", "gaana", "gaane", "gane", "music", "ka", "ki", "ke",
        "wala", "wali", "koi", "spotify", "pe", "par", "on", "mujhe", "zara", "please", "plz", "karo", "kar", "ek",
        "acha", "achha", "sa", "mera", "meri", "hai", "the", "a", "me", "mein", "per", "youtube"
    )

    /** Instant phone commands without the internet: next/pause song, "kahan ho". */
    fun quick(text: String): Command? {
        val t = text.lowercase()
        val music = Regex("\\b(song|gana|gaana|gaane|music|track)\\b").containsMatchIn(t)
        fun media(ctrl: String) = Command(JSONObject().put("action", "media").put("control", ctrl).put("reply", ""))
        if (Regex("\\b(next|agla|agle)\\b").containsMatchIn(t) && (music || t.split(" ").size <= 3)) return media("next")
        if (Regex("\\b(previous|pichla|pichle|peechay)\\b").containsMatchIn(t) && (music || t.split(" ").size <= 3)) return media("previous")
        if (Regex("\\b(pause)\\b").containsMatchIn(t) || (music && Regex("\\b(ruko|roko|rok|band|stop)\\b").containsMatchIn(t))) return media("pause")
        if (Regex("\\b(resume)\\b").containsMatchIn(t)) return media("play")
        val bare = t.trim().trimEnd('?', '.', '!')
        if (Regex("\\b(kahan|kidhar) (ho|hai|hain)\\b").containsMatchIn(t) &&
            (t.contains("rambo") || t.contains("phone") || bare in setOf("kahan ho", "kidhar ho", "kahan ho tum", "tum kahan ho")))
            return Command(JSONObject().put("action", "find_phone").put("reply", ""))
        return quickMusic(text)
    }

    /** "Atif Aslam ka Tajdar e Haram chalao" -> play instantly, no AI round-trip. */
    fun quickMusic(text: String): Command? {
        val t = text.lowercase()
        val isMusic = strongVerb.containsMatchIn(t) || (weakVerb.containsMatchIn(t) && songWord.containsMatchIn(t))
        if (!isMusic || otherIntent.containsMatchIn(t)) return null
        val q = t.replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(Regex("\\s+"))
            .filter { it.isNotBlank() && it !in filler }.joinToString(" ").trim()
        if (q.length < 2) return null
        return Command(JSONObject().put("action", "play_music").put("query", q).put("reply", "\u25B6  $q"))
    }

    private val timeRe = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|baje|bje)?")

    fun parse(text: String): Command? {
        val t = text.lowercase()
        if (t.contains("alarm")) {
            val m = timeRe.find(t) ?: return null
            var h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val pm = m.groupValues[3] == "pm" || t.contains("shaam") || t.contains("sham") ||
                (t.contains("raat") && h in 6..11) || t.contains("dopahar") && h in 1..5
            if (pm && h < 12) h += 12
            if (h > 23 || min > 59) return null
            return Command(JSONObject().put("action", "set_alarm").put("hour", h).put("minute", min)
                .put("reply", "Alarm laga diya ${"%02d:%02d".format(h, min)} ka."))
        }
        if (t.contains("timer")) {
            val m = Regex("(\\d+)\\s*(sec|second|min|minute|mint|ghant|hour)").find(t) ?: return null
            val n = m.groupValues[1].toInt()
            val unit = m.groupValues[2]
            val secs = when {
                unit.startsWith("sec") -> n
                unit.startsWith("ghant") || unit.startsWith("hour") -> n * 3600
                else -> n * 60
            }
            return Command(JSONObject().put("action", "set_timer").put("seconds", secs).put("reply", "Timer laga diya."))
        }
        if (t.contains("torch") || t.contains("flash")) {
            val off = listOf("off", "band", "bujha").any { t.contains(it) }
            return Command(JSONObject().put("action", "flashlight").put("state", if (off) "off" else "on").put("reply", ""))
        }
        val stop = setOf("oye", "rambo", "open", "kholo", "khol", "do", "karo", "kar", "app", "ko", "zara", "please", "play", "chalao", "chala", "bajao", "lagao", "sunao", "song", "gana", "gaana", "music")
        fun strip(): String = t.split(Regex("\\s+")).filter { it !in stop }.joinToString(" ").trim()
        if (Regex("\\b(open|kholo|khol)\\b").containsMatchIn(t)) {
            val app = strip()
            if (app.isNotBlank()) return Command(JSONObject().put("action", "open_app").put("app", app).put("reply", ""))
        }
        if (Regex("\\b(play|chalao|bajao|sunao|lagao)\\b").containsMatchIn(t)) {
            val q = strip()
            if (q.isNotBlank()) return Command(JSONObject().put("action", "play_music").put("query", q).put("reply", ""))
        }
        return null
    }
}
