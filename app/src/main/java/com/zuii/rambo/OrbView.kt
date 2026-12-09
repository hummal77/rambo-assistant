package com.zuii.rambo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Rambo's glowing core. Two looks:
 *  - "face": a living face with eyes that blink, look around, think, talk and smile / frown
 *  - "core": the classic glowing sphere with an icon
 * Breathes when idle, ripples + grows with your voice when listening.
 */
class OrbView(context: Context, private val iconRes: Int = R.drawable.ic_mic) : View(context) {

    enum class Mode { IDLE, LISTENING, THINKING, SPEAKING, HAPPY, SAD }

    var mode: Mode = Mode.IDLE
        set(v) {
            field = v
            if (v == Mode.HAPPY || v == Mode.SAD) moodUntil = t + 1.8f
            invalidate()
        }

    private var level = 0f          // smoothed mic level 0..1
    private var targetLevel = 0f
    private var t = 0f              // animation clock (seconds)
    private var moodUntil = 0f
    private var nextBlink = 2.5f
    private var blinkStart = -1f
    private var lookX = 0f
    private var lookY = 0f
    private var lookTargetX = 0f
    private var lookTargetY = 0f
    private var nextLook = 1.5f

    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val eye = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val eyeGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val icon: Drawable? = context.getDrawable(iconRes)?.mutate()

    /** The face is used for the main Rambo core (mic icon) when the avatar setting is "face". */
    private val face: Boolean = iconRes == R.drawable.ic_mic && Prefs.get(context, "avatar", "face") == "face"

