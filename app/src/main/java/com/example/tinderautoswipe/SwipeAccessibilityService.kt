package com.example.tinderautoswipe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicBoolean

class SwipeAccessibilityService : AccessibilityService() {
    private val busy = AtomicBoolean(false)
    private var lastAction = 0L
    private var lastSignature = 0
    private val minIntervalMs = 3000L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isEnabled() || !isTinderForeground() || busy.get()) return
        if (System.currentTimeMillis() - lastAction < minIntervalMs) return
        if (Build.VERSION.SDK_INT >= 30) captureAndDecide()
    }

    override fun onInterrupt() {}

    private fun isEnabled(): Boolean =
        getSharedPreferences("settings", MODE_PRIVATE).getBoolean("enabled", false)

    private fun isTinderForeground(): Boolean {
        val root: AccessibilityNodeInfo = rootInActiveWindow ?: return false
        return root.packageName?.toString() == "com.tinder"
    }

    private fun captureAndDecide() {
        if (!busy.compareAndSet(false, true)) return
        takeScreenshot(0, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                var bmp: Bitmap? = null
                try {
                    bmp = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        ?.copy(Bitmap.Config.ARGB_8888, false)
                    result.hardwareBuffer.close()
                    if (bmp == null) { busy.set(false); return }
                    val signature = coarseSignature(bmp)
                    if (signature == lastSignature) { bmp.recycle(); busy.set(false); return }
                    lastSignature = signature

                    // Heuristic only: look for clusters of bright/near-white pixels
                    // in the left half of the profile photo area. No text language is read.
                    val hasWhiteWriting = hasWhiteTextLikeClusters(bmp)
                    performSwipe(hasWhiteWriting, bmp.width, bmp.height)
                } catch (_: Exception) {
                    // Fail safe: if screenshot processing fails, do not swipe.
                } finally {
                    bmp?.recycle()
                    busy.set(false)
                }
            }
            override fun onFailure(errorCode: Int) { busy.set(false) }
        })
    }

    private fun coarseSignature(b: Bitmap): Int {
        var hash = 17
        val xStep = maxOf(1, b.width / 24)
        val yStep = maxOf(1, b.height / 32)
        for (y in b.height / 8 until b.height * 7 / 8 step yStep) {
            for (x in b.width / 8 until b.width * 7 / 8 step xStep) {
                val c = b.getPixel(x, y)
                hash = hash * 31 + ((Color.red(c) / 32) shl 2) +
                    ((Color.green(c) / 32) shl 1) + (Color.blue(c) / 32)
            }
        }
        return hash
    }

    private fun isNearWhite(c: Int): Boolean {
        val r = Color.red(c); val g = Color.green(c); val bl = Color.blue(c)
        return r >= 215 && g >= 215 && bl >= 215 &&
            kotlin.math.abs(r - g) < 35 && kotlin.math.abs(g - bl) < 35
    }

    private fun hasWhiteTextLikeClusters(b: Bitmap): Boolean {
        // Search only left-side portion where the Tinder badge is expected.
        val left = (b.width * 0.04f).toInt()
        val right = (b.width * 0.47f).toInt()
        val top = (b.height * 0.12f).toInt()
        val bottom = (b.height * 0.72f).toInt()
        val cell = maxOf(2, b.width / 220)
        val rowCounts = IntArray((bottom - top) / cell + 1)
        val colCounts = IntArray((right - left) / cell + 1)
        var whiteCount = 0
        var minX = right; var maxX = left; var minY = bottom; var maxY = top

        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                if (isNearWhite(b.getPixel(x, y))) {
                    whiteCount++
                    val ri = (y - top) / cell
                    val ci = (x - left) / cell
                    rowCounts[ri]++
                    colCounts[ci]++
                    minX = minOf(minX, x); maxX = maxOf(maxX, x)
                    minY = minOf(minY, y); maxY = maxOf(maxY, y)
                }
                x += cell
            }
            y += cell
        }
        if (whiteCount < 18 || maxX <= minX || maxY <= minY) return false

        val activeRows = rowCounts.count { it >= 2 }
        val activeCols = colCounts.count { it >= 2 }
        val boxWidth = maxX - minX
        val boxHeight = maxY - minY

        // Text tends to form multiple short horizontal strokes and occupy
        // a wider-than-tall compact region. This is a visual heuristic,
        // not reliable semantic OCR.
        return activeRows >= 3 && activeCols >= 4 &&
            boxWidth >= b.width * 0.045f &&
            boxWidth <= b.width * 0.42f &&
            boxHeight <= b.height * 0.16f
    }

    private fun performSwipe(right: Boolean, width: Int, height: Int) {
        val xStart = width * 0.50f
        val xEnd = if (right) width * 0.88f else width * 0.12f
        val y = height * 0.53f
        val path = Path().apply { moveTo(xStart, y); lineTo(xEnd, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 100, 350))
            .build()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                lastAction = System.currentTimeMillis()
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                lastAction = System.currentTimeMillis()
            }
        }, null)
    }
}
