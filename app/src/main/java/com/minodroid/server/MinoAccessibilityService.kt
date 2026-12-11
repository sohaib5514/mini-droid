package com.minodroid.server

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.DisplayMetrics
import android.view.WindowManager

class MinoAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun sendTap(x: Float, y: Float): Boolean {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)

        val screenX = (x / 320f * metrics.widthPixels).coerceIn(0f, metrics.widthPixels.toFloat() - 1f)
        val screenY = (y / 240f * metrics.heightPixels).coerceIn(0f, metrics.heightPixels.toFloat() - 1f)

        val path = Path().apply {
            moveTo(screenX, screenY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile private var instance: MinoAccessibilityService? = null

        fun tap(x: Float, y: Float): Boolean {
            return instance?.sendTap(x, y) ?: false
        }
    }
}
