package com.catur.overlay

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.hypot

/** Menggambar panah di atas papan. quality: 0 hijau, 1 kuning, 2 merah. */
class ArrowView(ctx: Context) : View(ctx) {
    var corners: FloatArray? = null
    var whiteBottom = true
    private var arrows: List<Pair<String, Int>> = emptyList()
    private val shaft = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun setArrows(a: List<Pair<String, Int>>) { arrows = a; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val c = corners ?: return
        val m = Matrix()
        m.setPolyToPoly(floatArrayOf(0f, 0f, 8f, 0f, 8f, 8f, 0f, 8f), 0, c, 0, 4)
        fun pt(uci: String, off: Int): FloatArray {
            val f = uci[off] - 'a'
            val r = uci[off + 1] - '1'
            val col = if (whiteBottom) f else 7 - f
            val row = if (whiteBottom) 7 - r else r
            val p = floatArrayOf(col + 0.5f, row + 0.5f)
            m.mapPoints(p)
            return p
        }
        val sq = hypot(c[2] - c[0], c[3] - c[1]) / 8f
        for (idx in arrows.indices.reversed()) {
            val (mv, q) = arrows[idx]
            if (mv.length < 4) continue
            val col = when (q) {
                0 -> Color.argb(210, 0, 200, 83)
                1 -> Color.argb(210, 255, 214, 0)
                else -> Color.argb(210, 255, 23, 68)
            }
            val a = pt(mv, 0); val b = pt(mv, 2)
            val dx = b[0] - a[0]; val dy = b[1] - a[1]
            val len = hypot(dx, dy)
            if (len < 1f) continue
            val ux = dx / len; val uy = dy / len
            val hl = sq * 0.4f
            shaft.color = col; shaft.strokeWidth = sq * (0.18f - 0.04f * idx)
            head.color = col
            val sx = a[0] + ux * sq * 0.2f; val sy = a[1] + uy * sq * 0.2f
            val ex = b[0] - ux * hl; val ey = b[1] - uy * hl
            canvas.drawLine(sx, sy, ex, ey, shaft)
            val path = Path()
            path.moveTo(b[0] - ux * sq * 0.05f, b[1] - uy * sq * 0.05f)
            path.lineTo(ex - uy * sq * 0.24f, ey + ux * sq * 0.24f)
            path.lineTo(ex + uy * sq * 0.24f, ey - ux * sq * 0.24f)
            path.close()
            canvas.drawPath(path, head)
            // nomor urutan langkah
            head.color = Color.BLACK
            canvas.drawCircle(ex, ey, sq * 0.14f, head)
            head.color = Color.WHITE; head.textSize = sq * 0.22f; head.textAlign = Paint.Align.CENTER
            canvas.drawText("${idx + 1}", ex, ey + sq * 0.08f, head)
        }
    }
}
