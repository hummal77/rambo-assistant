package com.zuii.rambo

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class Expense(val amount: Int, val category: String, val note: String, val at: Long)

/** "500 ka petrol dala" -> monthly spending by category. */
object Expenses {
    val CATS = listOf("food", "petrol", "shopping", "bills", "mobile", "transport", "health", "education", "other")

    fun all(c: Context): List<Expense> {
        val a = try { JSONArray(Prefs.get(c, "expenses", "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Expense(o.optInt("a"), o.optString("c", "other"), o.optString("n"), o.optLong("t"))
        }
    }

    private fun save(c: Context, list: List<Expense>) {
        val a = JSONArray()
        list.takeLast(400).forEach { a.put(JSONObject().put("a", it.amount).put("c", it.category).put("n", it.note).put("t", it.at)) }
        Prefs.put(c, "expenses", a.toString())
    }

    fun add(c: Context, amount: Int, category: String, note: String) {
        if (amount <= 0) return
        val cat = category.lowercase().trim().let { if (it in CATS) it else "other" }
        save(c, all(c) + Expense(amount, cat, note.trim(), System.currentTimeMillis()))
    }

    fun remove(c: Context, e: Expense) = save(c, all(c).filter { it != e })

    fun thisMonth(c: Context): List<Expense> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
        }
        return all(c).filter { it.at >= cal.timeInMillis }
    }

    fun byCategory(list: List<Expense>): List<Pair<String, Int>> =
        list.groupBy { it.category }.map { (k, v) -> k to v.sumOf { it.amount } }.sortedByDescending { it.second }

    fun contextFor(c: Context): String {
        val m = thisMonth(c)
        if (m.isEmpty()) return ""
        val total = m.sumOf { it.amount }
        return "His spending this month: total Rs $total (" +
            byCategory(m).joinToString(", ") { "${it.first} Rs ${it.second}" } + "). Last entries: " +
            m.takeLast(5).joinToString("; ") { "Rs ${it.amount} ${it.category} ${it.note}".trim() } + ".\n"
    }
}

/** Routines: one sentence -> several actions. Built-in ones + your own (made in the Brain tab). */
object Routines {
    fun custom(c: Context): List<Pair<String, List<String>>> {
        val a = try { JSONArray(Prefs.get(c, "routines", "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val steps = o.optJSONArray("s") ?: JSONArray()
            o.optString("n") to (0 until steps.length()).map { steps.optString(it) }.filter { it.isNotBlank() }
        }.filter { it.first.isNotBlank() }
    }

    fun saveCustom(c: Context, name: String, steps: List<String>) {
        val list = custom(c).filter { !it.first.equals(name, true) } + (name to steps)
        val a = JSONArray()
        list.forEach { (n, s) -> a.put(JSONObject().put("n", n).put("s", JSONArray(s))) }
        Prefs.put(c, "routines", a.toString())
    }

    fun deleteCustom(c: Context, name: String) {
        val a = JSONArray()
        custom(c).filter { !it.first.equals(name, true) }.forEach { (n, s) -> a.put(JSONObject().put("n", n).put("s", JSONArray(s))) }
        Prefs.put(c, "routines", a.toString())
    }

    fun findCustom(c: Context, name: String): List<String>? =
        custom(c).maxByOrNull { Fuzzy.score(name, it.first) }?.takeIf { Fuzzy.score(name, it.first) >= 60 }?.second

    fun dnd(c: Context, on: Boolean): Boolean {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) return false
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        return true
    }

    /** Built-in routines. Returns the reply. */
    fun builtIn(a: Activity, name: String, aiReply: String): Result? {
        val user = Prefs.userName(a)
        return when (name.lowercase().replace(" ", "_")) {
            "good_night", "night", "sleep" -> {
                try { PhoneCtl.media(a, "pause") } catch (_: Exception) {}
                val dnd = dnd(a, true)
                if (Settings.System.canWrite(a)) try { PhoneCtl.brightness(a, "min", -1, "") } catch (_: Exception) {}
                val h = (Prefs.get(a, "gn_alarm_h", "7").toIntOrNull() ?: 7)
                try {
                    a.startActivity(
                        Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, 0)
                            .putExtra(AlarmClock.EXTRA_MESSAGE, "Rambo: Good morning").putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Exception) {}
                Result(aiReply.ifBlank {
                    "Good night $user. Gaana band, ${if (dnd) "DND on, " else ""}subah $h baje ka alarm laga diya. Sweet dreams."
                })
            }
            "good_morning", "morning" -> {
                dnd(a, false)
                if (Settings.System.canWrite(a)) try { PhoneCtl.brightness(a, "auto", -1, "") } catch (_: Exception) {}
                Result(aiReply.ifBlank { "Good morning $user. DND band kar diya. Aaj ka din acha guzre." })
            }
            "driving", "drive", "driving_on" -> {
                Prefs.putBool(a, "busy", true)
                Prefs.put(a, "busy_msg", "Main abhi drive kar raha hun, pohanch ke baat karta hun.")
                Prefs.putBool(a, "f_announce", true)
                val sunaun = if (Prefs.isGirl(a)) "sunaungi" else "sunaunga"
                Result(aiReply.ifBlank {
                    "Driving mode on. Messages parh ke $sunaun aur khud reply kar ${G.dunga(a)}. Dhyan se chalana."
                })
            }
            "driving_off", "drive_off", "stop_driving" -> {
                Prefs.putBool(a, "busy", false)
                Result(aiReply.ifBlank { "Driving mode off. Welcome back." })
            }
            else -> null
        }
    }
}
