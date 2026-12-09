package com.zuii.rambo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView

/** Rambo design system: black + red. */
object Ui {
    val BG = Color.parseColor("#09090B")
    val SURFACE = Color.parseColor("#131316")
    val SURFACE2 = Color.parseColor("#1C1C21")
    val STROKE = Color.parseColor("#26262D")
    // Accent colours: "RED" is the theme colour (red by default, can be blue / gold / violet / emerald).
    var RED = Color.parseColor("#FF2E3E")
    var RED_DARK = Color.parseColor("#B3121F")
    var RED_SOFT = Color.parseColor("#2A0E12")
    var HERO_TOP = Color.parseColor("#3D0A12")
    var HERO_MID = Color.parseColor("#17080A")
    var EDGE = Color.parseColor("#3A1A1F")

    val THEMES = listOf(
        "crimson" to "#FF2E3E", "ocean" to "#2E8BFF", "gold" to "#FFB020", "violet" to "#9B5CFF", "emerald" to "#12D98A"
    )

    fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    )

    fun alpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    /** Call once in each screen's onCreate: picks the colours of the chosen theme. */
    fun applyTheme(c: Context) {
        val hex = THEMES.firstOrNull { it.first == Prefs.theme(c) }?.second ?: "#FF2E3E"
        RED = Color.parseColor(hex)
        RED_DARK = mix(RED, Color.BLACK, 0.3f)
        RED_SOFT = mix(RED, BG, 0.84f)
        HERO_TOP = mix(RED, Color.BLACK, 0.76f)
        HERO_MID = mix(RED, Color.BLACK, 0.9f)
        EDGE = mix(RED, Color.BLACK, 0.78f)
    }
    val TEXT = Color.parseColor("#F5F5F7")
    val MUTED = Color.parseColor("#9A9AA3")
    val DIM = Color.parseColor("#5E5E66")

    val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val BLACK: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    fun dp(c: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()
    fun dpf(c: Context, v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics)

    fun rounded(c: Context, color: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dpf(c, radiusDp.toFloat())
            if (strokeColor != null) setStroke(dp(c, strokeDp), strokeColor)
        }

    /** Adds a touch ripple on top of a background. */
    fun pressable(c: Context, bg: GradientDrawable, radiusDp: Int): RippleDrawable {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dpf(c, radiusDp.toFloat()) }
        return RippleDrawable(ColorStateList.valueOf(alpha(RED, 50)), bg, mask)
    }

    fun text(c: Context, t: String, size: Float, color: Int = TEXT, face: Typeface = REGULAR, spacing: Float = 0f) =
        TextView(c).apply {
            text = t
            textSize = size
            setTextColor(color)
            typeface = face
            if (spacing != 0f) letterSpacing = spacing
        }

    fun icon(c: Context, res: Int, color: Int, sizeDp: Int) = ImageView(c).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
    }

    /** Small red-tinted square holding an icon (used at the start of rows). */
    fun iconBadge(c: Context, res: Int, active: Boolean = true): FrameLayout = FrameLayout(c).apply {
        background = rounded(c, if (active) RED_SOFT else SURFACE2, 12)
        val i = icon(c, res, if (active) RED else MUTED, 20)
        addView(i, FrameLayout.LayoutParams(dp(c, 20), dp(c, 20), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(c, 40), dp(c, 40))
    }

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(c, SURFACE, 22, STROKE)
        setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6))
    }

    fun sectionLabel(c: Context, t: String, right: String? = null): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(c, 4), dp(c, 26), dp(c, 4), dp(c, 10))
        addView(text(c, t.uppercase(), 12f, MUTED, BOLD, 0.12f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (right != null) addView(text(c, right, 12f, RED, BOLD, 0.05f).apply { tag = "right" })
    }

    fun divider(c: Context): View = View(c).apply {
        setBackgroundColor(STROKE)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            marginStart = dp(c, 68); marginEnd = dp(c, 12)
        }
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(w, h)

    /** Big red pill button. */
    fun primaryButton(c: Context, t: String, onClick: () -> Unit): TextView = text(c, t, 16f, Color.WHITE, BOLD, 0.02f).apply {
        gravity = Gravity.CENTER
        val g = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(RED, mix(RED, Color.BLACK, 0.15f))).apply {
            cornerRadius = dpf(c, 16f)
        }
        background = pressable(c, g, 16)
        elevation = dpf(c, 6f)
        setOnClickListener { onClick() }
        minHeight = dp(c, 56)
    }

    /** Outlined secondary button. */
    fun ghostButton(c: Context, t: String, onClick: () -> Unit): TextView = text(c, t, 15f, RED, BOLD).apply {
        gravity = Gravity.CENTER
        background = pressable(c, rounded(c, Color.TRANSPARENT, 14, alpha(RED, 0x55)), 14)
        setOnClickListener { onClick() }
        minHeight = dp(c, 50)
    }

    fun input(c: Context, hint: String, value: String, secret: Boolean = false): EditText = EditText(c).apply {
        this.hint = hint
        setText(value)
        setTextColor(TEXT)
        setHintTextColor(DIM)
        textSize = 15f
        typeface = MEDIUM
        setSingleLine(true)
        inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        background = rounded(c, SURFACE2, 14, STROKE)
        setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
    }

    fun spinner(c: Context, labels: List<String>): Spinner = Spinner(c, Spinner.MODE_DROPDOWN).apply {
        background = rounded(c, SURFACE2, 14, STROKE)
        setPopupBackgroundDrawable(ColorDrawable(SURFACE2))
        setPadding(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 4))
        setLabels(c, this, labels)
    }

    fun setLabels(c: Context, sp: Spinner, labels: List<String>) {
        sp.adapter = object : ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(TEXT); textSize = 15f; typeface = MEDIUM
                    setPadding(dp(c, 10), dp(c, 12), dp(c, 10), dp(c, 12))
                }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(TEXT); textSize = 15f
                    setBackgroundColor(SURFACE2)
                    setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14))
                }
        }
    }

    /** Two/three option pill switch, e.g. Girl | Boy. */
    fun segmented(c: Context, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit): LinearLayout {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(c, SURFACE2, 14, STROKE)
            setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
        }
        val views = mutableListOf<TextView>()
        fun paint(sel: String) {
            options.forEachIndexed { i, o ->
                val v = views[i]
                val on = o.first == sel
                v.background = if (on) rounded(c, RED, 11) else null
                v.setTextColor(if (on) Color.WHITE else MUTED)
            }
        }
        options.forEach { o ->
            val v = text(c, o.second, 14f, MUTED, BOLD).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(c, 11), 0, dp(c, 11))
                setOnClickListener { paint(o.first); onPick(o.first) }
            }
            views.add(v)
            row.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        paint(selected)
        return row
    }

    /** Rounded chip with icon, for quick commands. */
    fun chip(c: Context, iconRes: Int, t: String, onClick: () -> Unit): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = pressable(c, rounded(c, SURFACE, 100, STROKE), 100)
        setPadding(dp(c, 14), dp(c, 10), dp(c, 16), dp(c, 10))
        addView(icon(c, iconRes, RED, 16))
        addView(text(c, t, 13f, TEXT, MEDIUM).apply { setPadding(dp(c, 8), 0, 0, 0) })
        setOnClickListener { onClick() }
    }

    /** Red/grey switch. */
    fun switch(c: Context, checked: Boolean, onChange: (Boolean) -> Unit): android.widget.Switch =
        android.widget.Switch(c).apply {
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, MUTED))
            trackTintList = ColorStateList(states, intArrayOf(RED, SURFACE2))
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }

    /** Row with icon badge, title, subtitle and something on the right (switch, check, trash...). */
    fun row(c: Context, iconRes: Int, title: String, sub: String?, right: View?, onClick: (() -> Unit)? = null): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(c, 10), dp(c, 12), dp(c, 10), dp(c, 12))
            if (onClick != null) {
                background = pressable(c, rounded(c, Color.TRANSPARENT, 16), 16)
                setOnClickListener { onClick() }
            }
            addView(iconBadge(c, iconRes))
            val texts = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(c, 14), 0, dp(c, 8), 0)
            }
            texts.addView(text(c, title, 15f, TEXT, BOLD))
            if (!sub.isNullOrBlank()) texts.addView(text(c, sub, 12.5f, MUTED).apply { setPadding(0, dp(c, 2), 0, 0) })
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (right != null) addView(right)
        }

    /** Small round icon button (trash, plus, ...). */
    fun iconButton(c: Context, res: Int, tint: Int, bg: Int?, onClick: () -> Unit): FrameLayout = FrameLayout(c).apply {
        background = pressable(c, GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bg ?: Color.TRANSPARENT)
        }, 100)
        addView(icon(c, res, tint, 20), FrameLayout.LayoutParams(dp(c, 20), dp(c, 20), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(c, 40), dp(c, 40))
        setOnClickListener { onClick() }
    }

    fun emptyText(c: Context, t: String) = text(c, t, 13.5f, DIM).apply {
        setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
    }

    /** Small status pill like "● LIVE". */
    fun pill(c: Context): TextView = text(c, "", 11f, Color.WHITE, BOLD, 0.1f).apply {
        setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6))
    }

    fun setPill(c: Context, p: TextView, on: Boolean) {
        p.text = if (on) "●  LIVE" else "○  OFF"
        p.setTextColor(if (on) Color.WHITE else MUTED)
        p.background = if (on) rounded(c, RED, 100) else rounded(c, SURFACE2, 100, STROKE)
    }
}
