
package com.example.tinderautoswipe

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("settings", MODE_PRIVATE)
    }

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var statusText: TextView
    private lateinit var rightCountText: TextView
    private lateinit var leftCountText: TextView
    private lateinit var zoneText: TextView

    private val refreshTask = object : Runnable {
        override fun run() {
            if (::statusText.isInitialized) {
                updateStatus()
                updateStats()
                updateZoneStatus()
            }
            handler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundColor(Color.WHITE)
        }

        val title = makeText("AUTO SWIPE", 26f)
        title.gravity = Gravity.CENTER
        root.addView(title, matchWidth())

        statusText = makeText("", 18f)
        root.addView(statusText, marginParams())

        root.addView(makeButton("ВКЛЮЧИТЬ СЛУЖБУ ДОСТУПНОСТИ") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, marginParams())

        root.addView(makeButton("ВЫБРАТЬ ЗОНУ ПОИСКА") {
            prefs.edit()
                .putBoolean("selectionRequested", true)
                .putBoolean("enabled", false)
                .apply()

            updateStatus()
            updateZoneStatus()
        }, marginParams())

        root.addView(makeButton("СБРОСИТЬ ВЫБРАННУЮ ЗОНУ") {
            prefs.edit()
                .putBoolean("zoneSelected", false)
                .putBoolean("selectionRequested", false)
                .putBoolean("enabled", false)
                .apply()

            updateZoneStatus()
            updateStatus()
        }, marginParams())

        zoneText = makeText("", 16f)
        root.addView(zoneText, marginParams())

        root.addView(makeButton("СТАРТ") {
            prefs.edit().putBoolean("enabled", true).apply()
            updateStatus()
        }, marginParams())

        root.addView(makeButton("ПАУЗА") {
            prefs.edit().putBoolean("enabled", false).apply()
            updateStatus()
        }, marginParams())

        root.addView(makeText("НАСТРОЙКИ", 20f), marginParams())

        root.addView(makeText("Поиск текста: «Недавно активные» / «Новый пользователь»", 15f), marginParams())
        addSlider(root, "Длительность свайпа (мс)", "swipeDuration", 100, 1000, 350)
        addSlider(root, "Пауза между проверками (мс)", "intervalMs", 1000, 5000, 1000)

        root.addView(makeText("СТАТИСТИКА", 20f), marginParams())

        rightCountText = makeText("", 17f)
        leftCountText = makeText("", 17f)

        root.addView(rightCountText, marginParams())
        root.addView(leftCountText, marginParams())

        root.addView(makeButton("СБРОСИТЬ СТАТИСТИКУ") {
            prefs.edit()
                .putInt("swipeRightCount", 0)
                .putInt("swipeLeftCount", 0)
                .apply()
            updateStats()
        }, marginParams())

        val scroll = android.widget.ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        updateStatus()
        updateStats()
        updateZoneStatus()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refreshTask)
        handler.post(refreshTask)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshTask)
        super.onPause()
    }

    private fun addSlider(
        parent: LinearLayout,
        label: String,
        key: String,
        min: Int,
        max: Int,
        default: Int
    ) {
        val current = prefs.getInt(key, default).coerceIn(min, max)

        val valueText = makeText("$label: $current", 15f)
        parent.addView(valueText, marginParams())

        val seek = SeekBar(this).apply {
            this.max = max - min
            progress = current - min
        }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(
                seekBar: SeekBar?,
                progress: Int,
                fromUser: Boolean
            ) {
                val value = progress + min
                valueText.text = "$label: $value"
                prefs.edit().putInt(key, value).apply()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        parent.addView(seek, marginParams())
    }

    private fun updateStatus() {
        if (!::statusText.isInitialized) return

        val enabled = prefs.getBoolean("enabled", false)
        val selecting = prefs.getBoolean("selectionRequested", false)

        statusText.text = when {
            selecting -> "Статус: ожидание выбора зоны"
            enabled -> "Статус: работает"
            else -> "Статус: остановлено"
        }
    }

    private fun updateStats() {
        if (!::rightCountText.isInitialized) return

        rightCountText.text =
            "Свайпы вправо: ${prefs.getInt("swipeRightCount", 0)}"

        leftCountText.text =
            "Свайпы влево: ${prefs.getInt("swipeLeftCount", 0)}"
    }

    private fun updateZoneStatus() {
        if (!::zoneText.isInitialized) return

        zoneText.text = when {
            prefs.getBoolean("selectionRequested", false) ->
                "Зона: ожидает выбора"
            prefs.getBoolean("zoneSelected", false) ->
                "Зона: выбрана"
            else ->
                "Зона: стандартная"
        }
    }

    private fun makeText(value: String, size: Float): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(Color.BLACK)
        }
    }

    private fun makeButton(
        label: String,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
    }

    private fun matchWidth() =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

    private fun marginParams() =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(0, 8, 0, 8)
        }
}
