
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

    private val busy = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())

    private var lastAction = 0L
    private var lastSignature: Int? = null

    private val pollIntervalMs = 300L

    private val pollTask = object : Runnable {
        override fun run() {
            if (isEnabled() && !busy.get()) {
                val interval = getInterval()
                if (System.currentTimeMillis() - lastAction >= interval) {
                    captureAndDecide()
                }
            }
            handler.postDelayed(this, pollIntervalMs)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Проверка выполняется автоматически через Handler.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(pollTask)
        super.onDestroy()
    }

    private fun isEnabled(): Boolean {
        return getSharedPreferences("settings", MODE_PRIVATE)
            .getBoolean("enabled", false)
    }

    private fun getInterval(): Long {
        return getSharedPreferences("settings", MODE_PRIVATE)
            .getLong("intervalMs", 1000L)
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

                            result.hardwareBuffer.close()

                            if (bitmap == null) {
                                busy.set(false)
                                return
                            }

                            val signature = screenSignature(bitmap)

                            if (signature == lastSignature) {
                                return
                            }

                            lastSignature = signature

                            val detected = hasWhiteRegion(bitmap)

                            performSwipe(
                                detected,
                                bitmap.width,
                                bitmap.height
                            )

                        } catch (_: Exception) {
                            busy.set(false)
                        } finally {
                            bitmap?.recycle()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        busy.set(false)
                    }
                }
            )
        } catch (_: Exception) {
            busy.set(false)
        }
    }

    // Анализируем только нижнюю левую область экрана.
    // Никакого OCR или чтения надписей здесь нет.
    private fun hasWhiteRegion(bitmap: Bitmap): Boolean {

        val width = bitmap.width
        val height = bitmap.height

        val left = (width * 0.02f).toInt()
        val right = (width * 0.58f).toInt()
        val top = (height * 0.48f).toInt()
        val bottom = (height * 0.92f).toInt()

        val step = maxOf(2, width / 360)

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

                if (isWhite(bitmap.getPixel(x, y))) {
                    whiteCells[row][col]++
                    totalWhite++
                }

                x += step
            }

            y += step
        }

        if (totalSamples == 0) return false

        val whiteRatio = totalWhite.toFloat() / totalSamples

        // Минимальная общая доля белого цвета.
        if (whiteRatio < 0.012f) return false

        var activeCells = 0
        var strongestCell = 0

        for (row in 0 until rows) {
            for (col in 0 until columns) {

                val samples = totalCells[row][col]
                if (samples == 0) continue

                val ratio = whiteCells[row][col].toFloat() / samples

                if (ratio >= 0.12f) {
                    activeCells++
                }

                strongestCell = maxOf(
                    strongestCell,
                    whiteCells[row][col]
                )
            }
        }

        // Белые пиксели должны образовывать заметную область,
        // а не быть одиночными точками.
        return activeCells >= 2 && strongestCell >= 8
    }

    private fun isWhite(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)

        return r >= 215 &&
            g >= 215 &&
            b >= 215 &&
            kotlin.math.abs(r - g) < 35 &&
            kotlin.math.abs(g - b) < 35
    }

    // Сравниваем экраны, чтобы не выполнять повторный свайп
    // на одном и том же изображении.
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
                    (Color.blue(color) / 32)
            }
        }

        return hash
    }

    private fun performSwipe(
        right: Boolean,
        width: Int,
        height: Int
    ) {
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
                    350
                )
            )
            .build()

        val accepted = dispatchGesture(
            gesture,
            object : GestureResultCallback() {

                override fun onCompleted(
                    gestureDescription: GestureDescription?
                ) {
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
            busy.set(false)
        }
    }
}
