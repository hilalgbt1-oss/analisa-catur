package com.catur.overlay

import android.content.Context
import android.graphics.Color
import kotlin.math.exp
import kotlin.math.roundToInt

/** Pengaturan penanda langkah (disimpan di Prefs, dibaca overlay dan pratinjau). */
class StyleCfg(
    val shape: Int,
    val count: Int,
    val scale: Int,
    val opacity: Int,
    val colorMode: Int,
    val colors: IntArray,
    val single: Int,
    val showPct: Boolean,
    val pctFollow: Boolean,
    val pctColor: Int,
) {
    /** Format untuk Native.nRenderHints. */
    fun toNative(): IntArray = intArrayOf(
        shape, scale, opacity, colorMode,
        if (colorMode == 1) single else colors[0], colors[1], colors[2],
        if (showPct) 1 else 0, if (pctFollow) 1 else 0, pctColor,
    )
}

object HintStyle {
    val shapeNames = listOf("Lurus", "Melengkung", "Ramping", "Tebal", "Kotak", "Kotak isi", "Lingkaran")
    val shapeInfo = listOf(
        "Panah lurus klasik dengan kepala segitiga.",
        "Panah membelok halus. Langkah kuda jadi terlihat jelas.",
        "Garis tipis dan ringan, hampir tidak menutupi bidak.",
        "Panah tebal, paling mudah dilihat dari jauh.",
        "Petak asal berbingkai, petak tujuan terisi warna.",
        "Petak asal dan tujuan diwarnai lembut tanpa garis.",
        "Cincin di petak tujuan dan titik di petak asal.",
    )
    val modeNames = listOf("Per peringkat", "Satu warna", "Pelangi")
    val rankNames = listOf("Terbaik", "Bagus", "Kurang bagus")
    val rankInfo = listOf(
        "Langkah dengan peluang menang paling tinggi menurut mesin.",
        "Alternatif yang masih kuat dan layak dimainkan.",
        "Alternatif yang lebih lemah. Pakai hanya bila perlu.",
    )

    val TRAFFIC = intArrayOf(0xFF00E664.toInt(), 0xFFFFDC00.toInt(), 0xFFFF2846.toInt())
    const val DEFAULT_SINGLE = 0xFF3D8BFF.toInt()

    val palette = intArrayOf(
        0xFFFF2846.toInt(), 0xFFFF6B5A.toInt(), 0xFFFF8C14.toInt(), 0xFFFFB800.toInt(), 0xFFFFDC00.toInt(), 0xFFB5E61D.toInt(), 0xFF00E664.toInt(),
        0xFF2EE6C8.toInt(), 0xFF00C8FF.toInt(), 0xFF3D8BFF.toInt(), 0xFF2F5BFF.toInt(), 0xFF5B4BFF.toInt(), 0xFFAA64FF.toInt(), 0xFFE040FB.toInt(),
        0xFFFF50AA.toInt(), 0xFFFFFFFF.toInt(), 0xFFC7D2E5.toInt(), 0xFF8896AD.toInt(), 0xFF111827.toInt(),
    )

    const val K_SHAPE = "hs_shape"
    const val K_COUNT = "hs_count"
    const val K_SCALE = "hs_scale"
    const val K_OP = "hs_op"
    const val K_CMODE = "hs_cmode"
    const val K_C0 = "hs_c0"
    const val K_C1 = "hs_c1"
    const val K_C2 = "hs_c2"
    const val K_SINGLE = "hs_single"
    const val K_PCT = "hs_pct"
    const val K_PFOLLOW = "hs_pfollow"
    const val K_PCOLOR = "hs_pcolor"

    fun defaults() = StyleCfg(0, 3, 100, 95, 0, TRAFFIC.copyOf(), DEFAULT_SINGLE, false, true, Color.WHITE)

    fun load(c: Context): StyleCfg = StyleCfg(
        shape = Prefs.getInt(c, K_SHAPE, 0).coerceIn(0, shapeNames.size - 1),
        count = Prefs.getInt(c, K_COUNT, 3).coerceIn(1, 3),
        scale = Prefs.getInt(c, K_SCALE, 100).coerceIn(50, 150),
        opacity = Prefs.getInt(c, K_OP, 95).coerceIn(20, 100),
        colorMode = Prefs.getInt(c, K_CMODE, 0).coerceIn(0, 2),
        colors = intArrayOf(Prefs.getInt(c, K_C0, TRAFFIC[0]), Prefs.getInt(c, K_C1, TRAFFIC[1]), Prefs.getInt(c, K_C2, TRAFFIC[2])),
        single = Prefs.getInt(c, K_SINGLE, DEFAULT_SINGLE),
        showPct = Prefs.getInt(c, K_PCT, 0) == 1,
        pctFollow = Prefs.getInt(c, K_PFOLLOW, 1) == 1,
        pctColor = Prefs.getInt(c, K_PCOLOR, Color.WHITE),
    )

    /** Peluang menang (0..100) untuk pemain yang jalan, dari skor centipawn (rumus Lichess). Mat = 100 / 0. */
    fun winPct(cp: Int): Int {
        if (cp >= 9000) return 100
        if (cp <= -9000) return 0
        val w = 50.0 + 50.0 * (2.0 / (1.0 + exp(-0.00368208 * cp)) - 1.0)
        return w.roundToInt().coerceIn(0, 100)
    }
}

/** Pilihan ikon float. 0 = gambar bawaan, 1 = kuda vektor, 2.. = emoji, CUSTOM = foto sendiri. */
object FloatIcons {
    const val PAWN = 0
    const val KNIGHT = 1
    const val EMOJI0 = 2
    const val CUSTOM = 100
    val emoji = listOf("\u265E", "\u265F", "\u265A", "\uD83D\uDC51", "\u26A1", "\uD83D\uDD25", "\uD83C\uDFAF", "\uD83E\uDDE0")
    const val K_ICON = "fi"
    const val K_SIZE = "fi_size"
    const val K_REV = "fi_rev"
    const val K_OP = "fi_op"
    fun alpha(c: Context) = Prefs.getInt(c, K_OP, 100).coerceIn(15, 100) / 100f
    fun current(c: Context) = Prefs.getInt(c, K_ICON, PAWN)
    fun sizeDp(c: Context) = Prefs.getInt(c, K_SIZE, 58).coerceIn(40, 90)
}
