
package com.example.tinderautoswipe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class SwipeAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)

    private val overlayManager by lazy {
        getSystemService(WINDOW_SERVICE) as WindowManager
    }

    private var lastAction = 0L
    private var lastSignature: Int? = null
    private var selectionView: SelectionView? = null

    private val pollTask = object : Runnable {
        override fun run() {
            try {
                if (isSelectionRequested()) {
                    showSelectionOverlay()
                } else if (
                    isEnabled() &&
                    selectionView == null &&
                    !busy.get() &&
                    System.currentTimeMillis() - lastAction >= getInterval()
                ) {
                    captureAndDecide()
                }
            } catch (_: Exception) {
                busy.set(false)
            }

            handler.postDelayed(this, 400L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Содержимое экрана не анализируется через текст или элементы интерфейса.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(pollTask)
        removeSelectionOverlay()
        super.onDestroy()
    }

    private fun prefs() =
        getSharedPreferences("settings", MODE_PRIVATE)

    private fun isEnabled() =
        prefs().getBoolean("enabled", false)

    private fun isSelectionRequested() =
        prefs().getBoolean("selectionRequested", false)

    private fun getInterval(): Long =
        prefs().getInt("intervalMs", 1000).coerceAtLeast(1000).toLong()

    private fun getSetting(key: String, default: Int): Int =
        prefs().getInt(key, default)

    private fun showSelectionOverlay() {
        if (selectionView != null) return

        prefs().edit().putBoolean("enabled", false).apply()

        val view = SelectionView()

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        try {
            selectionView = view
            overlayManager.addView(view, params)
        } catch (_: Exception) {
            selectionView = null
            prefs().edit()
                .putBoolean("selectionRequested", false)
                .apply()
        }
    }

    private fun removeSelectionOverlay() {
        val view = selectionView ?: return

        try {
            overlayManager.removeView(view)
        } catch (_: Exception) {
        }

        selectionView = null
    }

    private inner class SelectionView :
        View(this@SwipeAccessibilityService) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private var startX = 0f
        private var startY = 0f
        private var endX = 0f
        private var endY = 0f
        private var drawing = false

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            canvas.drawColor(0x66000000)

            paint.color = Color.WHITE
            paint.textSize = 42f
            paint.style = Paint.Style.FILL
            canvas.drawText(
                "Выдели зону белой плашки",
                30f,
                100f,
                paint
            )

            paint.textSize = 30f
            canvas.drawText(
                "Протяни палец от одного угла к другому",
                30f,
                150f,
                paint
            )

            if (drawing) {
                val rect = RectF(
                    min(startX, endX),
                    min(startY, endY),
                    max(startX, endX),
                    max(startY, endY)
                )

                paint.color = 0x55FFFFFF
                paint.style = Paint.Style.FILL
                canvas.drawRect(rect, paint)

                paint.color = Color.GREEN
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 5f
                canvas.drawRect(rect, paint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    endX = startX
                    endY = startY
                    drawing = true
                    invalidate()
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    endX = event.x
                    endY = event.y
                    invalidate()
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    endX = event.x
                    endY = event.y
                    drawing = false

                    val viewWidth = width.toFloat().coerceAtLeast(1f)
                    val viewHeight = height.toFloat().coerceAtLeast(1f)

                    val left = min(startX, endX) / viewWidth
                    val right = max(startX, endX) / viewWidth
                    val top = min(startY, endY) / viewHeight
                    val bottom = max(startY, endY) / viewHeight

                    if (right - left >= 0.02f &&
                        bottom - top >= 0.02f
                    ) {
                        prefs().edit()
                            .putFloat("zoneLeft", left)
                            .putFloat("zoneRight", right)
                            .putFloat("zoneTop", top)
                            .putFloat("zoneBottom", bottom)
                            .putBoolean("zoneSelected", true)
                            .putBoolean("selectionRequested", false)
                            .putBoolean("enabled", true)
                            .apply()

                        removeSelectionOverlay()
                    }

                    invalidate()
                    return true
                }
            }

            return true
        }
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
                        } finally {
                            result.hardwareBuffer.close()
                        }

                        if (bitmap == null) {
                            lastAction = System.currentTimeMillis()
                            busy.set(false)
                            return
                        }

                        try {
                            if (!isEnabled()) {
                                lastAction = System.currentTimeMillis()
                                busy.set(false)
                                return
                            }

                            val signature = screenSignature(bitmap)

                            if (signature == lastSignature) {
                                lastAction = System.currentTimeMillis()
                                busy.set(false)
                                return
                            }

                            lastSignature = signature

                            val whiteDetected = hasWhiteRegion(bitmap)

                            performSwipe(
                                whiteDetected,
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
        val settings = prefs()

        val width = bitmap.width
        val height = bitmap.height

        val selected = settings.getBoolean("zoneSelected", false)

        val left = if (selected) {
            (settings.getFloat("zoneLeft", 0f) * width).toInt()
        } else {
            (width * 0.02f).toInt()
        }

        val right = if (selected) {
            (settings.getFloat("zoneRight", 0.5f) * width).toInt()
        } else {
            (width * 0.55f).toInt()
        }

        val top = if (selected) {
            (settings.getFloat("zoneTop", 0.5f) * height).toInt()
        } else {
            (height * 0.48f).toInt()
        }

        val bottom = if (selected) {
            (settings.getFloat("zoneBottom", 0.8f) * height).toInt()
        } else {
            (height * 0.90f).toInt()
        }

        val l = left.coerceIn(0, width - 1)
        val r = right.coerceIn(l + 1, width)
        val t = top.coerceIn(0, height - 1)
        val b = bottom.coerceIn(t + 1, height)

        val sensitivity = getSetting("sensitivity", 50)
        val threshold = 245f - sensitivity * 0.25f
        val requiredRatio = 0.15f - sensitivity * 0.001f

        val step = max(2, width / 250)

        var whitePixels = 0
        var totalPixels = 0

        var y = t
        while (y < b) {
            var x = l

            while (x < r) {
                val color = bitmap.getPixel(x, y)

                val red = Color.red(color)
                val green = Color.green(color)
                val blue = Color.blue(color)

                if (
                    red >= threshold &&
                    green >= threshold &&
                    blue >= threshold &&
                    abs(red - green) < 35 &&
                    abs(green - blue) < 35
                ) {
                    whitePixels++
                }

                totalPixels++
                x += step
            }

            y += step
        }

        return totalPixels > 0 &&
            whitePixels.toFloat() / totalPixels >= requiredRatio
    }

    private fun screenSignature(bitmap: Bitmap): Int {
        var hash = 17

        val xStep = max(1, bitmap.width / 24)
        val yStep = max(1, bitmap.height / 32)

        for (y in bitmap.height / 8 until bitmap.height * 7 / 8 step yStep) {
            for (x in bitmap.width / 8 until bitmap.width * 7 / 8 step xStep) {
                val color = bitmap.getPixel(x, y)

                hash = hash * 31 +
                    Color.red(color) / 32 * 9 +
                    Color.green(color) / 32 * 3 +
                    Color.blue(color) / 32
            }
        }

        return hash
    }

    private fun performSwipe(
        swipeRight: Boolean,
        width: Int,
        height: Int
    ) {
        val duration = getSetting(
            "swipeDuration",
            350
        ).coerceIn(100, 1000)

        val startX = if (swipeRight) {
            width * 0.08f
        } else {
            width * 0.92f
        }

        val endX = if (swipeRight) {
            width * 0.92f
        } else {
            width * 0.08f
        }

        val y = height * 0.50f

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
                    saveSwipeCount(swipeRight)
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

    private fun saveSwipeCount(swipeRight: Boolean) {
        val key = if (swipeRight) {
            "swipeRightCount"
        } else {
            "swipeLeftCount"
        }

        prefs().edit()
            .putInt(key, prefs().getInt(key, 0) + 1)
            .apply()
    }
}
