package com.catur.overlay

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import kotlin.math.abs

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private lateinit var bgThread: HandlerThread
    private lateinit var bg: Handler
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var vdisplay: VirtualDisplay? = null
    private var sw = 0
    private var sh = 0

    private lateinit var root: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var mini: TextView
    private lateinit var arrows: ArrowView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var tapParams: WindowManager.LayoutParams
    private var tapRoot: LinearLayout? = null
    private var tapIcon: TextView? = null
    private var tapLabel: TextView? = null
    private var calib: CalibrationView? = null
    private var engine: Engine? = null

    private val speedNames = listOf("Sangat cepat", "Cepat", "Sedang", "Deep")
    private val speedMs = listOf(300, 1000, 3000, 8000)
    private val eloNames = listOf("Maks", "2800", "2200", "1700", "1320")
    private val eloVals = listOf(0, 2800, 2200, 1700, 1320)
    private val speedBtns = ArrayList<Button>()

    @Volatile private var analyzing = false
    @Volatile private var oneShot = false
    @Volatile private var corners: FloatArray? = null
    @Volatile private var templates: List<Pair<Char, IntArray>> = emptyList()
    @Volatile private var whiteBottom = true
    @Volatile private var turnMode = 0 // 0 auto, 1 putih, 2 hitam
    @Volatile private var speedIdx = 1
    @Volatile private var eloIdx = 0
    private var lastStable: String? = null
    @Volatile private var lastAnalyzed: String? = null
    private var prevGrid: Array<CharArray>? = null
    private var turn = 'w'
    private var lastBmp: Bitmap? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: String, r: Int) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = dp(r).toFloat() }
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null || intent == null) return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("cf", "Catur Float", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "cf").setContentTitle("Catur Float aktif")
            .setSmallIcon(android.R.drawable.ic_menu_view).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        sw = dm.widthPixels; sh = dm.heightPixels

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION") val data = intent.getParcelableExtra<Intent>("data")!!
        val mp = mpm.getMediaProjection(intent.getIntExtra("code", 0), data)
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopSelf() } }
        }, main)
        reader = ImageReader.newInstance(sw, sh, PixelFormat.RGBA_8888, 2)
        vdisplay = mp.createVirtualDisplay("cf", sw, sh, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)

        corners = Prefs.corners(this)
        templates = Prefs.templates(this)
        whiteBottom = Prefs.whiteBottom(this)
        speedIdx = Prefs.getInt(this, "speed", 1).coerceIn(0, 3)
        eloIdx = Prefs.getInt(this, "elo", 0).coerceIn(0, eloVals.size - 1)

        bgThread = HandlerThread("vision").also { it.start() }
        bg = Handler(bgThread.looper)
        engine = Engine(this) { lines -> main.post { showLines(lines) } }
        engine!!.elo = eloVals[eloIdx]
        engine!!.onBest = { main.post { tapIcon?.text = "⚡" } }
        val ok = engine!!.start()

        buildUi()
        if (!ok) setStatus("Stockfish gagal dijalankan")
        else if (corners == null) setStatus("Tekan 📐 Atur papan")
        bg.postDelayed(tick, 800)
        main.post { updateMini() }
        return START_NOT_STICKY
    }

    // ---------- UI ----------
    private fun overlayParams(touchable: Boolean): WindowManager.LayoutParams {
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(sw, sh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, f,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }

    private fun floatParams(x0: Int, y0: Int) = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START; x = x0; y = y0
    }

    private fun btn(t: String, onClick: (Button) -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 12f; minimumHeight = dp(40); minHeight = dp(40)
        setOnClickListener { onClick(this) }
    }

    /** Membuat float bisa digeser; tap = onTap, tahan lama = onLong. */
    private fun makeDraggable(handle: View, win: View, lp: WindowManager.LayoutParams, onTap: () -> Unit, onLong: (() -> Unit)?) {
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        val longRun = Runnable { onLong?.invoke() }
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false
                    if (onLong != null) main.postDelayed(longRun, 1200)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) { moved = true; main.removeCallbacks(longRun) }
                    if (moved) { lp.x = ox + dx; lp.y = oy + dy; wm.updateViewLayout(win, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longRun)
                    if (!moved) onTap()
                    true
                }
                else -> false
            }
        }
    }

    private fun refreshSpeed() {
        speedBtns.forEachIndexed { i, b -> b.text = (if (i == speedIdx) "● " else "") + speedNames[i]; b.alpha = if (i == speedIdx) 1f else 0.6f }
    }

    private fun buildUi() {
        arrows = ArrowView(this).also { it.corners = corners; it.whiteBottom = whiteBottom }
        wm.addView(arrows, overlayParams(false))

        val bubble = TextView(this).apply {
            text = "♞"; textSize = 24f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            background = round("#E6263238", 12)
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        }
        mini = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 12f; visibility = View.GONE
            setPadding(dp(8), dp(4), dp(8), dp(4)); background = round("#CC000000", 8)
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = round("#F2263238", 10)
        }
        status = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f; text = "Siap" }

        fun label(t: String) = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f; text = t }
        panel.addView(label("Mesin: Stockfish 17"))
        panel.addView(btn("Kekuatan: ${eloNames[eloIdx]}") { b ->
            eloIdx = (eloIdx + 1) % eloVals.size
            Prefs.putInt(this, "elo", eloIdx)
            engine?.elo = eloVals[eloIdx]
            b.text = "Kekuatan: ${eloNames[eloIdx]}"
            lastAnalyzed = null
        })
        panel.addView(label("Kecepatan berpikir"))
        for (rowStart in intArrayOf(0, 2)) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in rowStart until rowStart + 2) {
                val b = btn(speedNames[i]) {
                    speedIdx = i; Prefs.putInt(this, "speed", i); refreshSpeed(); lastAnalyzed = null
                }
                speedBtns.add(b)
                r.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            panel.addView(r)
        }
        refreshSpeed()

        panel.addView(btn("👆 Analisa tap: MATI") { b -> setTap(tapRoot == null, b) })
        panel.addView(btn("▶ Mulai analisa (otomatis)") { b ->
            analyzing = !analyzing
            if (analyzing) { oneShot = false; panel.visibility = View.GONE; updateMini() }
            b.text = if (analyzing) "⏹ Hentikan analisa" else "▶ Mulai analisa (otomatis)"
            if (!analyzing) { arrows.setArrows(emptyList()); setStatus("Berhenti") }
            lastAnalyzed = null; lastStable = null
        })
        panel.addView(btn("📐 Atur papan (tarik sudut)") { showCalibration() })
        panel.addView(btn("🎓 Pelajari bidak (dekat posisi awal)") { learn() })
        panel.addView(btn(if (whiteBottom) "Putih di bawah" else "Hitam di bawah") { b ->
            whiteBottom = !whiteBottom
            Prefs.saveWhiteBottom(this, whiteBottom)
            arrows.whiteBottom = whiteBottom; arrows.invalidate()
            b.text = if (whiteBottom) "Putih di bawah" else "Hitam di bawah"
            lastAnalyzed = null
        })
        panel.addView(btn("Giliran: Auto") { b ->
            turnMode = (turnMode + 1) % 3
            b.text = "Giliran: " + listOf("Auto", "Putih", "Hitam")[turnMode]
            lastAnalyzed = null
        })
        panel.addView(status)
        panel.addView(btn("✖ Tutup & hapus bubble") { stopSelf() })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(bubble); addView(mini)
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row); addView(panel, LinearLayout.LayoutParams(dp(260), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        bubbleParams = floatParams(20, 300)
        makeDraggable(bubble, root, bubbleParams, {
            panel.visibility = if (panel.visibility == View.GONE) View.VISIBLE else View.GONE
            updateMini()
        }, { stopSelf() })
        wm.addView(root, bubbleParams)
    }

    /** Float kecil "analisa tap": sekali tap = satu kali analisa. */
    private fun setTap(on: Boolean, b: Button?) {
        if (on && tapRoot == null) {
            val icon = TextView(this).apply {
                text = "⚡"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                background = round("#E6D84315", 12)
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            }
            val lab = TextView(this).apply {
                setTextColor(Color.WHITE); textSize = 13f; visibility = View.GONE
                setPadding(dp(8), dp(4), dp(8), dp(4)); background = round("#CC000000", 8)
            }
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(icon); addView(lab)
            }
            tapIcon = icon; tapLabel = lab; tapRoot = r
            tapParams = floatParams(20, 520)
            makeDraggable(icon, r, tapParams, { analyzeOnce() }, null)
            wm.addView(r, tapParams)
        } else if (!on && tapRoot != null) {
            try { wm.removeView(tapRoot) } catch (_: Exception) {}
            tapRoot = null; tapIcon = null; tapLabel = null
            if (!analyzing) arrows.setArrows(emptyList())
            oneShot = false
        }
        b?.text = "👆 Analisa tap: ${if (on) "NYALA" else "MATI"}"
        panel.visibility = View.GONE
        updateMini()
        if (on) setStatus("Tap ⚡ untuk analisa posisi sekarang")
    }

    private fun setStatus(t: String) { main.post { status.text = t; updateMini() } }
    private fun updateMini() {
        mini.text = status.text.toString().lines().first()
        mini.visibility = if (panel.visibility == View.GONE && mini.text.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun showCalibration() {
        if (calib != null) return
        val init = corners ?: floatArrayOf(
            sw * 0.1f, sh * 0.3f, sw * 0.9f, sh * 0.3f, sw * 0.9f, sh * 0.3f + sw * 0.8f, sw * 0.1f, sh * 0.3f + sw * 0.8f)
        val cv = CalibrationView(this, init.copyOf())
        cv.onDone = { c ->
            corners = c; Prefs.saveCorners(this, c)
            arrows.corners = c; arrows.invalidate()
            try { wm.removeView(cv) } catch (_: Exception) {}
            calib = null; lastAnalyzed = null
            setStatus("Papan disimpan ✓ Sekarang 🎓 Pelajari bidak")
        }
        calib = cv
        wm.addView(cv, overlayParams(true))
    }

    // ---------- Capture & analisa ----------
    private fun overlaps(lp: WindowManager.LayoutParams, v: View, c: FloatArray): Boolean {
        val l = minOf(c[0], c[6]) - 80; val r = maxOf(c[2], c[4]) + 80
        val t = minOf(c[1], c[3]) - 120; val b = maxOf(c[5], c[7]) + 80
        return lp.x < r && lp.x + v.width > l && lp.y < b && lp.y + v.height > t
    }

    private fun grab(): Bitmap? {
        val c = corners
        var hideRoot = false
        var hideTap = false
        if (c != null) {
            hideRoot = overlaps(bubbleParams, root, c)
            tapRoot?.let { hideTap = overlaps(tapParams, it, c) }
        }
        main.post {
            arrows.visibility = View.INVISIBLE
            if (hideRoot) root.visibility = View.INVISIBLE
            if (hideTap) tapRoot?.visibility = View.INVISIBLE
        }
        Thread.sleep(220)
        val img = reader?.acquireLatestImage()
        main.post { arrows.visibility = View.VISIBLE; root.visibility = View.VISIBLE; tapRoot?.visibility = View.VISIBLE }
        if (img == null) return lastBmp
        try {
            val pl = img.planes[0]
            val w = pl.rowStride / pl.pixelStride
            val b = Bitmap.createBitmap(w, img.height, Bitmap.Config.ARGB_8888)
            b.copyPixelsFromBuffer(pl.buffer)
            val out = if (w != img.width) Bitmap.createBitmap(b, 0, 0, img.width, img.height) else b
            lastBmp = out
            return out
        } finally { img.close() }
    }

    private fun learn() {
        bg.post {
            val c = corners
            if (c == null) { setStatus("Atur papan dulu"); return@post }
            val bmp = grab() ?: run { setStatus("Gagal capture"); return@post }
            val f = BoardVision.features(BoardVision.warp(bmp, c))
            val t = BoardVision.learn(f, whiteBottom)
            if (t.none { it.first == 'K' } || t.none { it.first == 'k' }) {
                setStatus("Gagal: raja tak terbaca. Pakai posisi mendekati awal & cek sudut papan"); return@post
            }
            templates = t
            Prefs.saveTemplates(this, t)
            lastAnalyzed = null
            setStatus("Bidak dipelajari ✓ (${t.size} templat)")
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            try { if (analyzing) process() } catch (e: Exception) { setStatus("Error: ${e.message}") }
            bg.postDelayed(this, 600)
        }
    }

    /** Ambil layar lalu baca papan; null jika gagal (status sudah diisi). */
    private fun readBoard(): Array<CharArray>? {
        val c = corners
        if (c == null || templates.isEmpty()) { setStatus("Atur papan & pelajari bidak dulu"); return null }
        if (engine?.ready != true) { setStatus("Mesin Stockfish belum siap / gagal jalan"); return null }
        val bmp = grab() ?: run { setStatus("Gagal capture layar"); return null }
        val g = BoardVision.grid(BoardVision.features(BoardVision.warp(bmp, c)), templates, whiteBottom)
        val key = BoardVision.fen(g)
        if (key.count { it == 'k' } != 1 || key.count { it == 'K' } != 1) {
            setStatus("Papan tidak terbaca, cek sudut/bidak"); return null
        }
        return g
    }

    private fun startSearch(g: Array<CharArray>) {
        val key = BoardVision.fen(g)
        turn = when (turnMode) {
            1 -> 'w'
            2 -> 'b'
            else -> {
                val p = prevGrid
                val m = if (p == null) null else BoardVision.mover(p, g)
                if (m == null) turn else if (m == 'w') 'b' else 'w'
            }
        }
        lastAnalyzed = key; prevGrid = g
        engine?.search("$key $turn - - 0 1", speedMs[speedIdx])
    }

    private fun process() {
        val g = readBoard() ?: return
        val key = BoardVision.fen(g)
        if (key != lastStable) { lastStable = key; return }
        if (key == lastAnalyzed) return
        startSearch(g)
    }

    /** Dipanggil saat float ⚡ ditekan: satu kali analisa, tidak otomatis. */
    private fun analyzeOnce() {
        main.post { tapIcon?.text = "⏳"; tapLabel?.text = " ... "; tapLabel?.visibility = View.VISIBLE }
        bg.post {
            try {
                val g = readBoard()
                if (g == null) { main.post { tapIcon?.text = "⚡"; tapLabel?.visibility = View.GONE }; return@post }
                oneShot = true
                main.post { arrows.setArrows(emptyList()) }
                startSearch(g)
            } catch (e: Exception) {
                setStatus("Error: ${e.message}")
                main.post { tapIcon?.text = "⚡" }
            }
        }
    }

    private fun showLines(lines: List<Line>) {
        val best = lines.firstOrNull() ?: return
        if (!analyzing && !oneShot) return
        arrows.setArrows(lines.map { l ->
            val d = best.cp - l.cp
            Pair(l.move, if (d <= 25) 0 else if (d <= 90) 1 else 2)
        })
        val ev = best.cp * (if (turn == 'w') 1 else -1)
        val evs = if (abs(best.cp) >= 9000) "Mat" else String.format("%+.2f", ev / 100.0)
        setStatus("Eval $evs (d${best.depth}) giliran ${if (turn == 'w') "Putih" else "Hitam"}\n" +
            lines.joinToString("\n") { "${it.pv}. ${it.move}" })
        tapLabel?.let { it.text = " ★ ${best.move}  $evs "; it.visibility = View.VISIBLE }
    }

    override fun onDestroy() {
        analyzing = false
        try { bg.removeCallbacksAndMessages(null); bgThread.quitSafely() } catch (_: Exception) {}
        try { wm.removeView(root) } catch (_: Exception) {}
        try { wm.removeView(arrows) } catch (_: Exception) {}
        try { tapRoot?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { calib?.let { wm.removeView(it) } } catch (_: Exception) {}
        engine?.quit()
        try { vdisplay?.release(); reader?.close(); projection?.stop() } catch (_: Exception) {}
        super.onDestroy()
    }
}
