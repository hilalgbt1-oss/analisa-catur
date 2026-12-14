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
    private var pending: Pair<String, Int>? = null
    @Volatile var ready = false

    fun start(): Boolean = try {
        val path = ctx.applicationInfo.nativeLibraryDir + "/libstockfish.so"
        val p = ProcessBuilder(path).redirectErrorStream(true).start()
        proc = p
        w = BufferedWriter(OutputStreamWriter(p.outputStream))
        Thread { p.inputStream.bufferedReader().forEachLine { handle(it) } }.start()
        send("uci")
        send("setoption name Threads value 2")
        send("setoption name Hash value 64")
        send("setoption name MultiPV value 3")
        send("isready")
        true
    } catch (e: Exception) { false }

    @Synchronized private fun send(s: String) {
        try { w?.write(s + "\n"); w?.flush() } catch (_: Exception) {}
    }

    fun search(fen: String, depth: Int) {
        synchronized(lines) { pending = Pair(fen, depth) }
        send("stop")
        send("isready")
    }

    fun quit() {
        send("quit")
        try { proc?.destroy() } catch (_: Exception) {}
    }

    private fun handle(l: String) {
        if (l == "uciok") { ready = true; return }
        if (l == "readyok") {
            val pd = synchronized(lines) {
                val x = pending; pending = null
                if (x != null) lines.clear()
                x
            }
            if (pd != null) {
                send("position fen ${pd.first}")
                send("go depth ${pd.second}")
            }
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
            lines[mpv] = Line(mpv, cp, mv, depth)
            lines.values.sortedBy { it.pv }
        }
        onLines(snap)
    }
}
