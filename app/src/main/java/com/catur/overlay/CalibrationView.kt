package com.catur.overlay

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/** Layar kalibrasi: tarik 4 titik ke sudut papan (kiri-atas, kanan-atas, kanan-bawah, kiri-bawah). */
class CalibrationView(ctx: Context, private val pts: FloatArray) : View(ctx) {
    var onDone: ((FloatArray) -> Unit)? = null
    private var drag = -1
    private val btn = RectF()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.YELLOW; strokeWidth = 3f; style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 255, 61, 0) }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 38f; textAlign = Paint.Align.CENTER }
    private val bg = Paint().apply { color = Color.argb(220, 0, 150, 80) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        btn.set(w / 2f - 170, h - 330f, w / 2f + 170, h - 210f)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.argb(70, 0, 0, 0))
        val m = Matrix()
        m.setPolyToPoly(floatArrayOf(0f, 0f, 8f, 0f, 8f, 8f, 0f, 8f), 0, pts, 0, 4)
        for (i in 0..8) {
            val a = floatArrayOf(i.toFloat(), 0f, i.toFloat(), 8f, 0f, i.toFloat(), 8f, i.toFloat())
            m.mapPoints(a)
            c.drawLine(a[0], a[1], a[2], a[3], line)
            c.drawLine(a[4], a[5], a[6], a[7], line)
        }
        for (i in 0..3) c.drawCircle(pts[i * 2], pts[i * 2 + 1], 34f, dot)
        c.drawText("Tarik 4 titik ke sudut papan", width / 2f, 140f, txt)
        c.drawText("(kiri-atas, kanan-atas, kanan-bawah, kiri-bawah)", width / 2f, 190f, txt.apply { textSize = 30f })
        txt.textSize = 38f
        c.drawRoundRect(btn, 30f, 30f, bg)
        c.drawText("SIMPAN", btn.centerX(), btn.centerY() + 13f, txt)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                if (btn.contains(e.x, e.y)) { onDone?.invoke(pts.copyOf()); return true }
                var best = 110f
                drag = -1
                for (i in 0..3) {
                    val d = hypot(e.x - pts[i * 2], e.y - pts[i * 2 + 1])
                    if (d < best) { best = d; drag = i }
                }
            }
            MotionEvent.ACTION_MOVE -> if (drag >= 0) {
                pts[drag * 2] = e.x; pts[drag * 2 + 1] = e.y; invalidate()
            }
            MotionEvent.ACTION_UP -> drag = -1
        }
        return true
    }
}
