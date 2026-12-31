package com.adnan.voiceshorts

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent

class GestureService : AccessibilityService() {
    companion object {
        @Volatile var instance: GestureService? = null
        private val apps = setOf(
            "com.facebook.katana", "com.facebook.lite", "com.instagram.android",
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.google.android.youtube"
        )
    }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun perform(command: String) {
        // Only touch the screen when one of the video apps is in front
        val window = rootInActiveWindow ?: return
        if (window.packageName?.toString() !in apps) return
        val area = Rect().also { window.getBoundsInScreen(it) }
        val x = area.exactCenterX()
        val y = area.exactCenterY()
        val high = area.top + area.height() * 0.25f
        val low = area.top + area.height() * 0.75f
        when (command) {
            "next video" -> gesture(stroke(x, low, x, high, 0, 250))
            "previous video" -> gesture(stroke(x, high, x, low, 0, 250))
            "pause video", "play video" -> gesture(stroke(x, y, x, y, 0, 50))
            "like video" -> gesture(stroke(x, y, x, y, 0, 50), stroke(x, y, x, y, 150, 50))
        }
    }

    private fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, start: Long, length: Long) =
        GestureDescription.StrokeDescription(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, start, length)

    private fun gesture(vararg strokes: GestureDescription.StrokeDescription) {
        val builder = GestureDescription.Builder()
        strokes.forEach { builder.addStroke(it) }
        dispatchGesture(builder.build(), null, null)
    }
}
