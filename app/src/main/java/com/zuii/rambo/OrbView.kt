package com.zuii.rambo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.sin

/** Rambo's glowing red "core". Breathes when idle, ripples + grows with your voice when listening. */
class OrbView(context: Context, private val iconRes: Int = R.drawable.ic_mic) : View(context) {

    enum class Mode { IDLE, LISTENING, THINKING, SPEAKING }

    var mode: Mode = Mode.IDLE
        set(v) { field = v; invalidate() }

    private var level = 0f          // smoothed mic level 0..1
    private var targetLevel = 0f
    private var t = 0f              // animation clock
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val icon: Drawable? = context.getDrawable(iconRes)?.mutate()

    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            t += 0.016f
            level += (targetLevel - level) * 0.25f
            invalidate()
        }
    }

    fun setLevel(v: Float) {
        targetLevel = v.coerceIn(0f, 1f)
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
            Mode.IDLE -> 0.03f * sin(t * 2.2f)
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

        // 2. ripple rings (listening / speaking)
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

        // 4. icon in the middle
        icon?.let {
            val s = (r * 0.42f).toInt()
            it.setTint(Color.WHITE)
            it.alpha = if (mode == Mode.THINKING) (160 + 90 * sin(t * 6f)).toInt().coerceIn(60, 255) else 255
            it.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
            it.draw(canvas)
        }
    }
}
