package com.catur.overlay

import android.graphics.*
import kotlin.math.abs

/** Mengubah gambar papan (4 sudut hasil tarikan pengguna) menjadi posisi catur. */
object BoardVision {
    const val SQ = 24
    const val N = SQ * 8

    fun warp(src: Bitmap, c: FloatArray): Bitmap {
        val dst = floatArrayOf(0f, 0f, N.toFloat(), 0f, N.toFloat(), N.toFloat(), 0f, N.toFloat())
        val m = Matrix()
        m.setPolyToPoly(c, 0, dst, 0, 4)
        val out = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** features[baris][kolom] = 12x12 piksel abu-abu */
    fun features(b: Bitmap): Array<Array<IntArray>> {
        val px = IntArray(N * N)
        b.getPixels(px, 0, N, 0, 0, N, N)
        val g = IntArray(N * N) {
            val p = px[it]
            (((p shr 16) and 255) * 30 + ((p shr 8) and 255) * 59 + (p and 255) * 11) / 100
        }
        return Array(8) { r ->
            Array(8) { c ->
                IntArray(144) { i ->
                    val y = r * SQ + (i / 12) * 2
                    val x = c * SQ + (i % 12) * 2
                    (g[y * N + x] + g[y * N + x + 1] + g[(y + 1) * N + x] + g[(y + 1) * N + x + 1]) / 4
                }
            }
        }
    }

    private fun classify(f: IntArray, t: List<Pair<Char, IntArray>>): Char {
        var best = '.'
        var bd = Int.MAX_VALUE
        for ((l, v) in t) {
            var d = 0
            for (i in 0 until 144) d += abs(f[i] - v[i])
            if (d < bd) { bd = d; best = l }
        }
        return best
    }

    /** Karakter posisi awal pada baris/kolom GAMBAR. */
    fun startChar(r: Int, c: Int, whiteBottom: Boolean): Char =
        if (whiteBottom) when (r) {
            0 -> "rnbqkbnr"[c]; 1 -> 'p'; 6 -> 'P'; 7 -> "RNBQKBNR"[c]; else -> '.'
        } else when (r) {
            0 -> "RNBKQBNR"[c]; 1 -> 'P'; 6 -> 'p'; 7 -> "rnbkqbnr"[c]; else -> '.'
        }

    /** grid[indeksRank 0=rank8][file 0=a] */
    fun grid(f: Array<Array<IntArray>>, t: List<Pair<Char, IntArray>>, whiteBottom: Boolean): Array<CharArray> {
        val g = Array(8) { CharArray(8) { '.' } }
        for (r in 0..7) for (c in 0..7) {
            val ch = classify(f[r][c], t)
            if (whiteBottom) g[r][c] = ch else g[7 - r][7 - c] = ch
        }
        return g
    }

    fun fen(g: Array<CharArray>): String = g.joinToString("/") { row ->
        val sb = StringBuilder()
        var e = 0
        for (ch in row) {
            if (ch == '.') e++ else { if (e > 0) { sb.append(e); e = 0 }; sb.append(ch) }
        }
        if (e > 0) sb.append(e)
        sb.toString()
    }

    /** Warna yang baru saja melangkah, atau null jika tidak jelas. */
    fun mover(prev: Array<CharArray>, cur: Array<CharArray>): Char? {
        var w = false
        var b = false
        for (r in 0..7) for (f in 0..7) {
            val n = cur[r][f]
            if (prev[r][f] != n && n != '.') { if (n.isUpperCase()) w = true else b = true }
        }
        return if (w && !b) 'w' else if (b && !w) 'b' else null
    }
}
