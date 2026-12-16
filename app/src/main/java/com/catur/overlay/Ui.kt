package com.catur.overlay

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.content.res.ColorStateList
import android.widget.TextView

/** Pilihan warna hint (kotak / panah). */
object Hint {
    val names = listOf("Auto", "Hijau", "Kuning", "Biru", "Pink", "Ungu", "Oranye", "Rainbow")
    const val AUTO = 0
    const val RAINBOW = 7
    private val solid = intArrayOf(
        0, Color.rgb(0, 230, 100), Color.rgb(255, 220, 0), Color.rgb(40, 160, 255),
        Color.rgb(255, 80, 170), Color.rgb(170, 100, 255), Color.rgb(255, 140, 20), 0
    )
    private val rainbow = intArrayOf(
        Color.rgb(255, 60, 60), Color.rgb(255, 150, 20), Color.rgb(255, 230, 0), Color.rgb(0, 220, 100),
        Color.rgb(0, 200, 255), Color.rgb(60, 110, 255), Color.rgb(190, 80, 255)
    )

    /** Warna polos. Auto = hijau / kuning / merah menurut kualitas langkah. */
    fun color(mode: Int, q: Int): Int = when {
        mode == AUTO || mode == RAINBOW -> when (q) {
            0 -> Color.rgb(0, 230, 100)
            1 -> Color.rgb(255, 220, 0)
            else -> Color.rgb(255, 40, 70)
        }
        else -> solid[mode.coerceIn(0, solid.size - 1)]
    }

    /** Swatch untuk menu (rainbow dan auto digambar khusus). */
    fun swatchColor(mode: Int): Int = solid[mode.coerceIn(0, solid.size - 1)]

    /** Gradasi pelangi statis (tidak beranimasi supaya deteksi pergerakan papan tidak terganggu). */
    fun shader(mode: Int, x0: Float, y0: Float, x1: Float, y1: Float): Shader? =
        if (mode == RAINBOW) LinearGradient(x0, y0, x1, y1, rainbow, null, Shader.TileMode.CLAMP) else null

    fun rainbowShaderRect(x: Float, y: Float, w: Float, h: Float): Shader =
        LinearGradient(x, y, x + w, y + h, rainbow, null, Shader.TileMode.CLAMP)
}

