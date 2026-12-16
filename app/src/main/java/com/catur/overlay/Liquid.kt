package com.catur.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.content.res.ColorStateList

/** Warna dan ukuran tema "liquid" untuk layar aplikasi. */
object LQ {
    val text = Color.rgb(241, 246, 255)
    val text2 = Color.rgb(160, 176, 208)
    val text3 = Color.rgb(108, 126, 164)
    val accent = Color.rgb(76, 125, 255)
    val accent2 = Color.rgb(112, 92, 255)
    val good = Color.rgb(64, 224, 150)
    val bad = Color.rgb(255, 98, 112)
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()
    fun medium() = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    fun light() = Typeface.create("sans-serif-light", Typeface.NORMAL)
}

/** Latar cair beranimasi. Medan dihitung di Rust (Native.nLiquid) pada resolusi kecil, lalu diperhalus saat digambar. */
class LiquidBackground(ctx: Context) : View(ctx) {
    private val bw = 72
    private var bh = 128
    private var bmp: Bitmap? = null
    private var pix = IntArray(0)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val t0 = SystemClock.uptimeMillis()
    private var running = false
    private val src = Rect()
    private val dst = Rect()

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            frame()
            postDelayed(this, 60)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0 || h <= 0) return
        bh = (bw * h / w).coerceIn(96, 220)
        bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        pix = IntArray(bw * bh)
        frame()
    }

    private fun frame() {
        val b = bmp ?: return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f
        if (Native.ok && Native.nLiquid(pix, bw, bh, t)) b.setPixels(pix, 0, bw, 0, 0, bw, bh)
        invalidate()
    }

    private fun start() { if (!running) { running = true; post(tick) } }
    private fun stop() { running = false; removeCallbacks(tick) }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); start() }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); if (v == VISIBLE) start() else stop() }

    override fun onDraw(c: Canvas) {
        val b = bmp
        if (b == null || !Native.ok) { c.drawColor(Color.rgb(8, 14, 34)); return }
        src.set(0, 0, bw, bh); dst.set(0, 0, width, height)
        c.drawBitmap(b, src, dst, paint)
    }
}

/** Latar kaca: isi tembus pandang, tepi bergradasi terang di kiri atas, dan kilap tipis di bibir atas. */
class GlassDrawable(private val radius: Float, private val fillA: Int = 24, private val stroke: Float = 1f) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hi = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rf = RectF()

    override fun onBoundsChange(b: Rect) {
        fill.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
            Color.argb(fillA + 10, 255, 255, 255), Color.argb((fillA - 10).coerceAtLeast(4), 255, 255, 255), Shader.TileMode.CLAMP)
        edge.strokeWidth = stroke
        edge.shader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(Color.argb(130, 255, 255, 255), Color.argb(14, 255, 255, 255), Color.argb(70, 150, 185, 255)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        hi.strokeWidth = stroke * 1.2f
        val r = minOf(radius, b.height() / 2f, b.width() / 2f)
        hi.shader = LinearGradient(b.left + r, 0f, b.right - r, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(110, 255, 255, 255), Color.TRANSPARENT), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas) {
        val b = bounds
        val h = stroke / 2f
        rf.set(b.left + h, b.top + h, b.right - h, b.bottom - h)
        val r = minOf(radius, rf.height() / 2f, rf.width() / 2f)
        c.drawRoundRect(rf, r, r, fill)
        c.drawRoundRect(rf, r, r, edge)
        val y = b.top + stroke * 1.8f
        c.drawLine(b.left + r, y, b.right - r, y, hi)
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Kartu kaca vertikal. */
class GlassCard(ctx: Context) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        val d = LQ.dp(ctx, 1)
        background = GlassDrawable(LQ.dp(ctx, 26).toFloat(), 22, d.toFloat().coerceAtLeast(1f))
        val p = LQ.dp(ctx, 18)
        setPadding(p, p, p, p)
    }
}

fun label(ctx: Context, t: String, sp: Float = 14f, color: Int = LQ.text, medium: Boolean = false): TextView = TextView(ctx).apply {
    text = t; textSize = sp; setTextColor(color); if (medium) typeface = LQ.medium()
}

/** Judul bagian: huruf kecil berjarak + keterangan. */
fun sectionHead(ctx: Context, title: String, sub: String? = null): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL
    addView(TextView(ctx).apply {
        text = title.uppercase(); textSize = 11f; setTextColor(LQ.text3); typeface = LQ.medium(); letterSpacing = 0.14f
    })
    if (sub != null) addView(label(ctx, sub, 13f, LQ.text2).apply { setPadding(0, LQ.dp(ctx, 4), 0, 0); setLineSpacing(0f, 1.1f) })
    setPadding(LQ.dp(ctx, 4), LQ.dp(ctx, 22), LQ.dp(ctx, 4), LQ.dp(ctx, 10))
}

