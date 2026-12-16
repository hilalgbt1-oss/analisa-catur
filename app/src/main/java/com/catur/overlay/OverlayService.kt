package com.catur.overlay

import android.app.*
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import kotlin.math.abs

class OverlayService : Service() {
    companion object {
        /** Layanan sedang berjalan (dibaca layar pengaturan). */
        @Volatile var running = false
    }

    @Volatile private var style: StyleCfg = HintStyle.defaults()
    private var bubbleView: FloatIconView? = null
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        main.post {
            if (key == null || key.startsWith("hs_")) {
                style = HintStyle.load(this)
                arrows.style = style
                // gaya penanda berubah di bawah overlay: jangan dianggap bidak bergerak
                ovRef = null; refDue = SystemClock.uptimeMillis() + 90
            }
            if (key == null || key.startsWith("fi")) {
                bubbleView?.let { v ->
                    val fs = dp(FloatIcons.sizeDp(this))
                    v.layoutParams = LinearLayout.LayoutParams(fs, fs)
                    tapRoot?.alpha = FloatIcons.alpha(this)
                    v.alpha = FloatIcons.alpha(this)
                v.reload(); v.requestLayout()
                }
            }
        }
    }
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
    private lateinit var arrows: ArrowView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var tapParams: WindowManager.LayoutParams
    private var tapRoot: LinearLayout? = null
    private var tapIcon: TextView? = null
    private var calib: CalibrationView? = null
    private var engine: Engine? = null

    private val speedNames = listOf("0.1 dtk", "0.3 dtk", "1 dtk", "3 dtk", "Deep 8 dtk")
    private val speedMs = listOf(100, 300, 1000, 3000, 8000)
    private val eloNames = listOf("Maks", "2800", "2200", "1700", "1320")
    private val eloVals = listOf(0, 2800, 2200, 1700, 1320)
    private val speedBtns = ArrayList<MenuButton>()
    private val speedLabels = listOf("0.1 dtk", "0.3 dtk", "1 dtk", "3 dtk", "Deep 8s")
    private lateinit var pageMain: LinearLayout
    private lateinit var panelScroll: MaxHeightScroll

    private var dpi = 0
    private var startBtn: MenuButton? = null

    @Volatile private var analyzing = true
    @Volatile private var oneShot = false
    @Volatile private var manual: FloatArray? = null // sudut hasil atur manual
    @Volatile private var orientMode = 0 // 0 auto, 1 putih di bawah, 2 hitam di bawah
    @Volatile private var turnMode = 0 // 0 auto, 1 putih, 2 hitam
    @Volatile private var speedIdx = 1
    @Volatile private var fastMode = true
    @Volatile private var eloIdx = 0
    @Volatile private var dirty = true
    @Volatile private var lastAnalyzed: String? = null
    private var lastStable: String? = null
    private var prevGrid: Array<CharArray>? = null
    private var turn = 'w'
    private var board: Vision.Board? = null
    private var autoWhite: Boolean? = null
    @Volatile private var whiteBottom = true
    private lateinit var vision: Vision
    private lateinit var capThread: HandlerThread
    private val capHandler by lazy { Handler(capThread.looper) }
    private val frameLock = Any()
    private var held: Image? = null
    @Volatile private var seq = 0L
    @Volatile private var seenSeq = -1L
    private var lastScan = 0L
    @Volatile private var hasArrows = false
    @Volatile private var lastItems: List<HintItem> = emptyList()
    @Volatile private var lastMoves: List<String> = emptyList()
    @Volatile private var boardOk = false
    @Volatile private var panelOpen = false
    private val settle = Runnable { seenSeq = seq }
    /** Petak yang tertutup panah/kotak; dibandingkan terhadap ovRef (frame saat hint tampil), sisanya terhadap baseSig. */
    @Volatile private var ovMask = BooleanArray(64)
    @Volatile private var ovRef: IntArray? = null
    @Volatile private var ovAny = false
    @Volatile private var trig = BooleanArray(64)
    @Volatile private var searchAt = 0L
    @Volatile private var resultShown = true
    @Volatile private var lastFen: String? = null
    private val POISON = -100000
    @Volatile private var autoPlay = false
    @Volatile private var ponderKey: String? = null
    @Volatile private var ponderAt = 0L
    @Volatile private var lastGrid: Array<CharArray>? = null
    @Volatile private var changeAt = 0L
    @Volatile private var execKey: String? = null
    @Volatile private var execMv: String? = null
    @Volatile private var execAt = 0L
    @Volatile private var execTries = 0
    private var pressView: View? = null
    @Volatile private var refDue = 0L
    @Volatile private var readSig: IntArray? = null
    @Volatile private var corners: FloatArray? = null
    @Volatile private var lastShow = 0L
    @Volatile private var forceFull = true
    private var baseRaw: Array<CharArray>? = null
    /** Bacaan terakhir, untuk petak yang tertutup float. */
    private var memo: Array<CharArray>? = null
    private var baseSig: IntArray? = null
    private var snapPrev: Array<CharArray>? = null
    private var rejKey: String? = null
    private var rejCount = 0
    private var rejSince = 0L
    private var regX = 0
    private var regY = 0
    private var regW = 0
    private var regH = 0

    /** Waktu berpikir efektif: mode otomatis selalu 0.1 dtk supaya langkah langsung jalan. */
    private fun thinkMs() = if (autoPlay) 100 else speedMs[speedIdx]
    private fun speedName() = if (autoPlay) "0.1 dtk (otomatis)" else speedNames[speedIdx]

    private fun resetBase() { baseRaw = null; baseSig = null; snapPrev = null; rejKey = null; forceFull = true }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: String, r: Int) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = dp(r).toFloat() }
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running || intent == null) return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("cf", "Catur Float", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "cf").setContentTitle("Catur Float aktif")
            .setSmallIcon(android.R.drawable.ic_menu_view).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        sw = dm.widthPixels; sh = dm.heightPixels; dpi = dm.densityDpi

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION") val data = intent.getParcelableExtra<Intent>("data")!!
        val mp = mpm.getMediaProjection(intent.getIntExtra("code", 0), data)
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { startShotMode() } }
        }, main)
        reader = ImageReader.newInstance(sw, sh, PixelFormat.RGBA_8888, 3)
        capThread = HandlerThread("capture").also { it.start() }
        // simpan selalu frame TERBARU supaya analisa kedua dst tidak memakai gambar basi
        reader!!.setOnImageAvailableListener({ frameListener(it) }, capHandler)
        vdisplay = mp.createVirtualDisplay("cf", sw, sh, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)

        manual = if (Prefs.getInt(this, "manual", 0) == 1) Prefs.corners(this) else null
        orientMode = Prefs.getInt(this, "orient", 0).coerceIn(0, 2)
        speedIdx = Prefs.getInt(this, "speed", 1).coerceIn(0, 4)
        fastMode = Prefs.getInt(this, "fast", 1) == 1
        autoPlay = Prefs.getInt(this, "auto", 0) == 1
        eloIdx = Prefs.getInt(this, "elo", 0).coerceIn(0, eloVals.size - 1)
        vision = assets.open("model.bin").use { Vision(it) }

        bgThread = HandlerThread("vision").also { it.start() }
        bg = Handler(bgThread.looper)
        engine = Engine(this) { lines -> main.post { showLines(lines) } }
        engine!!.elo = eloVals[eloIdx]
        engine!!.onFinal = { mv, pm, cp, depth -> main.post { onFinalMain(mv, pm, cp, depth) } }
        engine!!.onBest = { hasLine -> resultShown = true; main.post {
            tapIcon?.text = "⚡"
            if (!hasLine) setStatus("Tidak ada langkah (skakmat/pat)")
        } }
        val ok = engine!!.start()

        style = HintStyle.load(this)
        buildUi()
        getSharedPreferences("cf", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)
        running = true
        if (!ok) setStatus("Stockfish gagal dijalankan")
        else setStatus("Siap. Papan dideteksi otomatis")
        bg.postDelayed(tick, 300)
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
            // Android 12+ memblokir sentuhan yang tembus overlay dengan alpha > 0.8
            if (!touchable) alpha = 0.8f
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
                    val slop = ViewConfiguration.get(this).scaledTouchSlop
                    if (moved || abs(dx) > slop || abs(dy) > slop) { moved = true; main.removeCallbacks(longRun) }
                    if (moved) { lp.x = ox + dx; lp.y = oy + dy; wm.updateViewLayout(win, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longRun)
                    if (!moved) onTap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> { main.removeCallbacks(longRun); true }
                else -> false
            }
        }
    }

    private fun refreshSpeed() {
        speedBtns.forEachIndexed { i, b -> b.setActive(i == speedIdx, Color.rgb(255, 196, 60)) }
    }

    private fun mb(icon: Int, label: String, compact: Boolean = false, onClick: (MenuButton) -> Unit) =
        MenuButton(this, icon, label, compact).apply { setOnClickListener { onClick(this) } }

    private fun sectionLabel(t: String) = TextView(this).apply {
        text = t.uppercase(); setTextColor(Color.rgb(112, 134, 162)); textSize = 10.5f; letterSpacing = 0.12f
        setPadding(dp(2), dp(12), 0, dp(5))
    }

    private fun rowOf(vararg v: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        v.forEachIndexed { i, c ->
            addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(6) })
        }
    }

    private fun full(v: View, top: Int = 6) = v.also {
        it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    }

    private fun gap(v: View, top: Int = 6): View = v.also {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(top); it.layoutParams = lp
    }

    private fun iconBtn(kind: Int, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
        gravity = Gravity.CENTER; isClickable = true
        background = GradientDrawable().apply { setColor(Color.rgb(40, 52, 68)); cornerRadius = dp(18).toFloat(); setStroke(dp(1), Color.rgb(62, 78, 98)) }
        addView(IconView(context, kind, Color.rgb(200, 214, 232)), LinearLayout.LayoutParams(dp(18), dp(18)))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { leftMargin = dp(6) }
    }

    /** Tinggi layar saat ini (ikut orientasi), bukan ukuran saat app dimulai. */
    private fun curH(): Int {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        return dm.heightPixels
    }

    /** Sisa ruang layar di bawah bubble, supaya menu selalu muat dan bisa digeser. */
    private fun panelMaxHeight(): Int {
        val avail = curH() - bubbleParams.y - dp(58) - dp(24)
        return avail.coerceIn(dp(180), dp(560))
    }

    /** Naikkan bubble kalau menu tidak muat (mis. layar landscape). */
    private fun fitPanel() {
        val maxY = (curH() - dp(58) - dp(24) - dp(240)).coerceAtLeast(0)
        if (bubbleParams.y > maxY) {
            bubbleParams.y = maxY
            try { wm.updateViewLayout(root, bubbleParams) } catch (_: Exception) {}
        }
        panelScroll.requestLayout()
    }

    private fun showPage(@Suppress("UNUSED_PARAMETER") i: Int) { panelScroll.scrollTo(0, 0) }

    /** Buka layar pengaturan aplikasi (bentuk, warna, persen, ikon float). */
    private fun openSettings() {
        panel.visibility = View.GONE; panelOpen = false; dirty = true
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (_: Exception) {}
    }

    private fun buildUi() {
        arrows = ArrowView(this)
        arrows.style = style
        wm.addView(arrows, overlayParams(false))

        val fs = dp(FloatIcons.sizeDp(this))
        val bubble = FloatIconView(this).apply { layoutParams = LinearLayout.LayoutParams(fs, fs) }
        bubble.alpha = FloatIcons.alpha(this)
        bubbleView = bubble
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#F5182130"), Color.parseColor("#F50F151E"))).apply {
                cornerRadius = dp(20).toFloat(); setStroke(dp(1), Color.parseColor("#4DFFD666"))
            }
        }
        status = TextView(this).apply { setTextColor(Color.rgb(150, 170, 195)); textSize = 11f; text = "Siap"; setPadding(dp(2), dp(10), dp(2), dp(2)) }

        fun titleBlock(title: String, sub: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = title; setTextColor(Color.WHITE); textSize = 16f; typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(context).apply { text = sub; setTextColor(Color.rgb(130, 150, 176)); textSize = 11f })
        }

        // ===== Halaman utama =====
        pageMain = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(FloatIconView(this, FloatIcons.PAWN), LinearLayout.LayoutParams(dp(42), dp(42)))
        head.addView(titleBlock("Catur Float", "Stockfish 16"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(10) })
        head.addView(iconBtn(IconView.PALETTE) { openSettings() })
        head.addView(iconBtn(IconView.CLOSE) { panel.visibility = View.GONE; panelOpen = false; dirty = true })
        pageMain.addView(head)

        pageMain.addView(sectionLabel("Analisa"))
        val startB = mb(if (analyzing) IconView.STOP else IconView.PLAY, if (analyzing) "Hentikan analisa" else "Mulai analisa (otomatis)") { b ->
            analyzing = !analyzing
            if (analyzing) { oneShot = false; panel.visibility = View.GONE; panelOpen = false }
            b.text = if (analyzing) "Hentikan analisa" else "Mulai analisa (otomatis)"
            b.setKind(if (analyzing) IconView.STOP else IconView.PLAY)
            b.setActive(analyzing, Color.rgb(0, 214, 120))
            if (!analyzing) { clearArrows(); engine?.stopPonder(); ponderKey = null; setStatus("Berhenti") }
            rescan()
        }
        startB.setActive(analyzing, Color.rgb(0, 214, 120))
        startBtn = startB
        pageMain.addView(full(startB))
        val tapB = mb(IconView.TAP, "Analisa tap", true) { b -> setTap(tapRoot == null, b) }
        val autoB = mb(IconView.ROBOT, "Jalan otomatis", true) { b ->
            autoPlay = !autoPlay; Prefs.putInt(this, "auto", if (autoPlay) 1 else 0)
            b.setActive(autoPlay, Color.rgb(255, 120, 90)); execKey = null
            if (autoPlay && !MoveService.enabled()) {
                setStatus("Aktifkan layanan Aksesibilitas \"Catur Float\" agar bisa jalan sendiri")
                openAccessibility()
            }
            if (autoPlay) rescan()
        }
        autoB.setActive(autoPlay, Color.rgb(255, 120, 90))
        pageMain.addView(full(rowOf(tapB, autoB)))

        pageMain.addView(sectionLabel("Mesin"))
        val eloB = mb(IconView.CHIP, "Kekuatan: ${eloNames[eloIdx]}", true) { b ->
            eloIdx = (eloIdx + 1) % eloVals.size
            Prefs.putInt(this, "elo", eloIdx)
            engine?.elo = eloVals[eloIdx]
            b.text = "Kekuatan: ${eloNames[eloIdx]}"
            rescan()
        }
        fun fastText() = if (fastMode) "Mode FAST (kotak)" else "Mode Panah (3)"
        val modeB = mb(IconView.ARROWS, fastText(), true) { b ->
            fastMode = !fastMode; Prefs.putInt(this, "fast", if (fastMode) 1 else 0)
            b.text = fastText(); b.setActive(fastMode, Color.rgb(255, 196, 60)); clearArrows(); rescan()
        }
        modeB.setActive(fastMode, Color.rgb(255, 196, 60))
        pageMain.addView(full(rowOf(eloB, modeB)))
        pageMain.addView(TextView(this).apply { text = "Kecepatan berpikir"; setTextColor(Color.rgb(150, 170, 195)); textSize = 11f; setPadding(dp(2), dp(8), 0, dp(4)) })
        for (rowRange in listOf(0..2, 3..4)) {
            val sp = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in rowRange) {
                val b = mb(IconView.SPEED, speedLabels[i], true) { speedIdx = i; Prefs.putInt(this, "speed", i); refreshSpeed(); rescan() }
                speedBtns.add(b)
                sp.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i != rowRange.first) leftMargin = dp(5) })
            }
            if (rowRange.last == 4) sp.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(5) })
            pageMain.addView(sp, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) })
        }
        refreshSpeed()

        pageMain.addView(sectionLabel("Papan"))
        val orientNames = listOf("Bawah: Auto", "Putih di bawah", "Hitam di bawah")
        val orientB = mb(IconView.FLIP, orientNames[orientMode], true) { b ->
            orientMode = (orientMode + 1) % 3
            Prefs.putInt(this, "orient", orientMode)
            b.text = orientNames[orientMode]
            rescan()
        }
        val turnB = mb(IconView.TURN, "Giliran: Auto", true) { b ->
            turnMode = (turnMode + 1) % 3
            b.text = "Giliran: " + listOf("Auto", "Putih", "Hitam")[turnMode]
            rescan()
        }
        pageMain.addView(full(rowOf(orientB, turnB)))
        val redetB = mb(IconView.REFRESH, "Deteksi ulang", true) {
            manual = null; Prefs.putInt(this, "manual", 0)
            bg.post { board = null; autoWhite = null; prevGrid = null; resetBase() }
            clearArrows(); rescan(); setStatus("Deteksi papan otomatis")
        }
        val manB = mb(IconView.TARGET, "Atur manual", true) { showCalibration() }
        pageMain.addView(full(rowOf(redetB, manB)))

        pageMain.addView(sectionLabel("Lainnya"))
        pageMain.addView(full(rowOf(
            mb(IconView.PALETTE, "Pengaturan", true) { openSettings() },
            mb(IconView.ACCESS, "Aksesibilitas", true) { openAccessibility() }
        ), 6))
        pageMain.addView(status)
        val quitB = mb(IconView.CLOSE, "Tutup & hapus bubble") { stopSelf() }
        quitB.setActive(true, Color.rgb(255, 82, 92))
        pageMain.addView(full(quitB, 4))

        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(pageMain) }
        panelScroll = MaxHeightScroll(this) { panelMaxHeight() }.apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(holder)
        }
        panel.addView(panelScroll)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(bubble)
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row)
            addView(panel, LinearLayout.LayoutParams(dp(288), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }
        bubbleParams = floatParams(0, 0)
        makeDraggable(bubble, root, bubbleParams, {
            panel.visibility = if (panel.visibility == View.GONE) View.VISIBLE else View.GONE
            panelOpen = panel.visibility == View.VISIBLE
            if (panelOpen) { fitPanel(); showPage(0) }
            dirty = true
        }, { stopSelf() })
        wm.addView(root, bubbleParams)
    }

    /** Float kecil "analisa tap": sekali tap = satu kali analisa. */
    private fun setTap(on: Boolean, b: MenuButton?) {
        if (on && tapRoot == null) {
            val icon = TextView(this).apply {
                text = "⚡"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                background = round("#E6D84315", 12)
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            }
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(icon)
            }
            tapIcon = icon; tapRoot = r
            r.alpha = FloatIcons.alpha(this)
            tapParams = floatParams(0, dp(96))
            makeDraggable(icon, r, tapParams, { analyzeOnce() }, null)
            wm.addView(r, tapParams)
        } else if (!on && tapRoot != null) {
            try { wm.removeView(tapRoot) } catch (_: Exception) {}
            tapRoot = null; tapIcon = null
            if (!analyzing) clearArrows()
            oneShot = false
        }
        b?.setActive(on, Color.rgb(255, 120, 60))
        panel.visibility = View.GONE
        panelOpen = false
        if (on) setStatus("Tap ⚡ untuk analisa posisi sekarang")
    }

    private fun setStatus(t: String) { main.post { if (status.text.toString() != t) { status.text = t; settleSoon() } } }
    private fun settleSoon() { main.removeCallbacks(settle); main.postDelayed(settle, 100) }
    private fun rescan() { lastAnalyzed = null; forceFull = true; dirty = true }
    private fun clearArrows() {
        if (hasArrows) {
            hasArrows = false; ovMask = BooleanArray(64); ovAny = false; ovRef = null; refDue = SystemClock.uptimeMillis() + 90
            main.post { arrows.clear(); removePress(); settleSoon() }
        }
    }

    /** Tanda tangan kecerahan (9 titik x 64 petak) dari frame terbaru; tidak menyembunyikan apa pun. */
    private fun sigOf(img: Image, c: FloatArray): IntArray {
        val m = Matrix()
        m.setPolyToPoly(floatArrayOf(0f, 0f, 8f, 0f, 8f, 8f, 0f, 8f), 0, c, 0, 4)
        val out = IntArray(576)
        val pl = img.planes[0]
        val buf = pl.buffer
        val ps = pl.pixelStride; val rs = pl.rowStride
        val p = FloatArray(2)
        val fr = floatArrayOf(0.25f, 0.5f, 0.75f)
        var k = 0
        for (r in 0..7) for (f in 0..7) for (a in fr) for (b in fr) {
            p[0] = f + a; p[1] = r + b
            m.mapPoints(p)
            val x = p[0].toInt().coerceIn(0, img.width - 1); val y = p[1].toInt().coerceIn(0, img.height - 1)
            val i = y * rs + x * ps
            out[k++] = if (i + 2 >= buf.limit()) 0
                else ((buf.get(i).toInt() and 255) * 30 + (buf.get(i + 1).toInt() and 255) * 59 + (buf.get(i + 2).toInt() and 255) * 11) / 100
        }
        return out
    }

    private fun boardSig(): IntArray? {
        val c = corners ?: return null
        synchronized(frameLock) { val img = held ?: return null; return try { sigOf(img, c) } catch (_: Exception) { null } }
    }

    /** Berapa petak yang berubah jelas di antara dua tanda tangan. */
    private fun sigDiff(a: IntArray, b: IntArray): Int {
        var n = 0
        for (sq in 0 until 64) {
            var d = 0
            for (j in 0 until 9) d += abs(a[sq * 9 + j] - b[sq * 9 + j])
            if (d >= 45) n++
        }
        return n
    }

    /** Tanda tangan 9 titik x 64 petak dari gambar abu-abu hasil capture (rumus sama dengan sigOf). */
    private fun sigFromGray(g: IntArray, w: Int, h: Int, ox: Int, oy: Int, c: FloatArray): IntArray {
        val m = Matrix()
        m.setPolyToPoly(floatArrayOf(0f, 0f, 8f, 0f, 8f, 8f, 0f, 8f), 0, c, 0, 4)
        val out = IntArray(576)
        val p = FloatArray(2)
        val fr = floatArrayOf(0.25f, 0.5f, 0.75f)
        var k = 0
        for (r in 0..7) for (f in 0..7) for (a in fr) for (b in fr) {
            p[0] = f + a; p[1] = r + b
            m.mapPoints(p)
            val x = (p[0].toInt() - ox).coerceIn(0, w - 1); val y = (p[1].toInt() - oy).coerceIn(0, h - 1)
            out[k++] = g[y * w + x]
        }
        return out
    }

    private fun quadOf(b: Vision.Board): FloatArray {
        val x1 = b.x + 8 * b.s; val y1 = b.y + 8 * b.s
        return floatArrayOf(b.x, b.y, x1, b.y, x1, y1, b.x, y1)
    }

    /** Tandai petak yang tertutup hint (garis asal-tujuan + sekitarnya). */
    private fun markOverlay(moves: List<String>) {
        val mk = BooleanArray(64)
        val wb = whiteBottom
        fun mark(x: Double, y: Double) {
            val c = Math.floor(x).toInt(); val r = Math.floor(y).toInt()
            if (c in 0..7 && r in 0..7) mk[r * 8 + c] = true
        }
        val off = doubleArrayOf(-0.3, 0.0, 0.3)
        for (mv in moves) {
            if (mv.length < 4) continue
            val f1 = mv[0] - 'a'; val r1 = mv[1] - '1'; val f2 = mv[2] - 'a'; val r2 = mv[3] - '1'
            val c1 = (if (wb) f1 else 7 - f1).toDouble(); val w1 = (if (wb) 7 - r1 else r1).toDouble()
            val c2 = (if (wb) f2 else 7 - f2).toDouble(); val w2 = (if (wb) 7 - r2 else r2).toDouble()
            for (t in 0..24) {
                val u = t / 24.0
                val x = c1 + (c2 - c1) * u + 0.5; val y = w1 + (w2 - w1) * u + 0.5
                for (dx in off) for (dy in off) mark(x + dx, y + dy)
            }
        }
        ovMask = mk; ovAny = moves.isNotEmpty(); ovRef = null
        refDue = SystemClock.uptimeMillis() + refDelay()
    }

    /**
     * Cek murah apakah ada bidak yang bergerak. Petak biasa dibandingkan dengan frame saat posisi dibaca
     * (berlaku sejak detik pertama); petak yang tertutup hint dibandingkan dengan frame saat hint tampil.
     */
    private fun boardChanged(): Boolean {
        val cur = boardSig() ?: return false
        val base = baseSig ?: return false
        val ov = ovMask
        val hide = covered(corners)
        var ref = ovRef
        val now = SystemClock.uptimeMillis()
        if (ovAny && ref == null && now >= refDue) { ovRef = cur; ref = cur }
        val t = BooleanArray(64)
        var any = false
        for (sq in 0 until 64) {
            if (hide[sq]) continue
            val o = sq * 9
            var rf: IntArray = base
            if (ov[sq]) { rf = ref ?: continue } else if (base[o] == POISON) continue
            var d = 0
            for (j in 0 until 9) d += abs(cur[o + j] - rf[o + j])
            if (d >= 40) { t[sq] = true; any = true }
        }
        trig = t
        return any
    }

    private fun showCalibration() {
        if (calib != null) return
        val init = manual ?: arrows.corners ?: floatArrayOf(
            sw * 0.1f, sh * 0.3f, sw * 0.9f, sh * 0.3f, sw * 0.9f, sh * 0.3f + sw * 0.8f, sw * 0.1f, sh * 0.3f + sw * 0.8f)
        val cv = CalibrationView(this, init.copyOf())
        cv.onDone = { c ->
            manual = c; Prefs.saveCorners(this, c); Prefs.putInt(this, "manual", 1)
            arrows.corners = c; arrows.invalidate()
            try { wm.removeView(cv) } catch (_: Exception) {}
            calib = null; rescan()
            setStatus("Papan manual disimpan ✓")
        }
        calib = cv
        wm.addView(cv, overlayParams(true))
    }


    // ---------- Capture & analisa ----------
    /** Petak (koordinat gambar) yang tertutup float; isinya tidak dibaca, pakai hasil sebelumnya. */
    private fun covered(c: FloatArray?): BooleanArray {
        val out = BooleanArray(64)
        if (c == null) return out
        val views = listOfNotNull(bubbleView as View?, tapRoot)
        val l = minOf(c[0], c[6]); val t = minOf(c[1], c[3])
        val w = (maxOf(c[2], c[4]) - l) / 8f; val h = (maxOf(c[5], c[7]) - t) / 8f
        val loc = IntArray(2)
        for (v in views) {
            if (v.width == 0 || !v.isAttachedToWindow) continue
            v.getLocationOnScreen(loc)
            for (r in 0..7) for (f in 0..7) {
                val x = l + f * w; val y = t + r * h
                // cukup tertutup berarti minimal seperlima lebar petak
                val ox = minOf(x + w, (loc[0] + v.width).toFloat()) - maxOf(x, loc[0].toFloat())
                val oy = minOf(y + h, (loc[1] + v.height).toFloat()) - maxOf(y, loc[1].toFloat())
                if (ox > w * 0.2f && oy > h * 0.2f) out[r * 8 + f] = true
            }
        }
        return out
    }

    // ---------- mode rekam layar ----------
    @Volatile private var shotMode = false
    private fun refDelay() = if (shotMode) 800L else 220L

    private fun frameListener(r: ImageReader) {
        synchronized(frameLock) {
            try {
                held?.close(); held = null
                held = r.acquireLatestImage()
                seq++
                if (::bg.isInitialized) { bg.removeCallbacks(tick); bg.post(tick) }
            } catch (_: Exception) {}
        }
    }

    /** Perekam layar mengambil alih MediaProjection: float tetap hidup, layar dibaca lewat Aksesibilitas. */
    private fun startShotMode() {
        if (shotMode || !running) return
        shotMode = true
        try { vdisplay?.release() } catch (_: Exception) {}
        vdisplay = null; projection = null
        if (Build.VERSION.SDK_INT < 30 || !MoveService.enabled())
            Toast.makeText(this, "Aktifkan Aksesibilitas Catur Float (Android 11+) agar analisa jalan saat merekam", Toast.LENGTH_LONG).show()
        main.post(shotLoop)
    }

    private val shotLoop = object : Runnable {
        override fun run() {
            if (!running) return
            if ((analyzing || tapRoot != null) && !panelOpen) MoveService.shot { bm -> if (bm != null && running) capHandler.post { pushShot(bm) } }
            main.postDelayed(this, 350)
        }
    }

    /** Masukkan tangkapan layar ke ImageReader supaya jalur baca papan tetap sama. */
    private fun pushShot(bm: Bitmap) {
        try {
            var r = reader
            if (r == null || r.width != bm.width || r.height != bm.height || r.surface == null || !shotReader) {
                synchronized(frameLock) { held?.close(); held = null }
                reader?.setOnImageAvailableListener(null, null); reader?.close()
                r = ImageReader.newInstance(bm.width, bm.height, PixelFormat.RGBA_8888, 3)
                r.setOnImageAvailableListener({ frameListener(it) }, capHandler)
                reader = r; shotReader = true
            }
            val cv = r!!.surface.lockCanvas(null)
            cv.drawBitmap(bm, 0f, 0f, null)
            r.surface.unlockCanvasAndPost(cv)
        } catch (_: Exception) {} finally { bm.recycle() }
    }
    private var shotReader = false

    /** Tunggu frame yang sudah tidak memuat penanda. */
    private fun waitFresh(ms: Long) {
        Thread.sleep(ms)
        if (!shotMode) return
        val s = seq; val end = SystemClock.uptimeMillis() + 1500
        // frame baru diproses di thread capture, jadi aman ditunggu di sini
        while (seq == s && SystemClock.uptimeMillis() < end) Thread.sleep(30)
    }

    /** Ambil layar terbaru. */
    private fun grab(): Bitmap? {
        var out: Bitmap? = null
        synchronized(frameLock) {
            held?.let { img ->
                val pl = img.planes[0]
                val w = pl.rowStride / pl.pixelStride
                val b = Bitmap.createBitmap(w, img.height, Bitmap.Config.ARGB_8888)
                pl.buffer.rewind()
                b.copyPixelsFromBuffer(pl.buffer)
                out = if (w != img.width) Bitmap.createBitmap(b, 0, 0, img.width, img.height) else b
                readSig = corners?.let { cc -> try { sigOf(img, cc) } catch (_: Exception) { null } }
            }
        }
        return out
    }

    @Volatile private var gW = 0
    @Volatile private var gH = 0

    /** Ambil seluruh layar sebagai gambar abu-abu lewat inti Rust (tanpa Bitmap); null jika tidak tersedia. */
    private fun grabGray(): IntArray? {
        if (!Native.ok) return null
        var out: IntArray? = null
        try {
            synchronized(frameLock) {
                val img = held ?: return@synchronized
                val pl = img.planes[0]
                val w = img.width; val h = img.height
                val g = IntArray(w * h)
                if (Native.nGray(pl.buffer, pl.rowStride, pl.pixelStride, w, h, 0, 0, w, h, g)) {
                    gW = w; gH = h
                    readSig = corners?.let { cc -> try { sigOf(img, cc) } catch (_: Exception) { null } }
                    out = g
                }
            }
        } catch (_: Throwable) { out = null }
        return out
    }

    /** Ambil hanya area papan sebagai gambar abu-abu (jauh lebih cepat dari seluruh layar). */
    private fun grabRegion(b: Vision.Board): IntArray? {
        var out: IntArray? = null
        try {
            synchronized(frameLock) {
                val img = held ?: return@synchronized
                val pl = img.planes[0]
                val buf = pl.buffer
                val ps = pl.pixelStride; val rs = pl.rowStride
                val x0 = maxOf(0, Math.floor(b.x.toDouble()).toInt() - 2)
                val y0 = maxOf(0, Math.floor(b.y.toDouble()).toInt() - 2)
                val x1 = minOf(img.width, Math.ceil((b.x + 8 * b.s).toDouble()).toInt() + 2)
                val y1 = minOf(img.height, Math.ceil((b.y + 8 * b.s).toDouble()).toInt() + 2)
                val w = x1 - x0; val h = y1 - y0
                if (w <= 0 || h <= 0) return@synchronized
                val g = IntArray(w * h)
                val fast = Native.ok && try { Native.nGray(buf, rs, ps, img.width, img.height, x0, y0, w, h, g) } catch (_: Throwable) { false }
                if (!fast) {
                    val row = ByteArray(w * ps)
                    for (y in 0 until h) {
                        buf.position((y0 + y) * rs + x0 * ps)
                        buf.get(row, 0, w * ps)
                        var k = y * w; var i = 0
                        while (i < w * ps) {
                            g[k++] = ((row[i].toInt() and 255) * 30 + (row[i + 1].toInt() and 255) * 59 + (row[i + 2].toInt() and 255) * 11) / 100
                            i += ps
                        }
                    }
                }
                regX = x0; regY = y0; regW = w; regH = h
                val ex = b.x + 8 * b.s; val ey = b.y + 8 * b.s
                readSig = sigOf(img, floatArrayOf(b.x, b.y, ex, b.y, ex, ey, b.x, ey))
                out = g
            }
        } catch (_: Exception) { out = null }
        return out
    }

    private fun gray(b: Bitmap): IntArray {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        for (i in px.indices) {
            val p = px[i]
            px[i] = (((p shr 16) and 255) * 30 + ((p shr 8) and 255) * 59 + (p and 255) * 11) / 100
        }
        return px
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                val now = SystemClock.uptimeMillis()
                if (analyzing && !panelOpen && calib == null) {
                    if (!boardOk || dirty) {
                        if (dirty || now - lastScan > 250) { lastScan = now; changeAt = 0; process() }
                    } else if (boardChanged()) {
                        changeAt = now - 16; lastScan = now; process() // bidak bergerak: baca ulang & analisa seketika
                    } else if (!hasArrows && now - lastScan > 1200) {
                        lastScan = now; changeAt = 0; forceFull = true; process() // jaring pengaman (baca penuh)
                    }
                    // jalankan otomatis: ulangi ketukan kalau langkah belum terjadi
                    val ek = execKey
                    if (autoPlay && ek != null && ek == lastFen && execTries < 3 && now - execAt > 1500 && userTurn()) {
                        execTries++; execAt = now
                        val emv = execMv
                        if (emv != null) main.post { executeMove(emv) }
                    }
                    // ponder jangan menyala selamanya
                    if (engine?.pondering == true && now - ponderAt > 20000) { engine?.stopPonder(); ponderKey = null }
                    // penjaga: kalau mesin tidak menjawab, minta ulang
                    val fen = lastFen
                    if (!resultShown && fen != null && now - searchAt > thinkMs() + 1500) {
                        searchAt = now
                        engine?.search(fen, thinkMs())
                    }
                }
            } catch (e: Exception) { setStatus("Error: ${e.message}") }
            bg.removeCallbacks(this)
            bg.postDelayed(this, 40)
        }
    }

    /** Ambil layar lalu baca papan (g[0] = rank 8); null jika gagal. */
    private fun readBoard(): Array<CharArray>? {
        val m = manual
        var raw: Array<CharArray>? = null
        var sigNow: IntArray? = null
        val b0 = board
        // jalur cepat: hanya petak yang berubah yang dikenali ulang
        if (m == null && b0 != null && !forceFull && baseRaw != null && baseSig != null) {
            val gr = grabRegion(b0)
            if (gr != null) {
                val bb = Vision.Board(b0.x - regX, b0.y - regY, b0.s)
                val cur = sigFromGray(gr, regW, regH, regX, regY, quadOf(b0))
                if (Vision.present(gr, regW, regH, bb)) {
                    val base = baseSig!!
                    val mask = BooleanArray(64)
                    for (sq in 0 until 64) {
                        var d = 0
                        for (j in 0 until 9) d += abs(cur[sq * 9 + j] - base[sq * 9 + j])
                        mask[sq] = d >= 20
                    }
                    val hide = covered(quadOf(b0))
                    for (sq in 0 until 64) if (hide[sq]) mask[sq] = false
                    raw = vision.readMasked(gr, regW, regH, bb, mask, baseRaw!!)
                    sigNow = cur
                }
            }
        }
        if (raw == null) {
            val ng = if (m == null) grabGray() else null
            val bmpN: Bitmap? = if (ng != null) null else (grab() ?: return null)
            val gw = if (ng != null) gW else bmpN!!.width
            val gh = if (ng != null) gH else bmpN!!.height
            if (m != null) {
                val bmp = bmpN!!
                val n = 768f
                val mx = Matrix()
                mx.setPolyToPoly(m, 0, floatArrayOf(0f, 0f, n, 0f, n, n, 0f, n), 0, 4)
                val sq = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888)
                Canvas(sq).drawBitmap(bmp, mx, Paint(Paint.FILTER_BITMAP_FLAG))
                raw = vision.read(gray(sq), 768, 768, Vision.Board(0f, 0f, 96f))
                sigNow = sigFromGray(gray(bmp), bmp.width, bmp.height, 0, 0, m)
                corners = m; main.post { arrows.corners = m }
            } else {
                val g = ng ?: gray(bmpN!!)
                var b = board
                var detected = false
                if (b == null || !Vision.present(g, gw, gh, b)) {
                    b = Vision.detect(g, gw, gh)
                    autoWhite = null
                    detected = true
                    resetBase()
                }
                board = b
                if (b == null) return null
                raw = vision.read(g, gw, gh, b)
                val x1 = b.x + 8 * b.s; val y1 = b.y + 8 * b.s
                val c = floatArrayOf(b.x, b.y, x1, b.y, x1, y1, b.x, y1)
                sigNow = sigFromGray(g, gw, gh, 0, 0, c)
                corners = c; main.post { arrows.corners = c }
            }
            forceFull = false
        }
        val rawGrid = raw!!
        val hidden = covered(corners.takeIf { m == null } ?: m)
        memo?.let { old -> for (sq in 0 until 64) if (hidden[sq]) rawGrid[sq / 8][sq % 8] = old[sq / 8][sq % 8] }
        whiteBottom = when (orientMode) {
            1 -> true
            2 -> false
            else -> {
                var cnt = 0
                for (row in rawGrid) for (ch in row) if (ch != '.') cnt++
                if (autoWhite == null || cnt >= 30) autoWhite = Vision.whiteAtBottom(rawGrid)
                autoWhite!!
            }
        }
        main.post { arrows.whiteBottom = whiteBottom }
        var grid = if (whiteBottom) rawGrid else Vision.rotate(rawGrid)
        val bad = Vision.problem(grid)
        if (bad != null) { forceFull = true; return null }
        // perbaiki salah baca 1 petak memakai aturan langkah sah dari posisi sebelumnya
        val sn = Rules.snap(snapPrev, grid)
        if (sn !== grid && Vision.fen(sn) != Vision.fen(grid) && Vision.problem(sn) == null) {
            val fk = Vision.fen(grid)
            val nowMs = SystemClock.uptimeMillis()
            if (fk == rejKey) rejCount++ else { rejKey = fk; rejCount = 1; rejSince = nowMs }
            if (rejCount >= 3 && nowMs - rejSince > 1500) { rejKey = null } // perubahan menetap (mis. papan editor): terima apa adanya
            else grid = sn
        } else rejKey = null
        snapPrev = grid
        val acc = if (whiteBottom) grid else Vision.rotate(grid)
        val sg = sigNow?.clone()
        if (sg != null) {
            // petak yang hasil akhirnya dikoreksi (bukan apa yang dilihat piksel) harus dibaca ulang lain kali
            for (r in 0..7) for (c in 0..7) if (acc[r][c] != rawGrid[r][c]) java.util.Arrays.fill(sg, (r * 8 + c) * 9, (r * 8 + c) * 9 + 9, POISON)
        }
        baseRaw = acc
        memo = Array(8) { acc[it].clone() }
        baseSig = sg
        readSig = sigNow
        return grid
    }

    private fun isStart(g: Array<CharArray>) = Vision.fen(g) == "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"

    /** Warna yang baru melangkah, null jika tidak jelas. */
    private fun mover(prev: Array<CharArray>, cur: Array<CharArray>): Char? {
        var w = 0; var b = 0
        for (r in 0..7) for (f in 0..7) {
            val n = cur[r][f]
            if (prev[r][f] != n && n != '.') { if (n.isUpperCase()) w++ else b++ }
        }
        return if (w > 0 && b == 0 && w <= 2) 'w' else if (b > 0 && w == 0 && b <= 2) 'b' else null
    }

    private fun startSearch(g: Array<CharArray>) {
        val key = Vision.fen(g)
        val p = prevGrid
        turn = when (turnMode) {
            1 -> 'w'
            2 -> 'b'
            else -> {
                val m = if (p == null) null else mover(p, g)
                when {
                    isStart(g) -> 'w'
                    m != null -> if (m == 'w') 'b' else 'w'
                    p != null && Vision.fen(p) == key -> turn
                    else -> if (whiteBottom) 'w' else 'b'
                }
            }
        }
        // posisi tidak sah (lawan sedang skak) membuat Stockfish crash
        if (Vision.inCheck(g, turn != 'w')) turn = if (turn == 'w') 'b' else 'w'
        lastAnalyzed = key; prevGrid = g; lastGrid = g
        val fen = "$key $turn ${Vision.castling(g)} - 0 1"
        val nowT = SystemClock.uptimeMillis()
        // tebakan ponder benar: mesin sudah berpikir di posisi ini, hasil muncul hampir seketika
        if (engine?.pondering == true && key == ponderKey && turn == userColor()) {
            ponderKey = null
            lastFen = fen; searchAt = nowT; resultShown = false
            val ls = engine!!.ponderHit()
            if (ls.isNotEmpty() && !fastMode) main.post { showLines(ls) }
            return
        }
        engine?.multiPv = if (fastMode) 1 else style.count
        lastFen = fen; searchAt = nowT; resultShown = false
        // "0,3 dtk" dihitung sejak langkah terdeteksi: waktu yang sudah terpakai membaca papan dikurangi
        val sp = thinkMs()
        val spent = nowT - changeAt
        val ms = if (spent in 0..1500) maxOf((sp * 0.4).toInt(), (sp - spent).toInt()) else sp
        engine?.search(fen, ms)
    }

    /** Baca petak yang tidak tertutup penanda; true kalau bidaknya masih sama (penanda dibiarkan). */
    private fun samePosition(): Boolean {
        val b0 = board ?: return false
        val prev = baseRaw ?: return false
        val base = baseSig ?: return false
        if (manual != null) return false
        val t = trig; val ov = ovMask
        // petak di bawah penanda berubah = ada bidak yang benar-benar bergerak
        if ((0 until 64).any { t[it] && ov[it] }) return false
        val gr = grabRegion(b0) ?: return false
        val bb = Vision.Board(b0.x - regX, b0.y - regY, b0.s)
        if (!Vision.present(gr, regW, regH, bb)) return false
        val cur = sigFromGray(gr, regW, regH, regX, regY, quadOf(b0))
        val mask = BooleanArray(64)
        val hide = covered(corners)
        for (sq in 0 until 64) {
            if (ov[sq] || hide[sq] || base[sq * 9] == POISON) continue
            var d = 0
            for (j in 0 until 9) d += abs(cur[sq * 9 + j] - base[sq * 9 + j])
            mask[sq] = d >= 20
        }
        val raw = vision.readMasked(gr, regW, regH, bb, mask, prev)
        if (!(0 until 8).all { raw[it].contentEquals(prev[it]) }) return false
        // hanya sorotan/animasi: jadikan acuan baru supaya tidak memicu lagi
        for (sq in 0 until 64) if (mask[sq]) System.arraycopy(cur, sq * 9, base, sq * 9, 9)
        return true
    }

    private fun process() {
        val forced = dirty
        dirty = false
        var restore = false
        if (hasArrows) {
            if (!forced && samePosition()) return
            restore = !forced
            clearArrows()
            waitFresh(120)
        }
        val g = readBoard()
        if (g == null) { boardOk = false; clearArrows(); lastStable = null; lastAnalyzed = null; forceFull = true; return }
        boardOk = true
        var key = Vision.fen(g)
        if (key == lastAnalyzed) {
            lastStable = key
            if (restore && lastItems.isNotEmpty()) {
                // ternyata posisi sama: tampilkan lagi penanda sebelumnya
                markOverlay(lastMoves); hasArrows = true
                main.post { arrows.setHints(lastItems) }
            }
            return
        }
        clearArrows()
        startSearch(g) // langsung mulai (spekulatif) — verifikasi jalan paralel dengan mesin
        var tries = 0
        while (tries < 6 && !hasArrows) {
            val rs = readSig
            Thread.sleep(25)
            if (hasArrows) break
            val cur = boardSig()
            if (rs != null && cur != null && sigDiff(rs, cur) == 0) break
            val g2 = readBoard()
            if (hasArrows) break
            if (g2 == null) { boardOk = false; lastStable = null; lastAnalyzed = null; forceFull = true; return }
            tries++
            val k2 = Vision.fen(g2)
            if (k2 != key) { key = k2; startSearch(g2) } // layar masih bergerak: mulai ulang untuk posisi terbaru
        }
        lastStable = key
    }

    /** Dipanggil saat float ⚡ ditekan: satu kali analisa. */
    private fun analyzeOnce() {
        tapIcon?.text = "⏳"
        bg.post {
            try {
                clearArrows()
                waitFresh(150)
                val g = readBoard()
                if (g == null) {
                    main.post { tapIcon?.text = "⚡" }
                    return@post
                }
                oneShot = true
                startSearch(g)
            } catch (e: Exception) {
                setStatus("Error: ${e.message}")
                main.post { tapIcon?.text = "⚡" }
            }
        }
    }

    private fun userColor() = if (whiteBottom) 'w' else 'b'
    private fun userTurn() = turn == userColor()

    private fun openAccessibility() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    /** Titik tengah petak (koordinat layar) dari notasi UCI. */
    private fun squareCenter(file: Char, rank: Char): PointF? {
        val c = corners ?: return null
        val f = file - 'a'; val r = rank - '1'
        if (f !in 0..7 || r !in 0..7) return null
        val col = if (whiteBottom) f else 7 - f
        val row = if (whiteBottom) 7 - r else r
        val m = Matrix()
        m.setPolyToPoly(floatArrayOf(0f, 0f, 8f, 0f, 8f, 8f, 0f, 8f), 0, c, 0, 4)
        val p = floatArrayOf(col + 0.5f, row + 0.5f)
        m.mapPoints(p)
        return PointF(p[0], p[1])
    }

    /** Gerakkan bidak: ketuk petak asal lalu petak tujuan (promosi ke menteri: ketuk tujuan sekali lagi). */
    private fun executeMove(mv: String): Boolean {
        if (mv.length < 4) return false
        val a = squareCenter(mv[0], mv[1]) ?: return false
        val b = squareCenter(mv[2], mv[3]) ?: return false
        return if (mv.length >= 5 && mv[4] == 'q') MoveService.taps(listOf(a, b, b), listOf(35L, 280L, 0L), 20)
        else MoveService.taps(listOf(a, b), listOf(35L, 0L), 20)
    }

    private fun maybeAuto(mv: String) {
        if (!autoPlay || !analyzing || !userTurn()) return
        val fen = lastFen ?: return
        if (execKey == fen) return
        if (!MoveService.enabled()) { setStatus("Jalankan otomatis: aktifkan layanan Aksesibilitas \"Catur Float\""); return }
        execKey = fen; execMv = mv; execAt = SystemClock.uptimeMillis(); execTries = 1
        removePress()
        executeMove(mv)
    }

    private fun removePress() {
        val v = pressView; pressView = null
        if (v != null) try { wm.removeViewImmediate(v) } catch (_: Exception) {}
    }

    /** Area bidak yang direkomendasikan bisa dipencet: langsung menjalankan langkahnya. */
    private fun updatePress(mv: String) {
        removePress()
        if (!analyzing || !userTurn() || mv.length < 4) return
        val c = corners ?: return
        val a = squareCenter(mv[0], mv[1]) ?: return
        val sq = Math.hypot((c[2] - c[0]).toDouble(), (c[3] - c[1]).toDouble()).toFloat() / 8f
        if (sq < 8f) return
        val v = View(this)
        v.setOnClickListener { pressPlay(mv) }
        val lp = WindowManager.LayoutParams(sq.toInt(), sq.toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (a.x - sq / 2).toInt(); y = (a.y - sq / 2).toInt()
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        try { wm.addView(v, lp); pressView = v } catch (_: Exception) {}
    }

    private fun pressPlay(mv: String) {
        removePress() // jendela harus hilang dulu supaya ketukan tembus ke aplikasi catur
        if (!MoveService.enabled()) {
            setStatus("Aktifkan layanan Aksesibilitas \"Catur Float\" dulu untuk menjalankan langkah")
            openAccessibility()
            return
        }
        main.postDelayed({ executeMove(mv) }, 30)
    }

    /** Mesin berpikir lebih dulu di posisi setelah langkah kita + balasan lawan yang diprediksi. */
    private fun maybePonder(mv: String, pm: String?) {
        if (!analyzing || pm == null || !userTurn()) return
        val g = lastGrid ?: return
        val fen = lastFen ?: return
        val g1 = Rules.applyUci(g, mv) ?: return
        val g2 = Rules.applyUci(g1, pm) ?: return
        ponderKey = Vision.fen(g2); ponderAt = SystemClock.uptimeMillis()
        engine?.multiPv = if (fastMode) 1 else style.count
        engine?.ponder(fen, "$mv $pm", thinkMs())
    }

    private fun onFinalMain(mv: String, pm: String?, cp: Int, depth: Int) {
        if (!analyzing) return
        showFast(mv, cp, depth)
        updatePress(mv)
        maybeAuto(mv)
        maybePonder(mv, pm)
    }

    /** Mode fast: tampilkan satu kotak sekali saja saat waktu berpikir habis; tidak berubah lagi. */
    private fun showFast(mv: String, cp: Int, depth: Int) {
        if (!fastMode || (!analyzing && !oneShot)) return
        resultShown = true
        markOverlay(listOf(mv))
        hasArrows = true
        lastShow = SystemClock.uptimeMillis()
        settleSoon()
        lastMoves = listOf(mv); lastItems = listOf(HintItem(mv, 0, HintStyle.winPct(cp)))
        arrows.setHints(lastItems)
        val ev = cp * (if (turn == 'w') 1 else -1)
        val evs = if (abs(cp) >= 9000) "Mat" else String.format("%+.2f", ev / 100.0)
        setStatus("FAST ${speedName()} · Eval $evs (d$depth)\ngiliran ${if (turn == 'w') "Putih" else "Hitam"}: $mv")
    }

    private fun showLines(lines: List<Line>) {
        if (fastMode) return
        val best = lines.firstOrNull() ?: return
        if (!analyzing && !oneShot) return
        resultShown = true
        markOverlay(lines.map { it.move })
        hasArrows = true
        lastShow = SystemClock.uptimeMillis()
        settleSoon()
        lastMoves = lines.map { it.move }
        lastItems = lines.map { l ->
            val d = best.cp - l.cp
            HintItem(l.move, if (d > 120) 2 else (l.pv - 1).coerceIn(0, 2), HintStyle.winPct(l.cp))
        }
        arrows.setHints(lastItems)
        val ev = best.cp * (if (turn == 'w') 1 else -1)
        val evs = if (abs(best.cp) >= 9000) "Mat" else String.format("%+.2f", ev / 100.0)
        setStatus("Eval $evs (d${best.depth}) giliran ${if (turn == 'w') "Putih" else "Hitam"}\n" +
            lines.joinToString("\n") { "${it.pv}. ${it.move}" })
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacks(shotLoop)
        try { getSharedPreferences("cf", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefListener) } catch (_: Exception) {}
        analyzing = false
        try { bg.removeCallbacksAndMessages(null); bgThread.quitSafely() } catch (_: Exception) {}
        removePress()
        try { wm.removeView(root) } catch (_: Exception) {}
        try { wm.removeView(arrows) } catch (_: Exception) {}
        try { tapRoot?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { calib?.let { wm.removeView(it) } } catch (_: Exception) {}
        engine?.quit()
        try { reader?.setOnImageAvailableListener(null, null); capThread.quitSafely() } catch (_: Exception) {}
        synchronized(frameLock) { try { held?.close() } catch (_: Exception) {}; held = null }
        try { vdisplay?.release(); reader?.close(); projection?.stop() } catch (_: Exception) {}
        super.onDestroy()
    }
}
