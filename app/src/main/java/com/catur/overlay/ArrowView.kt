package com.catur.overlay

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.hypot

/** Satu penanda langkah: langkah UCI, peringkat (0 terbaik) dan peluang menang (persen, -1 = tanpa label). */
class HintItem(val uci: String, val rank: Int, val pct: Int)

object HintGeo {
    /** Pusat petak pada koordinat papan 0..8 (baris 0 di atas). */
    fun center(uci: String, off: Int, whiteBottom: Boolean): FloatArray {
        val f = uci[off] - 'a'
        val r = uci[off + 1] - '1'
        val col = if (whiteBottom) f else 7 - f
        val row = if (whiteBottom) 7 - r else r
        return floatArrayOf(col + 0.5f, row + 0.5f)
    }

    /** Susun array {x1,y1,x2,y2,persen,peringkat} per hint untuk Native.nRenderHints. */
    fun pack(items: List<HintItem>, whiteBottom: Boolean): FloatArray {
        val out = FloatArray(items.size * 6)
        items.forEachIndexed { i, h ->
            val a = center(h.uci, 0, whiteBottom); val b = center(h.uci, 2, whiteBottom)
            out[i * 6] = a[0]; out[i * 6 + 1] = a[1]; out[i * 6 + 2] = b[0]; out[i * 6 + 3] = b[1]
            out[i * 6 + 4] = h.pct.toFloat(); out[i * 6 + 5] = h.rank.toFloat()
        }
        return out
    }
}

/** Menampilkan penanda di atas papan. Gambar dibuat di Rust (Native.nRenderHints), di sini hanya ditempel sesuai sudut papan. */
class ArrowView(ctx: Context) : View(ctx) {
    var corners: FloatArray? = null
    var whiteBottom = true
        set(v) { if (field != v) { field = v; dirty = true }; }
    var style: StyleCfg = HintStyle.defaults()
        set(v) { field = v; dirty = true; invalidate() }

    private var items: List<HintItem> = emptyList()
    private var bmp: Bitmap? = null
    private var pix = IntArray(0)
    private var bsize = 0
    private var dirty = true
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()

    fun setHints(a: List<HintItem>) { items = a; dirty = true; invalidate() }
    fun clear() = setHints(emptyList())

    override fun onDraw(canvas: Canvas) {
        val c = corners ?: return
        if (items.isEmpty()) return
        val side = hypot(c[2] - c[0], c[3] - c[1])
        val s = (((side / 32f).toInt() + 1) * 32).coerceIn(256, 800)
        if (bmp == null || bsize != s) {
            bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); pix = IntArray(s * s); bsize = s; dirty = true
        }
        val b = bmp ?: return
        if (dirty) {
            val st = style
            val shown = items.take(st.count)
            if (!Native.ok || !Native.nRenderHints(pix, s, st.toNative(), HintGeo.pack(shown, whiteBottom))) return
            b.setPixels(pix, 0, s, 0, 0, s, s)
            dirty = false
        }
        val sf = s.toFloat()
        m.setPolyToPoly(floatArrayOf(0f, 0f, sf, 0f, sf, sf, 0f, sf), 0, c, 0, 4)
        canvas.drawBitmap(b, m, paint)
    }
}
