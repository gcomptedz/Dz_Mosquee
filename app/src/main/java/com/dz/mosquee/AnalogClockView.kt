package com.dz.mosquee

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class AnalogClockView(context: Context) : View(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            invalidate()
            val delay = 1000L - (System.currentTimeMillis() % 1000L)
            handler.postDelayed(this, delay.coerceAtLeast(50L))
        }
    }

    private val paintBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111C30") }
    private val paintRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1"); style = Paint.Style.STROKE; strokeWidth = 6f
    }
    private val paintTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8A94A6"); strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
    }
    private val paintHour = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; strokeWidth = 10f; strokeCap = Paint.Cap.ROUND
    }
    private val paintMinute = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E5B842"); strokeWidth = 6f; strokeCap = Paint.Cap.ROUND
    }
    private val paintSecond = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444"); strokeWidth = 3f; strokeCap = Paint.Cap.ROUND
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f - 10f

        canvas.drawCircle(cx, cy, r, paintBg)
        canvas.drawCircle(cx, cy, r, paintRing)

        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30 - 90).toDouble())
            val inner = if (i % 3 == 0) r - 18f else r - 10f
            val x1 = cx + (cos(angle) * inner).toFloat()
            val y1 = cy + (sin(angle) * inner).toFloat()
            val x2 = cx + (cos(angle) * (r - 4f)).toFloat()
            val y2 = cy + (sin(angle) * (r - 4f)).toFloat()
            canvas.drawLine(x1, y1, x2, y2, paintTick)
        }

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)

        val hourAngle = Math.toRadians(((hour + minute / 60f + second / 3600f) * 30f - 90f).toDouble())
        val minuteAngle = Math.toRadians(((minute + second / 60f) * 6f - 90f).toDouble())
        val secondAngle = Math.toRadians((second * 6f - 90f).toDouble())

        canvas.drawLine(
            cx, cy,
            cx + (cos(hourAngle) * r * 0.45f).toFloat(),
            cy + (sin(hourAngle) * r * 0.45f).toFloat(),
            paintHour
        )
        canvas.drawLine(
            cx, cy,
            cx + (cos(minuteAngle) * r * 0.65f).toFloat(),
            cy + (sin(minuteAngle) * r * 0.65f).toFloat(),
            paintMinute
        )
        canvas.drawLine(
            cx, cy,
            cx + (cos(secondAngle) * r * 0.75f).toFloat(),
            cy + (sin(secondAngle) * r * 0.75f).toFloat(),
            paintSecond
        )
        canvas.drawLine(
            cx, cy,
            cx - (cos(secondAngle) * r * 0.15f).toFloat(),
            cy - (sin(secondAngle) * r * 0.15f).toFloat(),
            paintSecond
        )
        canvas.drawCircle(cx, cy, 8f, paintHour)
    }
}
