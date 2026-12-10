package com.zuii.rambo

/**
 * Lip-sync: turns "which letter is being spoken at which moment" into mouth shapes.
 *
 * Mouth shapes (visemes):
 *  REST = lips closed (m, b, p, silence)
 *  A    = open ("aa", "a")
 *  E    = wide / spread ("ee", "e", "i")
 *  O    = round ("oo", "o", "u", "w")
 *  C    = other consonants (t, d, s, k, n, r ...): slightly open
 */
enum class Vis { REST, A, E, O, C }

/** One mouth shape held from start to end (milliseconds into the audio). */
class VisKey(val start: Int, val end: Int, val vis: Vis, val strength: Float)

object Lips {

    // ---- Devanagari (what ElevenLabs reads)
    private val devA = setOf('अ', 'आ', 'ा')
    private val devE = setOf('इ', 'ई', 'ए', 'ऐ', 'ऋ', 'ि', 'ी', 'े', 'ै', 'ृ', 'ॅ', 'ऍ')
    private val devO = setOf('उ', 'ऊ', 'ओ', 'औ', 'ु', 'ू', 'ो', 'ौ', 'ॉ', 'ऑ')
    private val devMatra = setOf('ा', 'ि', 'ी', 'े', 'ै', 'ृ', 'ु', 'ू', 'ो', 'ौ', 'ॅ', 'ॉ')
    private val devLips = setOf('प', 'फ', 'ब', 'भ', 'म')
    private val devRound = setOf('व')
    private val devKeep = setOf('ं', 'ँ', '़', 'ः')          // nasal / dot marks: keep the previous shape
    private const val VIRAMA = '्'

    // ---- Urdu script
    private val urA = setOf('ا', 'آ', 'ع', 'َ')
    private val urE = setOf('ی', 'ے', 'ي', 'ِ', 'ئ')
    private val urO = setOf('و', 'ُ', 'ؤ')
    private val urLips = setOf('م', 'ب', 'پ', 'ف')

    private fun isDev(ch: Char) = ch in 'ऀ'..'ॿ'

    /** Mouth shape for character i of text (looks at the next character for Devanagari's hidden "a"). */
    private fun shapeOf(text: List<String>, i: Int): Pair<Vis, Float>? {
        val s = text[i]
        if (s.isEmpty()) return Vis.REST to 0f
        val ch = s[0]
        if (ch.isWhitespace() || ch in ".,!?;:।॥-—\"'()") return Vis.REST to 0f
        if (isDev(ch)) {
            if (ch in devKeep || ch == VIRAMA) return null
            if (ch in devA) return Vis.A to if (ch == 'अ') 0.7f else 1f
            if (ch in devE) return Vis.E to 0.85f
            if (ch in devO) return Vis.O to 0.85f
            if (ch in devLips) return Vis.REST to 0f
            // a consonant: if no vowel sign follows, it carries a short hidden "a"
            val next = text.getOrNull(i + 1)?.firstOrNull()
            val bare = next == null || !(next in devMatra || next == VIRAMA)
            val endOfWord = next == null || !isDev(next)
            if (ch in devRound) return if (bare && !endOfWord) Vis.O to 0.6f else Vis.O to 0.45f
            return if (bare && !endOfWord) Vis.A to 0.6f else Vis.C to 0.4f
        }
        if (ch in '؀'..'ۿ') {
            if (ch in urA) return Vis.A to 0.9f
            if (ch in urE) return Vis.E to 0.8f
            if (ch in urO) return Vis.O to 0.8f
            if (ch in urLips) return Vis.REST to 0f
            return Vis.C to 0.45f
        }
        return when (ch.lowercaseChar()) {
            'a' -> Vis.A to 1f
            'e', 'i', 'y' -> Vis.E to 0.85f
            'o', 'u' -> Vis.O to 0.85f
            'w' -> Vis.O to 0.55f
            'm', 'b', 'p' -> Vis.REST to 0f
            'f', 'v' -> Vis.C to 0.25f
            'h' -> null
            else -> if (ch.isLetterOrDigit()) Vis.C to 0.4f else Vis.REST to 0f
        }
    }

    /** Builds the mouth timeline from ElevenLabs' per-character timing (seconds). */
    fun track(chars: List<String>, starts: List<Double>, ends: List<Double>): List<VisKey> {
        val n = minOf(chars.size, starts.size, ends.size)
        val out = ArrayList<VisKey>(n)
        var prev: Pair<Vis, Float> = Vis.REST to 0f
        for (i in 0 until n) {
            val sh = shapeOf(chars, i) ?: prev
            val a = (starts[i] * 1000).toInt()
            val b = maxOf((ends[i] * 1000).toInt(), a + 1)
            // merge with the previous key when it's the same shape (keeps the mouth steady)
            val last = out.lastOrNull()
            if (last != null && last.vis == sh.first && kotlin.math.abs(last.strength - sh.second) < 0.05f && a - last.end < 30) {
                out[out.size - 1] = VisKey(last.start, b, last.vis, last.strength)
            } else {
                out.add(VisKey(a, b, sh.first, sh.second))
            }
            prev = sh
        }
        return out
    }

    /** Shape at time ms (binary search). */
    fun at(track: List<VisKey>, ms: Int): VisKey? {
        if (track.isEmpty()) return null
        var lo = 0
        var hi = track.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val k = track[mid]
            when {
                ms < k.start -> hi = mid - 1
                ms >= k.end -> lo = mid + 1
                else -> return k
            }
        }
        return null
    }
}
