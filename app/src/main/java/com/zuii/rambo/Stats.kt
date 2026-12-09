package com.zuii.rambo

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DayStat(val label: String, val count: Int)

/** Counts what you do with Rambo, for the weekly dashboard. Stays on the phone. */
object Stats {
    private val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    private fun load(c: Context): JSONObject = try { JSONObject(Prefs.get(c, "stats", "{}")) } catch (e: Exception) { JSONObject() }

    fun log(c: Context, action: String) {
        val all = load(c)
        val key = dayFmt.format(Date())
        val day = all.optJSONObject(key) ?: JSONObject()
        day.put("n", day.optInt("n") + 1)
        val acts = day.optJSONObject("a") ?: JSONObject()
        acts.put(action, acts.optInt(action) + 1)
        day.put("a", acts)
        all.put(key, day)
        // keep ~5 weeks
        val keys = all.keys().asSequence().toList().sorted()
        if (keys.size > 35) keys.take(keys.size - 35).forEach { all.remove(it) }
        Prefs.put(c, "stats", all.toString())
    }

    /** Last 7 days, oldest first. */
    fun week(c: Context): List<DayStat> {
        val all = load(c)
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -6) }
        val lbl = SimpleDateFormat("EEE", Locale.US)
        return (0 until 7).map {
            val d = cal.time
            val st = DayStat(lbl.format(d).take(2), all.optJSONObject(dayFmt.format(d))?.optInt("n") ?: 0)
            cal.add(Calendar.DAY_OF_YEAR, 1)
            st
        }
    }

    /** Most used kinds of commands this week. */
    fun topActions(c: Context, max: Int = 3): List<Pair<String, Int>> {
        val all = load(c)
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -6) }
        val sum = HashMap<String, Int>()
        repeat(7) {
            all.optJSONObject(dayFmt.format(cal.time))?.optJSONObject("a")?.let { a ->
                a.keys().forEach { k -> sum[k] = (sum[k] ?: 0) + a.optInt(k) }
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return sum.entries.sortedByDescending { it.value }.take(max).map { it.key to it.value }
    }

    /** Days in a row (ending today or yesterday) that you used Rambo. */
    fun streak(c: Context): Int {
        val all = load(c)
        val cal = Calendar.getInstance()
        if ((all.optJSONObject(dayFmt.format(cal.time))?.optInt("n") ?: 0) == 0) cal.add(Calendar.DAY_OF_YEAR, -1)
        var n = 0
        while ((all.optJSONObject(dayFmt.format(cal.time))?.optInt("n") ?: 0) > 0 && n < 400) {
            n++
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return n
    }

    fun nice(action: String): String = when (action) {
        "answer" -> "Questions"
        "play_music", "media" -> "Music"
        "set_alarm", "set_timer", "set_reminder" -> "Alarms & reminders"
        "whatsapp_message", "reply_message", "read_messages" -> "Messages"
        "open_app" -> "Opening apps"
        "call", "answer_call", "reject_call" -> "Calls"
        "vision", "screen_explain" -> "Vision"
        "add_todo", "done_todo", "remember", "forget" -> "Notes & to-dos"
        "add_expense" -> "Kharche"
        "routine" -> "Routines"
        else -> action.replace("_", " ").replaceFirstChar { it.uppercase() }
    }
}
