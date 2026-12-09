package com.zuii.rambo

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Jarvis-style UI sounds, made in code (no sound files): short sci-fi chirps + matching vibrations.
 */
object SoundFx {
    private const val RATE = 22050

    private fun on(c: Context) = Prefs.getBool(c, "f_fx", true)

    /** One "note": frequency sweep f1 -> f2 with a soft attack and decay. */
    private fun tone(f1: Double, f2: Double, ms: Int, vol: Double = 0.35, shimmer: Boolean = false): ShortArray {
        val n = RATE * ms / 1000
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / n
            val f = f1 + (f2 - f1) * t
            phase += 2 * PI * f / RATE
            val attack = min(1.0, i / (RATE * 0.006))
            val env = attack * exp(-3.2 * t)
            var s = sin(phase) + 0.25 * sin(phase * 2) // a little "glass" overtone
            if (shimmer) s += 0.18 * sin(phase * 3.01)
            out[i] = (s * env * vol * Short.MAX_VALUE / 1.4).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun gap(ms: Int) = ShortArray(RATE * ms / 1000)

    private fun play(c: Context, vararg parts: ShortArray) {
        if (!on(c)) return
        val pcm = ShortArray(parts.sumOf { it.size }).also { dst ->
            var p = 0
            parts.forEach { it.copyInto(dst, p); p += it.size }
        }
        Thread {
            try {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(pcm.size * 1000L / RATE + 80)
                track.release()
            } catch (_: Exception) {}
        }.start()
    }

    private fun buzz(c: Context, timings: LongArray, amps: IntArray) {
        if (!on(c)) return
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                c.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                c.getSystemService(Vibrator::class.java)
            }
            if (v?.hasVibrator() == true) v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
        } catch (_: Exception) {}
    }

    /** "Oye Rambo" heard: rising double chirp. */
    fun wake(c: Context) {
        play(c, tone(520.0, 880.0, 90), gap(25), tone(880.0, 1320.0, 140, shimmer = true))
        buzz(c, longArrayOf(0, 18, 60, 28), intArrayOf(0, 120, 0, 200))
    }

    /** Mic is open: short high blip. */
    fun listen(c: Context) {
        play(c, tone(1180.0, 1240.0, 70, 0.28))
        buzz(c, longArrayOf(0, 14), intArrayOf(0, 90))
    }

    /** Got your words, thinking. */
    fun think(c: Context) {
        play(c, tone(760.0, 640.0, 60, 0.18), gap(30), tone(640.0, 700.0, 60, 0.15))
    }

    /** Task done: bright two-note "ding-ding". */
    fun done(c: Context) {
        play(c, tone(988.0, 988.0, 90, 0.3, true), gap(20), tone(1318.0, 1318.0, 170, 0.3, true))
        buzz(c, longArrayOf(0, 20, 70, 20), intArrayOf(0, 140, 0, 140))
    }

    /** Didn't work: low falling tone. */
    fun error(c: Context) {
        play(c, tone(420.0, 260.0, 220, 0.32))
        buzz(c, longArrayOf(0, 60), intArrayOf(0, 180))
    }

    /** You interrupted Rambo. */
    fun interrupt(c: Context) {
        play(c, tone(1000.0, 700.0, 80, 0.25))
        buzz(c, longArrayOf(0, 25), intArrayOf(0, 160))
    }
}
