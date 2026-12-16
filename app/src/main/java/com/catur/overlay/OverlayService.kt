package com.catur.overlay

import android.app.*
import android.content.Intent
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

    private val speedNames = listOf("0.1 dtk", "0.3 dtk", "1 dtk", "3 dtk", "Deep 8 dtk")
    private val speedMs = listOf(100, 300, 1000, 3000, 8000)
    private val eloNames = listOf("Maks", "2800", "2200", "1700", "1320")
    private val eloVals = listOf(0, 2800, 2200, 1700, 1320)
    private val speedBtns = ArrayList<MenuButton>()
    private val speedLabels = listOf("0.1 dtk", "0.3 dtk", "1 dtk", "3 dtk", "Deep 8s")
    private lateinit var pageMain: LinearLayout
    private lateinit var pageTheme: LinearLayout
    private lateinit var panelScroll: MaxHeightScroll
    private val swatches = ArrayList<Swatch>()
    private var preview: HintPreview? = null
    private var hintNameTv: TextView? = null
    @Volatile private var hintMode = 0

    // ---- Bot Geometry Dash ----
    private val gdp = GdParams()
    private val gd = GdBot(gdp)
    @Volatile private var gdOn = false
    private var gdReader: ImageReader? = null
    private var gdThread: HandlerThread? = null
    private var gdHandler: Handler? = null
    private var gdW = 0
    private var gdH = 0
    private var dpi = 0
    private var gdPrevAnalyzing = true
    private var zoneView: GdZoneView? = null
    private lateinit var pageGd: LinearLayout
    private var gdToggleBtn: MenuButton? = null
    private var gdZoneBtn: MenuButton? = null
    private var gdStatusTv: TextView? = null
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
    private val frameLock = Any()
    private var held: Image? = null
    @Volatile private var seq = 0L
    @Volatile private var seenSeq = -1L
    private var lastScan = 0L
    @Volatile private var hasArrows = false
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
        sw = dm.widthPixels; sh = dm.heightPixels; dpi = dm.densityDpi
        gdp.load(this)

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION") val data = intent.getParcelableExtra<Intent>("data")!!
        val mp = mpm.getMediaProjection(intent.getIntExtra("code", 0), data)
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopSelf() } }
        }, main)
        reader = ImageReader.newInstance(sw, sh, PixelFormat.RGBA_8888, 3)
        capThread = HandlerThread("capture").also { it.start() }
        // simpan selalu frame TERBARU supaya analisa kedua dst tidak memakai gambar basi
        reader!!.setOnImageAvailableListener({ r ->
            synchronized(frameLock) {
                try {
                    held?.close(); held = null
                    held = r.acquireLatestImage()
                    seq++
                    if (::bg.isInitialized) { bg.removeCallbacks(tick); bg.post(tick) }
                } catch (_: Exception) {}
            }
        }, Handler(capThread.looper))
        vdisplay = mp.createVirtualDisplay("cf", sw, sh, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)

        manual = if (Prefs.getInt(this, "manual", 0) == 1) Prefs.corners(this) else null
        orientMode = Prefs.getInt(this, "orient", 0).coerceIn(0, 2)
        speedIdx = Prefs.getInt(this, "speed", 1).coerceIn(0, 4)
        fastMode = Prefs.getInt(this, "fast", 1) == 1
        hintMode = Prefs.getInt(this, "hint", 0).coerceIn(0, Hint.names.size - 1)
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
            if (!hasLine) { tapLabel?.text = " Skakmat / pat "; setStatus("Tidak ada langkah (skakmat/pat)") }
        } }
        val ok = engine!!.start()

        buildUi()
        if (!ok) setStatus("Stockfish gagal dijalankan")
        else setStatus("Siap. Papan dideteksi otomatis")
        bg.postDelayed(tick, 300)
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

    private fun showPage(i: Int) {
        pageMain.visibility = if (i == 0) View.VISIBLE else View.GONE
        pageTheme.visibility = if (i == 1) View.VISIBLE else View.GONE
        pageGd.visibility = if (i == 2) View.VISIBLE else View.GONE
        panelScroll.scrollTo(0, 0)
    }

    private fun setHint(i: Int) {
        hintMode = i
        Prefs.putInt(this, "hint", i)
        arrows.hintMode = i
        arrows.invalidate()
        // warna berubah di bawah hint: jangan dianggap bidak bergerak
        ovRef = null; refDue = SystemClock.uptimeMillis() + 90
        swatches.forEachIndexed { k, s -> s.selectedMode = (k == i) }
        preview?.mode = i
        hintNameTv?.text = "Warna hint: ${Hint.names[i]}"
    }

    private fun buildUi() {
        arrows = ArrowView(this)
        arrows.hintMode = hintMode
        wm.addView(arrows, overlayParams(false))

        val bubble = KnightView(this).apply { layoutParams = LinearLayout.LayoutParams(dp(58), dp(58)) }
        mini = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 12f; visibility = View.GONE
            setPadding(dp(10), dp(5), dp(10), dp(5)); background = round("#D9141C26", 10)
        }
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
        head.addView(KnightView(this), LinearLayout.LayoutParams(dp(42), dp(42)))
        head.addView(titleBlock("Catur Float", if (Native.ok) "Stockfish 17 · inti Rust aktif" else "Stockfish 17 · analisa langsung"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(10) })
        head.addView(iconBtn(IconView.PALETTE) { showPage(1) })
        head.addView(iconBtn(IconView.CLOSE) { panel.visibility = View.GONE; panelOpen = false; dirty = true; updateMini() })
        pageMain.addView(head)

        pageMain.addView(sectionLabel("Analisa"))
        val startB = mb(if (analyzing) IconView.STOP else IconView.PLAY, if (analyzing) "Hentikan analisa" else "Mulai analisa (otomatis)") { b ->
            analyzing = !analyzing
            if (analyzing) { oneShot = false; panel.visibility = View.GONE; panelOpen = false; updateMini() }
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
        gdToggleBtn = null
        val gdOpen = mb(IconView.CUBE, "Bot Geometry Dash (lompat otomatis)") { showPage(2) }
        gdOpen.setActive(gdOn, Color.rgb(0, 214, 120))
        pageMain.addView(full(gdOpen, 0))
        pageMain.addView(full(rowOf(
            mb(IconView.PALETTE, "Tampilan float", true) { showPage(1) },
            mb(IconView.ACCESS, "Aksesibilitas", true) { openAccessibility() }
        ), 6))
        pageMain.addView(status)
        val quitB = mb(IconView.CLOSE, "Tutup & hapus bubble") { stopSelf() }
        quitB.setActive(true, Color.rgb(255, 82, 92))
        pageMain.addView(full(quitB, 4))

        // ===== Halaman tampilan =====
        pageTheme = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val th = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        th.addView(iconBtn(IconView.BACK) { showPage(0) }.also { (it.layoutParams as LinearLayout.LayoutParams).leftMargin = 0 })
        th.addView(titleBlock("Tampilan float", "Atur warna hint langkah"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(10) })
        pageTheme.addView(th)
        pageTheme.addView(sectionLabel("Warna hint"))
        swatches.clear()
        for (rowStart in intArrayOf(0, 4)) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in rowStart until rowStart + 4) {
                val sw = Swatch(this, i).apply { selectedMode = (i == hintMode) }
                sw.setOnClickListener { setHint(i) }
                swatches.add(sw)
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    addView(sw, LinearLayout.LayoutParams(dp(46), dp(46)))
                    addView(TextView(context).apply { text = Hint.names[i]; setTextColor(Color.rgb(170, 188, 210)); textSize = 10.5f; gravity = Gravity.CENTER })
                }
                r.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            pageTheme.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        }
        pageTheme.addView(sectionLabel("Pratinjau"))
        preview = HintPreview(this).apply { mode = hintMode }
        pageTheme.addView(preview, LinearLayout.LayoutParams(dp(264), dp(66)))
        hintNameTv = TextView(this).apply {
            text = "Warna hint: ${Hint.names[hintMode]}"; setTextColor(Color.WHITE); textSize = 12f; setPadding(dp(2), dp(10), 0, dp(2))
        }
        pageTheme.addView(hintNameTv)
        pageTheme.addView(TextView(this).apply {
            text = "Auto: hijau / kuning / merah menurut kualitas langkah (mode panah). Rainbow: gradasi pelangi pada kotak dan panah."
            setTextColor(Color.rgb(120, 140, 166)); textSize = 10.5f; setPadding(dp(2), dp(2), dp(2), dp(6))
        })
        pageTheme.addView(full(mb(IconView.BACK, "Kembali ke menu") { showPage(0) }, 4))

        pageGd = buildGdPage()
        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(pageMain); addView(pageTheme); addView(pageGd) }
        panelScroll = MaxHeightScroll(this) { panelMaxHeight() }.apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(holder)
        }
        panel.addView(panelScroll)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(bubble); addView(mini)
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row)
            addView(panel, LinearLayout.LayoutParams(dp(288), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }
        bubbleParams = floatParams(20, 300)
        makeDraggable(bubble, root, bubbleParams, {
            panel.visibility = if (panel.visibility == View.GONE) View.VISIBLE else View.GONE
            panelOpen = panel.visibility == View.VISIBLE
            if (panelOpen) { fitPanel(); showPage(0) }
            dirty = true
            updateMini()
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
            if (!analyzing) clearArrows()
            oneShot = false
        }
        b?.setActive(on, Color.rgb(255, 120, 60))
        panel.visibility = View.GONE
        panelOpen = false
        updateMini()
        if (on) setStatus("Tap ⚡ untuk analisa posisi sekarang")
    }

    private fun setStatus(t: String) { main.post { if (status.text.toString() != t) { status.text = t; updateMini(); settleSoon() } } }
    private fun settleSoon() { main.removeCallbacks(settle); main.postDelayed(settle, 100) }
    private fun rescan() { lastAnalyzed = null; forceFull = true; dirty = true }
    private fun clearArrows() {
        if (hasArrows) {
            hasArrows = false; ovMask = BooleanArray(64); ovAny = false; ovRef = null; refDue = SystemClock.uptimeMillis() + 90
            main.post { arrows.setArrows(emptyList()); removePress(); settleSoon() }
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
        refDue = SystemClock.uptimeMillis() + 90
    }

    /**
     * Cek murah apakah ada bidak yang bergerak. Petak biasa dibandingkan dengan frame saat posisi dibaca
     * (berlaku sejak detik pertama); petak yang tertutup hint dibandingkan dengan frame saat hint tampil.
     */
    private fun boardChanged(): Boolean {
        val cur = boardSig() ?: return false
        val base = baseSig ?: return false
        val ov = ovMask
        var ref = ovRef
        val now = SystemClock.uptimeMillis()
        if (ovAny && ref == null && now >= refDue) { ovRef = cur; ref = cur }
        val t = BooleanArray(64)
        var any = false
        for (sq in 0 until 64) {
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

    private fun updateMini() {
        mini.text = status.text.toString().lines().first()
        mini.visibility = if (panel.visibility == View.GONE && mini.text.isNotEmpty()) View.VISIBLE else View.GONE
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


    // ---------- Bot Geometry Dash ----------
    private fun headBlock(title: String, sub: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply { text = title; setTextColor(Color.WHITE); textSize = 16f; typeface = Typeface.DEFAULT_BOLD })
        addView(TextView(context).apply { text = sub; setTextColor(Color.rgb(130, 150, 176)); textSize = 11f })
    }

    private fun buildGdPage(): LinearLayout {
        val pg = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val hd = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hd.addView(iconBtn(IconView.BACK) { showPage(0) }.also { (it.layoutParams as LinearLayout.LayoutParams).leftMargin = 0 })
        hd.addView(headBlock("Bot Geometry Dash", "Lompat otomatis menghindari rintangan"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(10) })
        pg.addView(hd)

        val tog = mb(IconView.PLAY, "Mulai bot GD") { if (gdOn) gdStop() else gdStart() }
        gdToggleBtn = tog
        pg.addView(full(tog, 12))
        gdStatusTv = TextView(this).apply {
            text = "Bot mati. Nyalakan, lalu buka level Geometry Dash."
            setTextColor(Color.rgb(150, 170, 195)); textSize = 11f; setPadding(dp(2), dp(8), dp(2), dp(2))
        }
        pg.addView(gdStatusTv)

        pg.addView(sectionLabel("Kalibrasi"))
        val zoneB = mb(IconView.TARGET, "Tampilkan zona deteksi") { b -> setZone(zoneView == null) }
        gdZoneBtn = zoneB
        pg.addView(full(zoneB, 0))
        pg.addView(TextView(this).apply {
            text = "Buka level GD (mode kotak/cube), tampilkan zona, lalu geser slider: garis biru = posisi pemain, garis hijau = tanah, kotak kuning = tempat bot mencari rintangan. Matikan zona sebelum bot jalan."
            setTextColor(Color.rgb(120, 140, 166)); textSize = 10.5f; setPadding(dp(2), dp(6), dp(2), dp(2))
        })
        fun zr() { zoneView?.invalidate() }
        val sPx = SliderRow(this, "Posisi pemain (kiri-kanan)", 10, 60, Math.round(gdp.px * 100), { "$it%" }) { v -> gdp.px = v / 100f; Prefs.putInt(this, "gd_px", v); zr() }
        val sG = SliderRow(this, "Garis tanah (atas-bawah)", 50, 95, Math.round(gdp.ground * 100), { "$it%" }) { v -> gdp.ground = v / 100f; Prefs.putInt(this, "gd_g", v); zr() }
        val sL = SliderRow(this, "Jarak antisipasi", 10, 60, Math.round(gdp.look * 10), { String.format("%.1f blok", it / 10f) }) { v -> gdp.look = v / 10f; Prefs.putInt(this, "gd_look", v); zr() }
        val sS = SliderRow(this, "Kepekaan (kecil = lebih peka)", 1, 40, Math.round(gdp.sens * 100), { "$it%" }) { v -> gdp.sens = v / 100f; Prefs.putInt(this, "gd_sens", v) }
        val sC = SliderRow(this, "Jeda antar lompat", 200, 900, gdp.cooldown, { "$it ms" }) { v -> gdp.cooldown = v; Prefs.putInt(this, "gd_cd", v) }
        pg.addView(sPx); pg.addView(sG); pg.addView(sL); pg.addView(sS); pg.addView(sC)

        val allB = mb(IconView.ACCESS, "Aktif di semua aplikasi", true) { b ->
            gdp.forceAll = !gdp.forceAll; Prefs.putInt(this, "gd_all", if (gdp.forceAll) 1 else 0)
            b.setActive(gdp.forceAll, Color.rgb(255, 120, 90))
        }
        allB.setActive(gdp.forceAll, Color.rgb(255, 120, 90))
        val resetB = mb(IconView.REFRESH, "Reset default", true) {
            gdp.px = 0.29f; gdp.ground = 0.77f; gdp.look = 3.0f; gdp.sens = 0.08f; gdp.cooldown = 450
            Prefs.putInt(this, "gd_px", 29); Prefs.putInt(this, "gd_g", 77); Prefs.putInt(this, "gd_look", 30)
            Prefs.putInt(this, "gd_sens", 8); Prefs.putInt(this, "gd_cd", 450)
            sPx.set(29); sG.set(77); sL.set(30); sS.set(8); sC.set(450); zr()
        }
        pg.addView(full(rowOf(allB, resetB), 10))
        pg.addView(TextView(this).apply {
            text = "Bot hanya bereaksi saat Geometry Dash terbuka. Cocok untuk level mode kotak; mode kapal/UFO/wave dan orb belum didukung. Hasil tergantung kecepatan HP dan level."
            setTextColor(Color.rgb(120, 140, 166)); textSize = 10.5f; setPadding(dp(2), dp(8), dp(2), dp(2))
        })
        return pg
    }

    private fun refreshStart() {
        startBtn?.let { b ->
            b.text = if (analyzing) "Hentikan analisa" else "Mulai analisa (otomatis)"
            b.setKind(if (analyzing) IconView.STOP else IconView.PLAY)
            b.setActive(analyzing, Color.rgb(0, 214, 120))
        }
    }

    private fun refreshGdUi() {
        gdToggleBtn?.let { b ->
            b.text = if (gdOn) "Hentikan bot GD" else "Mulai bot GD"
            b.setKind(if (gdOn) IconView.STOP else IconView.PLAY)
            b.setActive(gdOn, Color.rgb(0, 214, 120))
        }
    }

    private fun zoneParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        alpha = 0.8f
        if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    private fun setZone(on: Boolean) {
        if (on && gdOn) { gdStatusTv?.text = "Hentikan bot dulu untuk menampilkan zona"; return }
        if (on && zoneView == null) {
            zoneView = GdZoneView(this, gdp).also { wm.addView(it, zoneParams()) }
            // bubble tetap di atas zona
            try { wm.removeView(root); wm.addView(root, bubbleParams) } catch (_: Exception) {}
        } else if (!on) {
            zoneView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            zoneView = null
        }
        gdZoneBtn?.setActive(zoneView != null, Color.rgb(255, 214, 102))
    }

    private fun gdStart() {
        if (gdOn) return
        if (!MoveService.enabled()) {
            gdStatusTv?.text = "Aktifkan layanan Aksesibilitas \"Catur Float\" dulu (untuk mengetuk layar)"
            openAccessibility(); return
        }
        setZone(false)
        gdPrevAnalyzing = analyzing
        analyzing = false; refreshStart()
        clearArrows(); engine?.stopPonder(); ponderKey = null
        gd.jumps = 0
        gdThread = HandlerThread("gd", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY).also { it.start() }
        gdHandler = Handler(gdThread!!.looper)
        gdOn = true
        gdRebuild()
        refreshGdUi()
        panel.visibility = View.GONE; panelOpen = false
        main.removeCallbacks(gdWatch); main.post(gdWatch)
        setStatus("Bot GD aktif")
    }

    private fun gdStop() {
        if (!gdOn) return
        gdOn = false
        main.removeCallbacks(gdWatch)
        try { gdReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { vdisplay?.resize(sw, sh, dpi); vdisplay?.setSurface(reader!!.surface) } catch (_: Exception) {}
        try { gdReader?.close() } catch (_: Exception) {}
        gdReader = null; gdW = 0; gdH = 0
        try { gdThread?.quitSafely() } catch (_: Exception) {}
        gdThread = null; gdHandler = null
        analyzing = gdPrevAnalyzing; refreshStart(); rescan()
        refreshGdUi()
        gdStatusTv?.text = "Bot mati. Nyalakan, lalu buka level Geometry Dash."
        setStatus("Bot GD berhenti")
    }

    /** Arahkan tangkapan layar ke ukuran kecil sesuai orientasi sekarang (landscape saat main GD). */
    private fun gdRebuild() {
        if (!gdOn) return
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        val w = dm.widthPixels; val h = dm.heightPixels
        val gw = (w / 4).coerceAtLeast(160); val gh = (h / 4).coerceAtLeast(90)
        gd.screenW = w; gd.screenH = h
        if (gdReader != null && gdW == gw && gdH == gh) return
        val old = gdReader
        val r = ImageReader.newInstance(gw, gh, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ rd -> gdFrame(rd) }, gdHandler)
        try {
            vdisplay?.resize(gw, gh, dm.densityDpi)
            vdisplay?.setSurface(r.surface)
        } catch (_: Exception) {}
        gdReader = r; gdW = gw; gdH = gh
        try { old?.setOnImageAvailableListener(null, null); old?.close() } catch (_: Exception) {}
    }

    private fun gdFrame(rd: ImageReader) {
        val img = try { rd.acquireLatestImage() } catch (_: Exception) { null } ?: return
        try { if (gdOn) gd.onFrame(img, SystemClock.uptimeMillis()) } catch (_: Exception) {} finally { img.close() }
    }

    private val gdWatch = object : Runnable {
        override fun run() {
            if (!gdOn) return
            gdRebuild()
            val t = if (gd.active()) "Bot GD aktif · ${gd.jumps} lompat" else "Bot GD siap · buka Geometry Dash"
            gdStatusTv?.text = t
            setStatus(t)
            main.postDelayed(this, 500)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (gdOn) main.postDelayed({ gdRebuild() }, 400)
    }

    // ---------- Capture & analisa ----------
    private fun overlaps(lp: WindowManager.LayoutParams, v: View, c: FloatArray?): Boolean {
        if (c == null) return true
        val l = minOf(c[0], c[6]); val r = maxOf(c[2], c[4])
        val t = minOf(c[1], c[3]); val b = maxOf(c[5], c[7])
        val top = lp.y + 120 // toleransi status bar
        return lp.x < r && lp.x + v.width > l && lp.y < b && top + v.height > t
    }

    /** Ambil layar terbaru, sembunyikan sebentar overlay yang menutupi papan. */
    private fun grab(): Bitmap? {
        val c = manual ?: arrows.corners.takeIf { board != null }
        val hideRoot = overlaps(bubbleParams, root, c)
        val hideTap = tapRoot?.let { overlaps(tapParams, it, c) } ?: false
        val hideArrows = hasArrows
        if (hideRoot || hideTap || hideArrows) {
            main.post {
                if (hideArrows) arrows.alpha = 0f
                if (hideRoot) root.alpha = 0f
                if (hideTap) tapRoot?.alpha = 0f
            }
            Thread.sleep(50)
        }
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
        main.post { arrows.alpha = 1f; root.alpha = 1f; tapRoot?.alpha = 1f; settleSoon() }
        return out
    }

    @Volatile private var gW = 0
    @Volatile private var gH = 0

    /** Ambil seluruh layar sebagai gambar abu-abu lewat inti Rust (tanpa Bitmap); null jika tidak tersedia. */
    private fun grabGray(): IntArray? {
        if (!Native.ok) return null
        val c = arrows.corners.takeIf { board != null }
        val hideRoot = overlaps(bubbleParams, root, c)
        val hideTap = tapRoot?.let { overlaps(tapParams, it, c) } ?: false
        val hideArrows = hasArrows
        if (hideRoot || hideTap || hideArrows) {
            main.post {
                if (hideArrows) arrows.alpha = 0f
                if (hideRoot) root.alpha = 0f
                if (hideTap) tapRoot?.alpha = 0f
            }
            Thread.sleep(50)
        }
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
        main.post { arrows.alpha = 1f; root.alpha = 1f; tapRoot?.alpha = 1f; settleSoon() }
        return out
    }

    /** Ambil hanya area papan sebagai gambar abu-abu (jauh lebih cepat dari seluruh layar). */
    private fun grabRegion(b: Vision.Board): IntArray? {
        val c = arrows.corners
        val hideRoot = overlaps(bubbleParams, root, c)
        val hideTap = tapRoot?.let { overlaps(tapParams, it, c) } ?: false
        val hideArrows = hasArrows
        if (hideRoot || hideTap || hideArrows) {
            main.post {
                if (hideArrows) arrows.alpha = 0f
                if (hideRoot) root.alpha = 0f
                if (hideTap) tapRoot?.alpha = 0f
            }
            Thread.sleep(45)
        }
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
        main.post { arrows.alpha = 1f; root.alpha = 1f; tapRoot?.alpha = 1f; settleSoon() }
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
                    } else if (now - lastScan > (if (hasArrows) 5000 else 1200)) {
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
                    raw = vision.readMasked(gr, regW, regH, bb, mask, baseRaw!!)
                    sigNow = cur
                }
            }
        }
        if (raw == null) {
            val ng = if (m == null) grabGray() else null
            val bmpN: Bitmap? = if (ng != null) null else (grab() ?: run { setStatus("Gagal capture layar"); return null })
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
                if (b == null) { setStatus("Papan tidak ketemu di layar"); return null }
                raw = vision.read(g, gw, gh, b)
                val x1 = b.x + 8 * b.s; val y1 = b.y + 8 * b.s
                val c = floatArrayOf(b.x, b.y, x1, b.y, x1, y1, b.x, y1)
                sigNow = sigFromGray(g, gw, gh, 0, 0, c)
                corners = c; main.post { arrows.corners = c }
            }
            forceFull = false
        }
        val rawGrid = raw!!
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
        if (bad != null) { setStatus("Posisi belum terbaca: $bad"); forceFull = true; return null }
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
        engine?.multiPv = if (fastMode) 1 else 3
        lastFen = fen; searchAt = nowT; resultShown = false
        // "0,3 dtk" dihitung sejak langkah terdeteksi: waktu yang sudah terpakai membaca papan dikurangi
        val sp = thinkMs()
        val spent = nowT - changeAt
        val ms = if (spent in 0..1500) maxOf((sp * 0.4).toInt(), (sp - spent).toInt()) else sp
        engine?.search(fen, ms)
    }

    private fun process() {
        dirty = false
        val g = readBoard()
        if (g == null) { boardOk = false; clearArrows(); lastStable = null; lastAnalyzed = null; forceFull = true; return }
        boardOk = true
        var key = Vision.fen(g)
        if (key == lastAnalyzed) {
            lastStable = key
            if (hasArrows) {
                // pemicu palsu: petak yang memicu ternyata tertutup hint, pelajari supaya tidak memicu lagi
                val mk = ovMask.clone(); val t = trig
                for (i in 0 until 64) if (t[i]) mk[i] = true
                ovMask = mk; ovAny = true; ovRef = null; refDue = SystemClock.uptimeMillis() + 90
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
            if (g2 == null) { boardOk = false; lastStable = null; lastAnalyzed = null; forceFull = true; return }
            tries++
            val k2 = Vision.fen(g2)
            if (k2 != key) { key = k2; startSearch(g2) } // layar masih bergerak: mulai ulang untuk posisi terbaru
        }
        lastStable = key
    }

    /** Dipanggil saat float ⚡ ditekan: satu kali analisa. */
    private fun analyzeOnce() {
        tapIcon?.text = "⏳"; tapLabel?.text = " ... "; tapLabel?.visibility = View.VISIBLE
        bg.post {
            try {
                clearArrows()
                Thread.sleep(80)
                val g = readBoard()
                if (g == null) {
                    main.post { tapIcon?.text = "⚡"; tapLabel?.text = " Papan belum terbaca " }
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
        engine?.multiPv = if (fastMode) 1 else 3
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
        arrows.setBox(mv)
        val ev = cp * (if (turn == 'w') 1 else -1)
        val evs = if (abs(cp) >= 9000) "Mat" else String.format("%+.2f", ev / 100.0)
        setStatus("FAST ${speedName()} · Eval $evs (d$depth)\ngiliran ${if (turn == 'w') "Putih" else "Hitam"}: $mv")
        tapLabel?.let { it.text = " ★ $mv  $evs "; it.visibility = View.VISIBLE }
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
        arrows.setArrows(lines.map { l ->
            val d = best.cp - l.cp
            Pair(l.move, if (d > 120) 2 else (l.pv - 1).coerceIn(0, 2))
        })
        val ev = best.cp * (if (turn == 'w') 1 else -1)
        val evs = if (abs(best.cp) >= 9000) "Mat" else String.format("%+.2f", ev / 100.0)
        setStatus("Eval $evs (d${best.depth}) giliran ${if (turn == 'w') "Putih" else "Hitam"}\n" +
            lines.joinToString("\n") { "${it.pv}. ${it.move}" })
        tapLabel?.let { it.text = " ★ ${best.move}  $evs "; it.visibility = View.VISIBLE }
    }

    override fun onDestroy() {
        analyzing = false
        gdOn = false
        main.removeCallbacks(gdWatch)
        try { gdThread?.quitSafely(); gdReader?.close() } catch (_: Exception) {}
        try { zoneView?.let { wm.removeView(it) } } catch (_: Exception) {}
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