    /** Your own photo, animated (avatar setting "photo"). */
    private val photo: AvatarData? =
        if (iconRes == R.drawable.ic_mic && Prefs.get(context, "avatar", "face") == "photo") Avatar.load(context) else null
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clip = Path()
    private val MESH = 24
    private val verts = FloatArray((MESH + 1) * (MESH + 1) * 2)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)

    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            t += 0.016f
            level += (targetLevel - level) * 0.25f
            if ((mode == Mode.HAPPY || mode == Mode.SAD) && t > moodUntil) mode = Mode.IDLE
            invalidate()
        }
    }

    fun setLevel(v: Float) {
        targetLevel = v.coerceIn(0f, 1f)
    }

    /** Quick reaction: smile (true) or sad face (false). */
    fun react(happy: Boolean) {
        mode = if (happy) Mode.HAPPY else Mode.SAD
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clock.start()
    }

    override fun onDetachedFromWindow() {
        clock.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val maxR = min(width, height) / 2f
        val base = maxR * 0.52f

        val breathe = when (mode) {
            Mode.IDLE, Mode.HAPPY, Mode.SAD -> 0.03f * sin(t * 2.2f)
            Mode.THINKING -> 0.05f * sin(t * 7f)
            Mode.SPEAKING -> 0.06f * sin(t * 9f) + 0.04f
            Mode.LISTENING -> 0.02f * sin(t * 3f) + level * 0.22f
        }
        val r = base * (1f + breathe)

        // 1. soft outer glow
        val glowR = r * (1.85f + level * 0.4f)
        glow.shader = RadialGradient(
            cx, cy, glowR,
            intArrayOf(Ui.alpha(Ui.RED, 150), Ui.alpha(Ui.RED, 45), Color.TRANSPARENT),
            floatArrayOf(0.35f, 0.65f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowR, glow)

        // 2. ripple rings (listening / speaking / thinking)
        if (mode == Mode.LISTENING || mode == Mode.SPEAKING || mode == Mode.THINKING) {
            for (i in 0 until 3) {
                val p = ((t * 0.55f) + i / 3f) % 1f
                val rr = r * (1.05f + p * 0.75f)
                ring.strokeWidth = maxR * 0.012f + (1 - p) * maxR * 0.01f
                ring.color = Ui.alpha(Ui.mix(Ui.RED, Color.WHITE, 0.1f), (180 * (1 - p)).toInt())
                canvas.drawCircle(cx, cy, rr, ring)
            }
        } else {
            ring.strokeWidth = maxR * 0.01f
            ring.color = Ui.alpha(Ui.RED, 90)
            canvas.drawCircle(cx, cy, r * 1.18f, ring)
        }

        // 3. the core sphere (light from top-left)
        core.shader = RadialGradient(
            cx - r * 0.35f, cy - r * 0.4f, r * 1.6f,
            intArrayOf(
                Ui.mix(Ui.RED, Color.WHITE, 0.4f), Ui.mix(Ui.RED, Color.BLACK, 0.08f),
                Ui.mix(Ui.RED, Color.BLACK, 0.52f), Ui.mix(Ui.RED, Color.BLACK, 0.85f)
            ),
            floatArrayOf(0f, 0.35f, 0.75f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, core)

        // 4. photo, face or icon
        val ph = photo
        when {
            ph != null -> drawPhoto(canvas, ph, cx, cy, r)
            face -> drawFace(canvas, cx, cy, r)
            else -> drawIcon(canvas, cx, cy, r)
        }
    }

    // ------------------------------------------------------------------ photo avatar
    private fun blinkAmount(): Float {
        if (blinkStart < 0 && t > nextBlink) blinkStart = t
        if (blinkStart < 0) return 0f
        val b = (t - blinkStart) / 0.18f
        if (b >= 1f) {
            blinkStart = -1f
            nextBlink = t + 2.4f + abs(sin(t * 7.3f)) * 3.2f
            return 0f
        }
        return if (b < 0.5f) b * 2f else (1f - b) * 2f
    }

    private fun drawPhoto(canvas: Canvas, a: AvatarData, cx: Float, cy: Float, r0: Float) {
        // a little bounce when happy, droop when sad
        val r = when (mode) {
            Mode.HAPPY -> r0 * (1.04f + 0.03f * sin(t * 18f))
            else -> r0
        }
        val sway = when (mode) {
            Mode.THINKING -> 5f + 1.2f * sin(t * 1.4f)            // head tilt: "hmm"
            Mode.SAD -> -4f
            Mode.SPEAKING -> 1.3f * sin(t * 5.5f)                 // small nods while talking
            Mode.LISTENING -> 0.6f * sin(t * 2f)
            else -> 1.6f * sin(t * 0.8f)
        }
        val blink = if (a.warp) blinkAmount() else 0f
        val talk = if (mode == Mode.SPEAKING) (abs(sin(t * 11f)) * 0.6f + abs(sin(t * 7.3f + 1f)) * 0.4f) else 0f
        val jaw = talk * a.eyeD * 0.32f      // how far the chin moves (0..1 space)
        val left = cx - r
        val top = cy - r
        val size = r * 2

        // mesh: every point of the photo -> screen, with eyes squeezed for blinks and the jaw pulled for talking
        var k = 0
        val sx = a.eyeD * 0.42f
        val sy = a.eyeD * 0.26f
        for (j in 0..MESH) {
            for (i in 0..MESH) {
                val u = i.toFloat() / MESH
                val v = j.toFloat() / MESH
                var dy = 0f
                if (a.warp) {
                    if (blink > 0f) {
                        for ((ex, ey) in listOf(a.lx to a.ly, a.rx to a.ry)) {
                            val f = exp(-((u - ex) * (u - ex) / (sx * sx) + (v - ey) * (v - ey) / (sy * sy)))
                            dy += (ey - v) * 0.9f * blink * f
                        }
                    }
                    if (jaw > 0f && v > a.my - a.eyeD * 0.08f) {
                        val hx = (u - a.mx) / (a.eyeD * 0.95f)
                        val below = (v - (a.my - a.eyeD * 0.08f)) / (a.eyeD * 1.1f)
                        val f = exp(-hx * hx) * exp(-maxOf(0f, below - 0.6f) * maxOf(0f, below - 0.6f) * 4f)
                        dy += jaw * f * minOf(1f, below * 3f)
                    }
                }
                verts[k++] = left + u * size
                verts[k++] = top + (v + dy) * size
            }
        }

        canvas.save()
        clip.reset()
        clip.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.rotate(sway, cx, cy + r * 0.6f)
        canvas.drawBitmapMesh(a.bmp, MESH, MESH, verts, 0, null, 0, photoPaint)
        // dark mouth opening while talking
        if (a.warp && talk > 0.15f) {
            shade.color = Color.argb((110 * talk).toInt(), 20, 0, 0)
            val mw = a.eyeD * size * 0.42f
            val mh = jaw * size * 0.9f
            val mx = left + a.mx * size
            val my = top + (a.my + a.eyeD * 0.02f) * size
            canvas.drawOval(RectF(mx - mw / 2, my - mh / 2, mx + mw / 2, my + mh / 2 + jaw * size * 0.3f), shade)
        }
        canvas.restore()

        // theme-coloured rim light + vignette so the photo blends into the core
        shade.color = Color.WHITE
        shade.shader = RadialGradient(cx, cy, r, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Ui.alpha(Ui.mix(Ui.RED, Color.BLACK, 0.4f), 190)),
            floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, shade)
        shade.shader = null
        ring.strokeWidth = r * 0.045f
        ring.color = when (mode) {
            Mode.HAPPY -> Color.WHITE
            Mode.LISTENING -> Ui.alpha(Ui.mix(Ui.RED, Color.WHITE, 0.25f), (170 + 85 * level).toInt().coerceAtMost(255))
            else -> Ui.alpha(Ui.RED, 210)
        }
        canvas.drawCircle(cx, cy, r, ring)

        // thinking dots orbiting the head
        if (mode == Mode.THINKING) {
            eye.color = Color.WHITE
            for (i in 0 until 3) {
                val ang = t * 3f + i * 2.09f
                canvas.drawCircle(cx + cos(ang) * r * 1.12f, cy + sin(ang) * r * 1.12f, r * 0.05f, eye)
            }
        }
    }

    private fun drawIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        icon?.let {
            val s = (r * 0.42f).toInt()
            it.setTint(Color.WHITE)
            it.alpha = if (mode == Mode.THINKING) (160 + 90 * sin(t * 6f)).toInt().coerceIn(60, 255) else 255
            it.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
            it.draw(canvas)
        }
    }

    private fun drawFace(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        // --- where the eyes look
        if (t > nextLook) {
            nextLook = t + 1.2f + (abs(sin(t * 13.7f)) * 2.5f)
            lookTargetX = sin(t * 3.1f) * 0.11f
            lookTargetY = cos(t * 2.3f) * 0.05f
        }
        when (mode) {
            Mode.THINKING -> { lookTargetX = 0.14f; lookTargetY = -0.13f }   // looking up, "hmm"
            Mode.LISTENING -> { lookTargetX = 0f; lookTargetY = 0f }        // looking at you
            else -> {}
        }
        lookX += (lookTargetX - lookX) * 0.12f
        lookY += (lookTargetY - lookY) * 0.12f

        // --- blinking (every few seconds, quicker when listening)
        if (blinkStart < 0 && t > nextBlink) blinkStart = t
        var open = 1f
        if (blinkStart >= 0) {
            val b = (t - blinkStart) / 0.16f
            open = if (b < 0.5f) 1f - b * 2f else (b - 0.5f) * 2f
            if (b >= 1f) {
                blinkStart = -1f
                nextBlink = t + 2.2f + abs(sin(t * 7.3f)) * 3.5f
                open = 1f
            }
        }
        open = open.coerceIn(0.08f, 1f)

        val eyeW = r * 0.2f
        var eyeH = r * 0.34f
        if (mode == Mode.LISTENING) eyeH *= 1f + level * 0.25f + 0.08f
        val gapX = r * 0.3f
        val ex = cx + lookX * r
        val ey = cy - r * 0.1f + lookY * r
        eyeGlow.shader = RadialGradient(ex, ey, r * 0.9f, Ui.alpha(Color.WHITE, 70), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawCircle(ex, ey, r * 0.9f, eyeGlow)

        line.strokeWidth = r * 0.075f
        when (mode) {
            Mode.HAPPY -> {
                // ^ ^ eyes and a big smile
                for (sx in listOf(-1, 1)) {
                    val x = ex + sx * gapX
                    val rect = RectF(x - eyeW * 0.8f, ey - eyeH * 0.15f, x + eyeW * 0.8f, ey + eyeH * 0.55f)
                    canvas.drawArc(rect, 200f, 140f, false, line)
                }
                canvas.drawArc(RectF(cx - r * 0.3f, cy + r * 0.05f, cx + r * 0.3f, cy + r * 0.42f), 20f, 140f, false, line)
            }
            Mode.SAD -> {
                for (sx in listOf(-1, 1)) {
                    val x = ex + sx * gapX
                    canvas.drawRoundRect(RectF(x - eyeW / 2, ey, x + eyeW / 2, ey + eyeH * 0.45f), eyeW / 2, eyeW / 2, eye)
                }
                canvas.drawArc(RectF(cx - r * 0.22f, cy + r * 0.32f, cx + r * 0.22f, cy + r * 0.55f), 200f, 140f, false, line)
            }
            else -> {
                // normal eyes (rounded pills) that blink
                val h = eyeH * open
                for (sx in listOf(-1, 1)) {
                    val x = ex + sx * gapX
                    canvas.drawRoundRect(RectF(x - eyeW / 2, ey - h / 2, x + eyeW / 2, ey + h / 2), eyeW / 2, eyeW / 2, eye)
                }
                // mouth
                when (mode) {
                    Mode.SPEAKING -> {
                        val talk = (abs(sin(t * 11f)) * 0.6f + abs(sin(t * 7.3f + 1f)) * 0.4f)
                        val mh = r * (0.04f + 0.16f * talk)
                        val mw = r * 0.34f
                        canvas.drawRoundRect(RectF(cx - mw / 2, cy + r * 0.36f - mh / 2, cx + mw / 2, cy + r * 0.36f + mh / 2), mh / 2, mh / 2, eye)
                    }
                    Mode.THINKING -> {
                        // three dots going round: "soch raha hun"
                        for (i in 0 until 3) {
                            val a = t * 4f + i * 2.09f
                            canvas.drawCircle(cx + cos(a) * r * 0.14f, cy + r * 0.4f + sin(a) * r * 0.05f, r * 0.045f, eye)
                        }
                    }
                    Mode.LISTENING -> {
                        val mw = r * (0.12f + level * 0.12f)
                        canvas.drawCircle(cx, cy + r * 0.38f, mw / 2, eye)
                    }
                    else -> {
                        canvas.drawArc(RectF(cx - r * 0.16f, cy + r * 0.2f, cx + r * 0.16f, cy + r * 0.42f), 25f, 130f, false, line)
                    }
                }
            }
        }
    }
}