/** Kuda catur gambar sendiri (vektor), tanpa emoji. */
object KnightArt {
    private val body = Path().apply {
        moveTo(25f, 80f)
        cubicTo(26f, 68f, 30f, 60f, 37f, 53f)
        cubicTo(31f, 55f, 26f, 57f, 20f, 56f)
        cubicTo(14f, 56f, 9f, 53f, 9f, 49f)
        cubicTo(9f, 44f, 16f, 40f, 21f, 36f)
        cubicTo(27f, 32f, 31f, 25f, 37f, 19f)
        lineTo(36f, 7f); lineTo(46f, 14f); lineTo(50f, 9f); lineTo(53f, 18f)
        cubicTo(68f, 20f, 80f, 36f, 80f, 56f)
        cubicTo(80f, 66f, 78f, 74f, 77f, 80f)
        close()
    }
    private val mane = Path().apply {
        moveTo(53f, 18f); cubicTo(66f, 22f, 74f, 36f, 73f, 54f)
        moveTo(49f, 22f); cubicTo(61f, 28f, 66f, 40f, 65f, 56f)
        moveTo(44f, 28f); cubicTo(54f, 34f, 58f, 44f, 57f, 58f)
    }
    private val ear = Path().apply { moveTo(40f, 18f); lineTo(39f, 11f); lineTo(45f, 16f); close() }
    private val mouth = Path().apply { moveTo(14f, 55f); cubicTo(18f, 55f, 22f, 54f, 26f, 52f) }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    /** Gambar di kotak (x, y) ukuran s x s; ruang desain 100 x 100. */
    fun draw(c: Canvas, x: Float, y: Float, s: Float) {
        c.save(); c.translate(x, y); c.scale(s / 100f, s / 100f)
        // badan
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.FILL
        p.shader = LinearGradient(20f, 0f, 80f, 100f,
            intArrayOf(Color.WHITE, Color.rgb(215, 224, 234), Color.rgb(143, 163, 184)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(body, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.strokeJoin = Paint.Join.ROUND
        p.color = Color.rgb(43, 54, 68)
        c.drawPath(body, p)
        // surai
        p.strokeWidth = 2.8f; p.strokeCap = Paint.Cap.ROUND; p.color = Color.rgb(217, 150, 43)
        c.drawPath(mane, p)
        // telinga dalam, mulut
        p.style = Paint.Style.FILL; p.color = Color.rgb(196, 163, 163); c.drawPath(ear, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f; p.color = Color.rgb(74, 90, 110); c.drawPath(mouth, p)
        // mata & lubang hidung
        p.style = Paint.Style.FILL; p.color = Color.rgb(27, 36, 48); c.drawCircle(29f, 39f, 3f, p)
        p.color = Color.WHITE; c.drawCircle(30f, 38f, 1f, p)
        p.color = Color.rgb(74, 90, 110); rect.set(11.2f, 46.6f, 14.8f, 51.4f); c.drawOval(rect, p)
        // alas emas
        for (i in 0..1) {
            if (i == 0) rect.set(19f, 80f, 81f, 89f) else rect.set(14f, 88f, 86f, 95f)
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, Color.rgb(255, 224, 138), Color.rgb(217, 150, 43), Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, 4f, 4f, p)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = Color.rgb(138, 90, 20)
            c.drawRoundRect(rect, 4f, 4f, p)
        }
        c.restore()
    }
}

/** Bubble float: lingkaran gelap bercincin emas dengan kuda di tengah. */
class KnightView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = minOf(w, h) / 2f
        val cx = w / 2f; val cy = h / 2f
        // bayangan lembut
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r, intArrayOf(Color.argb(90, 0, 0, 0), Color.TRANSPARENT), floatArrayOf(0.8f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        val rr = r * 0.9f
        p.shader = RadialGradient(cx, cy - rr * 0.3f, rr * 1.2f, intArrayOf(Color.rgb(58, 76, 98), Color.rgb(16, 22, 32)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, rr, p)
        p.shader = SweepGradient(cx, cy, intArrayOf(Color.rgb(255, 214, 102), Color.rgb(200, 130, 30), Color.rgb(255, 235, 160), Color.rgb(200, 130, 30), Color.rgb(255, 214, 102)), null)
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.09f
        c.drawCircle(cx, cy, rr - p.strokeWidth / 2f, p)
        p.shader = null
        val s = rr * 1.45f
        KnightArt.draw(c, cx - s / 2f, cy - s / 2f - rr * 0.02f, s)
    }
}

/** Ikon garis sederhana yang digambar sendiri. */
class IconView(ctx: Context, var kind: Int, var tint: Int = Color.WHITE) : View(ctx) {
    companion object {
        const val PLAY = 0; const val STOP = 1; const val TAP = 2; const val ROBOT = 3; const val SPEED = 4
        const val CHIP = 5; const val FLIP = 6; const val TURN = 7; const val REFRESH = 8; const val TARGET = 9
        const val ACCESS = 10; const val CLOSE = 11; const val PALETTE = 12; const val BACK = 13; const val BOLT = 14
        const val ARROWS = 15; const val CUBE = 16
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    fun tintTo(c: Int) { tint = c; invalidate() }

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val ox = (width - s) / 2f; val oy = (height - s) / 2f
        c.save(); c.translate(ox, oy); c.scale(s / 24f, s / 24f)
        p.color = tint; p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.shader = null
        path.reset()
        when (kind) {
            PLAY -> { p.style = Paint.Style.FILL; path.moveTo(7f, 4f); path.lineTo(20f, 12f); path.lineTo(7f, 20f); path.close(); c.drawPath(path, p) }
            STOP -> { p.style = Paint.Style.FILL; c.drawRoundRect(5f, 5f, 19f, 19f, 3f, 3f, p) }
            TAP -> {
                c.drawCircle(12f, 12f, 3f, p); p.alpha = 160; c.drawCircle(12f, 12f, 7f, p); p.alpha = 90; c.drawCircle(12f, 12f, 10.5f, p)
            }
            ROBOT -> {
                c.drawRoundRect(4f, 8f, 20f, 20f, 4f, 4f, p); c.drawLine(12f, 8f, 12f, 4f, p); c.drawCircle(12f, 3.5f, 1.2f, p)
                p.style = Paint.Style.FILL; c.drawCircle(9f, 13f, 1.6f, p); c.drawCircle(15f, 13f, 1.6f, p)
            }
            SPEED -> { path.moveTo(13f, 2f); path.lineTo(5f, 13f); path.lineTo(11f, 13f); path.lineTo(10f, 22f); path.lineTo(19f, 10f); path.lineTo(13f, 10f); path.close(); p.style = Paint.Style.FILL; c.drawPath(path, p) }
            BOLT -> { path.moveTo(13f, 2f); path.lineTo(5f, 13f); path.lineTo(11f, 13f); path.lineTo(10f, 22f); path.lineTo(19f, 10f); path.lineTo(13f, 10f); path.close(); p.style = Paint.Style.FILL; c.drawPath(path, p) }
            CHIP -> {
                c.drawRoundRect(6f, 6f, 18f, 18f, 2f, 2f, p)
                for (i in intArrayOf(9, 12, 15)) { c.drawLine(i.toFloat(), 2.5f, i.toFloat(), 6f, p); c.drawLine(i.toFloat(), 18f, i.toFloat(), 21.5f, p); c.drawLine(2.5f, i.toFloat(), 6f, i.toFloat(), p); c.drawLine(18f, i.toFloat(), 21.5f, i.toFloat(), p) }
            }
            FLIP -> { path.moveTo(7f, 4f); path.lineTo(7f, 20f); path.moveTo(3.5f, 7.5f); path.lineTo(7f, 4f); path.lineTo(10.5f, 7.5f); path.moveTo(17f, 20f); path.lineTo(17f, 4f); path.moveTo(13.5f, 16.5f); path.lineTo(17f, 20f); path.lineTo(20.5f, 16.5f); c.drawPath(path, p) }
            TURN -> { p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawCircle(8f, 12f, 5f, p); p.color = tint; p.style = Paint.Style.STROKE; c.drawCircle(8f, 12f, 5f, p); p.style = Paint.Style.FILL; c.drawCircle(16f, 12f, 5f, p) }
            REFRESH -> { rectArc(c, 4f, 4f, 20f, 20f, 40f, 280f); path.moveTo(20f, 3f); path.lineTo(20f, 9f); path.lineTo(14f, 9f); c.drawPath(path, p) }
            TARGET -> { c.drawCircle(12f, 12f, 7.5f, p); p.style = Paint.Style.FILL; c.drawCircle(12f, 12f, 2f, p); p.style = Paint.Style.STROKE; c.drawLine(12f, 1.5f, 12f, 5f, p); c.drawLine(12f, 19f, 12f, 22.5f, p); c.drawLine(1.5f, 12f, 5f, 12f, p); c.drawLine(19f, 12f, 22.5f, 12f, p) }
            ACCESS -> { c.drawCircle(12f, 12f, 9.5f, p); c.drawCircle(12f, 7.5f, 1.2f, p); c.drawLine(7f, 10.5f, 17f, 10.5f, p); c.drawLine(12f, 10.5f, 12f, 15f, p); c.drawLine(12f, 15f, 9.5f, 18.5f, p); c.drawLine(12f, 15f, 14.5f, 18.5f, p) }
            CLOSE -> { c.drawLine(6f, 6f, 18f, 18f, p); c.drawLine(18f, 6f, 6f, 18f, p) }
            BACK -> { path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f); c.drawPath(path, p) }
            PALETTE -> {
                p.style = Paint.Style.FILL
                val cols = intArrayOf(Color.rgb(255, 80, 80), Color.rgb(255, 210, 0), Color.rgb(0, 220, 110), Color.rgb(50, 160, 255))
                rectArcFill(c, 2.5f, 2.5f, 21.5f, 21.5f, cols)
                p.color = Color.argb(255, 20, 28, 40); c.drawCircle(12f, 12f, 4f, p)
            }
            CUBE -> {
                c.drawRoundRect(3f, 10f, 13f, 20f, 2f, 2f, p)
                path.moveTo(15f, 20f); path.lineTo(18.5f, 12f); path.lineTo(22f, 20f); path.close(); c.drawPath(path, p)
                p.style = Paint.Style.FILL; c.drawRect(6.5f, 13.5f, 9.5f, 16.5f, p)
            }
            ARROWS -> { path.moveTo(5f, 19f); path.lineTo(18f, 6f); path.moveTo(10f, 6f); path.lineTo(18f, 6f); path.lineTo(18f, 14f); c.drawPath(path, p) }
        }
        c.restore()
    }

    private fun rectArc(c: Canvas, l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float) {
        c.drawArc(l, t, r, b, start, sweep, false, p)
    }

    private fun rectArcFill(c: Canvas, l: Float, t: Float, r: Float, b: Float, cols: IntArray) {
        for (i in cols.indices) { p.color = cols[i]; c.drawArc(l, t, r, b, i * 90f, 90f, true, p) }
    }
}

/** Tombol menu bergaya modern: ikon gambar + teks, bisa disorot (aktif). */
class MenuButton(ctx: Context, iconKind: Int, label: String, private val compact: Boolean = false) : LinearLayout(ctx) {
    private val icon = IconView(ctx, iconKind)
    private val tv = TextView(ctx)
    private var active = false
    private var accent = Color.rgb(64, 196, 255)
    var text: CharSequence
        get() = tv.text
        set(v) { tv.text = v }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        val pad = dp(if (compact) 8 else 11)
        setPadding(pad, dp(9), pad, dp(9))
        isClickable = true
        val isz = dp(if (compact) 16 else 19)
        addView(icon, LayoutParams(isz, isz))
        tv.apply { setTextColor(Color.WHITE); textSize = if (compact) 12f else 13f; text = label; maxLines = 2; setPadding(dp(8), 0, 0, 0) }
        addView(tv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        refresh()
    }

    private fun bg(c: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
        setColor(c); cornerRadius = dp(12).toFloat(); setStroke(dp(1), stroke)
    }

    private fun refresh() {
        val normal = if (active) Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.argb(255, 40, 52, 68)
        val line = if (active) accent else Color.argb(255, 62, 78, 98)
        val pressed = Color.argb(255, 70, 90, 116)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), bg(pressed, line))
            addState(intArrayOf(), bg(normal, line))
        }
        icon.tintTo(if (active) accent else Color.rgb(190, 205, 225))
    }

    fun setActive(on: Boolean, color: Int = Color.rgb(64, 196, 255)) { active = on; accent = color; refresh() }

    fun setCenter() { gravity = Gravity.CENTER }

    fun setKind(k: Int) { icon.kind = k; icon.invalidate() }
}

