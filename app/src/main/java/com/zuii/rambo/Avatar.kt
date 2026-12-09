package com.zuii.rambo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import android.media.FaceDetector
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * Your own photo as Rambo's face. The photo stays on the phone.
 * We find the eyes + mouth once (Android's built-in offline face finder), crop a square
 * around the face, and OrbView animates it: breathing, head sway, blinking and a talking jaw.
 */
data class AvatarData(
    val bmp: Bitmap,
    val lx: Float, val ly: Float,   // left eye  (0..1 inside the square)
    val rx: Float, val ry: Float,   // right eye
    val mx: Float, val my: Float,   // mouth
    val eyeD: Float,                // distance between eyes (0..1)
    val warp: Boolean               // false = no face found, only glow/breathing
)

object Avatar {
    private const val SIZE = 512
    @Volatile private var cached: AvatarData? = null
    @Volatile private var cachedStamp = -1L

    private fun file(c: Context) = File(c.filesDir, "avatar_face.jpg")

    fun has(c: Context) = file(c).exists()

    /** Runs on a background thread. Returns true if a face was found. */
    fun setFromUri(c: Context, uri: Uri): Boolean {
        val src = c.contentResolver.openInputStream(uri)?.use { input ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val bytes = input.readBytes()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var sample = 1
            while (o.outWidth / (sample * 2) >= 1400 || o.outHeight / (sample * 2) >= 1400) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IllegalStateException("photo load nahi hui")

        // --- find the face (needs RGB_565 and an even width)
        val w = src.width - (src.width % 2)
        val forDetect = Bitmap.createBitmap(src, 0, 0, w, src.height).copy(Bitmap.Config.RGB_565, false)
        val faces = arrayOfNulls<FaceDetector.Face>(3)
        val found = try { FaceDetector(forDetect.width, forDetect.height, 3).findFaces(forDetect, faces) } catch (e: Exception) { 0 }
        val face = faces.take(found).filterNotNull().maxByOrNull { it.eyesDistance() }

        val mid = PointF()
        val eyeDist: Float
        if (face != null) {
            face.getMidPoint(mid)
            eyeDist = face.eyesDistance()
        } else {
            mid.set(src.width / 2f, src.height * 0.4f)
            eyeDist = minOf(src.width, src.height) * 0.16f
        }

        // --- tight square crop: the face fills the circle (forehead to chin)
        val half = (eyeDist * 1.5f).coerceAtMost(minOf(src.width, src.height) / 2f)
        val centerY = mid.y + eyeDist * 0.5f
        var left = (mid.x - half).toInt()
        var top = (centerY - half).toInt()
        val side = (half * 2).toInt()
        left = left.coerceIn(0, maxOf(0, src.width - side))
        top = top.coerceIn(0, maxOf(0, src.height - side))
        val crop = Bitmap.createBitmap(src, left, top, minOf(side, src.width - left), minOf(side, src.height - top))
        val sq = Bitmap.createScaledBitmap(crop, SIZE, SIZE, true)

        fun nx(x: Float) = ((x - left) / crop.width).coerceIn(0f, 1f)
        fun ny(y: Float) = ((y - top) / crop.height).coerceIn(0f, 1f)
        val d = eyeDist / crop.width

        FileOutputStream(file(c)).use { sq.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        Prefs.put(c, "av_lx", nx(mid.x - eyeDist / 2).toString())
        Prefs.put(c, "av_ly", ny(mid.y).toString())
        Prefs.put(c, "av_rx", nx(mid.x + eyeDist / 2).toString())
        Prefs.put(c, "av_ry", ny(mid.y).toString())
        Prefs.put(c, "av_mx", nx(mid.x).toString())
        Prefs.put(c, "av_my", ny(mid.y + eyeDist * 1.08f).toString())
        Prefs.put(c, "av_d", d.toString())
        Prefs.putBool(c, "av_warp", face != null)
        cached = null
        return face != null
    }

    fun load(c: Context): AvatarData? {
        val f = file(c)
        if (!f.exists()) return null
        val stamp = f.lastModified()
        cached?.let { if (stamp == cachedStamp) return it }
        val bmp = BitmapFactory.decodeFile(f.absolutePath) ?: return null
        fun p(k: String, d: Float) = Prefs.get(c, k, "").toFloatOrNull() ?: d
        val data = AvatarData(
            bmp,
            p("av_lx", 0.38f), p("av_ly", 0.42f), p("av_rx", 0.62f), p("av_ry", 0.42f),
            p("av_mx", 0.5f), p("av_my", 0.68f), p("av_d", 0.24f),
            Prefs.getBool(c, "av_warp", false)
        )
        cached = data
        cachedStamp = stamp
        return data
    }

    fun clear(c: Context) {
        file(c).delete()
        cached = null
    }
}
