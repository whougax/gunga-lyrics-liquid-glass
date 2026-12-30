package com.example.lyricsoverlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class WizardActivity : Activity() {
    private data class Step(
        val title: String,
        val body: String,
        val done: (Context) -> Boolean,
        val go: (Activity) -> Unit,
        val grantLabel: String = "Grant access"
    )

    private val steps = listOf(
        Step("Notification access", "Lets Gunga Lyrics read what BitChord is playing.",
            { c: Context -> Perms.listener(c) },
            { a: Activity -> a.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }),
        Step("Display over other apps", "Lets the lyrics float above your music app.",
            { c: Context -> Perms.overlay(c) },
            { a: Activity -> a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${a.packageName}"))) }),
        Step("Run in background", "Keeps lyrics running while the music app is minimized.",
            { c: Context -> Perms.battery(c) },
            { a: Activity -> a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${a.packageName}"))) }),
        Step("Notifications", "Shows lyrics in the notification bar and on the lock screen.",
            { c: Context -> Perms.notif(c) },
            { a: Activity -> if (Build.VERSION.SDK_INT >= 33) a.requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 7) }),
        Step("Auto-save lyrics", "Save the lyrics of songs you hear for offline use. Works on Wi-Fi or mobile data. If you say no, you can turn it on or off later in the app.",
            { c: Context -> Style.prefs(c).getBoolean("autosave", false) },
            { a: Activity -> Style.prefs(a).edit().putBoolean("autosave", true).apply() },
            "Allow")
    )

    private var index = 0
    private var advancing = false
    private val main = Handler(Looper.getMainLooper())
    private lateinit var stage: FrameLayout
    private lateinit var pips: LinearLayout
    private var statusTv: TextView? = null
    private var grantBtn: TextView? = null
    private var contBtn: TextView? = null

    private fun d(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        pips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        repeat(steps.size) { pips.addView(pip()) }
        stage = FrameLayout(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(22), d(60), d(22), d(40))
            addView(pips, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = d(20) })
            addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val root = FrameLayout(this).apply { background = Ui.pageBg(this@WizardActivity) }
        root.addView(Ui.DotsView(this), FrameLayout.LayoutParams(-1, -1))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        stage.addView(buildCard(), cardParams())
        renderPips()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun pip() = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(d(8), d(8)).apply { leftMargin = d(4); rightMargin = d(4) }
    }

    private fun cardParams() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL
    )

    private fun renderPips() {
        val fg = Ui.fg(this)
        val sub = Ui.sub(this)
        for (i in 0 until pips.childCount) {
            val v = pips.getChildAt(i)
            val on = i == index
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) fg else sub)
            }
            v.animate().scaleX(if (on) 1.5f else 1f).scaleY(if (on) 1.5f else 1f).setDuration(250).start()
        }
    }

    private fun buildCard(): LinearLayout {
        val c = this
        val s = steps[index]
        val st = Ui.text(c, "", 14f, muted = true)
        val grant = Ui.button(c, s.grantLabel) { s.go(this@WizardActivity); refresh() }
        val cont = Ui.button(c, "Continue") { next() }
        cont.visibility = View.GONE
        statusTv = st
        grantBtn = grant
        contBtn = cont
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.card(c)
            setPadding(d(24), d(28), d(24), d(24))
            addView(Ui.text(c, "Step ${index + 1} of ${steps.size}", 13f, muted = true))
            addView(Ui.text(c, s.title, 26f, bold = true))
            addView(Ui.text(c, s.body, 16f, muted = true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10) })
            addView(st, LinearLayout.LayoutParams(-2, -2).apply { topMargin = d(18) })
            addView(grant)
            addView(cont)
            addView(Ui.button(c, "Skip for now") { next() })
        }
    }

    private fun refresh() {
        val ok = steps[index].done(this)
        statusTv?.text = if (ok) "Granted" else "Waiting for permission"
        grantBtn?.visibility = if (ok) View.GONE else View.VISIBLE
        contBtn?.visibility = if (ok) View.VISIBLE else View.GONE
        if (ok && !advancing) {
            main.postDelayed({ if (!advancing && steps[index].done(this)) next() }, 700)
        }
    }

    private fun next() {
        if (advancing) return
        if (index == steps.lastIndex) finishWizard() else advance()
    }

    private fun advance() {
        advancing = true
        val out = stage.getChildAt(stage.childCount - 1)
        val dist = if (stage.width > 0) stage.width.toFloat() else d(400).toFloat()
        out?.animate()?.translationX(-dist)?.alpha(0f)?.setDuration(320)?.start()
        index++
        renderPips()
        val nw = buildCard()
        nw.translationX = dist
        nw.alpha = 0f
        stage.addView(nw, cardParams())
        nw.animate().translationX(0f).alpha(1f).setDuration(380)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                out?.let { stage.removeView(it) }
                advancing = false
                refresh()
            }
            .start()
    }

    private fun finishWizard() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
