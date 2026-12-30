package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import java.io.File

object Backgrounds {
    fun customFile(c: Context) = File(c.filesDir, "custom_bg.jpg")

    fun custom(c: Context): Bitmap? = try {
        BitmapFactory.decodeFile(customFile(c).path, BitmapFactory.Options().apply { inSampleSize = 2 })
    } catch (e: Exception) { null }

    // Soft blur: shrink hard, then stretch back out with filtering.
    fun blur(b: Bitmap?): Bitmap? {
        if (b == null || b.width < 16 || b.height < 16) return b
        val small = Bitmap.createScaledBitmap(b, b.width / 8, b.height / 8, true)
        return Bitmap.createScaledBitmap(small, b.width, b.height, true)
    }
}

// Your image, centre-cropped to fill the page, with a tint in the page colour so text stays readable.
class ImageBackdrop(private val bmp: Bitmap, tint: Int, dark: Boolean) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val scrim = Paint().apply {
        color = Color.argb(if (dark) 150 else 130, Color.red(tint), Color.green(tint), Color.blue(tint))
    }
    private val dst = RectF()

    override fun draw(cv: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val s = maxOf(b.width().toFloat() / bmp.width, b.height().toFloat() / bmp.height)
        val w = bmp.width * s
        val h = bmp.height * s
        val dx = b.left + (b.width() - w) / 2f
        val dy = b.top + (b.height() - h) / 2f
        dst.set(dx, dy, dx + w, dy + h)
        cv.save()
        cv.clipRect(b)
        cv.drawBitmap(bmp, null, dst, paint)
        cv.drawRect(b, scrim)
        cv.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
