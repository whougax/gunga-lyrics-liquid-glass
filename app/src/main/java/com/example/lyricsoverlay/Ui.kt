package com.example.lyricsoverlay

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

object Perms {
    fun listener(c: Context) =
        Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")?.contains(c.packageName) == true
    fun overlay(c: Context) = Settings.canDrawOverlays(c)
    fun battery(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    fun notif(c: Context) = Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
    fun all(c: Context) = listener(c) && overlay(c) && battery(c) && notif(c)
}

// ┌──────────────────────────────────────────────────────────────────────┐
// │  Liquid Glass design system — Apple's visual language, adapted to    │
// │  Android. Glass is used for the navigation layer: panels, floating   │
// │  bars, buttons and toggles — never for long-form content. Everything │
// │  sits over a fine dot grid so the refraction has texture to bend.    │
// │  On low-end phones we keep translucency, sheen and rim and drop the  │
// │  expensive lens passes (see GlassKit / glassCapable).                │
// └──────────────────────────────────────────────────────────────────────┘
object Ui {
    val swatches = listOf(
        Color.WHITE, Color.BLACK, Color.rgb(255, 214, 0), Color.rgb(0, 229, 255), Color.rgb(255, 64, 160),
        Color.rgb(127, 119, 221), Color.rgb(29, 158, 117), Color.rgb(250, 160, 60), Color.rgb(230, 57, 70),
        Color.rgb(102, 210, 90), Color.rgb(60, 120, 255), Color.rgb(18, 18, 22)
    )

    fun dark(c: Context) = Style.prefs(c).getBoolean("ui_dark", true)
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()
    private fun pal(c: Context): Theme? = Themes.themed(c)?.takeIf { !it.glass }?.let { if (dark(c)) it else Themes.lightOf(Themes.index(c)) }
    fun bg(c: Context) = pal(c)?.bg ?: if (dark(c)) Color.rgb(9, 9, 11) else Color.rgb(242, 242, 244)

