package com.catur.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.view.Display
import android.graphics.PointF
import android.view.accessibility.AccessibilityEvent

/** Layanan Aksesibilitas: hanya dipakai untuk mengetuk petak papan (jalankan otomatis / pencet bidak). */
class MoveService : AccessibilityService() {
    companion object {
        @Volatile var instance: MoveService? = null
        /** Paket aplikasi yang terakhir tampil di depan (dipakai bot Geometry Dash). */
        @Volatile var pkg: String? = null
        fun enabled() = instance != null

        /** Tangkapan layar lewat Aksesibilitas (Android 11+): tidak bentrok dengan perekam layar. */
        fun shot(done: (Bitmap?) -> Unit): Boolean {
            val s = instance ?: return false
            if (Build.VERSION.SDK_INT < 30) return false
            return try {
                s.takeScreenshot(Display.DEFAULT_DISPLAY, s.mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(r: ScreenshotResult) {
                        val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                        val bm = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle(); r.hardwareBuffer.close()
                        done(bm)
                    }
                    override fun onFailure(errorCode: Int) { done(null) }
                })
                true
            } catch (_: Exception) { false }
        }

        /** Ketuk titik-titik berurutan (mis. petak asal lalu petak tujuan). gaps[i] = jeda setelah ketukan ke-i. */
        /** Satu ketukan singkat (8 ms) tanpa jeda: untuk bot yang butuh reaksi secepat mungkin. */
        fun quickTap(x: Float, y: Float): Boolean {
            val s = instance ?: return false
            return try {
                val path = Path(); path.moveTo(x, y)
                s.dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 8)).build(), null, null)
            } catch (_: Exception) { false }
        }

        fun taps(pts: List<PointF>, gaps: List<Long>, dur: Long = 40): Boolean {
            val s = instance ?: return false
            return try { s.doTaps(pts, gaps, dur) } catch (_: Exception) { false }
        }
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val p = event.packageName?.toString() ?: return
            if (p != packageName && p != "com.android.systemui" && !p.contains("inputmethod")) pkg = p
        }
    }
    override fun onInterrupt() {}

    private fun doTaps(pts: List<PointF>, gaps: List<Long>, dur: Long): Boolean {
        val b = GestureDescription.Builder()
        var t = 0L
        for ((i, p) in pts.withIndex()) {
            val path = Path()
            path.moveTo(p.x, p.y)
            b.addStroke(GestureDescription.StrokeDescription(path, t, dur))
            t += dur + gaps.getOrElse(i) { 60L }
        }
        return dispatchGesture(b.build(), null, null)
    }
}