/** Susun anak ke samping, lalu turun baris bila penuh. */
class FlowLayout(ctx: Context, private val gap: Int) : ViewGroup(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            v.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + v.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            x += v.measuredWidth + gap
            rowH = maxOf(rowH, v.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            if (x > 0 && x + v.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            v.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + v.measuredWidth, paddingTop + y + v.measuredHeight)
            x += v.measuredWidth + gap
            rowH = maxOf(rowH, v.measuredHeight)
        }
    }
}

/** Pil pilihan. Terpilih = biru bercahaya; tidak terpilih = kaca. */
class Chip(ctx: Context, t: String) : TextView(ctx) {
    var on = false
        set(v) { field = v; refresh() }

    init {
        text = t; textSize = 13.5f; typeface = LQ.medium(); gravity = Gravity.CENTER
        val h = LQ.dp(ctx, 18); val v = LQ.dp(ctx, 10)
        setPadding(h, v, h, v)
        refresh()
    }

    private fun refresh() {
        val c = context
        if (on) {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(LQ.accent, LQ.accent2)).apply {
                cornerRadius = LQ.dp(c, 40).toFloat(); setStroke(LQ.dp(c, 1), Color.argb(150, 255, 255, 255))
            }
            setTextColor(Color.WHITE)
        } else {
            background = GlassDrawable(LQ.dp(c, 40).toFloat(), 16)
            setTextColor(LQ.text2)
        }
    }
}

/** Satu baris pilihan bersebelahan (mis. 1 / 2 / 3). */
class Segmented(ctx: Context, names: List<String>, selected: Int, private val onPick: (Int) -> Unit) : LinearLayout(ctx) {
    private val chips = ArrayList<Chip>()
    init {
        orientation = HORIZONTAL
        names.forEachIndexed { i, n ->
            val c = Chip(ctx, n).apply { on = (i == selected); setOnClickListener { select(i); onPick(i) } }
            chips.add(c)
            addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = LQ.dp(ctx, 6) })
        }
    }
    fun select(i: Int) { chips.forEachIndexed { k, c -> c.on = (k == i) } }
}

/** Tombol utama bercahaya. */
class LiquidButton(ctx: Context, t: String) : TextView(ctx) {
    private var tone = 0
    init {
        text = t; textSize = 16f; typeface = LQ.medium(); gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        val v = LQ.dp(ctx, 16); setPadding(v, v, v, v)
        setTone(0)
    }

    /** 0 biru (mulai), 1 merah (hentikan). */
    fun setTone(t: Int) {
        tone = t
        val c = if (t == 0) intArrayOf(LQ.accent, LQ.accent2) else intArrayOf(Color.rgb(255, 92, 110), Color.rgb(214, 52, 120))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, c).apply {
            cornerRadius = LQ.dp(context, 40).toFloat(); setStroke(LQ.dp(context, 1), Color.argb(140, 255, 255, 255))
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        return super.onTouchEvent(e)
    }
}

