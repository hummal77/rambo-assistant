package com.zuii.rambo

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File

/** Lets the camera app save its photo into Rambo's private cache (no extra libraries needed). */
class ImageProvider : ContentProvider() {
    companion object {
        const val AUTH = "com.zuii.rambo.images"
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val name = uri.lastPathSegment?.replace("/", "") ?: return null
        val f = File(ctx.cacheDir, name)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode) or ParcelFileDescriptor.MODE_CREATE)
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

/**
 * Rambo's eyes: camera / gallery / screenshot -> Gemini Vision -> spoken answer.
 * "Yeh kya hai?", "Is ko translate karo", "Yeh sawal hal karo", "Meri screen pe kya hai?"
 */
class VisionActivity : Activity() {

    companion object {
        const val EXTRA_MODE = "mode"           // camera | gallery | screen
        const val EXTRA_Q = "question"
        @Volatile var pendingBitmap: Bitmap? = null   // set by the screenshot helper
        private const val REQ_CAMERA = 11
        private const val REQ_GALLERY = 12
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var orb: OrbView
    private lateinit var status: TextView
    private lateinit var preview: ImageView
    private lateinit var answer: TextView
    private lateinit var askEt: EditText
    private var jpeg: String? = null
    private var question = ""
    private var busy = false

    private fun dp(v: Int) = Ui.dp(this, v)
    private val camFile get() = File(cacheDir, "vision.jpg")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        question = intent.getStringExtra(EXTRA_Q)?.takeIf { it.isNotBlank() } ?: "Yeh kya hai? Detail mein batao."
        buildUi()
        WakeWordService.instance?.pause()
        when (intent.getStringExtra(EXTRA_MODE)) {
            "gallery" -> openGallery()
            "screen" -> {
                val b = pendingBitmap
                pendingBitmap = null
                if (b != null) use(b) else status.text = "Screenshot nahi mila"
            }
            else -> openCamera()
        }
    }

    override fun onDestroy() {
        WakeWordService.instance?.resume()
        super.onDestroy()
    }