/** Lingkaran warna untuk memilih warna hint. */
class Swatch(ctx: Context, private val mode: Int) : View(ctx) {
    var selectedMode = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f
        val r = minOf(w, h) / 2f - 3f * resources.displayMetrics.density
        p.style = Paint.Style.FILL; p.shader = null
        when (mode) {
            Hint.RAINBOW -> { p.shader = Hint.rainbowShaderRect(cx - r, cy - r, 2 * r, 2 * r); c.drawCircle(cx, cy, r, p); p.shader = null }
            Hint.AUTO -> {
                val rect = RectF(cx - r, cy - r, cx + r, cy + r)
                p.color = Color.rgb(0, 230, 100); c.drawArc(rect, 90f, 120f, true, p)
                p.color = Color.rgb(255, 220, 0); c.drawArc(rect, 210f, 120f, true, p)
                p.color = Color.rgb(255, 40, 70); c.drawArc(rect, 330f, 120f, true, p)
            }
            else -> { p.color = Hint.swatchColor(mode); c.drawCircle(cx, cy, r, p) }
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * resources.displayMetrics.density; p.color = Color.argb(120, 0, 0, 0)
        c.drawCircle(cx, cy, r, p)
        if (selectedMode) {
            p.strokeWidth = 2.5f * resources.displayMetrics.density; p.color = Color.WHITE
            c.drawCircle(cx, cy, r + 2f * resources.displayMetrics.density, p)
            // centang
            p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 2.6f * resources.displayMetrics.density; p.color = Color.argb(230, 0, 0, 0)
            val k = r * 0.45f
            c.drawLine(cx - k, cy, cx - k * 0.3f, cy + k * 0.7f, p)
            c.drawLine(cx - k * 0.3f, cy + k * 0.7f, cx + k, cy - k * 0.6f, p)
        }
    }
}

