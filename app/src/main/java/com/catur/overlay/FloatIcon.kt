package com.catur.overlay

import android.content.Context
import android.graphics.*
import android.view.View
import java.io.File

/** Ikon float (bubble). Pilihan diambil dari Prefs, atau dipaksa lewat fixedId (untuk kotak pilihan di aplikasi). */
class FloatIconView(ctx: Context, private val fixedId: Int = -1) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val clip = Path()

    companion object {
        private var pawn: Bitmap? = null
        private var custom: Bitmap? = null
        private var customRev = -1

        fun customFile(c: Context) = File(c.filesDir, "float_custom.png")

        private fun pawn(c: Context): Bitmap? {
            pawn?.let { return it }
            return try { c.assets.open("pawn.png").use { BitmapFactory.decodeStream(it) }.also { pawn = it } } catch (_: Exception) { null }
        }

        private fun custom(c: Context): Bitmap? {
            val rev = Prefs.getInt(c, FloatIcons.K_REV, 0)
            if (custom != null && customRev == rev) return custom
            customRev = rev
            custom = try { BitmapFactory.decodeFile(customFile(c).absolutePath) } catch (_: Exception) { null }
            return custom
        }
    }

    fun reload() = invalidate()

    override fun onDraw(c: Canvas) {
        val id = if (fixedId >= 0) fixedId else FloatIcons.current(context)
        val w = width.toFloat(); val h = height.toFloat()
        val r = minOf(w, h) / 2f
        val cx = w / 2f; val cy = h / 2f
        when {
            id == FloatIcons.PAWN -> drawPawn(c, cx, cy, r)
            id == FloatIcons.CUSTOM -> drawCustom(c, cx, cy, r)
            else -> drawDisc(c, cx, cy, r, id)
        }
    }

    private fun shadow(c: Canvas, cx: Float, cy: Float, r: Float) {
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r, intArrayOf(Color.argb(80, 0, 0, 0), Color.TRANSPARENT), floatArrayOf(0.78f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        p.shader = null
    }

    private fun drawPawn(c: Canvas, cx: Float, cy: Float, r: Float) {
        val bm = pawn(context)
        if (bm == null) { drawDisc(c, cx, cy, r, FloatIcons.KNIGHT); return }
        shadow(c, cx, cy + r * 0.06f, r)
        val s = r * 1.82f
        rect.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f)
        c.drawBitmap(bm, null, rect, p)
    }

    private fun drawCustom(c: Canvas, cx: Float, cy: Float, r: Float) {
        val bm = custom(context)
        if (bm == null) { drawPawn(c, cx, cy, r); return }
        shadow(c, cx, cy, r)
        val rr = r * 0.9f
        clip.reset(); clip.addCircle(cx, cy, rr, Path.Direction.CW)
        c.save(); c.clipPath(clip)
        rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
        c.drawBitmap(bm, null, rect, p)
        c.restore()
        ring(c, cx, cy, rr)
    }

    private fun ring(c: Canvas, cx: Float, cy: Float, rr: Float) {
        p.shader = SweepGradient(cx, cy, intArrayOf(Color.rgb(120, 170, 255), Color.rgb(150, 110, 255), Color.rgb(90, 220, 255), Color.rgb(120, 170, 255)), null)
        p.style = Paint.Style.STROKE; p.strokeWidth = rr * 0.07f
        c.drawCircle(cx, cy, rr - p.strokeWidth / 2f, p)
        p.shader = null; p.style = Paint.Style.FILL
    }

    /** Cakram gelap dengan cincin, berisi kuda vektor atau emoji. */
    private fun drawDisc(c: Canvas, cx: Float, cy: Float, r: Float, id: Int) {
        shadow(c, cx, cy, r)
        val rr = r * 0.9f
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy - rr * 0.3f, rr * 1.2f, intArrayOf(Color.rgb(44, 62, 120), Color.rgb(10, 14, 36)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, rr, p)
        p.shader = null
        ring(c, cx, cy, rr)
        if (id >= FloatIcons.EMOJI0 && id < FloatIcons.EMOJI0 + FloatIcons.emoji.size) {
            p.color = Color.WHITE; p.textSize = rr * 1.05f; p.textAlign = Paint.Align.CENTER
            val fm = p.fontMetrics
            c.drawText(FloatIcons.emoji[id - FloatIcons.EMOJI0], cx, cy - (fm.ascent + fm.descent) / 2f, p)
        } else {
            val s = rr * 1.45f
            KnightArt.draw(c, cx - s / 2f, cy - s / 2f - rr * 0.02f, s)
        }
    }
}
