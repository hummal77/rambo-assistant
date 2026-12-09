package com.zuii.rambo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Todo(val text: String, val done: Boolean, val at: Long)
data class Chat(val heard: String, val reply: String, val at: Long)

/** Rambo's own notebook: things you asked him to remember, your to-do list, and recent chats. */
object Memory {
    private fun arr(c: Context, key: String): JSONArray = try {
        JSONArray(Prefs.get(c, key, "[]"))
    } catch (e: Exception) {
        JSONArray()
    }

    private fun save(c: Context, key: String, a: JSONArray) = Prefs.put(c, key, a.toString())

    // ---------------------------------------------------------------- facts
    fun facts(c: Context): List<String> {
        val a = arr(c, "mem_facts")
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
    }

    fun remember(c: Context, fact: String) {
        val f = fact.trim()
        if (f.isBlank()) return
        val list = facts(c).filter { !it.equals(f, true) }.toMutableList()
        list.add(f)
        save(c, "mem_facts", JSONArray(list.takeLast(60)))
    }

    /** Removes facts that contain the given words. Returns how many were removed. */
    fun forget(c: Context, what: String): Int {
        val w = Fuzzy.norm(what)
        val list = facts(c)
        val keep = list.filter { w.isBlank() || !Fuzzy.norm(it).contains(w) && Fuzzy.score(what, it) < 70 }
        save(c, "mem_facts", JSONArray(keep))
        return list.size - keep.size
    }

    fun removeFact(c: Context, index: Int) {
        val list = facts(c).toMutableList()
        if (index in list.indices) list.removeAt(index)
        save(c, "mem_facts", JSONArray(list))
    }

    // ---------------------------------------------------------------- todos
    fun todos(c: Context): List<Todo> {
        val a = arr(c, "todos")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Todo(o.optString("t"), o.optBoolean("d"), o.optLong("at"))
        }
    }

    private fun saveTodos(c: Context, list: List<Todo>) {
        val a = JSONArray()
        list.takeLast(80).forEach { a.put(JSONObject().put("t", it.text).put("d", it.done).put("at", it.at)) }
        save(c, "todos", a)
    }

    fun addTodo(c: Context, text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        saveTodos(c, todos(c) + Todo(t, false, System.currentTimeMillis()))
    }

    /** Marks the best-matching open task as done. Returns its text, or null if nothing matched. */
    fun doneTodo(c: Context, text: String): String? {
        val list = todos(c).toMutableList()
        var best = -1
        var bestScore = 0
        list.forEachIndexed { i, t ->
            if (t.done) return@forEachIndexed
            val s = maxOf(Fuzzy.score(text, t.text), if (Fuzzy.norm(t.text).contains(Fuzzy.norm(text))) 80 else 0)
            if (s > bestScore) { bestScore = s; best = i }
        }
        if (best < 0 || bestScore < 50) return null
        val t = list[best]
        list[best] = t.copy(done = true)
        saveTodos(c, list)
        return t.text
    }

    fun toggleTodo(c: Context, index: Int) {
        val list = todos(c).toMutableList()
        if (index !in list.indices) return
        list[index] = list[index].copy(done = !list[index].done)
        saveTodos(c, list)
    }

    fun removeTodo(c: Context, index: Int) {
        val list = todos(c).toMutableList()
        if (index in list.indices) list.removeAt(index)
        saveTodos(c, list)
    }

    fun clearDone(c: Context) = saveTodos(c, todos(c).filter { !it.done })

    // ---------------------------------------------------------------- chat history
    fun chats(c: Context): List<Chat> {
        val a = arr(c, "chats")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Chat(o.optString("h"), o.optString("r"), o.optLong("at"))
        }
    }

    fun logChat(c: Context, heard: String, reply: String) {
        if (heard.isBlank() && reply.isBlank()) return
        val a = arr(c, "chats")
        a.put(JSONObject().put("h", heard).put("r", reply).put("at", System.currentTimeMillis()))
        val out = JSONArray()
        val start = maxOf(0, a.length() - 30)
        for (i in start until a.length()) out.put(a.get(i))
        save(c, "chats", out)
    }

    fun clearChats(c: Context) = Prefs.put(c, "chats", "[]")

    // ---------------------------------------------------------------- for the AI
    fun contextFor(c: Context): String {
        val sb = StringBuilder()
        val f = facts(c)
        if (f.isNotEmpty()) sb.append("Things he asked you to remember:\n" + f.joinToString("\n") { "- $it" } + "\n")
        val open = todos(c).filter { !it.done }
        if (open.isNotEmpty()) sb.append("His open to-do list:\n" + open.joinToString("\n") { "- ${it.text}" } + "\n")
        val r = Reminders.upcoming(c)
        if (r.isNotEmpty()) sb.append("Upcoming reminders:\n" + r.take(5).joinToString("\n") { "- ${it.second} at ${it.first}" } + "\n")
        return sb.toString()
    }
}
