package com.catur.overlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.FileOutputStream

/** Kotak pilihan ikon float. */
private class IconTile(ctx: android.content.Context, val iconId: Int) : FrameLayout(ctx) {
    private val icon = FloatIconView(ctx, iconId)
    var sel = false
        set(v) { field = v; refresh() }

    init {
        val s = LQ.dp(ctx, 64)
        val pad = LQ.dp(ctx, 8)
        setPadding(pad, pad, pad, pad)
        addView(icon, LayoutParams(s - pad * 2, s - pad * 2))
        layoutParams = ViewGroup.LayoutParams(s, s)
        refresh()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(LQ.dp(context, 64), LQ.dp(context, 64))

    private fun refresh() {
        background = if (sel)
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.argb(90, 76, 125, 255), Color.argb(60, 112, 92, 255))).apply {
                cornerRadius = LQ.dp(context, 20).toFloat(); setStroke(LQ.dp(context, 2), Color.WHITE)
            }
        else GlassDrawable(LQ.dp(context, 20).toFloat(), 16)
    }

    fun reload() = icon.reload()
}

class MainActivity : Activity() {
    private lateinit var preview: PreviewBoard
    private lateinit var colorsHolder: LinearLayout
    private lateinit var pctHolder: LinearLayout
    private lateinit var shapeInfo: TextView
    private lateinit var startBtn: LiquidButton
    private lateinit var statusHolder: LinearLayout
    private val shapeChips = ArrayList<Chip>()
    private val tiles = ArrayList<IconTile>()

