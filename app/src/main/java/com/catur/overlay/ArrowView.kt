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

    private var boxMove: String? = null
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setArrows(a: List<Pair<String, Int>>) { arrows = a; boxMove = null; invalidate() }

    /** Mode fast: satu langkah terbaik ditandai kotak (asal = garis, tujuan = kotak berisi). */
    fun setBox(mv: String?) { boxMove = mv; arrows = emptyList(); invalidate() }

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
        val bm = boxMove
        if (bm != null && bm.length >= 4) {
            fun quad(off: Int, inset: Float): Path {
                val f = bm[off] - 'a'; val r = bm[off + 1] - '1'
                val col = if (whiteBottom) f else 7 - f
                val row = if (whiteBottom) 7 - r else r
                val q = floatArrayOf(col + inset, row + inset, col + 1 - inset, row + inset,
                    col + 1 - inset, row + 1 - inset, col + inset, row + 1 - inset)
                m.mapPoints(q)
                return Path().apply { moveTo(q[0], q[1]); lineTo(q[2], q[3]); lineTo(q[4], q[5]); lineTo(q[6], q[7]); close() }
            }
            val green = Color.rgb(0, 230, 100)
            val from = quad(0, 0.07f); val to = quad(2, 0.05f)
            boxPaint.style = Paint.Style.STROKE; boxPaint.strokeJoin = Paint.Join.ROUND
            boxPaint.color = Color.argb(170, 0, 0, 0); boxPaint.strokeWidth = sq * 0.12f
            canvas.drawPath(from, boxPaint)
            boxPaint.color = green; boxPaint.strokeWidth = sq * 0.07f
            canvas.drawPath(from, boxPaint)
            boxPaint.style = Paint.Style.FILL; boxPaint.color = Color.argb(130, 0, 230, 100)
            canvas.drawPath(to, boxPaint)
            boxPaint.style = Paint.Style.STROKE
            boxPaint.color = Color.argb(170, 0, 0, 0); boxPaint.strokeWidth = sq * 0.14f
            canvas.drawPath(to, boxPaint)
            boxPaint.color = green; boxPaint.strokeWidth = sq * 0.09f
            canvas.drawPath(to, boxPaint)
            return
        }
        for (idx in arrows.indices.reversed()) {
            val (mv, q) = arrows[idx]
            if (mv.length < 4) continue
            val col = when (q) {
                0 -> Color.rgb(0, 230, 100)
                1 -> Color.rgb(255, 220, 0)
                else -> Color.rgb(255, 40, 70)
            }
            val a = pt(mv, 0); val b = pt(mv, 2)
            val dx = b[0] - a[0]; val dy = b[1] - a[1]
            val len = hypot(dx, dy)
            if (len < 1f) continue
            val ux = dx / len; val uy = dy / len
            val hl = sq * 0.5f
            val sw0 = sq * (0.2f - 0.035f * idx)
            val sx = a[0] + ux * sq * 0.18f; val sy = a[1] + uy * sq * 0.18f
            val ex = b[0] - ux * hl; val ey = b[1] - uy * hl
            val hw = sq * 0.3f
            val path = Path()
            path.moveTo(b[0] + ux * sq * 0.02f, b[1] + uy * sq * 0.02f)
            path.lineTo(ex - uy * hw, ey + ux * hw)
            path.lineTo(ex + uy * hw, ey - ux * hw)
            path.close()
            // garis tepi gelap supaya warna tetap jelas di papan apa pun
            shaft.color = Color.argb(150, 0, 0, 0); shaft.strokeWidth = sw0 + sq * 0.05f
            canvas.drawLine(sx, sy, ex, ey, shaft)
            head.color = Color.argb(150, 0, 0, 0); head.style = Paint.Style.STROKE; head.strokeWidth = sq * 0.05f; head.strokeJoin = Paint.Join.ROUND
            canvas.drawPath(path, head)
            head.style = Paint.Style.FILL
            shaft.color = col; shaft.strokeWidth = sw0
            head.color = col
            canvas.drawLine(sx, sy, ex, ey, shaft)
            canvas.drawPath(path, head)
            // nomor urutan langkah
            head.color = Color.BLACK
            canvas.drawCircle(ex, ey, sq * 0.16f, head)
            head.color = Color.WHITE; head.textSize = sq * 0.24f; head.textAlign = Paint.Align.CENTER
            canvas.drawText("${idx + 1}", ex, ey + sq * 0.085f, head)
        }
    }
}