/** Sakelar kecil dengan animasi. */
class Toggle(ctx: Context, init: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
    private var on = init
    private var k = if (init) 1f else 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    init {
        setOnClickListener {
            on = !on
            ValueAnimator.ofFloat(k, if (on) 1f else 0f).apply { duration = 180; addUpdateListener { k = it.animatedValue as Float; invalidate() } }.start()
            onChange(on)
        }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(LQ.dp(context, 52), LQ.dp(context, 32))

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        r.set(1f, 1f, w - 1f, h - 1f)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, w, h, intArrayOf(blend(Color.argb(40, 255, 255, 255), LQ.accent, k), blend(Color.argb(28, 255, 255, 255), LQ.accent2, k)), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, h / 2, h / 2, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = Color.argb(110, 255, 255, 255)
        c.drawRoundRect(r, h / 2, h / 2, p)
        p.style = Paint.Style.FILL; p.color = Color.WHITE
        val rad = h / 2 - LQ.dp(context, 4)
        val cx = h / 2 + (w - h) * k
        c.drawCircle(cx, h / 2, rad, p)
    }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.argb(
        (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(),
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )
}

/** Slider berjudul: nama di kiri, nilai di kanan. */
class LSlider(ctx: Context, title: String, private val min: Int, max: Int, init: Int,
              private val fmt: (Int) -> String, private val onChange: (Int) -> Unit) : LinearLayout(ctx) {
    private val valueTv = TextView(ctx)
    private val bar = SeekBar(ctx)

    init {
        orientation = VERTICAL
        setPadding(0, LQ.dp(ctx, 10), 0, 0)
        val top = LinearLayout(ctx)
        top.addView(label(ctx, title, 14f, LQ.text), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        valueTv.setTextColor(LQ.accent.let { Color.rgb(150, 185, 255) }); valueTv.textSize = 14f; valueTv.typeface = LQ.medium()
        valueTv.text = fmt(init)
        top.addView(valueTv)
        addView(top)
        bar.max = max - min; bar.progress = init - min
        bar.progressTintList = ColorStateList.valueOf(LQ.accent)
        bar.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        bar.progressBackgroundTintList = ColorStateList.valueOf(Color.argb(70, 255, 255, 255))
        bar.setPadding(LQ.dp(ctx, 4), 0, LQ.dp(ctx, 4), 0)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) {
                valueTv.text = fmt(v + min)
                if (fromUser) onChange(v + min)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = LQ.dp(ctx, 2) })
    }
}

/** Lingkaran warna kecil. */
class Dot(ctx: Context, var color: Int, private val sizeDp: Int = 30) : View(ctx) {
    var sel = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(LQ.dp(context, sizeDp), LQ.dp(context, sizeDp))

    override fun onDraw(c: Canvas) {
        val w = width / 2f; val d = resources.displayMetrics.density
        val r = w - 3f * d
        p.style = Paint.Style.FILL; p.color = color
        c.drawCircle(w, w, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f * d; p.color = Color.argb(110, 255, 255, 255)
        c.drawCircle(w, w, r, p)
        if (sel) {
            p.strokeWidth = 2.2f * d; p.color = Color.WHITE
            c.drawCircle(w, w, w - 1.1f * d, p)
        }
    }
}

/**
 * Pemilih warna yang bisa dibuka: judul + penjelasan di atas, contoh warna di kanan.
 * Dibuka = palet siap pakai + penggeser kustom (rona dan terang).
 */
class ColorField(ctx: Context, title: String, info: String, init: Int, private val onPick: (Int) -> Unit) : LinearLayout(ctx) {
    private val chip = Dot(ctx, init, 34)
    private val body = LinearLayout(ctx)
    private val dots = ArrayList<Dot>()
    private var open = false
    private var cur = init
    private var hue = 0f
    private var bri = 1f

    init {
        orientation = VERTICAL
        val head = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, LQ.dp(ctx, 10), 0, LQ.dp(ctx, 10)) }
        val txt = LinearLayout(ctx).apply { orientation = VERTICAL }
        txt.addView(label(ctx, title, 15f, LQ.text, true))
        txt.addView(label(ctx, info, 12.5f, LQ.text2).apply { setPadding(0, LQ.dp(ctx, 2), LQ.dp(ctx, 10), 0) })
        head.addView(txt, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        head.addView(chip)
        head.setOnClickListener { toggle() }
        addView(head)

        body.orientation = VERTICAL; body.visibility = GONE
        val flow = FlowLayout(ctx, LQ.dp(ctx, 4))
        for (c in HintStyle.palette) {
            val d = Dot(ctx, c).apply { sel = (c == init); setOnClickListener { set(c, true) } }
            dots.add(d); flow.addView(d)
        }
        body.addView(flow)
        val hsv = FloatArray(3); Color.colorToHSV(init, hsv); hue = hsv[0]; bri = hsv[2].coerceAtLeast(0.35f)
        body.addView(LSlider(ctx, "Rona", 0, 359, hue.toInt(), { "$it" }) { v -> hue = v.toFloat(); set(Color.HSVToColor(floatArrayOf(hue, 0.88f, bri)), true) })
        body.addView(LSlider(ctx, "Terang", 35, 100, (bri * 100).toInt(), { "$it%" }) { v -> bri = v / 100f; set(Color.HSVToColor(floatArrayOf(hue, 0.88f, bri)), true) })
        addView(body)
    }

    private fun toggle() { open = !open; body.visibility = if (open) VISIBLE else GONE }

    fun set(c: Int, notify: Boolean) {
        cur = c; chip.color = c; chip.invalidate()
        dots.forEach { it.sel = (it.color == c) }
        if (notify) onPick(c)
    }
}
