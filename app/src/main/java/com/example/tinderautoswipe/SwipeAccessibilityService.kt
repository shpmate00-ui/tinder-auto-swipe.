
package com.example.tinderautoswipe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.atomic.AtomicBoolean

class SwipeAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)

    private var lastAction = 0L
    private var lastSignature: Int? = null

    private val pollInterval = 400L

    private val pollTask = object : Runnable {
        override fun run() {
            if (isEnabled() &&
                System.currentTimeMillis() - lastAction >= getInterval()
            ) {
                captureAndDecide()
            }

            handler.postDelayed(this, pollInterval)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollTask)
        super.onDestroy()
    }

    private fun isEnabled(): Boolean {
        return getSharedPreferences("settings", MODE_PRIVATE)
            .getBoolean("enabled", false)
    }

    private fun getSetting(key: String, default: Int): Int {
        return getSharedPreferences("settings", MODE_PRIVATE)
            .getInt(key, default)
    }

    private fun getInterval(): Long {
        return getSharedPreferences("settings", MODE_PRIVATE)
            .getInt("intervalMs", 1000)
            .toLong()
            .coerceAtLeast(1000L)
    }

    private fun captureAndDecide() {
        if (!busy.compareAndSet(false, true)) return

        try {
            takeScreenshot(
                0,
                mainExecutor,
                object : TakeScreenshotCallback {

                    override fun onSuccess(result: ScreenshotResult) {
                        var bitmap: Bitmap? = null

                        try {
                            bitmap = Bitmap.wrapHardwareBuffer(
                                result.hardwareBuffer,
                                result.colorSpace
                            )?.copy(Bitmap.Config.ARGB_8888, false)

                        } catch (_: Exception) {
                            lastAction = System.currentTimeMillis()
                            busy.set(false)
                        } finally {
                            result.hardwareBuffer.close()
                        }

                        if (bitmap == null) {
                            busy.set(false)
                            return
                        }

                        try {
                            if (!isEnabled()) {
                                busy.set(false)
                                return
                            }

                            val signature = screenSignature(bitmap)

                            if (signature == lastSignature) {
                                lastAction = System.currentTimeMillis()
                                busy.set(false)
                                return
                            }

                            val detected = hasWhiteRegion(bitmap)

                            lastSignature = signature

                            performSwipe(
                                detected,
                                bitmap.width,
                                bitmap.height
                            )

                        } catch (_: Exception) {
                            lastAction = System.currentTimeMillis()
                            busy.set(false)
                        } finally {
                            bitmap.recycle()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        lastAction = System.currentTimeMillis()
                        busy.set(false)
                    }
                }
            )
        } catch (_: Exception) {
            lastAction = System.currentTimeMillis()
            busy.set(false)
        }
    }

    private fun hasWhiteRegion(bitmap: Bitmap): Boolean {

        val width = bitmap.width
        val height = bitmap.height

        val sensitivity = getSetting("sensitivity", 50)
        val searchArea = getSetting("searchArea", 50)
        val tolerance = getSetting("shiftTolerance", 50)

        // Размер области поиска.
        val areaScale = 0.75f + searchArea / 100f * 0.70f

        // Допуск смещения области.
        val shift = tolerance / 100f

        val left = (width * maxOf(
            0f,
            0.02f - shift * 0.12f
        )).toInt()

        val right = (width * minOf(
            0.78f,
            0.02f + 0.48f * areaScale + shift * 0.12f
        )).toInt()

        val top = (height * maxOf(
            0.40f,
            0.55f - shift * 0.12f
        )).toInt()

        val bottom = (height * minOf(
            0.99f,
            0.94f + shift * 0.05f
        )).toInt()

        if (right <= left || bottom <= top) return false

        val step = maxOf(2, width / 320)

        val columns = 10
        val rows = 8

        val whiteCells = Array(rows) { IntArray(columns) }
        val totalCells = Array(rows) { IntArray(columns) }

        var totalWhite = 0
        var totalSamples = 0

        var y = top

        while (y < bottom) {
            var x = left

            while (x < right) {

                val col = ((x - left).toFloat() /
                    (right - left) * columns)
                    .toInt().coerceIn(0, columns - 1)

                val row = ((y - top).toFloat() /
                    (bottom - top) * rows)
                    .toInt().coerceIn(0, rows - 1)

                totalCells[row][col]++
                totalSamples++

                if (isWhite(bitmap.getPixel(x, y), sensitivity)) {
                    whiteCells[row][col]++
                    totalWhite++
                }

                x += step
            }

            y += step
        }

        if (totalSamples == 0) return false

        val whiteRatio = totalWhite.toFloat() / totalSamples

        val requiredRatio = 0.035f - sensitivity / 100f * 0.025f

        if (whiteRatio < requiredRatio) return false

        var activeCells = 0
        var strongestRatio = 0f

        for (row in 0 until rows) {
            for (col in 0 until columns) {

                val samples = totalCells[row][col]
                if (samples == 0) continue

                val ratio = whiteCells[row][col].toFloat() / samples

                if (ratio >= 0.10f) {
                    activeCells++
                }

                strongestRatio = maxOf(strongestRatio, ratio)
            }
        }

        return activeCells >= 2 && strongestRatio >= 0.12f
    }

    private fun isWhite(color: Int, sensitivity: Int): Boolean {

        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)

        val threshold = 235 - sensitivity * 0.20f

        return r >= threshold &&
            g >= threshold &&
            b >= threshold &&
            kotlin.math.abs(r - g) < 35 &&
            kotlin.math.abs(g - b) < 35
    }

    private fun screenSignature(bitmap: Bitmap): Int {

        var hash = 17

        val xStep = maxOf(1, bitmap.width / 24)
        val yStep = maxOf(1, bitmap.height / 32)

        for (y in bitmap.height / 8 until bitmap.height * 7 / 8 step yStep) {
            for (x in bitmap.width / 8 until bitmap.width * 7 / 8 step xStep) {

                val color = bitmap.getPixel(x, y)

                hash = hash * 31 +
                    (Color.red(color) / 32) * 9 +
                    (Color.green(color) / 32) * 3 +
                    Color.blue(color) / 32
            }
        }

        return hash
    }

    private fun performSwipe(
        right: Boolean,
        width: Int,
        height: Int
    ) {

        val duration = getSetting("swipeDuration", 350)
            .coerceIn(100, 1000)

        val startX = width * 0.50f
        val endX = if (right) width * 0.88f else width * 0.12f
        val y = height * 0.53f

        val path = Path().apply {
            moveTo(startX, y)
            lineTo(endX, y)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(
                GestureDescription.StrokeDescription(
                    path,
                    100,
                    duration.toLong()
                )
            )
            .build()

        val accepted = dispatchGesture(
            gesture,
            object : GestureResultCallback() {

                override fun onCompleted(
                    gestureDescription: GestureDescription?
                ) {
                    saveSwipeCount(right)
                    lastAction = System.currentTimeMillis()
                    busy.set(false)
                }

                override fun onCancelled(
                    gestureDescription: GestureDescription?
                ) {
                    lastAction = System.currentTimeMillis()
                    busy.set(false)
                }
            },
            null
        )

        if (!accepted) {
            lastAction = System.currentTimeMillis()
            busy.set(false)
        }
    }

    private fun saveSwipeCount(right: Boolean) {

        val prefs = getSharedPreferences("settings", MODE_PRIVATE)

        val key = if (right) {
            "swipeRightCount"
        } else {
            "swipeLeftCount"
        }

        val current = prefs.getInt(key, 0)

        prefs.edit()
            .putInt(key, current + 1)
            .apply()
    }
}
