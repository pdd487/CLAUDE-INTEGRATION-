package com.taskpulse.timer.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.taskpulse.timer.data.db.WidgetConfigEntity

/**
 * RemoteViews can't take runtime gradients, radii or strokes, so the widget background and the
 * progress bar / ring are drawn into bitmaps at the widget's exact size.
 */
object WidgetBitmaps {

    fun background(wPx: Int, hPx: Int, scale: Float, cfg: WidgetConfigEntity, urgency: Int?): Bitmap {
        val bmp = Bitmap.createBitmap(wPx.coerceAtLeast(1), hPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val alpha = (cfg.opacity.coerceIn(0f, 1f) * 255).toInt()
        val start = urgency?.let { ColorUtils.blendARGB(cfg.bgStartColor, it, 0.55f) } ?: cfg.bgStartColor
        val end = urgency?.let { ColorUtils.blendARGB(cfg.bgEndColor, it, 0.35f) } ?: cfg.bgEndColor
        val radius = cfg.cornerRadiusDp * scale
        val border = cfg.borderWidthDp * scale
        val inset = border / 2f
        val rect = RectF(inset, inset, wPx - inset, hPx - inset)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            if (cfg.gradient) {
                shader = LinearGradient(0f, 0f, wPx.toFloat(), hPx.toFloat(),
                    ColorUtils.setAlphaComponent(start, alpha), ColorUtils.setAlphaComponent(end, alpha), Shader.TileMode.CLAMP)
            } else {
                color = ColorUtils.setAlphaComponent(start, alpha)
            }
        }
        canvas.drawRoundRect(rect, radius, radius, fill)

        val strokeColor = urgency ?: cfg.borderColor
        if (border > 0f) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = border
                color = strokeColor
            }
            canvas.drawRoundRect(rect, radius, radius, stroke)
        } else if (urgency != null) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f * scale
                color = urgency
            }
            val r2 = RectF(scale, scale, wPx - scale, hPx - scale)
            canvas.drawRoundRect(r2, radius, radius, stroke)
        }
        return bmp
    }

    fun bar(wPx: Int, hPx: Int, fraction: Float, accent: Int, track: Int): Bitmap {
        val bmp = Bitmap.createBitmap(wPx.coerceAtLeast(1), hPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = hPx / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = track
        c.drawRoundRect(RectF(0f, 0f, wPx.toFloat(), hPx.toFloat()), r, r, p)
        val fw = (wPx * fraction.coerceIn(0f, 1f)).coerceAtLeast(if (fraction > 0f) hPx.toFloat() else 0f)
        if (fw > 0f) {
            p.color = accent
            c.drawRoundRect(RectF(0f, 0f, fw, hPx.toFloat()), r, r, p)
        }
        return bmp
    }

    fun ring(sizePx: Int, strokePx: Float, fraction: Float, accent: Int, track: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx.coerceAtLeast(1), sizePx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val half = strokePx / 2f
        val oval = RectF(half, half, sizePx - half, sizePx - half)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
        }
        p.color = track
        c.drawArc(oval, 0f, 360f, false, p)
        // Remaining time drains clockwise from 12 o'clock.
        val remaining = 1f - fraction.coerceIn(0f, 1f)
        if (remaining > 0f) {
            p.color = accent
            c.drawArc(oval, -90f, 360f * remaining, false, p)
        }
        return bmp
    }
}
