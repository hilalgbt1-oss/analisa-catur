package com.catur.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.PointF
import android.view.accessibility.AccessibilityEvent

/** Layanan Aksesibilitas: hanya dipakai untuk mengetuk petak papan (jalankan otomatis / pencet bidak). */
class MoveService : AccessibilityService() {
    companion object {
        @Volatile var instance: MoveService? = null
        /** Paket aplikasi yang terakhir tampil di depan (dipakai bot Geometry Dash). */
        @Volatile var pkg: String? = null
        fun enabled() = instance != null

        /** Ketuk titik-titik berurutan (mis. petak asal lalu petak tujuan). gaps[i] = jeda setelah ketukan ke-i. */
        fun taps(pts: List<PointF>, gaps: List<Long>): Boolean {
            val s = instance ?: return false
            return try { s.doTaps(pts, gaps) } catch (_: Exception) { false }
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

    private fun doTaps(pts: List<PointF>, gaps: List<Long>): Boolean {
        val b = GestureDescription.Builder()
        var t = 0L
        for ((i, p) in pts.withIndex()) {
            val path = Path()
            path.moveTo(p.x, p.y)
            b.addStroke(GestureDescription.StrokeDescription(path, t, 40))
            t += 40 + gaps.getOrElse(i) { 60L }
        }
        return dispatchGesture(b.build(), null, null)
    }
}
