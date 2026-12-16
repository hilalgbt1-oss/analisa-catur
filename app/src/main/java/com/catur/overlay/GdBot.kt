package com.catur.overlay

import android.content.Context
import android.graphics.*
import android.media.Image
import android.view.View

/** Parameter bot Geometry Dash (disimpan di Prefs). Semua dalam pecahan layar / satuan blok. */
class GdParams {
    @Volatile var px = 0.29f        // posisi X pemain (pecahan lebar layar)
    @Volatile var ground = 0.77f    // posisi Y garis tanah (pecahan tinggi layar)
    @Volatile var look = 3.0f       // jarak antisipasi dari pemain, dalam blok
    @Volatile var sens = 0.08f      // pecahan piksel gelap di zona agar dianggap rintangan
    @Volatile var cooldown = 450    // jeda minimal antar lompatan (ms)
    @Volatile var forceAll = false  // abaikan cek aplikasi Geometry Dash

    fun load(c: Context) {
        px = Prefs.getInt(c, "gd_px", 29) / 100f
        ground = Prefs.getInt(c, "gd_g", 77) / 100f
        look = Prefs.getInt(c, "gd_look", 30) / 10f
        sens = Prefs.getInt(c, "gd_sens", 8) / 100f
        cooldown = Prefs.getInt(c, "gd_cd", 450)
        forceAll = Prefs.getInt(c, "gd_all", 0) == 1
    }

    /** Satu blok GD ~ 9.4% tinggi layar. */
    fun block(h: Float) = h * 0.094f

    /** Zona deteksi: irisan sempit di depan pemain, tepat di atas tanah. */
    fun slab(w: Float, h: Float): RectF {
        val b = block(h)
        val cx = px * w + look * b
        val half = 0.22f * b
        val yG = ground * h
        return RectF(cx - half, yG - 1.6f * b, cx + half, yG - 0.12f * b)
    }
}

/** Bot sederhana: lihat rintangan gelap di depan pemain lalu ketuk layar (lompat). */
class GdBot(private val p: GdParams) {
    @Volatile var screenW = 0
    @Volatile var screenH = 0
    @Volatile var jumps = 0
    private var lastTap = 0L
    private val buf = IntArray(4096)

    fun active(): Boolean {
        val pk = MoveService.pkg
        return p.forceAll || (pk != null && pk.startsWith("com.robtopx.geometryjump"))
    }

    private fun luma(bb: java.nio.ByteBuffer, o: Int): Int =
        ((bb.get(o).toInt() and 255) * 30 + (bb.get(o + 1).toInt() and 255) * 59 + (bb.get(o + 2).toInt() and 255) * 11) / 100

    /** Cadangan bila inti Rust tidak tersedia. */
    private fun ratioKotlin(bb: java.nio.ByteBuffer, rs: Int, ps: Int, x0: Int, x1: Int, y0: Int, y1: Int, by0: Int, by1: Int): Float {
        var n = 0
        var y = by0
        while (y < by1 && n < buf.size) {
            var x = x0
            while (x < x1 && n < buf.size) { buf[n++] = luma(bb, y * rs + x * ps); x++ }
            y += 2
        }
        java.util.Arrays.sort(buf, 0, n)
        val base = if (n > 0) buf[n / 2] else 128
        var dark = 0; var tot = 0
        y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val l = luma(bb, y * rs + x * ps)
                if (l < base * 0.45f && l < 100) dark++
                tot++; x++
            }
            y++
        }
        return if (tot > 0) dark.toFloat() / tot else 0f
    }

    fun onFrame(img: Image, now: Long) {
        if (!active()) return
        val w = img.width; val h = img.height
        val pl = img.planes[0]
        val bb = pl.buffer; val ps = pl.pixelStride; val rs = pl.rowStride
        val r = p.slab(w.toFloat(), h.toFloat())
        val b = p.block(h.toFloat())
        val x0 = r.left.toInt().coerceIn(0, w - 2); val x1 = r.right.toInt().coerceIn(x0 + 1, w)
        val y0 = r.top.toInt().coerceIn(0, h - 2); val y1 = r.bottom.toInt().coerceIn(y0 + 1, h)
        val by0 = (r.top - 2.8f * b).toInt().coerceIn(0, h - 2)
        val by1 = (r.top - 1.4f * b).toInt().coerceIn(by0 + 1, h)
        var ratio = -1f
        if (Native.ok) {
            val q = Native.nGdRatio(bb, rs, ps, w, h, x0, x1, y0, y1, by0, by1)
            if (q >= 0) ratio = q / 10000f
        }
        if (ratio < 0f) ratio = ratioKotlin(bb, rs, ps, x0, x1, y0, y1, by0, by1)
        val seen = ratio >= p.sens
        if (seen && now - lastTap >= p.cooldown) {
            lastTap = now
            jumps++
            MoveService.quickTap(screenW * 0.62f, screenH * 0.5f)
        }
    }
}

/** Gambar zona deteksi di atas game supaya mudah disejajarkan (hanya saat bot mati). */
class GdZoneView(ctx: Context, private val p: GdParams) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val b = p.block(h)
        val r = p.slab(w, h)
        val xP = p.px * w; val yG = p.ground * h
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f * d
        // garis posisi pemain
        paint.color = Color.rgb(0, 230, 255); c.drawLine(xP, yG - 3f * b, xP, yG, paint)
        // garis tanah
        paint.color = Color.rgb(0, 230, 100); c.drawLine(0f, yG, w, yG, paint)
        // jarak antisipasi (tanda tiap blok)
        paint.strokeWidth = 1.5f * d; paint.color = Color.argb(200, 255, 255, 255)
        var i = 1
        while (xP + i * b < r.left) { c.drawLine(xP + i * b, yG - 0.25f * b, xP + i * b, yG, paint); i++ }
        // zona deteksi
        paint.style = Paint.Style.FILL; paint.color = Color.argb(70, 255, 220, 0); c.drawRect(r, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f * d; paint.color = Color.rgb(255, 220, 0); c.drawRect(r, paint)
        paint.style = Paint.Style.FILL; paint.textSize = 12f * d; paint.color = Color.WHITE
        c.drawText("pemain", xP + 4f * d, yG - 3f * b, paint)
        c.drawText("zona", r.left - 8f * d, r.top - 6f * d, paint)
    }
}
