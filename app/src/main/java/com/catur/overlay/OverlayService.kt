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
    private val closeRun = Runnable { stopSelf() }
    private lateinit var arrows: ArrowView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private var calib: CalibrationView? = null
    private var engine: Engine? = null

    @Volatile private var analyzing = false
    @Volatile private var corners: FloatArray? = null
    @Volatile private var templates: List<Pair<Char, IntArray>> = emptyList()
    @Volatile private var whiteBottom = true
    @Volatile private var turnMode = 0 // 0 auto, 1 putih, 2 hitam
    @Volatile private var depth = 14
    private var lastStable: String? = null
    @Volatile private var lastAnalyzed: String? = null
    private var prevGrid: Array<CharArray>? = null
    private var turn = 'w'
    private var lastBmp: Bitmap? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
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
        depth = Prefs.depth(this)
        whiteBottom = Prefs.whiteBottom(this)

        bgThread = HandlerThread("vision").also { it.start() }
        bg = Handler(bgThread.looper)
        engine = Engine(this) { lines -> main.post { showLines(lines) } }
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

    private fun btn(t: String, onClick: (Button) -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 13f
        setOnClickListener { onClick(this) }
    }

    private fun buildUi() {
        arrows = ArrowView(this).also { it.corners = corners; it.whiteBottom = whiteBottom }
        wm.addView(arrows, overlayParams(false))

        fun round(color: String, r: Int) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = dp(r).toFloat() }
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

        panel.addView(btn("▶ Mulai analisa") { b ->
            analyzing = !analyzing
            if (analyzing) { panel.visibility = View.GONE; updateMini() }
            b.text = if (analyzing) "⏹ Hentikan analisa" else "▶ Mulai analisa"
            if (!analyzing) { arrows.setArrows(emptyList()); setStatus("Berhenti") }
            lastAnalyzed = null; lastStable = null
        })
        panel.addView(btn("📐 Atur papan (tarik sudut)") { showCalibration() })
        panel.addView(btn("🎓 Pelajari bidak (posisi awal)") { learn() })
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
        val dl = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f; text = "Kedalaman (kecepatan): $depth" }
        panel.addView(dl)
        panel.addView(SeekBar(this).apply {
            max = 18; progress = depth - 6
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    depth = p + 6; dl.text = "Kedalaman (kecepatan): $depth"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { Prefs.saveDepth(this@OverlayService, depth); lastAnalyzed = null }
            })
        })
        panel.addView(status)
        panel.addView(btn("✖ Tutup & hapus bubble") { stopSelf() })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(bubble); addView(mini)
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row); addView(panel, LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        bubbleParams = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; x = 20; y = 300
        }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        bubble.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = bubbleParams.x; oy = bubbleParams.y; moved = false; main.postDelayed(closeRun, 1200); true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) { moved = true; main.removeCallbacks(closeRun) }
                    if (moved) { bubbleParams.x = ox + dx; bubbleParams.y = oy + dy; wm.updateViewLayout(root, bubbleParams) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(closeRun)
                    if (!moved) { panel.visibility = if (panel.visibility == View.GONE) View.VISIBLE else View.GONE; updateMini() }
                    true
                }
                else -> false
            }
        }
        wm.addView(root, bubbleParams)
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
    private fun grab(): Bitmap? {
        val c = corners
        var hideRoot = false
        if (c != null) {
            val l = minOf(c[0], c[6]) - 80; val r = maxOf(c[2], c[4]) + 80
            val t = minOf(c[1], c[3]) - 120; val b = maxOf(c[5], c[7]) + 80
            val rl = bubbleParams.x; val rt = bubbleParams.y
            hideRoot = rl < r && rl + root.width > l && rt < b && rt + root.height > t
        }
        main.post { arrows.visibility = View.INVISIBLE; if (hideRoot) root.visibility = View.INVISIBLE }
        Thread.sleep(220)
        val img = reader?.acquireLatestImage()
        main.post { arrows.visibility = View.VISIBLE; root.visibility = View.VISIBLE }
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
            setStatus("Bidak dipelajari ✓ (${t.size} templat). Tekan Mulai analisa")
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            try { if (analyzing) process() } catch (e: Exception) { setStatus("Error: ${e.message}") }
            bg.postDelayed(this, 600)
        }
    }

    private fun process() {
        val c = corners
        if (c == null || templates.isEmpty()) { setStatus("Atur papan & pelajari bidak dulu"); return }
        if (engine?.ready != true) { setStatus("Mesin Stockfish belum siap / gagal jalan"); return }
        val bmp = grab() ?: return
        val g = BoardVision.grid(BoardVision.features(BoardVision.warp(bmp, c)), templates, whiteBottom)
        val key = BoardVision.fen(g)
        if (key.count { it == 'k' } != 1 || key.count { it == 'K' } != 1) { setStatus("Papan tidak terbaca, cek sudut/bidak"); return }
        if (key != lastStable) { lastStable = key; return }
        if (key == lastAnalyzed) return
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
        engine?.search("$key $turn - - 0 1", depth)
    }

    private fun showLines(lines: List<Line>) {
        val best = lines.firstOrNull() ?: return
        if (!analyzing) return
        arrows.setArrows(lines.map { l ->
            val d = best.cp - l.cp
            Pair(l.move, if (d <= 25) 0 else if (d <= 90) 1 else 2)
        })
        val ev = best.cp * (if (turn == 'w') 1 else -1)
        val evs = if (abs(best.cp) >= 9000) "Mat" else String.format("%+.2f", ev / 100.0)
        setStatus("Eval $evs (d${best.depth}) giliran ${if (turn == 'w') "Putih" else "Hitam"}\n" +
            lines.joinToString("\n") { "${it.pv}. ${it.move}" })
    }

    override fun onDestroy() {
        analyzing = false
        main.removeCallbacks(closeRun)
        try { bg.removeCallbacksAndMessages(null); bgThread.quitSafely() } catch (_: Exception) {}
        try { wm.removeView(root) } catch (_: Exception) {}
        try { wm.removeView(arrows) } catch (_: Exception) {}
        try { calib?.let { wm.removeView(it) } } catch (_: Exception) {}
        engine?.quit()
        try { vdisplay?.release(); reader?.close(); projection?.stop() } catch (_: Exception) {}
        super.onDestroy()
    }
}