/** Pratinjau kecil: papan mini dengan kotak langkah dan panah memakai warna hint terpilih. */
class HintPreview(ctx: Context) : View(ctx) {
    var mode = 0
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val n = 8
        val s = w / n
        val rows = (h / s).toInt().coerceAtLeast(1)
        p.style = Paint.Style.FILL; p.shader = null
        for (r in 0 until rows) for (f in 0 until n) {
            p.color = if ((r + f) % 2 == 0) Color.rgb(238, 238, 210) else Color.rgb(118, 150, 86)
            c.drawRect(f * s, r * s, (f + 1) * s, (r + 1) * s, p)
        }
        // kotak langkah (mode FAST)
        val bx = s * 1; val by = s * 0
        drawBox(c, bx, by, s, 0)
        drawBox(c, s * 4, s * (rows - 1), s, 0)
        // panah
        val a0x = bx + s / 2; val a0y = by + s / 2
        val a1x = s * 4 + s / 2; val a1y = s * (rows - 1) + s / 2
        drawArrow(c, a0x, a0y, a1x, a1y, s, 0)
        // panah kedua lebih kecil
        drawArrow(c, s * 6.5f, s * 0.5f, s * 6.5f, s * (rows - 1) + s / 2, s, 1)
    }

    private fun drawBox(c: Canvas, x: Float, y: Float, s: Float, q: Int) {
        val i = s * 0.07f
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.09f
        applyPaint(x, y, x + s, y + s, q)
        c.drawRect(x + i, y + i, x + s - i, y + s - i, p)
        p.shader = null
    }

    private fun applyPaint(x0: Float, y0: Float, x1: Float, y1: Float, q: Int) {
        val sh = Hint.shader(mode, x0, y0, x1, y1)
        if (sh != null) { p.shader = sh; p.color = Color.WHITE } else { p.shader = null; p.color = Hint.color(mode, q) }
        p.alpha = if (mode != Hint.AUTO && q > 0) 170 else 255
    }

    private fun drawArrow(c: Canvas, ax: Float, ay: Float, bx: Float, by: Float, sq: Float, q: Int) {
        val dx = bx - ax; val dy = by - ay
        val len = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 1f) return
        val ux = dx / len; val uy = dy / len
        val hl = sq * 0.5f
        val ex = bx - ux * hl; val ey = by - uy * hl
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = sq * 0.2f
        applyPaint(ax, ay, bx, by, q)
        c.drawLine(ax, ay, ex, ey, p)
        path.reset(); path.moveTo(bx, by); path.lineTo(ex - uy * sq * 0.3f, ey + ux * sq * 0.3f); path.lineTo(ex + uy * sq * 0.3f, ey - ux * sq * 0.3f); path.close()
        p.style = Paint.Style.FILL
        c.drawPath(path, p)
        p.shader = null
    }
}