    private fun dp(v: Int) = LQ.dp(this, v)
    private fun cfg() = HintStyle.load(this)
    private fun put(k: String, v: Int) { Prefs.putInt(this, k, v); preview.update(cfg()) }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        val root = FrameLayout(this)
        root.addView(LiquidBackground(this), FrameLayout.LayoutParams(-1, -1))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(40), dp(18), dp(32)) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(col) }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            col.setPadding(dp(18), ins.systemWindowInsetTop + dp(14), dp(18), ins.systemWindowInsetBottom + dp(28))
            ins
        }
        setContentView(root)

        preview = PreviewBoard(this)
        buildHeader(col)
        buildStart(col)
        buildShape(col)
        buildColors(col)
        buildPercent(col)
        buildFloat(col)
        buildEngine(col)
        buildGuide(col)
        col.addView(label(this, "Versi 2.6  \u00B7  Stockfish 16  \u00B7  inti Rust", 12f, LQ.text3).apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0) })
        preview.update(cfg())
        root.requestApplyInsets()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        preview.update(cfg())
    }

    // ---------- bagian-bagian layar ----------

    private fun buildHeader(col: LinearLayout) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(6), dp(4), dp(14)) }
        row.addView(FloatIconView(this, FloatIcons.PAWN), LinearLayout.LayoutParams(dp(60), dp(60)))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        t.addView(TextView(this).apply { text = "Catur Float"; textSize = 28f; setTextColor(LQ.text); typeface = LQ.light() })
        t.addView(label(this, "Analisa langsung di atas papan caturmu", 13.5f, LQ.text2))
        row.addView(t)
        col.addView(row)
    }

    private fun buildStart(col: LinearLayout) {
        val card = GlassCard(this)
        startBtn = LiquidButton(this, "Mulai analisa").apply { setOnClickListener { onStartClick() } }
        card.addView(startBtn, LinearLayout.LayoutParams(-1, -2))
        statusHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        card.addView(statusHolder)
        col.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun pill(ok: Boolean, yes: String, no: String): TextView = TextView(this).apply {
        text = if (ok) yes else no; textSize = 12f; typeface = LQ.medium()
        setTextColor(if (ok) LQ.good else Color.rgb(255, 196, 96))
        setPadding(dp(12), dp(5), dp(12), dp(5))
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(if (ok) Color.argb(36, 64, 224, 150) else Color.argb(34, 255, 196, 96))
            setStroke(dp(1), if (ok) Color.argb(110, 64, 224, 150) else Color.argb(100, 255, 196, 96))
        }
    }

    private fun statusRow(title: String, info: String, ok: Boolean, yes: String, no: String, click: () -> Unit): View {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(label(this, title, 14.5f, LQ.text, true))
        t.addView(label(this, info, 12f, LQ.text2).apply { setPadding(0, dp(2), dp(8), 0) })
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(pill(ok, yes, no))
        r.setOnClickListener { click() }
        return r
    }

    private fun accessibilityOn(): Boolean {
        val v = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return v.contains("MoveService")
    }

    private fun refreshStatus() {
        val canDraw = Settings.canDrawOverlays(this)
        val run = OverlayService.running
        startBtn.text = if (run) "Hentikan analisa" else "Mulai analisa"
        startBtn.setTone(if (run) 1 else 0)
        statusHolder.removeAllViews()
        statusHolder.addView(statusRow("Tampil di atas aplikasi lain", "Wajib, supaya penanda bisa muncul di papan.", canDraw, "Aktif", "Izinkan") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        statusHolder.addView(statusRow("Layanan aksesibilitas", "Opsional, untuk menjalankan langkah otomatis.", accessibilityOn(), "Aktif", "Buka") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        statusHolder.addView(statusRow("Float analisa", "Bubble yang kamu ketuk di atas papan.", run, "Berjalan", "Mati") {})
    }

    private fun buildShape(col: LinearLayout) {
        col.addView(sectionHead(this, "Penanda", "Pilih bentuk, lalu lihat langsung hasilnya di papan contoh."))
        val card = GlassCard(this)
        card.addView(preview, LinearLayout.LayoutParams(-1, -2))
        val flow = FlowLayout(this, dp(8)).apply { setPadding(0, dp(16), 0, 0) }
        val cur = cfg().shape
        HintStyle.shapeNames.forEachIndexed { i, n ->
            val c = Chip(this, n).apply {
                on = (i == cur)
                setOnClickListener { shapeChips.forEachIndexed { k, ch -> ch.on = (k == i) }; shapeInfo.text = HintStyle.shapeInfo[i]; put(HintStyle.K_SHAPE, i) }
            }
            shapeChips.add(c); flow.addView(c)
        }
        card.addView(flow)
        shapeInfo = label(this, HintStyle.shapeInfo[cur], 13f, LQ.text2).apply { setPadding(dp(2), dp(10), 0, 0) }
        card.addView(shapeInfo)

        card.addView(label(this, "Jumlah penanda", 15f, LQ.text, true).apply { setPadding(0, dp(20), 0, 0) })
        card.addView(label(this, "Berapa langkah terbaik yang ditandai sekaligus.", 12.5f, LQ.text2).apply { setPadding(0, dp(2), 0, dp(10)) })
        card.addView(Segmented(this, listOf("1 langkah", "2 langkah", "3 langkah"), cfg().count - 1) { i ->
            put(HintStyle.K_COUNT, i + 1); rebuildColors()
        })
        card.addView(LSlider(this, "Ukuran", 50, 150, cfg().scale, { "$it%" }) { put(HintStyle.K_SCALE, it) })
        card.addView(LSlider(this, "Kepekatan", 20, 100, cfg().opacity, { "$it%" }) { put(HintStyle.K_OP, it) })
        col.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun buildColors(col: LinearLayout) {
        col.addView(sectionHead(this, "Warna", "Atur warna tiap peringkat langkah. Ketuk baris untuk membuka palet."))
        val card = GlassCard(this)
        card.addView(Segmented(this, HintStyle.modeNames, cfg().colorMode) { i -> put(HintStyle.K_CMODE, i); rebuildColors() })
        colorsHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        card.addView(colorsHolder)
        col.addView(card, LinearLayout.LayoutParams(-1, -2))
        rebuildColors()
    }

    private fun rebuildColors() {
        colorsHolder.removeAllViews()
        val c = cfg()
        when (c.colorMode) {
            0 -> {
                val keys = listOf(HintStyle.K_C0, HintStyle.K_C1, HintStyle.K_C2)
                for (i in 0 until c.count) {
                    colorsHolder.addView(ColorField(this, HintStyle.rankNames[i], HintStyle.rankInfo[i], c.colors[i]) { v -> put(keys[i], v) })
                }
                if (c.count == 1) colorsHolder.addView(label(this, "Naikkan jumlah penanda untuk mengatur warna Bagus dan Kurang bagus.", 12f, LQ.text3).apply { setPadding(0, dp(6), 0, 0) })
            }
            1 -> colorsHolder.addView(ColorField(this, "Warna penanda", "Dipakai untuk semua langkah.", c.single) { v -> put(HintStyle.K_SINGLE, v) })
            else -> colorsHolder.addView(label(this, "Warna mengalir dari merah di petak asal sampai ungu di petak tujuan.", 13f, LQ.text2).apply { setPadding(0, dp(6), 0, dp(4)) })
        }
    }

    private fun buildPercent(col: LinearLayout) {
        col.addView(sectionHead(this, "Persen"))
        val card = GlassCard(this)
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(label(this, "Tampilkan persen", 15f, LQ.text, true))
        t.addView(label(this, "Peluang menang tiap langkah menurut mesin, misalnya Terbaik 88%. Label ikut bentuk dan warna penanda.", 12.5f, LQ.text2).apply { setPadding(0, dp(2), dp(12), 0) })
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Toggle(this, cfg().showPct) { on -> put(HintStyle.K_PCT, if (on) 1 else 0); pctHolder.visibility = if (on) View.VISIBLE else View.GONE })
        card.addView(row)
        pctHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, 0); visibility = if (cfg().showPct) View.VISIBLE else View.GONE }
        pctHolder.addView(label(this, "Warna angka", 14f, LQ.text, true).apply { setPadding(0, 0, 0, dp(8)) })
        val own = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun buildOwn() {
            own.removeAllViews()
            if (!cfg().pctFollow) own.addView(ColorField(this, "Warna sendiri", "Warna angka persen di dalam label.", cfg().pctColor) { v -> put(HintStyle.K_PCOLOR, v) })
        }
        pctHolder.addView(Segmented(this, listOf("Ikut penanda", "Warna sendiri"), if (cfg().pctFollow) 0 else 1) { i ->
            put(HintStyle.K_PFOLLOW, if (i == 0) 1 else 0); buildOwn()
        })
        pctHolder.addView(own)
        buildOwn()
        card.addView(pctHolder)
        col.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun buildFloat(col: LinearLayout) {
        col.addView(sectionHead(this, "Ikon float", "Gambar bawaan adalah pion biru. Ganti kapan saja, termasuk dengan fotomu."))
        val card = GlassCard(this)
        val flow = FlowLayout(this, dp(10))
        val ids = ArrayList<Int>().apply {
            add(FloatIcons.PAWN); add(FloatIcons.KNIGHT)
            for (i in FloatIcons.emoji.indices) add(FloatIcons.EMOJI0 + i)
            add(FloatIcons.CUSTOM)
        }
        val cur = FloatIcons.current(this)
        for (id in ids) {
            val tile = IconTile(this, id).apply {
                sel = (id == cur)
                setOnClickListener { if (id == FloatIcons.CUSTOM) pickPhoto() else selectIcon(id) }
            }
            tiles.add(tile); flow.addView(tile)
        }
        card.addView(flow)
        card.addView(label(this, "Kotak terakhir memakai fotomu sendiri dari galeri.", 12f, LQ.text3).apply { setPadding(dp(2), dp(10), 0, 0) })
        card.addView(LSlider(this, "Ukuran float", 40, 90, FloatIcons.sizeDp(this), { "$it dp" }) { Prefs.putInt(this, FloatIcons.K_SIZE, it) })
        col.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun selectIcon(id: Int) {
        Prefs.putInt(this, FloatIcons.K_ICON, id)
        tiles.forEach { it.sel = (it.iconId == id) }
    }

    private fun buildEngine(col: LinearLayout) {
        col.addView(sectionHead(this, "Mesin"))
        val card = GlassCard(this)
        card.addView(LSlider(this, "Kedalaman analisa", 8, 24, Prefs.depth(this), { "$it" }) { Prefs.saveDepth(this, it) })
        card.addView(label(this, "Makin dalam makin kuat, tetapi hasil muncul lebih lambat.", 12.5f, LQ.text2).apply { setPadding(0, dp(6), 0, dp(10)) })
        fun kv(k: String, v: String, ok: Boolean = true) = LinearLayout(this).apply {
            setPadding(0, dp(7), 0, dp(7))
            addView(label(context, k, 14f, LQ.text2), LinearLayout.LayoutParams(0, -2, 1f))
            addView(label(context, v, 14f, if (ok) LQ.text else LQ.bad, true))
        }
        card.addView(kv("Mesin catur", "Stockfish 16"))
        card.addView(kv("Inti Rust", if (Native.ok) "Aktif" else "Tidak termuat", Native.ok))
        card.addView(kv("Pengenal bidak", if (Native.ok) "Di perangkat, tanpa internet" else "Tidak tersedia", Native.ok))
        col.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun buildGuide(col: LinearLayout) {
        col.addView(sectionHead(this, "Cara pakai"))
        val card = GlassCard(this)
        val steps = listOf(
            "Izinkan" to "Aktifkan izin tampil di atas aplikasi lain, lalu izinkan rekam layar saat diminta.",
            "Buka papan" to "Buka aplikasi atau situs catur. Papan dan bidak dikenali otomatis.",
            "Ketuk float" to "Ketuk bubble untuk membuka menu, lalu mulai analisa. Penanda muncul langsung di papan.",
        )
        steps.forEachIndexed { i, (h, b) ->
            val row = LinearLayout(this).apply { setPadding(0, dp(8), 0, dp(8)) }
            row.addView(TextView(this).apply {
                text = "${i + 1}"; textSize = 14f; typeface = LQ.medium(); setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(LQ.accent, LQ.accent2)).apply { shape = GradientDrawable.OVAL }
            }, LinearLayout.LayoutParams(dp(30), dp(30)))
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
            t.addView(label(this, h, 15f, LQ.text, true))
            t.addView(label(this, b, 13f, LQ.text2).apply { setPadding(0, dp(2), 0, 0); setLineSpacing(0f, 1.1f) })
            row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(row)
        }
        col.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------- aksi ----------

    private fun onStartClick() {
        if (OverlayService.running) {
            stopService(Intent(this, OverlayService::class.java))
            startBtn.postDelayed({ refreshStatus() }, 400)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izinkan dulu tampil di atas aplikasi lain.", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), 100)
    }

    private fun pickPhoto() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 200)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        if (rc == 100 && res == RESULT_OK && data != null) {
            startForegroundService(Intent(this, OverlayService::class.java).putExtra("code", res).putExtra("data", data))
            moveTaskToBack(true)
        } else if (rc == 200 && res == RESULT_OK) {
            val uri = data?.data ?: return
            if (savePhoto(uri)) {
                Prefs.putInt(this, FloatIcons.K_REV, Prefs.getInt(this, FloatIcons.K_REV, 0) + 1)
                selectIcon(FloatIcons.CUSTOM)
                tiles.forEach { it.reload() }
            } else Toast.makeText(this, "Foto tidak bisa dibaca.", Toast.LENGTH_SHORT).show()
        }
    }

    /** Potong persegi dari tengah, kecilkan ke 320 px, simpan sebagai ikon float. */
    private fun savePhoto(uri: Uri): Boolean = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        val sample = maxOf(1, maxOf(o.outWidth, o.outHeight) / 640)
        val bm = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        if (bm == null) false else {
            val side = minOf(bm.width, bm.height)
            val sq = Bitmap.createBitmap(bm, (bm.width - side) / 2, (bm.height - side) / 2, side, side)
            val out = Bitmap.createScaledBitmap(sq, 320, 320, true)
            FileOutputStream(FloatIconView.customFile(this)).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            true
        }
    } catch (_: Exception) { false }
}
