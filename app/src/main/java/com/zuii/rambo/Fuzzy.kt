package com.zuii.rambo

/** Loose name matching so "billa", "Bilaa" or "Billa Bhai" all find the contact "Billa". */
object Fuzzy {
    fun norm(s: String): String =
        s.lowercase()
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** 0..100, higher = better match. */
    fun score(query: String, target: String): Int {
        val q = norm(query)
        val t = norm(target)
        if (q.isEmpty() || t.isEmpty()) return 0
        if (q == t) return 100
        val qn = q.replace(" ", "")
        val tn = t.replace(" ", "")
        if (qn == tn) return 98
        val words = t.split(" ").filter { it.isNotEmpty() }
        if (words.any { it == q }) return 90
        if (tn.startsWith(qn)) return 82
        if (words.any { it.startsWith(q) }) return 78
        if (tn.contains(qn)) return 70
        if (tn.length >= 3 && qn.contains(tn)) return 65
        val whole = sim(qn, tn)
        val best = words.maxOfOrNull { sim(qn, it) } ?: 0.0
        return (maxOf(whole, best) * 75).toInt()
    }

    private fun sim(a: String, b: String): Double {
        val m = maxOf(a.length, b.length)
        if (m == 0) return 0.0
        return 1.0 - lev(a, b).toDouble() / m
    }

    private fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return prev[b.length]
    }
}
