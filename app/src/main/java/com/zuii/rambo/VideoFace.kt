package com.zuii.rambo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import java.io.File

/** Anything that can be Rambo's face: the drawn core / face / photo, or the video avatar. */
interface RamboFace {
    var mode: OrbView.Mode
    fun setLevel(v: Float)
    fun react(happy: Boolean)
}

object Avatars {
    fun idleFile(c: Context) = File(c.filesDir, "avatar_idle.mp4")
    fun talkFile(c: Context) = File(c.filesDir, "avatar_talk.mp4")
    fun hasVideo(c: Context) = talkFile(c).exists()

    /** The main Rambo face for Home, the pop-up and the bubble. */
    fun create(c: Context): View =
        if (Prefs.get(c, "avatar", "face") == "video" && hasVideo(c)) VideoFace(c) else OrbView(c)
}

/**
 * Video avatar: two short AI-made clips of the same person.
 *  - idle clip: breathing / blinking, mouth closed
 *  - talking clip: speaking naturally
 * Both loop silently. While Rambo's voice is actually making sound, the talking clip fades in;
 * in the pauses between words it fades back to idle, so the lips move only when sound comes out.
 */
class VideoFace(context: Context) : FrameLayout(context), RamboFace {

    private val glow = OrbView(context, R.drawable.ic_mic, bare = true)
    private val circle = FrameLayout(context)
    private val idleView = TextureView(context)
    private val talkView = TextureView(context)
    private var idlePlayer: MediaPlayer? = null
    private var talkPlayer: MediaPlayer? = null
    private val hasIdle = Avatars.idleFile(context).exists()

    private var talkAlpha = 0f
    private var talking = false
    private var lastLoud = 0L
    private var bounce = 0f
    private var ringView: View? = null

    override var mode: OrbView.Mode
        get() = glow.mode
        set(v) { glow.mode = v }

    override fun setLevel(v: Float) = glow.setLevel(v)

    override fun react(happy: Boolean) {
        glow.react(happy)
        if (happy) bounce = 1f
    }

    init {
        clipChildren = false
        addView(glow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        circle.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
        circle.clipToOutline = true
        circle.setBackgroundColor(Ui.SURFACE)
        circle.addView(idleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        circle.addView(talkView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        talkView.alpha = if (hasIdle) 0f else 1f
        addView(circle, LayoutParams(0, 0, Gravity.CENTER))
        // a thin theme-coloured ring on top
        addView(object : View(context) {
            private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE
            }
            override fun onDraw(canvas: android.graphics.Canvas) {
                val d = circle.width
                if (d <= 0) return
                p.strokeWidth = d * 0.025f
                p.color = Ui.alpha(Ui.RED, if (talking) 255 else 200)
                canvas.drawCircle(width / 2f, height / 2f, d / 2f - p.strokeWidth / 3f, p)
            }
        }.also { ring -> ringView = ring }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        setup(idleView, Avatars.idleFile(context)) { idlePlayer = it }
        setup(talkView, Avatars.talkFile(context)) { talkPlayer = it }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val d = (minOf(w, h) * 0.66f).toInt()
        circle.layoutParams = LayoutParams(d, d, Gravity.CENTER)
    }

    private fun setup(view: TextureView, file: File, done: (MediaPlayer) -> Unit) {
        if (!file.exists()) return
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                try {
                    val mp = MediaPlayer()
                    mp.setDataSource(file.absolutePath)
                    mp.setSurface(Surface(st))
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    mp.setOnVideoSizeChangedListener { _, vw, vh -> crop(view, vw, vh) }
                    mp.setOnPreparedListener { it.start() }
                    mp.prepareAsync()
                    done(mp)
                } catch (_: Exception) {}
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                val mp = if (view === idleView) idlePlayer else talkPlayer
                if (mp != null) crop(view, mp.videoWidth, mp.videoHeight)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (view === idleView) { idlePlayer?.release(); idlePlayer = null }
                else { talkPlayer?.release(); talkPlayer = null }
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    /** Fill the circle with the video (centre-crop, a little bias towards the top where the face is). */
    private fun crop(view: TextureView, vw: Int, vh: Int) {
        if (vw <= 0 || vh <= 0 || view.width <= 0) return
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val scale = maxOf(w / vw, h / vh)
        val sx = vw * scale / w
        val sy = vh * scale / h
        val m = Matrix()
        m.setScale(sx, sy, w / 2f, h / 2f)
        // portrait videos: move up a bit so the face (not the chest) is in the middle
        if (vh > vw) m.postTranslate(0f, (vh * scale - h) * 0.18f)
        view.setTransform(m)
    }

    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { tick() }
    }

    private fun tick() {
        val speaking = glow.mode == OrbView.Mode.SPEAKING ||
            ((glow.mode == OrbView.Mode.IDLE || glow.mode == OrbView.Mode.HAPPY) && Speaker.isSpeaking())
        val now = System.currentTimeMillis()
        val loud = if (Speaker.levelLive) Speaker.level > 0.18f else speaking
        if (speaking && loud) {
            talking = true
            lastLoud = now
        } else if (talking && now - lastLoud > if (speaking) 240 else 60) {
            talking = false
        }
        if (hasIdle) {
            val target = if (talking) 1f else 0f
            talkAlpha += (target - talkAlpha) * 0.34f
            talkView.alpha = talkAlpha
        } else {
            // only a talking clip: freeze it in the pauses
            talkPlayer?.let { p ->
                try {
                    if (talking && !p.isPlaying) p.start()
                    if (!talking && p.isPlaying) p.pause()
                } catch (_: Exception) {}
            }
        }
        // happy bounce + subtle "alive" breathing of the circle
        bounce *= 0.9f
        val s = 1f + 0.012f * kotlin.math.sin(now / 900.0).toFloat() + bounce * 0.05f
        circle.scaleX = s
        circle.scaleY = s
        ringView?.invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clock.start()
        try { idlePlayer?.start(); talkPlayer?.start() } catch (_: Exception) {}
    }

    override fun onDetachedFromWindow() {
        clock.cancel()
        try { idlePlayer?.pause(); talkPlayer?.pause() } catch (_: Exception) {}
        super.onDetachedFromWindow()
    }
}