    fun pageBg(c: Context): Drawable {
        val img = if (Style.prefs(c).getBoolean("bgCustom", false)) Backgrounds.custom(c) else null
        if (img != null) return ImageBackdrop(img, bg(c), dark(c))
        return if (Style.prefs(c).getInt("ui_fill", 0) == 0) android.graphics.drawable.ColorDrawable(bg(c))
        else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bg(c), surface(c)))
    }

    fun fg(c: Context) = pal(c)?.fg ?: if (dark(c)) Color.rgb(245, 245, 247) else Color.rgb(20, 20, 22)
    fun sub(c: Context) = if (dark(c)) Color.argb(130, 255, 255, 255) else Color.argb(130, 0, 0, 0)
    fun surface(c: Context) = Themes.themed(c)?.let { if (dark(c) || it.glass) it.surface else Themes.lightOf(Themes.index(c)).surface }
        ?: if (dark(c)) Color.rgb(22, 22, 25) else Color.WHITE
    fun hairline(c: Context) = if (dark(c)) Color.argb(22, 255, 255, 255) else Color.argb(18, 0, 0, 0)
    // Accent: Apple-style tinted glass pulse.
    fun accent(c: Context) = if (dark(c)) Color.rgb(10, 132, 255) else Color.rgb(0, 122, 255)

    // Whether the phone can afford the full AGSL lens/dispersion glass pass.
    fun glassCapable(c: Context) = Gfx.canFullGlass(c)

    fun applyWindow(a: Activity) {
        a.window.statusBarColor = bg(a)
        a.window.navigationBarColor = bg(a)
        a.window.decorView.systemUiVisibility = if (dark(a)) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    // ── Glass surfaces ───────────────────────────────────────────────────
    // A translucent glass panel: tinted fill + a top sheen + a hairline rim.
    // [prominent] makes it denser for primary buttons/cards.
    fun glassBg(c: Context, radiusDp: Int = 22, prominent: Boolean = false): Drawable {
        return GlassSurfaceDrawable(c, radiusDp, prominent)
    }

    // Legacy helpers: a theme-aware glass card. Kept so existing screens work unchanged.
    fun card(c: Context): Drawable {
        val th = Themes.themed(c)
        if (th != null && th.glass) return glassBg(c, 20, true)
        return glassBg(c, 20, false)
    }

    // ── Motion ───────────────────────────────────────────────────────────
    // Subtle press feedback, matched to iOS's interactive glass.
    fun press(v: View) {
        v.setOnTouchListener { view, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.85f).setDuration(80).start()
            } else if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220)
                    .setInterpolator(OvershootInterpolator(1.4f)).start()
            }
            false
        }
    }

    // A gentle slide-up + fade used when a screen first appears.
    fun animateIn(v: View, delayMs: Long = 0L) {
        v.alpha = 0f
        v.translationY = dp(v.context, 14).toFloat()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(320L).start()
    }

    fun lp(c: Context) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(c, 10) }

    // ── Typography ───────────────────────────────────────────────────────
    fun text(c: Context, t: String, size: Float, bold: Boolean = false, muted: Boolean = false) = TextView(c).apply {
        text = t
        textSize = size
        setTextColor(if (muted) sub(c) else fg(c))
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    // A large iOS-style screen title with an optional subtitle.
    fun header(c: Context, title: String, subtitle: String = ""): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(c, title, 30f, bold = true).apply { letterSpacing = -0.01f })
        if (subtitle.isNotEmpty()) addView(text(c, subtitle, 14f, muted = true).apply { setPadding(0, dp(c, 4), 0, 0) })
    }

    // ── Buttons ──────────────────────────────────────────────────────────
    // Primary action: a prominent glass capsule.
    fun button(c: Context, label: String, onClick: () -> Unit) = TextView(c).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(bg(c))
        background = GradientDrawable().apply {
            cornerRadius = dp(c, 16).toFloat()
            setColor(fg(c))
        }
        setPadding(dp(c, 16), dp(c, 15), dp(c, 16), dp(c, 15))
        layoutParams = lp(c)
        press(this)
        setOnClickListener { onClick() }
    }

    // Secondary action: outlined hairline button.
    fun outlineButton(c: Context, label: String, onClick: () -> Unit) = TextView(c).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(fg(c))
        background = GradientDrawable().apply {
            cornerRadius = dp(c, 16).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(c, 1), fg(c))
        }
        setPadding(dp(c, 16), dp(c, 15), dp(c, 16), dp(c, 15))
        press(this)
        setOnClickListener { onClick() }
    }

    // ── Grouped lists ────────────────────────────────────────────────────
    // An iOS-styled navigation bar: a glass back pill (when given) plus a large title.
    fun topBar(c: Context, title: String, back: (() -> Unit)? = null): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(c, 6))
        if (back != null) {
            val b = TextView(c).apply {
                text = "\u2039"
                textSize = 26f
                gravity = Gravity.CENTER
                setTextColor(fg(c))
                background = glassBg(c, 18)
                setPadding(dp(c, 14), dp(c, 4), dp(c, 18), dp(c, 8))
                press(this)
                setOnClickListener { back() }
            }
            addView(b, LinearLayout.LayoutParams(-1, -2, 0f).apply { rightMargin = dp(c, 12) })
        }
        addView(text(c, title, 30f, bold = true).apply { letterSpacing = -0.01f })
    }

    // A titled group: small caps label above a glass surface.
    fun section(c: Context, title: String, body: LinearLayout.() -> Unit): LinearLayout {
        val inner = GlassKit.panel(c, dark(c), 20).apply {
            setPadding(dp(c, 16), dp(c, 4), dp(c, 16), dp(c, 4))
        }
        inner.body()
        val label = text(c, title.uppercase(), 11f, muted = true).apply {
            letterSpacing = 0.12f
            setPadding(dp(c, 6), 0, 0, dp(c, 8))
        }
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(c, 24) }
            addView(label)
            addView(inner)
            animateIn(this, 0L)
        }
    }

    // One setting row: label on the left, control on the right.
    fun row(c: Context, label: String, control: View): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(c, 13), 0, dp(c, 13))
        addView(text(c, label, 15f), LinearLayout.LayoutParams(0, -2, 1f))
        addView(control)
    }

    // Rounded album-art poster for song lists. Falls back to a music note.
    fun poster(c: Context, artist: String, title: String, sizeDp: Int = 46): FrameLayout {
        val s = dp(c, sizeDp)
        val box = FrameLayout(c).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(c, 10).toFloat()
                setColor(if (dark(c)) Color.argb(30, 255, 255, 255) else Color.argb(22, 0, 0, 0))
            }
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(c, 10).toFloat())
                }
            }
        }
        val bmp = Posters.load(c, artist, title)
        if (bmp != null) {
            box.addView(ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bmp)
            }, FrameLayout.LayoutParams(-1, -1))
        } else {
            box.addView(text(c, "\u266A", sizeDp * 0.42f, muted = true).apply {
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
        }
        box.layoutParams = LinearLayout.LayoutParams(s, s).apply { rightMargin = dp(c, 12) }
        return box
    }

    fun miniBtn(c: Context, glyph: String, onClick: () -> Unit) = TextView(c).apply {
        text = glyph
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(fg(c))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (dark(c)) Color.argb(26, 255, 255, 255) else Color.argb(18, 0, 0, 0))
        }
        layoutParams = LinearLayout.LayoutParams(dp(c, 32), dp(c, 32))
        press(this)
        setOnClickListener { onClick() }
    }

    fun toggle(c: Context, label: String, key: String, def: Boolean, onChange: (Boolean) -> Unit = {}): LinearLayout {
        val sw = Switch(c).apply {
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            trackTintList = ColorStateList(states, intArrayOf(accent(c), Color.argb(70, 128, 128, 128)))
            thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
            isChecked = Style.prefs(c).getBoolean(key, def)
            setOnCheckedChangeListener { _, on ->
                Style.prefs(c).edit().putBoolean(key, on).apply()
                onChange(on)
            }
        }
        return row(c, label, sw)
    }

    fun stepper(c: Context, label: String, key: String, lo: Int, hi: Int, step: Int, def: Int, unit: String): LinearLayout {
        val prefs = Style.prefs(c)
        val value = text(c, "", 15f, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(c, 68)
        }
        fun show() { value.text = "${prefs.getInt(key, def)}$unit" }
        fun change(delta: Int) {
            prefs.edit().putInt(key, (prefs.getInt(key, def) + delta).coerceIn(lo, hi)).apply()
            show()
            value.animate().scaleX(1.12f).scaleY(1.12f).setDuration(90).withEndAction {
                value.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
            }.start()
        }
        // Tap the number to type the value on the keyboard.
        value.setOnClickListener {
            val et = EditText(c).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setSingleLine(true)
                setText(prefs.getInt(key, def).toString())
                selectAll()
            }
            val dlg = AlertDialog.Builder(c)
                .setTitle(label)
                .setView(et)
                .setPositiveButton("Set") { _, _ ->
                    et.text.toString().toIntOrNull()?.let { prefs.edit().putInt(key, it.coerceIn(lo, hi)).apply() }
                    show()
                }
                .setNegativeButton("Cancel", null)
                .create()
            dlg.show()
            dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            et.requestFocus()
        }
        show()
        val ctrl = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(miniBtn(c, "\u2212") { change(-step) })
            addView(value)
            addView(miniBtn(c, "+") { change(step) })
        }
        return row(c, label, ctrl)
    }

    // Tap the row to cycle; the current value shows on the right in muted text.
    fun choice(c: Context, label: String, key: String, options: List<String>, def: Int = 0): LinearLayout {
        val prefs = Style.prefs(c)
        val value = text(c, "", 15f, muted = true)
        fun show() { value.text = options[prefs.getInt(key, def) % options.size] }
        show()
        val r = row(c, label, value)
        r.setOnClickListener {
            prefs.edit().putInt(key, (prefs.getInt(key, def) + 1) % options.size).apply()
            show()
        }
        press(r)
        return r
    }

    fun colorRow(c: Context, label: String, key: String, def: Int, onChange: () -> Unit = {}): LinearLayout {
        val swatch = View(c)
        fun paint(col: Int) {
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(col)
                setStroke(dp(c, 1), hairline(c))
            }
        }
        paint(Style.prefs(c).getInt(key, def))
        swatch.layoutParams = LinearLayout.LayoutParams(dp(c, 22), dp(c, 22))
        val r = row(c, label, swatch)
        press(r)
        r.setOnClickListener {
            pickColor(c, label, key, def) {
                paint(Style.prefs(c).getInt(key, def))
                onChange()
            }
        }
        return r
    }

    fun pickColor(c: Context, title: String, key: String, def: Int, onPicked: () -> Unit) {
        val prefs = Style.prefs(c)
        ColorPicker.show(c, title, prefs.getInt(key, def)) { col ->
            prefs.edit().putInt(key, col).apply()
            onPicked()
        }
    }

    // A full glass panel (real LiquidGlassView where supported) wrapping [child].

    fun glassPanel(c: Context, dark: Boolean, radiusDp: Int, insetDp: Int, child: View): android.widget.FrameLayout {
        return GlassKit.card(c, dark, radiusDp, insetDp, child)
    }

    // A floating glass pill bar.
    fun pill(c: Context, dark: Boolean, child: View): View = GlassKit.pill(c, dark, child)

    // Faint dot grid behind glass — refraction needs texture to bend.
    class DotsView(c: Context, private val forceDark: Boolean = false) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(cv: Canvas) {
            val dk = forceDark || dark(context)
            paint.color = if (dk) Color.argb(40, 255, 255, 255) else Color.argb(35, 0, 0, 0)
            val density = resources.displayMetrics.density
            val step = 26 * density
            val r = 1.2f * density
            var y = step / 2
            while (y < height) {
                var x = step / 2
                while (x < width) {
                    cv.drawCircle(x, y, r, paint)
                    x += step
                }
                y += step
            }
        }
    }

    // Soft colour blobs drifting behind the glass.
    class BlobView(c: Context, private val cols: IntArray) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var t = 0f
        private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 32000L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
        }
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            anim.start()
        }
        override fun onDetachedFromWindow() {
            anim.cancel()
            super.onDetachedFromWindow()
        }
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val m = maxOf(w, h)
            val spots = arrayOf(
                floatArrayOf(0.15f + 0.20f * t, 0.10f + 0.15f * t, 0.55f),
                floatArrayOf(0.85f - 0.25f * t, 0.35f + 0.20f * (1f - t), 0.50f),
                floatArrayOf(0.25f + 0.15f * t, 0.90f - 0.20f * t, 0.45f)
            )
            for ((i, s) in spots.withIndex()) {
                val cx = s[0] * w
                val cy = s[1] * h
                val r = s[2] * m
                val col = cols[i % cols.size]
                paint.shader = RadialGradient(cx, cy, r,
                    intArrayOf(withAlpha(col, 200), withAlpha(col, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                cv.drawCircle(cx, cy, r, paint)
            }
        }
        private fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
    }
}