/** ScrollView dengan tinggi maksimum supaya menu tidak keluar layar. */
class MaxHeightScroll(ctx: Context, private val maxH: () -> Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH(), MeasureSpec.AT_MOST))
    }
}

/** Baris slider: judul + nilai + SeekBar berwarna emas. */
class SliderRow(ctx: Context, title: String, private val min: Int, max: Int, init: Int,
                private val fmt: (Int) -> String, private val onChange: (Int) -> Unit) : LinearLayout(ctx) {
    private val valueTv = TextView(ctx)
    private val bar = SeekBar(ctx)

    init {
        orientation = VERTICAL
        val d = resources.displayMetrics.density
        setPadding(0, (6 * d).toInt(), 0, (2 * d).toInt())
        val top = LinearLayout(ctx).apply { orientation = HORIZONTAL }
        top.addView(TextView(ctx).apply { text = title; setTextColor(Color.rgb(200, 214, 232)); textSize = 12f }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        valueTv.setTextColor(Color.rgb(255, 206, 84)); valueTv.textSize = 12f; valueTv.typeface = Typeface.DEFAULT_BOLD
        valueTv.text = fmt(init)
        top.addView(valueTv)
        addView(top)
        bar.max = max - min; bar.progress = init - min
        bar.progressTintList = ColorStateList.valueOf(Color.rgb(255, 196, 60))
        bar.thumbTintList = ColorStateList.valueOf(Color.rgb(255, 214, 102))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) {
                valueTv.text = fmt(v + min)
                if (fromUser) onChange(v + min)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun set(v: Int) { bar.progress = v - min; valueTv.text = fmt(v) }
}
