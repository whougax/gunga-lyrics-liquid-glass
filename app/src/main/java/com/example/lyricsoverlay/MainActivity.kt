package com.example.lyricsoverlay

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private val textStyles = listOf("Solid", "Gradient")
    private val bgPickReq = 50
    private val animNames = listOf(
        "Fade", "Rise", "Pop", "Typewriter", "Slide",
        "Bounce drop", "Zoom in", "Flip", "Swing", "Spring pop"
    )
    private var animValue: TextView? = null
    private var wordValue: TextView? = null
    private var savedValue: TextView? = null
    private var styleValue: TextView? = null
    private var appliedTheme = 0
    private lateinit var velvet: LiquidVelvetBackground

    private fun d(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        appliedTheme = Themes.index(this)
        val prefs = Style.prefs(this)
        val on = prefs.getBoolean("on", false)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(130))
        }
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(FrameLayout(this@MainActivity).apply {
                background = Ui.glassBg(this@MainActivity, 14, prominent = true)
                setPadding(d(6), d(6), d(6), d(6))
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.logo_mark)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, FrameLayout.LayoutParams(-1, -1))
            }, LinearLayout.LayoutParams(d(56), d(56)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d(12), 0, 0, 0)
                addView(Ui.text(this@MainActivity, "Gunga Lyrics", 28f, bold = true).apply { typeface = resources.getFont(R.font.shaxizor) })
                addView(Ui.text(this@MainActivity, "v5.4", 14f, muted = true))
            })
        })
        col.addView(outlineButton(if (on) "Stop overlay" else "Start overlay") {
            prefs.edit().putBoolean("on", !on).putBoolean("min", false).apply()
            recreate()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(28) } })

        col.addView(Ui.section(this, "Overlay") {
            addView(Ui.toggle(this@MainActivity, "Show lyrics", "on", false) { recreate() })
            addView(Ui.toggle(this@MainActivity, "Lock position", "locked", false))
            addView(Ui.toggle(this@MainActivity, "Keep visible", "permanent", false))
            addView(Ui.toggle(this@MainActivity, "Loop song", "loop", false))
            addView(Ui.toggle(this@MainActivity, "Turn off when app is closed", "off_on_close", false))
            addView(Ui.row(this@MainActivity, "Exclude overlay from", Ui.text(this@MainActivity, "\u203A", 20f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener { startActivity(android.content.Intent(this@MainActivity, ExcludeActivity::class.java)) }
            })
        })
        col.addView(Ui.section(this, "Card") {
            addView(Ui.stepper(this@MainActivity, "Width", "w", 240, 600, 10, 340, "dp"))
            addView(Ui.stepper(this@MainActivity, "Height", "h", 140, 420, 10, 200, "dp"))
            addView(Ui.stepper(this@MainActivity, "Fade after", "idle", 3, 60, 1, 15, "s"))
        })
        col.addView(Ui.section(this, "Background") {
            addView(Ui.row(this@MainActivity, "Choose image", Ui.text(this@MainActivity, "Pick", 15f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }, bgPickReq)
                }
            })
            addView(Ui.toggle(this@MainActivity, "Use my image", "bgCustom", false))
            addView(Ui.stepper(this@MainActivity, "Blur strength", "blurDp", 0, 60, 2, 28, "dp"))
        })
        col.addView(Ui.section(this, "Liquid velvet colors") {
            addView(Ui.text(this@MainActivity, "Pick any two colors. They blend through the waves and update live.", 13f, muted = true).apply { setPadding(0, d(8), 0, d(4)) })
            addView(Ui.colorRow(this@MainActivity, "Color 1 (crimson)", "velvet1", VelvetColors.DEFAULT_1) { velvet.color1 = prefs.getInt("velvet1", VelvetColors.DEFAULT_1) })
            addView(Ui.colorRow(this@MainActivity, "Color 2 (forest)", "velvet2", VelvetColors.DEFAULT_2) { velvet.color2 = prefs.getInt("velvet2", VelvetColors.DEFAULT_2) })
            addView(Ui.row(this@MainActivity, "Reset to defaults", Ui.text(this@MainActivity, "Reset", 15f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener {
                    prefs.edit()
                        .putInt("velvet1", VelvetColors.DEFAULT_1)
                        .putInt("velvet2", VelvetColors.DEFAULT_2).apply()
                    velvet.color1 = VelvetColors.DEFAULT_1
                    velvet.color2 = VelvetColors.DEFAULT_2
                    velvet.target1 = VelvetColors.DEFAULT_1
                    velvet.target2 = VelvetColors.DEFAULT_2
                }
            })
        })

        col.addView(Ui.section(this, "Text") {
            addView(Ui.stepper(this@MainActivity, "Size", "sp", 12, 80, 2, 28, "sp"))
            val sv = Ui.text(this@MainActivity, "", 15f, muted = true)
            styleValue = sv
            addView(Ui.row(this@MainActivity, "Style", sv).apply {
                Ui.press(this)
                setOnClickListener { startActivity(Intent(this@MainActivity, StyleActivity::class.java)) }
            })
            addView(Ui.colorRow(this@MainActivity, "Color", "tcol", Color.WHITE))
            addView(Ui.colorRow(this@MainActivity, "Gradient", "tcol2", Color.rgb(127, 119, 221)))
            addView(Ui.toggle(this@MainActivity, "Bold", "bold", true))
            addView(Ui.toggle(this@MainActivity, "Auto font size (shrink text to fit)", "autoScale", false))
            addView(Ui.row(this@MainActivity, "Font", Ui.text(this@MainActivity, "Choose", 15f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener { startActivity(Intent(this@MainActivity, FontActivity::class.java)) }
            })
            addView(Ui.row(this@MainActivity, "Themes", Ui.text(this@MainActivity, Themes.of(Themes.index(this@MainActivity)).name, 15f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener { startActivity(Intent(this@MainActivity, ThemesActivity::class.java)) }
            })
            val av = Ui.text(this@MainActivity, "", 15f, muted = true)
            animValue = av
            addView(Ui.row(this@MainActivity, "Animation", av).apply {
                Ui.press(this)
                setOnClickListener { startActivity(Intent(this@MainActivity, AnimationActivity::class.java)) }
            })
        })
        col.addView(Ui.section(this, "Text effects") {
            addView(Ui.toggle(this@MainActivity, "Outline", "outline", false))
            addView(Ui.colorRow(this@MainActivity, "Outline colour", "outlineCol", Color.BLACK))
            addView(Ui.stepper(this@MainActivity, "Outline width", "outlineDp", 1, 6, 1, 2, "dp"))
            addView(Ui.toggle(this@MainActivity, "Shadow", "shadow", false))
            addView(Ui.colorRow(this@MainActivity, "Shadow colour", "shadowCol", Color.argb(160, 0, 0, 0)))
            addView(Ui.stepper(this@MainActivity, "Shadow strength", "shadowDp", 1, 12, 1, 4, "dp"))
        })
        col.addView(Ui.section(this, "Highlight") {
            val wv = Ui.text(this@MainActivity, "", 15f, muted = true)
            wordValue = wv
            addView(Ui.row(this@MainActivity, "Words", wv).apply {
                Ui.press(this)
                setOnClickListener { askWords() }
            })
            addView(Ui.colorRow(this@MainActivity, "Word colour", "hlCol", Color.YELLOW))
        })
        col.addView(Ui.section(this, "Lyric sources") {
            LyricsFetcher.names.forEach { (id, label) ->
                addView(Ui.toggle(this@MainActivity, label, "prov_$id", true))
            }
        })
        col.addView(Ui.section(this, "Offline lyrics") {
            addView(Ui.toggle(this@MainActivity, "Auto-save every song I listen to", "autosave", false))
            val sv = Ui.text(this@MainActivity, "", 15f, muted = true)
            savedValue = sv
            addView(Ui.row(this@MainActivity, "Saved songs", sv).apply {
                Ui.press(this)
                setOnClickListener { openDownloaded() }
            })
            addView(Ui.row(this@MainActivity, "Downloaded songs' lyrics", Ui.text(this@MainActivity, "Open", 15f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener { openDownloaded() }
            })
        })
        col.addView(Ui.section(this, "App") {
            addView(Ui.toggle(this@MainActivity, "Dark mode", "ui_dark", true) { recreate() })
            addView(Ui.toggle(this@MainActivity, "Performance mode (follow screen Hz, up to 120)", "perf_mode", false) { recreate() })
            addView(Ui.row(this@MainActivity, "Renderer", Ui.text(this@MainActivity, Gfx.capabilityLabel(this@MainActivity), 12f, muted = true).apply { gravity = Gravity.END }))
            addView(Ui.row(this@MainActivity, "Display", Ui.text(this@MainActivity, Gfx.summary(this@MainActivity), 12f, muted = true).apply { gravity = Gravity.END }))
            addView(Ui.row(this@MainActivity, "History", Ui.text(this@MainActivity, "Open", 15f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) }
            })
            addView(Ui.row(this@MainActivity, "Downloaded songs' lyrics", Ui.text(this@MainActivity, "Open", 15f, muted = true)).apply {
                Ui.press(this)
                setOnClickListener { openDownloaded() }
            })
        })
        col.addView(Ui.button(this, "Permissions") {
            startActivity(Intent(this, WizardActivity::class.java))
        })

        val frame = FrameLayout(this)
        // Cinematic dual-tone liquid-velvet background sits behind every glass surface.
        // Colors are user-configurable and persist; changing them updates live without
        // restarting the animation.
        velvet = LiquidVelvetBackground(this).apply {
            color1 = prefs.getInt("velvet1", VelvetColors.DEFAULT_1)
            color2 = prefs.getInt("velvet2", VelvetColors.DEFAULT_2)
        }
        frame.addView(velvet, FrameLayout.LayoutParams(-1, -1))
        GlassKit.velvetHost = velvet
        val th = Themes.themed(this)
        if (th != null) {
            frame.addView(ParticleView(this, th.particle, th.pColor).apply { ambient = true },
                FrameLayout.LayoutParams(-1, -1))
        }
        frame.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(-1, -1))
        frame.addView(floatingBar(), FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(d(16), 0, d(16), d(22)) })
        setContentView(frame)
        refreshValues()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    // Floating glass bar over the page. Its glass samples the scrolling content behind it.
    private fun floatingBar(): android.view.View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(10), d(12), d(10), d(12))
        }
        listOf(
            "Themes" to ThemesActivity::class.java,
            "Style" to StyleActivity::class.java,
            "Fonts" to FontActivity::class.java,
            "History" to HistoryActivity::class.java
        ).forEach { (label, cls) ->
            row.addView(Ui.text(this, label, 15f, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, d(12), 0, d(12))
                Ui.press(this)
                setOnClickListener { startActivity(android.content.Intent(this@MainActivity, cls)) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return GlassKit.pill(this, Ui.dark(this), row)
    }

    override fun onResume() {
        super.onResume()
        if (Themes.index(this) != appliedTheme) { recreate(); return }
        refreshValues()
    }

    override fun onDestroy() {
        if (::velvet.isInitialized && GlassKit.velvetHost === velvet) GlassKit.velvetHost = null
        super.onDestroy()
    }

    private fun openDownloaded() {
        startActivity(Intent(this, LyricsManagerActivity::class.java)
            .putExtra(LyricsManagerActivity.MODE, LyricsManagerActivity.MODE_DOWNLOADED))
    }

    private fun refreshValues() {
        val prefs = Style.prefs(this)
        animValue?.text = animNames[prefs.getInt("anim", 0) % animNames.size]
        val words = prefs.getString("hlWord", "") ?: ""
        wordValue?.text = if (words.isBlank()) "None" else words
        savedValue?.text = "${LyricsCache.count(this)}"
        styleValue?.text = listOf("Liquid glass", "Gradient", "Solid")[prefs.getInt("cardStyle", 0).coerceIn(0, 2)] + "  \u00B7  " + (if (prefs.getInt("tm", 0) == 1) "Gradient text" else "Solid text")
    }

    // Outlined button: transparent fill, outline in the theme's foreground colour.
    private fun outlineButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Ui.fg(this@MainActivity))
        background = GradientDrawable().apply {
            cornerRadius = d(14).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(d(2), Ui.fg(this@MainActivity))
        }
        setPadding(d(16), d(14), d(16), d(14))
        Ui.press(this)
        setOnClickListener { onClick() }
    }

    // Only the words you type are highlighted. Nothing is chosen automatically.
    private fun askWords() {
        val prefs = Style.prefs(this)
        val input = EditText(this).apply {
            setText(prefs.getString("hlWord", ""))
            hint = "e.g. love, heart, fire"
        }
        AlertDialog.Builder(this)
            .setTitle("Words to highlight")
            .setMessage("Separate words with commas. Only these are highlighted.")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("hlWord", input.text.toString().trim()).apply()
                refreshValues()
            }
            .setNeutralButton("Clear") { _, _ ->
                prefs.edit().remove("hlWord").apply()
                refreshValues()
            }
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode == bgPickReq && resultCode == RESULT_OK) {
            contentResolver.openInputStream(uri)?.use { input ->
                Backgrounds.customFile(this).outputStream().use { input.copyTo(it) }
            }
            Style.prefs(this).edit().putBoolean("bgCustom", true).apply()
            recreate()
        }
    }
}