    // ------------------------------------------------------------ UI
    private fun buildUi() {
        val sv = ScrollView(this).apply { setBackgroundColor(Ui.BG); isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(40))
        }
        sv.addView(col)

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(Ui.iconButton(this, R.drawable.ic_close, Ui.MUTED, Ui.SURFACE2) { Speaker.stop(); finish() })
        bar.addView(Ui.text(this, "RAMBO VISION", 13f, Ui.TEXT, Ui.BLACK, 0.25f).apply {
            setPadding(dp(14), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(Ui.iconButton(this, R.drawable.ic_eye, Ui.RED, Ui.RED_SOFT) { openCamera() })
        bar.addView(Ui.iconButton(this, R.drawable.ic_image, Ui.RED, Ui.RED_SOFT) { openGallery() },
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(8) })
        col.addView(bar)

        // photo
        val frame = FrameLayout(this).apply {
            background = Ui.rounded(this@VisionActivity, Ui.SURFACE, 26, Ui.STROKE)
            clipToOutline = true
        }
        preview = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        orb = OrbView(this, R.drawable.ic_eye).apply { mode = OrbView.Mode.THINKING }
        frame.addView(orb, FrameLayout.LayoutParams(dp(120), dp(120), Gravity.CENTER))
        col.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)).apply { topMargin = dp(18) })

        status = Ui.text(this, "", 12f, Ui.RED, Ui.BOLD, 0.2f).apply { setPadding(dp(4), dp(16), 0, 0) }
        col.addView(status)

        val card = Ui.card(this).apply { setPadding(dp(18), dp(16), dp(18), dp(18)) }
        card.addView(Ui.text(this, "", 12.5f, Ui.MUTED, Ui.MEDIUM).apply { tag = "q" })
        answer = Ui.text(this, "Photo lo ya gallery se chuno…", 16.5f, Ui.TEXT).apply {
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(0f, 1.2f)
            setTextIsSelectable(true)
        }
        card.addView(answer)
        col.addView(card, Ui.lp().apply { topMargin = dp(10) })

        // follow-up question
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@VisionActivity, Ui.SURFACE, 20, Ui.STROKE)
            setPadding(dp(16), dp(6), dp(6), dp(6))
        }
        askEt = EditText(this).apply {
            hint = "Is photo ke baare mein kuch aur poocho…"
            setHintTextColor(Ui.DIM); setTextColor(Ui.TEXT); textSize = 15f; background = null
            setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> followUp(); true }
        }
        box.addView(askEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(Ui.iconButton(this, R.drawable.ic_send, Color.WHITE, Ui.RED) { followUp() },
            LinearLayout.LayoutParams(dp(46), dp(46)))
        col.addView(box, Ui.lp().apply { topMargin = dp(12) })

        // presets
        val chips = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, 0) }
        listOf(
            "Yeh kya hai? Detail mein batao.",
            "Is mein jo likha hai parh ke Urdu mein samjhao.",
            "Is sawal ko step by step hal karo.",
            "Is ka English mein translation karo."
        ).forEach { q ->
            chips.addView(Ui.chip(this, R.drawable.ic_bolt, q) { ask(q) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        col.addView(chips)
        setContentView(sv)
    }

    // ------------------------------------------------------------ getting a picture
    private fun openCamera() {
        try {
            camFile.delete()
            val uri = Uri.parse("content://${ImageProvider.AUTH}/vision.jpg")
            val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = android.content.ClipData.newRawUri("", uri)
            startActivityForResult(i, REQ_CAMERA)
            status.text = "CAMERA KHUL RAHA HAI…"
        } catch (e: Exception) {
            Toast.makeText(this, "Camera app nahi mili", Toast.LENGTH_SHORT).show()
            openGallery()
        }
    }

    private fun openGallery() {
        try {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_GALLERY)
        } catch (e: Exception) {
            Toast.makeText(this, "Gallery nahi khuli", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            if (jpeg == null) finish()
            return
        }
        val bmp: Bitmap? = try {
            when (requestCode) {
                REQ_CAMERA -> decode { BitmapFactory.decodeFile(camFile.absolutePath, it) }
                REQ_GALLERY -> data?.data?.let { u ->
                    decode { o -> contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) } }
                }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
        if (bmp == null) {
            status.text = "PHOTO LOAD NAHI HUI"
            return
        }
        use(bmp)
    }

    /** Loads a picture at a sensible size (max ~1280px) so it uploads fast. */
    private fun decode(load: (BitmapFactory.Options?) -> Bitmap?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        load(bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1280 || bounds.outHeight / (sample * 2) >= 1280) sample *= 2
        return load(BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun use(src: Bitmap) {
        val maxSide = 1280f
        val scale = minOf(1f, maxSide / maxOf(src.width, src.height))
        val b = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        preview.setImageBitmap(b)
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 82, out)
        jpeg = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        ask(question)
    }

    // ------------------------------------------------------------ asking Gemini
    private fun followUp() {
        val q = askEt.text.toString().trim()
        if (q.isEmpty()) return
        askEt.setText("")
        ask(q)
    }

    private fun ask(q: String) {
        val img = jpeg
        if (img == null) {
            Toast.makeText(this, "Pehle photo lo", Toast.LENGTH_SHORT).show()
            return
        }
        if (busy) return
        busy = true
        question = q
        Speaker.stop()
        (answer.parent as? LinearLayout)?.findViewWithTag<TextView>("q")?.text = "“$q”"
        answer.text = ""
        status.text = "DEKH ${G.raha(this).uppercase()} HUN…"
        orb.visibility = View.VISIBLE
        orb.mode = OrbView.Mode.THINKING
        val app = applicationContext
        Thread {
            val res = Brain.vision(app, img, q)
            main.post {
                if (isFinishing) return@post
                busy = false
                orb.visibility = View.GONE
                status.text = ""
                answer.text = res.first
                Memory.logChat(app, "📷 $q", res.first)
                Speaker.say(this, res.first, res.second)
            }
        }.start()
    }
}
