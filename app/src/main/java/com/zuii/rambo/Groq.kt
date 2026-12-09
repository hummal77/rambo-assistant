package com.zuii.rambo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Backup brain: Groq's free API (very fast Llama / open models). Used when Gemini fails or hits its limit. */
object Groq {
    private val models = listOf("llama-3.3-70b-versatile", "openai/gpt-oss-120b", "llama-3.1-8b-instant")

    fun call(c: Context, key: String, system: String, history: List<Pair<String, String>>, text: String): String {
        val tryModels = (listOf(Prefs.get(c, "groq_model")) + models).filter { it.isNotBlank() }.distinct()
        var last: Exception? = null
        for (m in tryModels) {
            try {
                val out = request(key, m, system, history, text)
                if (Prefs.get(c, "groq_model") != m) Prefs.put(c, "groq_model", m)
                return out
            } catch (e: HttpError) {
                last = e
                if (e.code == 401) throw e
            }
        }
        throw last ?: IllegalStateException("Groq failed")
    }

    private fun request(key: String, model: String, system: String, history: List<Pair<String, String>>, text: String): String {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system))
        for ((u, a) in history) {
            msgs.put(JSONObject().put("role", "user").put("content", u))
            msgs.put(JSONObject().put("role", "assistant").put("content", a))
        }
        msgs.put(JSONObject().put("role", "user").put("content", text))
        val body = JSONObject()
            .put("model", model)
            .put("messages", msgs)
            .put("temperature", 0.3)
            .put("response_format", JSONObject().put("type", "json_object"))

        val conn = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 7000
            conn.readTimeout = 20000
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $key")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw HttpError(code, resp)
            return JSONObject(resp).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").optString("content", "")
        } finally {
            conn.disconnect()
        }
    }
}
