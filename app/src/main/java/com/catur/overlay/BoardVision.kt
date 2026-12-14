package com.catur.overlay

import android.graphics.*
import kotlin.math.abs

/** Mengubah gambar papan (4 sudut hasil tarikan pengguna) menjadi posisi catur. */
object BoardVision {
    const val SQ = 24
    const val N = SQ * 8
    const val F = 288 // 144 kecerahan (dikurangi latar) + 144 garis tepi

    fun warp(src: Bitmap, c: FloatArray): Bitmap {
        val dst = floatArrayOf(0f, 0f, N.toFloat(), 0f, N.toFloat(), N.toFloat(), 0f, N.toFloat())
        val m = Matrix()
        m.setPolyToPoly(c, 0, dst, 0, 4)
        val out = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** features[baris][kolom] */
    fun features(b: Bitmap): Array<Array<IntArray>> {
        val px = IntArray(N * N)
        b.getPixels(px, 0, N, 0, 0, N, N)
        val g = IntArray(N * N) {
            val p = px[it]
            (((p shr 16) and 255) * 30 + ((p shr 8) and 255) * 59 + (p and 255) * 11) / 100
        }
        val gm = IntArray(N * N) { i ->
            val x = i % N; val y = i / N
            val a = if (x < N - 1) abs(g[i + 1] - g[i]) else 0
            val c = if (y < N - 1) abs(g[i + N] - g[i]) else 0
            minOf(a + c, 255)
        }
        fun cell(a: IntArray, r: Int, c: Int, i: Int): Int {
            val y = r * SQ + (i / 12) * 2
            val x = c * SQ + (i % 12) * 2
            return (a[y * N + x] + a[y * N + x + 1] + a[(y + 1) * N + x] + a[(y + 1) * N + x + 1]) / 4
        }
        return Array(8) { r ->
            Array(8) { c ->
                val raw = IntArray(144) { cell(g, r, c, it) }
                val ring = ArrayList<Int>()
                for (i in 0 until 144) {
                    val fy = i / 12; val fx = i % 12
                    if (fy == 0 || fy == 11 || fx == 0 || fx == 11) ring.add(raw[i])
                }
                ring.sort()
                val bg = ring[ring.size / 2]
                IntArray(F) { i -> if (i < 144) (raw[i] - bg + 128).coerceIn(0, 255) else cell(gm, r, c, i - 144) * 2 }
            }
        }
    }

    private fun dist(a: IntArray, b: IntArray): Int {
        var d = 0
        for (i in 0 until F) d += abs(a[i] - b[i])
        return d
    }

    private fun median(l: List<IntArray>) = IntArray(F) { i -> l.map { it[i] }.sorted()[l.size / 2] }

    private fun classify(f: IntArray, t: List<Pair<Char, IntArray>>): Char {
        var best = '.'
        var bd = Int.MAX_VALUE
        for ((l, v) in t) {
            val d = dist(f, v)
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

    /**
     * Belajar dari posisi yang MENDEKATI posisi awal (boleh sudah jalan beberapa langkah):
     * kotak yang tidak cocok dengan susunan awal dibuang sebagai outlier.
     */
    fun learn(f: Array<Array<IntArray>>, wb: Boolean): List<Pair<Char, IntArray>> {
        val minD = 1500
        val groups = HashMap<Char, MutableList<IntArray>>()
        for (r in 0..7) for (c in 0..7) groups.getOrPut(startChar(r, c, wb)) { ArrayList() }.add(f[r][c])
        val emptyAll = groups['.']!!
        val em = median(emptyAll)
        val ds = emptyAll.map { dist(it, em) }.sorted()
        val emptyKeep = emptyAll.filter { dist(it, em) <= maxOf(ds[ds.size / 2] * 3, minD) }
        val em2 = median(emptyKeep)
        val out = ArrayList<Pair<Char, IntArray>>()
        for (v in emptyKeep) out.add(Pair('.', v))
        for ((l, list) in groups) {
            if (l == '.') continue
            val keep = if (list.size >= 3) {
                val med = median(list)
                val dd = list.map { dist(it, med) }.sorted()
                val th = maxOf(dd[dd.size / 2] * 3, minD)
                list.filter { dist(it, med) <= th }
            } else list
            for (v in keep) if (dist(v, em2) > minD * 2) out.add(Pair(l, v))
        }
        return out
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
