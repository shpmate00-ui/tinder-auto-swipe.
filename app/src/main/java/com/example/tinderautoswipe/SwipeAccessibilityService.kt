
package com.example.tinderautoswipe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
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
    private val ocrExecutor = Executors.newSingleThreadExecutor()
    private var tessBaseAPI: TessBaseAPI? = null

    private val overlayManager by lazy {
        getSystemService(WINDOW_SERVICE) as WindowManager
    }

    private var lastAction = 0L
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(pollTask)
        removeSelectionOverlay()
        ocrExecutor.execute {
            try { tessBaseAPI?.recycle() } catch (_: Exception) {}
            tessBaseAPI = null
        }
        ocrExecutor.shutdown()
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
            canvas.drawText("Выдели зону поиска текста", 30f, 100f, paint)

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

        if (!prefs().getBoolean("zoneSelected", false)) {
            lastAction = System.currentTimeMillis()
            busy.set(false)
            return
        }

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
                            finishWithoutSwipe()
                            return
                        }

                        try {
                            if (!isEnabled()) {
                                bitmap.recycle()
                                finishWithoutSwipe()
                                return
                            }

                            val crop = cropSelectedZone(bitmap)
                            bitmap.recycle()
                            if (crop == null) {
                                finishWithoutSwipe()
                                return
                            }

                            ocrExecutor.execute {
                                try {
                                    val recognizedText = recognizeRussianText(crop)
                                    crop.recycle()
                                    val normalized = recognizedText
                                        .lowercase(java.util.Locale.ROOT)
                                        .replace('ё', 'е')
                                        .replace(Regex("\\s+"), " ")

                                    val hasTargetLabel = listOf("не", "ед", "да", "ав", "вн", "но", "ак", "кт", "ти", "ив", "ны", "ые").any { normalized.contains(it) }

                                    handler.post {
                                        android.widget.Toast.makeText(this@SwipeAccessibilityService, "OCR: " + recognizedText.take(180), android.widget.Toast.LENGTH_LONG).show()
                                        if (isEnabled()) {
                                            performSwipe(
                                                hasTargetLabel,
                                                resources.displayMetrics.widthPixels,
                                                resources.displayMetrics.heightPixels
                                            )
                                        } else {
                                            finishWithoutSwipe()
                                        }
                                    }
                                } catch (_: Exception) {
                                    try { crop.recycle() } catch (_: Exception) {}
                                    handler.post { if (isEnabled()) performSwipe(true, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) else finishWithoutSwipe() }
                                }
                            }
                        } catch (_: Exception) {
                            try { bitmap.recycle() } catch (_: Exception) {}
                            finishWithoutSwipe()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        finishWithoutSwipe()
                    }
                }
            )
        } catch (_: Exception) {
            finishWithoutSwipe()
        }
    }

    private fun cropSelectedZone(bitmap: Bitmap): Bitmap? {
        val settings = prefs()
        if (!settings.getBoolean("zoneSelected", false)) return null

        val width = bitmap.width
        val height = bitmap.height
        val left = (settings.getFloat("zoneLeft", 0f) * width).toInt().coerceIn(0, width - 1)
        val right = (settings.getFloat("zoneRight", 1f) * width).toInt().coerceIn(left + 1, width)
        val top = (settings.getFloat("zoneTop", 0f) * height).toInt().coerceIn(0, height - 1)
        val bottom = (settings.getFloat("zoneBottom", 1f) * height).toInt().coerceIn(top + 1, height)

        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    private fun recognizeRussianText(bitmap: Bitmap): String {
        val tess = tessBaseAPI ?: run {
            val tessdataDir = File(filesDir, "tesseract/tessdata")
            if (!tessdataDir.exists()) tessdataDir.mkdirs()
            val trainedData = File(tessdataDir, "rus.traineddata")
            if (!trainedData.exists() || trainedData.length() < 100_000L) {
                assets.open("rus.traineddata").use { input ->
                    FileOutputStream(trainedData).use { output -> input.copyTo(output) }
                }
            }
            val created = TessBaseAPI()
            if (!created.init(File(filesDir, "tesseract").absolutePath, "rus")) {
                created.recycle()
                throw IllegalStateException("Не удалось загрузить русскую OCR-модель")
            }
            tessBaseAPI = created
            created
        }

        tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_LINE)
        val scaledBitmap = Bitmap.createScaledBitmap(bitmap, bitmap.width * 3, bitmap.height * 3, true)
        return try {
            tess.setImage(scaledBitmap)
            tess.getUTF8Text() ?: ""
        } finally {
            scaledBitmap.recycle()
        }
    }

    private fun finishWithoutSwipe() {
        lastAction = System.currentTimeMillis()
        busy.set(false)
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
