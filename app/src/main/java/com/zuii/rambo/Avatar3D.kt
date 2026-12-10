package com.zuii.rambo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.File
import java.io.FileInputStream

/**
 * Rambo as a 3D anime girl (VRM model made in VRoid Studio).
 * Drawn by three.js inside a small WebView; this view feeds it the mouth shape of the letter
 * being spoken right now (Speaker.mouth) and the mood (listening / thinking / happy / sad).
 * The .vrm file stays on the phone (filesDir/avatar.vrm) and is served to the page locally.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class Avatar3D(context: Context) : FrameLayout(context), RamboFace {

    companion object {
        fun modelFile(c: Context) = File(c.filesDir, "avatar.vrm")
        fun hasModel(c: Context) = modelFile(c).let { it.exists() && it.length() > 1000 }

        /** Copies a picked .vrm into the app. Returns null when OK, else a short error. */
        fun import(c: Context, uri: android.net.Uri): String? {
            val tmp = File(c.filesDir, "avatar_new.vrm")
            try {
                c.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    ?: return "File nahi khuli"
                // a VRM is a binary glTF ("glTF" magic) with a VRM extension in its JSON part
                val head = ByteArray(20)
                FileInputStream(tmp).use { it.read(head) }
                if (String(head, 0, 4, Charsets.US_ASCII) != "glTF") { tmp.delete(); return "Yeh .vrm file nahi hai" }
                val jsonLen = (head[12].toInt() and 0xff) or ((head[13].toInt() and 0xff) shl 8) or
                    ((head[14].toInt() and 0xff) shl 16) or ((head[15].toInt() and 0xff) shl 24)
                val json = ByteArray(minOf(jsonLen, 4_000_000).coerceAtLeast(0))
                FileInputStream(tmp).use { it.skip(20); it.read(json) }
                val js = String(json, Charsets.UTF_8)
                if (!js.contains("VRMC_vrm") && !js.contains("\"VRM\"")) { tmp.delete(); return "Is file mein VRM model nahi mila" }
                val dst = modelFile(c)
                dst.delete()
                if (!tmp.renameTo(dst)) { tmp.delete(); return "Save nahi hua" }
                return null
            } catch (e: Exception) {
                tmp.delete()
                return "Error: ${e.message}"
            }
        }
    }

    private val glow = OrbView(context, R.drawable.ic_mic, bare = true)
    private val circle = FrameLayout(context)
    private val web = WebView(context)
    private val status = android.widget.TextView(context)
    private var loaded = false
    private var reactUntil = 0L
    private var reactHappy = true
    @Volatile private var curMode = OrbView.Mode.IDLE

    override var mode: OrbView.Mode
        get() = glow.mode
        set(v) { glow.mode = v; curMode = v }

    override fun setLevel(v: Float) = glow.setLevel(v)

    override fun react(happy: Boolean) {
        glow.react(happy)
        reactHappy = happy
        reactUntil = System.currentTimeMillis() + 2200
    }

    /** Called by the page ~60 times a second: "VIS,amount,MODE". */
    inner class Bridge {
        @JavascriptInterface
        fun state(): String {
            val now = System.currentTimeMillis()
            val talking = curMode == OrbView.Mode.SPEAKING || Speaker.isSpeaking()
            val (vis, amt) = if (talking) Speaker.mouth() else (Vis.REST to 0f)
            val m = when {
                now < reactUntil -> if (reactHappy) "HAPPY" else "SAD"
                curMode == OrbView.Mode.HAPPY -> "HAPPY"
                curMode == OrbView.Mode.SAD -> "SAD"
                talking -> "SPEAKING"
                curMode == OrbView.Mode.LISTENING -> "LISTENING"
                curMode == OrbView.Mode.THINKING -> "THINKING"
                else -> "IDLE"
            }
            return "${vis.name},${"%.3f".format(java.util.Locale.US, amt)},$m"
        }

        @JavascriptInterface
        fun ready() {
            post { loaded = true; status.visibility = View.GONE }
        }

        @JavascriptInterface
        fun progress(pct: Int) {
            post { if (!loaded) status.text = "3D Rambo aa rahi hai\u2026 $pct%" }
        }

        @JavascriptInterface
        fun error(msg: String) {
            android.util.Log.w("Rambo3D", msg)
            post { if (!loaded) { status.visibility = View.VISIBLE; status.text = "3D error:\n" + msg.take(160) } }
        }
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
        // deep red studio backdrop behind her
        circle.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(Ui.mix(Ui.RED_DARK, Color.BLACK, 0.15f), Ui.mix(Ui.RED_DARK, Color.BLACK, 0.7f), Color.BLACK)
            gradientRadius = 400f
            setGradientCenter(0.5f, 0.42f)
        }
        web.setBackgroundColor(Color.TRANSPARENT)
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isClickable = false
        web.isFocusable = false
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            mediaPlaybackRequiresUserGesture = true
        }
        web.addJavascriptInterface(Bridge(), "RamboBridge")
        WebView.setWebContentsDebuggingEnabled(true)
        web.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) Bridge().error(m.message())
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                // blob:/data: (textures inside the model) are handled by the WebView itself
                if (url.scheme != "http" && url.scheme != "https") return null
                if (url.host != "rambo.local") return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream())
                val headers = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-cache")
                return try {
                    when (url.path) {
                        "/avatar.html" -> WebResourceResponse("text/html", "utf-8", 200, "OK", headers, context.assets.open("avatar/avatar.html"))
                        "/rambo3d.js" -> WebResourceResponse("application/javascript", "utf-8", 200, "OK", headers, context.assets.open("avatar/rambo3d.js"))
                        "/model.vrm" -> WebResourceResponse("model/gltf-binary", null, 200, "OK", headers, FileInputStream(modelFile(context)))
                        else -> WebResourceResponse("text/plain", "utf-8", 404, "Not found", headers, "".byteInputStream())
                    }
                } catch (e: Exception) {
                    WebResourceResponse("text/plain", "utf-8", 404, "Not found", headers, "".byteInputStream())
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        circle.addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        status.setTextColor(Color.WHITE)
        status.textSize = 11f
        status.gravity = Gravity.CENTER
        status.setPadding(24, 24, 24, 24)
        status.text = "3D Rambo aa rahi hai\u2026"
        circle.addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        postDelayed({
            if (!loaded && status.text.startsWith("3D Rambo aa rahi hai")) status.text = "3D load nahi hui (30 sec).\nSettings mein .vrm dobara chuno"
        }, 30000)
        addView(circle, LayoutParams(0, 0, Gravity.CENTER))
        addView(object : View(context) {
            private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE
            }
            override fun onDraw(canvas: android.graphics.Canvas) {
                val d = circle.width
                if (d <= 0) return
                p.strokeWidth = d * 0.025f
                p.color = Ui.alpha(Ui.RED, 210)
                canvas.drawCircle(width / 2f, height / 2f, d / 2f - p.strokeWidth / 3f, p)
            }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val zoom = Prefs.get(context, "av3d_zoom", "1")
        web.loadUrl("https://rambo.local/avatar.html?zoom=$zoom")
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val d = (minOf(w, h) * 0.66f).toInt()
        circle.layoutParams = LayoutParams(d, d, Gravity.CENTER)
        (circle.background as? GradientDrawable)?.gradientRadius = d * 0.72f
    }

    // taps go to this view (open chat etc.), never into the web page
    override fun onInterceptTouchEvent(ev: android.view.MotionEvent?) = true

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) web.onResume() else web.onPause()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        try {
            web.stopLoading()
            web.removeJavascriptInterface("RamboBridge")
            web.destroy()
        } catch (_: Exception) {}
    }
}
