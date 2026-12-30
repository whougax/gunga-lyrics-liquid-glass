package com.example.lyricsoverlay

import android.app.Dialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.Choreographer
import android.view.Gravity
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.abs

class LyricsService : NotificationListenerService() {
    companion object {
        const val ACTION = "com.example.lyricsoverlay.NOTIF"
        const val NOTIF_ID = 1
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var controller: MediaController? = null
    private var currentKey = ""
    private var currentTitle = ""
    private var currentArtist = ""
    private var currentArt: Bitmap? = null
    private var syncLines: List<LyricsFetcher.SyncLine> = emptyList()
    private var display = ""
    private var shownText = ""
    private var lastNotif = ""
    private var lastPlayingAt = 0L
    private var lastLoopSeek = 0L
    private var receiverOn = false
    private var pos = 0L
    private var dur = 0L
    private var style: Style? = null

    // Card window (lyrics, art, bottom bar) plus a small lock button that stays tappable while locked.
    private var cardDlg: Dialog? = null
    private var lockDlg: Dialog? = null
    private var cardRoot: FrameLayout? = null
    private var karaoke: KaraokeView? = null
    private var nextTv: TextView? = null
    private var artView: ImageView? = null
    private var thumbView: ImageView? = null
    private var particleView: ParticleView? = null
    private var cardCol: LinearLayout? = null
    private var bottomView: View? = null
    private var lockedFlag = false
    private var cardTheme = -1
    private var scrimView: View? = null
    private var lastIdx = -2
    private var capsuleView: LinearLayout? = null
    private var titleTv: TextView? = null
    private var artistTv: TextView? = null
    private var slider: LiquidSlider? = null
    private var lastSeekAt = 0L
    private var playIv: ImageView? = null
    private var loopIv: ImageView? = null
    private var lockIv: ImageView? = null
    private var chrome: List<View> = emptyList()
    private var faded = false
    private var hiding = false

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        main.post { applyStyle() }
    }
    private val sessionCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(md: MediaMetadata?) { md?.let { onTrack(it) } }
    }
    private val tick = object : Runnable {
        override fun run() { try { tickState() } catch (e: Throwable) { }; main.postDelayed(this, 250) }
    }
    // Refresh-rate-aware lyric/playback loop. Runs on Choreographer, follows
    // 60/90/120 Hz (60 by default, full panel rate in Performance mode), and
    // stops completely while the overlay is hidden.
    private val choreographer = Choreographer.getInstance()
    private var frameRunning = false
    private var lastFrameNanos = 0L
    private val frameCb = Choreographer.FrameCallback { nanos ->
        frameRunning = false
        if (cardDlg == null) return@FrameCallback
        val interval = 1_000_000_000L / Gfx.targetFps(this).coerceAtLeast(1)
        if (lastFrameNanos == 0L || nanos - lastFrameNanos >= interval - interval / 8) {
            lastFrameNanos = nanos
            try { drawFrame() } catch (e: Throwable) { }
        }
        if (cardDlg != null) startFrames()
    }

    private fun startFrames() {
        if (frameRunning || cardDlg == null) return
        frameRunning = true
        choreographer.postFrameCallback(frameCb)
    }

    private fun stopFrames() {
        frameRunning = false
        choreographer.removeFrameCallback(frameCb)
        lastFrameNanos = 0L
    }
    private val fadeRunnable = Runnable { fadeOut() }
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getStringExtra("cmd")) {
                "lock" -> toggleLock()
                "restore" -> prefs().edit().putBoolean("min", false).apply()
                "start" -> prefs().edit().putBoolean("on", true).putBoolean("min", false).apply()
                "stop" -> stopOverlay()
                "seek" -> controller?.transportControls?.seekTo(i.getLongExtra("t", 0))
            }
        }
    }

    private fun prefs() = Style.prefs(this)
    private fun isLocked() = prefs().getBoolean("locked", false)
    private fun isLoop() = prefs().getBoolean("loop", false)
    private fun isPermanent() = prefs().getBoolean("permanent", false)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun withA(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    override fun onListenerConnected() {
        val msm = getSystemService(MediaSessionManager::class.java)
        val cn = ComponentName(this, LyricsService::class.java)
        msm.addOnActiveSessionsChangedListener(
            MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }, cn
        )
        attach(msm.getActiveSessions(cn))
        prefs().registerOnSharedPreferenceChangeListener(prefListener)
        if (!receiverOn) {
            val f = IntentFilter(ACTION)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(rx, f)
            receiverOn = true
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("lyrics", "Lyrics", NotificationManager.IMPORTANCE_LOW).apply {
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        main.removeCallbacks(tick)
        stopFrames()
        main.post(tick)
    }

    override fun onListenerDisconnected() {
        main.removeCallbacks(tick)
        stopFrames()
        hideNow()
        cancelNotif()
        super.onListenerDisconnected()
    }

    // Swiping the app away from recents turns the overlay off.
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (prefs().getBoolean("off_on_close", false)) stopOverlay()
        super.onTaskRemoved(rootIntent)
    }

    private fun attach(all: List<MediaController>) {
        val seen = HashSet(prefs().getStringSet("seen", emptySet()).orEmpty())
        if (seen.addAll(all.map { it.packageName })) prefs().edit().putStringSet("seen", seen).apply()
        val list = all.filter { prefs().getBoolean("src_${it.packageName}", it.packageName !in LyricsSources.VIDEO_APPS) }
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull() ?: return
        if (best.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(sessionCallback)
        controller = best
        best.registerCallback(sessionCallback, main)
        best.metadata?.let { onTrack(it) }
    }

    private fun onTrack(md: MediaMetadata) {
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        val durSec = (md.getLong(MediaMetadata.METADATA_KEY_DURATION) / 1000).toInt()
        val key = "$artist|$title"
        currentArt = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (key == currentKey) {
            artView?.setImageBitmap(bgBitmap()); thumbView?.setImageBitmap(currentArt)
            return
        }
        currentKey = key
        currentTitle = title
        currentArtist = artist
        History.add(this, title, artist, durSec)
        // Keep a small poster so song lists show the album art.
        val artNow = currentArt
        if (artNow != null) io.execute { Posters.save(this, artist, title, artNow) }
        titleTv?.text = title
        artistTv?.text = artist
        artView?.setImageBitmap(bgBitmap()); thumbView?.setImageBitmap(currentArt)
        syncLines = emptyList()
        display = "Loading lyrics…"
        poke()
        io.execute {
            val cached = LyricsCache.load(this, artist, title)
            val r = cached ?: LyricsFetcher.fetch(this, artist, title, durSec)
            if (cached == null && r != null && prefs().getBoolean("autosave", false)) {
                LyricsCache.save(this, artist, title, r)
            }
            main.post {
                if (key != currentKey) return@post
                when {
                    r == null -> display = "No lyrics found"
                    r.lines.isNotEmpty() -> { syncLines = r.lines; display = "♪" }
                    else -> display = r.plain.orEmpty()
                }
            }
        }
    }

    // Every 250 ms: overlay vs notification, from the master switch, playback, and minimize.
    private fun tickState() {
        val mode = getSystemService(AudioManager::class.java).mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_COMMUNICATION) {
            hideOverlay()
            cancelNotif()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val playing = controller?.playbackState?.state == PlaybackState.STATE_PLAYING
        if (playing) lastPlayingAt = now
        if (!prefs().getBoolean("on", false)) {
            hideOverlay()
            if (playing && currentKey.isNotEmpty()) notifyOff() else cancelNotif()
            return
        }
        val active = now - lastPlayingAt < 2000 && currentKey.isNotEmpty()
        val minimized = prefs().getBoolean("min", false)
        if (active && !minimized) showOverlay() else hideOverlay()
        if (active && minimized) notifyIfChanged() else cancelNotif()
    }

    // Every 33 ms: move the lyric, next line, and progress bar with the playback clock.
    private fun drawFrame() {
        val c = controller
        val st = c?.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        pos = st?.position ?: 0L
        if (st != null && playing) {
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        dur = c?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val now = SystemClock.elapsedRealtime()
        if (isLoop() && playing && dur > 0 && pos > dur - 800 && now - lastLoopSeek > 3000) {
            lastLoopSeek = now
            c?.transportControls?.seekTo(0)
        }
        val idx = if (syncLines.isEmpty()) -1 else syncLines.indexOfLast { it.start <= pos + 150 }
        if (idx != lastIdx) {
            lastIdx = idx
            particleView?.burst(3)
            if (faded) cardRoot?.post { if (faded) sizeEffectLayer() }
        }
        val line = syncLines.getOrNull(idx)
        val next = syncLines.getOrNull(idx + 1)
        shownText = when {
            syncLines.isEmpty() -> display
            line == null -> "♪"
            else -> line.words.joinToString(" ") { it.text }
        }
        playIv?.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        val totalDur = dur
        slider?.setPlayback(if (totalDur > 0) (pos.toFloat() / totalDur).coerceIn(0f, 1f) else 0f, totalDur > 0)
        val nextJoined = next?.words?.joinToString(" ") { it.text }
        val nextText = if (syncLines.isEmpty()) "" else nextJoined ?: ""
        if (nextTv?.text.toString() != nextText) nextTv?.text = nextText
        updateParticleSource()
        val k = karaoke ?: return
        when {
            syncLines.isEmpty() -> k.setStatic(display)
            line == null -> k.setStatic("♪")
            else -> k.setLine(line.words)
        }
        k.setTime(pos)
    }

    private fun updateParticleSource() {
        val kv = karaoke ?: return
        val pv = particleView ?: return
        val a = IntArray(2)
        val b = IntArray(2)
        kv.getLocationInWindow(a)
        pv.getLocationInWindow(b)
        val l = (a[0] - b[0]).toFloat()
        val tp = (a[1] - b[1]).toFloat()
        pv.src.set(l, tp, l + kv.width, tp + kv.height)
        val sy = kv.sweepBottomY()
        pv.sweepY = if (sy >= 0f) tp + sy else -1f
        val sx = kv.sweepX()
        pv.sweepX = if (sx >= 0f) l + sx else -1f
    }

    private fun notifyIfChanged() {
        if (shownText == lastNotif) return
        lastNotif = shownText
        val locked = isLocked()
        fun action(label: String, cmd: String, icon: Int): Notification.Action {
            val pi = PendingIntent.getBroadcast(
                this, cmd.hashCode(),
                Intent(ACTION).setPackage(packageName).putExtra("cmd", cmd),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            return Notification.Action.Builder(Icon.createWithResource(this, icon), label, pi).build()
        }
        val n = Notification.Builder(this, "lyrics")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(currentTitle)
            .setContentText(shownText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(if (locked) "Unlock" else "Lock", "lock", android.R.drawable.ic_lock_idle_lock))
            .addAction(action("Show", "restore", android.R.drawable.ic_menu_view))
            .addAction(action("Stop", "stop", android.R.drawable.ic_menu_close_clear_cancel))
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
    }

    // Shown while music plays and the overlay is off, so you can start it without opening the app.
    private fun notifyOff() {
        val key = "off|$currentTitle"
        if (lastNotif == key) return
        lastNotif = key
        val pi = PendingIntent.getBroadcast(
            this, 7,
            Intent(ACTION).setPackage(packageName).putExtra("cmd", "start"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, "lyrics")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Lyrics are off")
            .setContentText(currentTitle)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_play), "Start", pi).build())
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
    }

    private fun cancelNotif() {
        if (lastNotif.isEmpty()) return
        lastNotif = ""
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    private fun toggleLock() = prefs().edit().putBoolean("locked", !isLocked()).apply()

    private fun toggleLoop() {
        prefs().edit().putBoolean("loop", !isLoop()).apply()
        loopIv?.alpha = if (isLoop()) 1f else 0.5f
    }

    // Always use the player that is playing right now, so the buttons don't go stale.
    private fun activeController(): MediaController? {
        val msm = getSystemService(MediaSessionManager::class.java)
        val list = try {
            msm.getActiveSessions(ComponentName(this, LyricsService::class.java))
        } catch (e: SecurityException) { null }
        return list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull() ?: controller
    }

    private fun togglePlay() {
        val c = activeController()
        if (c == null) { sendMediaButton(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    private fun prevTrack() {
        val c = activeController()
        if (c == null) sendMediaButton(KeyEvent.KEYCODE_MEDIA_PREVIOUS) else c.transportControls.skipToPrevious()
    }

    private fun nextTrack() {
        val c = activeController()
        if (c == null) sendMediaButton(KeyEvent.KEYCODE_MEDIA_NEXT) else c.transportControls.skipToNext()
    }

    // Fallback when no media session is visible: send the key to the player that last played.
    private fun sendMediaButton(code: Int) {
        val pkg = controller?.packageName ?: return
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON)
                .setPackage(pkg)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, code)))
        }
    }

    // Background: album art or your own image, optionally blurred.
    private fun bgBitmap(): Bitmap? {
        val s = Style.load(this)
        val raw = (if (s.bgCustom) Backgrounds.custom(this) else null) ?: currentArt
        return raw
    }

    // The card art is never blurred. A blur on the art made the card look frosted,
    // so clear glass is used on every phone (see applyWindowGlass).
    private fun applyBlur(v: View) {
        try { v.setRenderEffect(null) } catch (e: Throwable) { }
    }

    // Liquid glass shows the blurred art behind the card. Solid and gradient don't.
    private fun applyCardVisibility(s: Style) {
        val glass = s.cardStyle == 0 && Themes.themed(this)?.glass != true
        artView?.visibility = if (glass) View.VISIBLE else View.GONE
        scrimView?.visibility = if (glass) View.VISIBLE else View.GONE
    }

    // While the card is text only, the effect layer takes the size of the lyric box.
    private fun sizeEffectLayer() {
        val col = cardCol ?: return
        val pv = particleView ?: return
        pv.layoutParams = FrameLayout.LayoutParams(col.width.coerceAtLeast(1), col.height.coerceAtLeast(1))
    }

    // Cross-window blur is available on Android 12+ when the system allows it.
    private fun blurOn(): Boolean =
        Build.VERSION.SDK_INT >= 31 && getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled

    // Liquid glass, matched to BitChord's values: a 40% tint of its own base colour
    // (#121212 dark, #FAFAFA light), a soft sheen down the top edge, and a hairline rim.
    private fun glassDrawable(dark: Boolean): android.graphics.drawable.Drawable {
        val r = dp(22).toFloat()
        // Clear glass body: no fill. Only the rims draw, so the content behind stays visible.
        val tint = GradientDrawable().apply {
            cornerRadius = r
            setColor(Color.TRANSPARENT)
        }
        val rim = GradientDrawable().apply {
            cornerRadius = r
            setColor(Color.TRANSPARENT)
            setStroke(dp(1), Color.argb(if (dark) 120 else 95, 255, 255, 255))
        }
        val highlight = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(if (dark) 60 else 120, 255, 255, 255), Color.argb(0, 255, 255, 255))
        ).apply {
            cornerRadius = r
            setStroke(dp(1), Color.argb(if (dark) 70 else 140, 255, 255, 255))
        }
        // Thin top reflection only (no body fill).
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(if (dark) 26 else 40, 255, 255, 255), Color.argb(0, 255, 255, 255))
        ).apply { cornerRadius = r }
        return android.graphics.drawable.LayerDrawable(
            arrayOf<android.graphics.drawable.Drawable>(tint, sheen, highlight, rim)
        )
    }

    // Liquid glass theme: the card is a translucent window that blurs what is behind it.
    // Other themes, and text-only mode, keep the window clear.
    private fun applyWindowGlass() {
        val cd = cardDlg?.window ?: return
        val glass = !faded && Themes.themed(this)?.glass == true
        cd.setBackgroundDrawable(if (glass) glassDrawable(Ui.dark(this)) else ColorDrawable(Color.TRANSPARENT))
        // Cross-window blur is off: it is the layer that made the card look frosted.
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                cd.setBackgroundBlurRadius(0)
            } catch (e: Throwable) { }
        }
    }

    private fun pillBg(): android.graphics.drawable.Drawable {
        val r = dp(18).toFloat()
        val tint = GradientDrawable().apply { cornerRadius = r; setColor(Color.TRANSPARENT) }
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(28, 255, 255, 255), Color.argb(0, 255, 255, 255))).apply { cornerRadius = r }
        val rim = GradientDrawable().apply {
            cornerRadius = r
            setColor(Color.TRANSPARENT)
            setStroke(dp(1), Color.argb(110, 255, 255, 255))
        }
        return android.graphics.drawable.LayerDrawable(
            arrayOf<android.graphics.drawable.Drawable>(tint, sheen, rim)
        )
    }

    // Card background for the chosen card style.
    private fun cardBackground(): GradientDrawable {
        val r = dp(22).toFloat()
        if (Themes.themed(this)?.glass == true) return GradientDrawable().apply { cornerRadius = r; setColor(Color.TRANSPARENT) }
        return when (Style.load(this).cardStyle) {
            1 -> GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(196, 110, 48), Color.rgb(60, 30, 16))).apply { cornerRadius = r }
            2 -> GradientDrawable().apply { cornerRadius = r; setColor(Color.rgb(28, 28, 34)) }
            else -> GradientDrawable().apply { cornerRadius = r; setColor(Color.argb(150, 24, 24, 30)) }
        }
    }

    private fun iconBtn(icon: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        setPadding(dp(5), dp(5), dp(5), dp(5))
        layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
        Ui.press(this)
        setOnClickListener { onClick(); poke() }
    }

    // Liquid glass seek slider for the bottom island. Live preview seeks while
    // dragging are throttled, and the final position is committed on release.
    private fun seekSlider(): LiquidSlider = LiquidSlider(this).apply {
        dark = true
        accent = Color.rgb(214, 235, 255)
        onSeekPreview = { f ->
            if (dur > 0) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastSeekAt >= 120) {
                    lastSeekAt = now
                    applySeek(f)
                }
            }
        }
        onSeekCommit = { f ->
            if (dur > 0) {
                lastSeekAt = SystemClock.elapsedRealtime()
                applySeek(f)
            }
        }
    }

    private fun applySeek(f: Float) {
        val total = dur
        if (total <= 0) return
        val t = (f.coerceIn(0f, 1f) * total).toLong()
        pos = t
        try { controller?.transportControls?.seekTo(t) } catch (e: Throwable) { }
        poke()
    }

    // Bottom island panel glass: translucent tint, sheen, rim light.
    private fun bottomPanelBg(): android.graphics.drawable.Drawable {
        val r = dp(26).toFloat()
        val tint = GradientDrawable().apply {
            cornerRadius = r
            setColor(Color.TRANSPARENT)
        }
        val rim = GradientDrawable().apply {
            cornerRadius = r
            setColor(Color.TRANSPARENT)
            setStroke(dp(1), Color.argb(130, 255, 255, 255))
        }
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(30, 255, 255, 255), Color.argb(0, 255, 255, 255))).apply { cornerRadius = r }
        return android.graphics.drawable.LayerDrawable(
            arrayOf<android.graphics.drawable.Drawable>(tint, sheen, rim)
        )
    }

    private fun volumeRow(): LinearLayout {
        val am = getSystemService(AudioManager::class.java)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val seek = SeekBar(this).apply {
            max = maxVol
            progress = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(70, 255, 255, 255))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(this@LyricsService).apply { setImageResource(R.drawable.ic_volume) },
                LinearLayout.LayoutParams(dp(18), dp(18)))
            addView(seek, LinearLayout.LayoutParams(dp(70), -2))
        }
    }

    private fun buildBottom(): LinearLayout {
        val tt = Ui.text(this, currentTitle, 15f, bold = true).apply {
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val at = Ui.text(this, currentArtist, 12f).apply {
            setTextColor(Color.argb(190, 255, 255, 255))
            maxLines = 1
        }
        titleTv = tt
        artistTv = at
        val bar = seekSlider()
        slider = bar
        val heart = iconBtn(R.drawable.ic_heart) {
            prefs().edit().putBoolean("liked", !prefs().getBoolean("liked", false)).apply()
        }
        val shuffle = iconBtn(R.drawable.ic_shuffle) { }
        val prev = iconBtn(R.drawable.ic_prev) { prevTrack() }
        val play = iconBtn(R.drawable.ic_play) { togglePlay() }
        playIv = play
        val next = iconBtn(R.drawable.ic_next) { nextTrack() }
        val loop = iconBtn(R.drawable.ic_repeat) { toggleLoop() }
        loopIv = loop
        loop.alpha = if (isLoop()) 1f else 0.5f
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(heart)
            addView(View(this@LyricsService), LinearLayout.LayoutParams(0, -2, 1f))
            addView(shuffle)
            addView(prev)
            addView(play)
            addView(next)
            addView(loop)
            addView(View(this@LyricsService), LinearLayout.LayoutParams(0, -2, 1f))
            addView(volumeRow())
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bottomPanelBg()
            setPadding(dp(14), dp(12), dp(14), dp(10))
            addView(tt)
            addView(at)
            addView(bar, LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(2); bottomMargin = dp(4) })
            addView(controls)
        }
    }

    private fun buildCapsule(): LinearLayout {
        val lock = iconBtn(R.drawable.ic_lock) { toggleLock() }
        lockIv = lock
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(4), dp(2))
            background = pillBg()
            addView(iconBtn(R.drawable.ic_close) { stopOverlay() })
            addView(lock)
            addView(iconBtn(R.drawable.ic_min) { prefs().edit().putBoolean("min", true).apply() })
        }
    }

    // Card: art background with dark scrim, capsule top-left, lyrics (current + next), bottom bar.
    private fun buildCard(): FrameLayout {
        val root = FrameLayout(this).apply {
            background = cardBackground()
            clipToOutline = true
        }
        val art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.85f
            setImageBitmap(bgBitmap())
        }
        val scrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(40, 0, 0, 0), Color.argb(200, 0, 0, 0))
            )
        }
        artView = art
        applyBlur(art)
        root.addView(art, FrameLayout.LayoutParams(-1, -1))
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        scrimView = scrim
        val th = Themes.themed(this)
        val particles = ParticleView(this, th?.particle ?: "none", th?.pColor ?: 0).apply { ambient = th != null }
        particleView = particles
        root.addView(particles, FrameLayout.LayoutParams(-1, -1))

        val kv = KaraokeView(this)
        karaoke = kv
        val next = TextView(this).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        nextTv = next
        val room = View(this)
        val lowSpace = View(this)
        val bottom = buildBottom()
        bottomView = bottom
        val capsule = buildCapsule()
        capsuleView = capsule
        val indicator = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(2).toFloat()
                setColor(Color.argb(200, 255, 255, 255))
            }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), 0, dp(22), dp(14))
            addView(room, LinearLayout.LayoutParams(-1, dp(42)))
            addView(kv, LinearLayout.LayoutParams(-1, -2))
            addView(next, LinearLayout.LayoutParams(-1, -2))
            addView(lowSpace, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bottom, LinearLayout.LayoutParams(-1, -2))
        }
        cardCol = col
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        root.addView(capsule, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(12), dp(12), 0, 0)
        })
        root.addView(indicator, FrameLayout.LayoutParams(dp(4), dp(40), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(14), dp(12), 0)
        })
        particles.bringToFront()
        chrome = listOf(art, scrim, room, lowSpace, next, bottom, capsule, indicator)
        return root
    }

    private fun clampX(x: Int, widthDp: Int): Int =
        x.coerceIn(0, maxOf(0, resources.displayMetrics.widthPixels - dp(widthDp)))

    private fun clampY(y: Int, heightDp: Int): Int =
        y.coerceIn(0, maxOf(0, resources.displayMetrics.heightPixels - dp(heightDp)))

    // Card height = the Height setting, or the content if that's taller, so nothing is cut off.
    // Card size is fixed by the settings. The lyric shrinks to fit inside it, so the card never grows.
    private fun fitHeight(s: Style) {
        if (faded) return
        val cd = cardDlg?.window ?: return
        cd.setLayout(dp(s.widthDp), dp(s.heightDp))
        val bottomPx = bottomView?.height?.takeIf { it > 0 } ?: dp(120)
        karaoke?.setMaxHeight((dp(s.heightDp) - dp(42) - dp(28) - dp(26) - bottomPx).coerceAtLeast(dp(40)))
    }

    private fun makeDialog(content: View, x: Int, y: Int): Dialog {
        val d = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        d.setContentView(content)
        d.setCancelable(false)
        val w = d.window!!
        w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        w.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setDimAmount(0f)
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.setGravity(Gravity.TOP or Gravity.START)
        w.attributes = w.attributes.apply { this.x = x; this.y = y }
        return d
    }

    private fun showOverlay() {
        if (cardDlg != null || hiding || !Settings.canDrawOverlays(this)) return
        val s = Style.load(this)
        cardTheme = Themes.index(this)
        val root = buildCard()
        cardRoot = root
        val cd = makeDialog(root, clampX(s.x, s.widthDp), clampY(s.y, s.heightDp))
        cardDlg = cd
        fitHeight(s)
        setupDrag(root, cd.window!!)
        faded = false
        applyStyle()
        cd.show()
        startFrames()
        root.post { fitHeight(s) }
        root.alpha = 0f
        root.scaleX = 0.94f
        root.scaleY = 0.94f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).start()
        if (!isPermanent() && Themes.index(this) != 0) startTextOnly() else if (!isPermanent()) poke()
    }

    // Drag moves the card and the lock button together. Locked = no drag.
    // Only a touch on the lyric text counts: it wakes the card, drags it, or double-taps play/pause.
    private fun setupDrag(root: View, w: Window) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false; var onText = false
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!onText) return false
                togglePlay()
                poke()
                return true
            }
        })
        root.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                val r = Rect()
                karaoke?.getGlobalVisibleRect(r)
                onText = true
            }
            if (!onText) return@setOnTouchListener true
            detector.onTouchEvent(e)
            val a = w.attributes
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX; dy = e.rawY; sx = a.x; sy = a.y; moved = false
                    poke()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - dx) > slop || abs(e.rawY - dy) > slop) moved = true
                    if (moved && !isLocked()) moveAll(sx + (e.rawX - dx).toInt(), sy + (e.rawY - dy).toInt())
                }
                MotionEvent.ACTION_UP -> {
                    if (moved && !isLocked()) {
                        val cur = w.attributes
                        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                        prefs().edit().putInt(if (land) "xl" else "x", cur.x).putInt(if (land) "yl" else "y", cur.y).apply()
                    } else if (!moved) {
                        pulse()
                    }
                }
            }
            true
        }
    }

    private fun moveAll(x: Int, y: Int) {
        setPos(cardDlg, x, y)
        setPos(lockDlg, x + dp(12), y + dp(12))
    }

    private fun setPos(d: Dialog?, x: Int, y: Int) {
        val w = d?.window ?: return
        val a = w.attributes
        a.x = x
        a.y = y
        w.attributes = a
    }

    private fun pulse() {
        val r = cardRoot ?: return
        r.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).withEndAction {
            r.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }.start()
    }

    // Any touch resets the idle timer. Permanent or locked = never fades.
    private fun poke() {
        main.removeCallbacks(fadeRunnable)
        if (faded && !isLocked()) reveal()
        if (!isPermanent() && !isLocked()) main.postDelayed(fadeRunnable, prefs().getInt("idle", 15) * 1000L)
    }

    // Faded = only the lyric text stays. Locked always fades to the text only.
    // Starts as the lyric text only. Tapping the text fades the full card in.
    private fun startTextOnly() {
        if (faded) return
        val cd = cardDlg?.window ?: return
        faded = true
        cardRoot?.background = null
        chrome.forEach { it.visibility = View.GONE }
        cardCol?.setPadding(dp(16), dp(16), dp(16), dp(16))
        karaoke?.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        cardCol?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val wrap = WindowManager.LayoutParams.WRAP_CONTENT
        particleView?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        cd.setLayout(wrap, wrap)
        cardRoot?.post { sizeEffectLayer() }
        applyWindowGlass()
    }

    private fun fadeOut(force: Boolean = false) {
        val cd = cardDlg?.window ?: return
        if (faded || (!force && isPermanent())) return
        faded = true
        cardRoot?.background = null
        particleView?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        chrome.forEach { v ->
            v.animate().alpha(0f).setDuration(220).withEndAction { if (faded) v.visibility = View.GONE }.start()
        }
        // Shrink the window to the lyric text, so taps around it go to the apps underneath.
        cardCol?.setPadding(dp(16), dp(16), dp(16), dp(16))
        karaoke?.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        cardCol?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val wrap = WindowManager.LayoutParams.WRAP_CONTENT
        main.postDelayed({ if (faded) { cd.setLayout(wrap, wrap); cardRoot?.post { if (faded) sizeEffectLayer() }; applyWindowGlass() } }, 240)
    }

    private fun reveal() {
        val cd = cardDlg?.window ?: return
        if (!faded || isLocked()) return
        faded = false
        val s = Style.load(this)
        cardRoot?.background = cardBackground()
        cardCol?.setPadding(dp(22), 0, dp(22), dp(14))
        karaoke?.layoutParams = LinearLayout.LayoutParams(-1, -2)
        cardCol?.layoutParams = FrameLayout.LayoutParams(-1, -1)
        chrome.forEach { v ->
            v.visibility = View.VISIBLE
            v.alpha = 0f
            v.animate().alpha(1f).setDuration(250).start()
        }
        applyCardVisibility(s)
        particleView?.layoutParams = FrameLayout.LayoutParams(-1, -1)
        applyWindowGlass()
        fitHeight(s)
    }

    // Locked: the card ignores touches, and a small lock button stays tappable at the top-left.
    private fun syncLockPill(s: Style) {
        if (!s.locked || cardDlg == null) {
            lockDlg?.dismiss()
            lockDlg = null
            return
        }
        if (lockDlg != null) return
        val pill = ImageView(this).apply {
            setImageResource(R.drawable.ic_lock)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = pillBg()
            Ui.press(this)
            setOnClickListener { toggleLock(); poke() }
        }
        val d = makeDialog(pill, 0, 0)
        d.window?.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        d.show()
        lockDlg = d
    }

    private fun applyStyle() {
        val k = karaoke ?: return
        val cd = cardDlg?.window ?: return
        if (Themes.index(this) != cardTheme) { hideNow(); return }
        val s = Style.load(this)
        style = s
        k.setStyle(s.sp, s.typeface(this), s.textColor, s.textGrad, s.textMode == 1)
        k.maxTextWidth = dp(s.widthDp) - dp(44)
        k.maxLines = if (s.autoScale) 2 else 99
        k.setEffects(s.outline, s.outlineCol, s.outlineDp, s.shadow, s.shadowCol, s.shadowDp)
        k.setHighlight(s.hlWord, s.hlCol)
        k.setAnimMode(s.anim)
        k.setAutoScale(s.autoScale)
        artView?.let { applyBlur(it) }
        nextTv?.let {
            it.textSize = s.sp * 0.7f
            it.typeface = s.typeface(this)
            it.setTextColor(withA(s.textColor, 90))
        }
        if (s.locked) cd.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        else cd.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        if (s.locked && !lockedFlag) { lockedFlag = true; fadeOut(true) }
        else if (!s.locked && lockedFlag) { lockedFlag = false; reveal() }
        capsuleView?.visibility = if (s.locked || faded) View.GONE else View.VISIBLE
        lockIv?.setImageResource(if (s.locked) R.drawable.ic_lock else R.drawable.ic_unlock)
        if (!faded) {
            fitHeight(s)
            applyCardVisibility(s)
            cardRoot?.background = cardBackground()
        }
        syncLockPill(s)
        applyWindowGlass()
        val ca = cd.attributes
        moveAll(ca.x, ca.y)
    }

    private fun hideOverlay() {
        if (cardDlg == null || hiding) return
        val root = cardRoot
        if (root == null) { hideNow(); return }
        hiding = true
        main.removeCallbacks(fadeRunnable)
        root.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(200).withEndAction { hideNow() }.start()
        main.postDelayed({ if (hiding) hideNow() }, 400)
    }

    private fun hideNow() {
        main.removeCallbacks(fadeRunnable)
        cardDlg?.dismiss()
        lockDlg?.dismiss()
        cardDlg = null; lockDlg = null; cardRoot = null; karaoke = null; nextTv = null; artView = null
        capsuleView = null; titleTv = null; artistTv = null; slider = null
        playIv = null; loopIv = null; lockIv = null
        stopFrames()
        chrome = emptyList()
        faded = false; hiding = false; style = null; lockedFlag = false
    }

    private fun stopOverlay() {
        prefs().edit().putBoolean("on", false).apply()
        hideNow()
        cancelNotif()
    }
}

// Which media apps the lyrics follow. Video-only apps start switched off; YouTube stays on
// so music videos get lyrics.
object LyricsSources {
    val VIDEO_APPS = setOf(
        "com.sec.android.gallery3d", "com.android.gallery3d", "com.google.android.apps.photos",
        "com.sec.android.app.videoplayer", "com.google.android.videos",
        "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro"
    )

    fun defaultOn(pkg: String): Boolean = pkg !in VIDEO_APPS

    // Apps that have shown a media session.
    fun seenApps(c: android.content.Context): List<String> =
        Style.prefs(c).getStringSet("seen", emptySet()).orEmpty().sorted()

    // Every installed app that offers media playback, plus any app that has played.
    fun candidates(c: android.content.Context): List<String> {
        val media = c.packageManager
            .queryIntentServices(android.content.Intent("android.media.browse.MediaBrowserService"), 0)
            .map { it.serviceInfo.packageName }
        return (media + seenApps(c)).filter { it != c.packageName }.distinct().sorted()
    }

    fun labelOf(c: android.content.Context, pkg: String): String = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }
}
