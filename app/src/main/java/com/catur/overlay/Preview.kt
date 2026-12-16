package com.catur.overlay

import android.content.Context
import android.graphics.*
import android.view.View

/** Bidak catur vektor sederhana (ruang desain 100 x 100). 'P N B R Q K' = tipe, white = warna. */
object PieceArt {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val rr = RectF()

    private fun poly(vararg v: Float): Path = Path().apply {
        moveTo(v[0], v[1]); var i = 2; while (i < v.size) { lineTo(v[i], v[i + 1]); i += 2 }; close()
    }

    private fun base(p: Path, l: Float, r: Float, y: Float) {
        rr.set(l, y, r, y + 9f); p.addRoundRect(rr, 4f, 4f, Path.Direction.CW)
    }

    private fun shape(type: Char): Path {
        val p = Path()
        when (type) {
            'P' -> {
                p.addCircle(50f, 34f, 12f, Path.Direction.CW)
                rr.set(37f, 45f, 63f, 53f); p.addRoundRect(rr, 4f, 4f, Path.Direction.CW)
                p.moveTo(37f, 80f); p.cubicTo(39f, 66f, 43f, 58f, 45f, 52f); p.lineTo(55f, 52f); p.cubicTo(57f, 58f, 61f, 66f, 63f, 80f); p.close()
                base(p, 28f, 72f, 79f)
            }
            'R' -> { p.addPath(poly(30f, 80f, 33f, 70f, 36f, 38f, 30f, 38f, 30f, 18f, 40f, 18f, 40f, 26f, 46f, 26f, 46f, 18f, 54f, 18f, 54f, 26f, 60f, 26f, 60f, 18f, 70f, 18f, 70f, 38f, 64f, 38f, 67f, 70f, 70f, 80f)); base(p, 26f, 74f, 79f) }
            'B' -> {
                p.moveTo(50f, 14f); p.cubicTo(68f, 32f, 70f, 50f, 61f, 62f); p.lineTo(65f, 72f); p.lineTo(35f, 72f); p.lineTo(39f, 62f); p.cubicTo(30f, 50f, 32f, 32f, 50f, 14f); p.close()
                base(p, 28f, 72f, 71f)
                p.addCircle(50f, 12f, 5f, Path.Direction.CW)
            }
            'N' -> { p.addPath(KnightArt.body); base(p, 22f, 80f, 79f) }
            'Q' -> {
                p.addPath(poly(32f, 78f, 24f, 32f, 39f, 50f, 43f, 24f, 50f, 46f, 57f, 24f, 61f, 50f, 76f, 32f, 68f, 78f))
                for (x in floatArrayOf(24f, 43f, 57f, 76f)) p.addCircle(x, if (x < 30f || x > 70f) 28f else 20f, 5f, Path.Direction.CW)
                base(p, 26f, 74f, 77f)
            }
            else -> {
                p.moveTo(35f, 78f); p.cubicTo(30f, 62f, 36f, 50f, 44f, 42f); p.lineTo(56f, 42f); p.cubicTo(64f, 50f, 70f, 62f, 65f, 78f); p.close()
                rr.set(46f, 12f, 54f, 40f); p.addRoundRect(rr, 2f, 2f, Path.Direction.CW)
                rr.set(39f, 20f, 61f, 27f); p.addRoundRect(rr, 2f, 2f, Path.Direction.CW)
                base(p, 26f, 74f, 77f)
            }
        }
        return p
    }

    private val cache = HashMap<Char, Path>()

    fun draw(c: Canvas, type: Char, white: Boolean, x: Float, y: Float, s: Float) {
        val path = cache.getOrPut(type) { shape(type) }
        c.save(); c.translate(x, y); c.scale(s / 100f, s / 100f)
        fill.shader = if (white)
            LinearGradient(20f, 10f, 80f, 92f, intArrayOf(Color.rgb(255, 255, 255), Color.rgb(196, 210, 238)), null, Shader.TileMode.CLAMP)
        else
            LinearGradient(20f, 10f, 80f, 92f, intArrayOf(Color.rgb(78, 92, 130), Color.rgb(18, 24, 44)), null, Shader.TileMode.CLAMP)
        fill.style = Paint.Style.FILL
        c.drawPath(path, fill)
        fill.shader = null
        line.strokeWidth = 2.6f
        line.color = if (white) Color.rgb(24, 34, 66) else Color.argb(200, 170, 190, 235)
        c.drawPath(path, line)
        c.restore()
    }
}

/** Papan mini untuk pratinjau: bidak awal + penanda yang digambar Rust, sama persis dengan yang tampil di overlay. */
class PreviewBoard(ctx: Context) : View(ctx) {
    private val S = 512
    private val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
    private val pix = IntArray(S * S)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clip = Path()
    private val rect = RectF()
    private var has = false

    private val rows = arrayOf("rnbqkbnr", "pppppppp", "........", "........", "........", "........", "PPPPPPPP", "RNBQKBNR")
    private val scene = listOf(HintItem("g1f3", 0, 88), HintItem("e2e4", 1, 74), HintItem("b1c3", 2, 61))

    fun update(cfg: StyleCfg) {
        val shown = scene.take(cfg.count)
        has = Native.ok && Native.nRenderHints(pix, S, cfg.toNative(), HintGeo.pack(shown, true))
        if (has) bmp.setPixels(pix, 0, S, 0, 0, S, S)
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val s = MeasureSpec.getSize(w)
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val s = width.toFloat()
        val q = s / 8f
        val d = resources.displayMetrics.density
        clip.reset(); rect.set(0f, 0f, s, s); clip.addRoundRect(rect, 18f * d, 18f * d, Path.Direction.CW)
        c.save(); c.clipPath(clip)
        for (r in 0 until 8) for (f in 0 until 8) {
            p.color = if ((r + f) % 2 == 0) Color.rgb(196, 209, 236) else Color.rgb(92, 116, 168)
            c.drawRect(f * q, r * q, (f + 1) * q, (r + 1) * q, p)
        }
        for (r in 0 until 8) for (f in 0 until 8) {
            val ch = rows[r][f]
            if (ch == '.') continue
            PieceArt.draw(c, ch.uppercaseChar(), ch.isUpperCase(), f * q + q * 0.06f, r * q + q * 0.04f, q * 0.88f)
        }
        if (has) { rect.set(0f, 0f, s, s); c.drawBitmap(bmp, null, rect, p) }
        c.restore()
    }
}
