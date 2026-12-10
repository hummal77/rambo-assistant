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
    fun packDir(c: Context) = File(c.filesDir, "face_pack")
    /** Face pack = idle video + real mouth shapes, for letter-by-letter lip-sync. */
    fun hasPack(c: Context) = File(packDir(c), "face.json").exists() && File(packDir(c), "mouths.png").exists() &&
        File(packDir(c), "idle.mp4").exists()
    fun hasVideo(c: Context) = hasPack(c) || talkFile(c).exists()

    /** The main Rambo face for Home, the pop-up and the bubble. */
    fun create(c: Context): View {
        val av = Prefs.get(c, "avatar", "face")
        return when {
            av == "3d" && Avatar3D.hasModel(c) -> Avatar3D(c)
            av == "video" && hasVideo(c) -> VideoFace(c)
            else -> OrbView(c)
        }
    }

    /** Unpacks a face pack .zip (idle.mp4, mouths.png, face.json). Returns true when it's valid. */
    fun importPack(c: Context, uri: android.net.Uri): Boolean {
        val tmp = File(c.filesDir, "face_pack_new")
        tmp.deleteRecursively(); tmp.mkdirs()
        val allowed = setOf("idle.mp4", "mouths.png", "face.json")
        c.contentResolver.openInputStream(uri)?.use { raw ->
            java.util.zip.ZipInputStream(raw.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.substringAfterLast('/')
                    if (!e.isDirectory && name in allowed) {
                        File(tmp, name).outputStream().use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                }
            }
        } ?: return false
        val ok = allowed.all { File(tmp, it).exists() } && try { FacePack.load(tmp) != null } catch (e: Exception) { false }
        if (!ok) { tmp.deleteRecursively(); return false }
        val dir = packDir(c)
        dir.deleteRecursively()
        return tmp.renameTo(dir)
    }
}

/** Real mouth shapes cut from the avatar's own face, laid out in one sprite sheet. */
class FacePack(
    val sheet: android.graphics.Bitmap,
    val size: Float,                 // video size the patch coordinates refer to (e.g. 720)
    val px: Float, val py: Float,    // where the mouth patch goes on the video
    val pw: Int, val ph: Int,
    val cols: Int,
    val shapes: Map<Vis, IntArray>,   // sprite indices per mouth shape, smallest opening first
) {
    fun src(i: Int): android.graphics.Rect {
        val r = i / cols; val q = i % cols
        return android.graphics.Rect(q * pw, r * ph, (q + 1) * pw, (r + 1) * ph)
    }

    companion object {
        fun load(dir: File): FacePack? {
            val j = org.json.JSONObject(File(dir, "face.json").readText())
            val bmp = android.graphics.BitmapFactory.decodeFile(File(dir, "mouths.png").absolutePath) ?: return null
            val p = j.getJSONObject("patch")
            val sh = j.getJSONObject("shapes")
            fun arr(k: String): IntArray {
                val a = sh.optJSONArray(k) ?: return IntArray(0)
                return IntArray(a.length()) { a.getInt(it) }
            }
            val shapes = mapOf(Vis.A to arr("A"), Vis.E to arr("E"), Vis.O to arr("O"))
            if (shapes[Vis.A]!!.isEmpty()) return null
            return FacePack(bmp, j.optDouble("size", 720.0).toFloat(), p.getDouble("x").toFloat(), p.getDouble("y").toFloat(),
                p.getInt("w"), p.getInt("h"), j.optInt("cols", 4), shapes)
        }
    }
}

/** Draws the current mouth shape on top of the idle video, cross-fading between shapes. */
class MouthLayer(context: Context, private val pack: FacePack) : View(context) {
    private var cur = -1
    private var prev = -1
    private var fade = 1f
    private var layer = 0f          // 0 = idle video's own (closed) mouth, 1 = mouth patch fully shown
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val dst = android.graphics.RectF()

    /** vis + amount (0..1) -> picks the sprite. Call every frame. */
    fun update(vis: Vis, amount: Float) {
        val list = when (vis) {
            Vis.A -> pack.shapes[Vis.A]
            Vis.E -> pack.shapes[Vis.E]?.takeIf { it.isNotEmpty() } ?: pack.shapes[Vis.A]
            Vis.O -> pack.shapes[Vis.O]?.takeIf { it.isNotEmpty() } ?: pack.shapes[Vis.A]
            Vis.C -> pack.shapes[Vis.E]?.takeIf { it.isNotEmpty() } ?: pack.shapes[Vis.A]
            Vis.REST -> null
        }
        val show = list != null && amount > 0.1f
        layer += ((if (show) 1f else 0f) - layer) * (if (show) 0.55f else 0.4f)
        if (show) {
            val n = list!!.size
            val idx = list[(amount.coerceIn(0f, 1f) * (n - 1) + 0.5f).toInt().coerceIn(0, n - 1)]
            if (idx != cur) {
                prev = if (layer > 0.05f) cur else -1
                cur = idx
                fade = 0f
            }
        }
        fade = (fade + 0.34f).coerceAtMost(1f)
        invalidate()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        if (cur < 0 || layer < 0.02f) return
        val k = width / pack.size
        dst.set(pack.px * k, pack.py * k, (pack.px + pack.pw) * k, (pack.py + pack.ph) * k)
        if (prev >= 0 && fade < 1f) {
            paint.alpha = (255 * layer).toInt()
            canvas.drawBitmap(pack.sheet, pack.src(prev), dst, paint)
            paint.alpha = (255 * layer * fade).toInt()
        } else {
            paint.alpha = (255 * layer).toInt()
        }
        canvas.drawBitmap(pack.sheet, pack.src(cur), dst, paint)
    }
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
    private val pack: FacePack? = if (Avatars.hasPack(context)) try { FacePack.load(Avatars.packDir(context)) } catch (e: Exception) { null } else null
    private val mouthLayer: MouthLayer? = pack?.let { MouthLayer(context, it) }
    private val idleSrc: File = if (pack != null) File(Avatars.packDir(context), "idle.mp4") else Avatars.idleFile(context)
    private val hasIdle = idleSrc.exists()
    private var mouthAmt = 0f
    private var mouthVis = Vis.REST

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
        if (mouthLayer != null) {
            circle.addView(mouthLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            circle.addView(talkView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            talkView.alpha = if (hasIdle) 0f else 1f
        }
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

        setup(idleView, idleSrc) { idlePlayer = it }
        if (mouthLayer == null) setup(talkView, Avatars.talkFile(context)) { talkPlayer = it }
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
        val ml = mouthLayer
        if (ml != null) {
            // letter-by-letter lip-sync: the mouth shape that matches the sound being spoken right now
            val (vis, amt) = if (speaking) Speaker.mouth() else (Vis.REST to 0f)
            if (vis != Vis.REST) mouthVis = vis
            val target = if (vis == Vis.REST) 0f else amt
            mouthAmt += (target - mouthAmt) * (if (target > mouthAmt) 0.6f else 0.45f)
            talking = mouthAmt > 0.1f
            ml.update(if (mouthAmt > 0.1f) mouthVis else Vis.REST, mouthAmt)
        } else if (hasIdle) {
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
