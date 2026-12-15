package com.catur.overlay

import android.content.Context
import java.io.BufferedWriter
import java.io.OutputStreamWriter

data class Line(val pv: Int, val cp: Int, val move: String, val depth: Int)

/** Menjalankan Stockfish (libstockfish.so) sebagai proses UCI. */
class Engine(private val ctx: Context, private val onLines: (List<Line>) -> Unit) {
    private var proc: Process? = null
    private var w: BufferedWriter? = null
    private val lines = HashMap<Int, Line>()
    /** Jumlah perintah "go" yang belum dijawab "bestmove". Hanya jawaban terakhir yang berlaku. */
    private var outstanding = 0
    private var sentElo = -1
    private var sentMpv = -1
    @Volatile var elo = 0 // 0 = kekuatan penuh
    @Volatile var onBest: ((Boolean) -> Unit)? = null
    /** Hasil akhir pencarian (langkah terbaik, skor, kedalaman) — dipanggil sekali saat waktu habis. */
    @Volatile var onFinal: ((String, Int, Int) -> Unit)? = null
    @Volatile var multiPv = 3

    fun start(): Boolean = try {
        val path = ctx.applicationInfo.nativeLibraryDir + "/libstockfish.so"
        val p = ProcessBuilder(path).redirectErrorStream(true).start()
        synchronized(lines) { outstanding = 0; lines.clear(); sentElo = -1; sentMpv = -1 }
        proc = p
        w = BufferedWriter(OutputStreamWriter(p.outputStream))
        Thread { try { p.inputStream.bufferedReader().forEachLine { handle(it) } } catch (_: Exception) {} }.start()
        send("uci")
        send("setoption name Threads value ${Runtime.getRuntime().availableProcessors().coerceIn(2, 4)}")
        send("setoption name Hash value 64")
        true
    } catch (e: Exception) { false }

    @Synchronized private fun send(s: String) {
        try { w?.write(s + "\n"); w?.flush() } catch (_: Exception) {}
    }

    /** Mulai pencarian baru TANPA menunggu: stop → posisi → go dikirim berurutan. */
    fun search(fen: String, ms: Int) {
        if (proc?.isAlive != true) start() // nyalakan lagi kalau proses mati
        synchronized(lines) {
            if (outstanding > 0) send("stop")
            lines.clear()
            if (elo != sentElo) {
                if (elo <= 0) send("setoption name UCI_LimitStrength value false")
                else { send("setoption name UCI_LimitStrength value true"); send("setoption name UCI_Elo value $elo") }
                sentElo = elo
            }
            if (multiPv != sentMpv) { send("setoption name MultiPV value $multiPv"); sentMpv = multiPv }
            send("position fen $fen")
            send("go movetime $ms")
            outstanding++
        }
    }

    fun quit() {
        send("quit")
        try { proc?.destroy() } catch (_: Exception) {}
    }

    private fun handle(l: String) {
        if (l.startsWith("bestmove")) {
            var current = false
            var ln: Line? = null
            var any = false
            synchronized(lines) {
                if (outstanding > 0) outstanding--
                current = outstanding == 0
                ln = lines[1]
                any = lines.isNotEmpty()
            }
            if (!current) return // jawaban dari pencarian lama yang sudah dihentikan
            val mv = l.split(" ").getOrNull(1)
            val best = ln
            if (best != null && mv != null && mv != "(none)" && mv.length >= 4) onFinal?.invoke(mv, best.cp, best.depth)
            onBest?.invoke(any)
            return
        }
        if (!l.startsWith("info") || !l.contains(" pv ") || !l.contains(" score ") || l.contains("bound")) return
        val t = l.split(" ")
        fun after(k: String): String? { val i = t.indexOf(k); return if (i < 0) null else t.getOrNull(i + 1) }
        val depth = after("depth")?.toIntOrNull() ?: return
        val mpv = after("multipv")?.toIntOrNull() ?: 1
        val kind = after("score")
        val v = t[t.indexOf("score") + 2].toIntOrNull() ?: return
        val cp = if (kind == "mate") (if (v > 0) 10000 - v else -10000 - v) else v
        val mv = after("pv") ?: return
        val snap = synchronized(lines) {
            if (outstanding != 1) return // sisa pencarian lama
            lines[mpv] = Line(mpv, cp, mv, depth)
            lines.values.sortedBy { it.pv }
        }
        onLines(snap)
    }
}
