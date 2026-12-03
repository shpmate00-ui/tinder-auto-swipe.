package com.example.tinderautoswipe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("settings", MODE_PRIVATE)
    }

    private lateinit var status: TextView
    private lateinit var stats: TextView

    private val labels = mutableMapOf<String, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundColor(Color.rgb(248, 248, 248))
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val title = TextView(this).apply {
            text = "AUTO SWIPE"
            textSize = 27f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 20)
        }

        status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
            text = "Автоматизация остановлена"
        }

        val start = makeButton("ЗАПУСТИТЬ") {
            prefs.edit().putBoolean("enabled", true).apply()
            updateStatus()
        }

        val stop = makeButton("ПАУЗА / ОСТАНОВИТЬ") {
            prefs.edit().putBoolean("enabled", false).apply()
            updateStatus()
        }

        val accessibility = makeButton("СЛУЖБА СПЕЦИАЛЬНЫХ ВОЗМОЖНОСТЕЙ") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        val settingsTitle = sectionTitle("НАСТРОЙКИ АНАЛИЗА")

        val sensitivity = addSlider(
            content,
            "Чувствительность белого цвета",
            "sensitivity",
            0,
            100,
            50,
            "%"
        )

        val searchArea = addSlider(
            content,
            "Размер области поиска",
            "searchArea",
            0,
            100,
            50,
            "%"
        )

        val shift = addSlider(
            content,
            "Допуск смещения области",
            "shiftTolerance",
            0,
            100,
            50,
            "%"
        )

        val speed = addSlider(
            content,
            "Длительность свайпа",
            "swipeDuration",
            100,
            1000,
            350,
            " мс"
        )

        val delay = addSlider(
            content,
            "Задержка между свайпами",
            "intervalMs",
            1000,
            5000,
            1000,
            " мс"
        )

        val statsTitle = sectionTitle("СТАТИСТИКА")

        stats = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.BLACK)
            setPadding(12, 12, 12, 12)
        }

        val reset = makeButton("СБРОСИТЬ СТАТИСТИКУ") {
            prefs.edit()
                .putInt("swipeRightCount", 0)
                .putInt("swipeLeftCount", 0)
                .apply()
            updateStats()
        }

        content.addView(title)
        content.addView(status)
        content.addView(start)
        content.addView(stop)
        content.addView(accessibility)
        content.addView(settingsTitle)
        content.addView(sensitivity)
        content.addView(searchArea)
        content.addView(shift)
        content.addView(speed)
        content.addView(delay)
        content.addView(statsTitle)
        content.addView(stats)
        content.addView(reset)

        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        updateStatus()
        updateStats()
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 19f
            setTextColor(Color.BLACK)
            setPadding(4, 24, 4, 10)
        }
    }

    private fun makeButton(
        text: String,
        action: () -> Unit
    ): Button {
        return Button(this).apply {
            this.text = text
            textSize = 14f
            setOnClickListener { action() }
        }
    }

    private fun addSlider(
        parent: LinearLayout,
        title: String,
        key: String,
        min: Int,
        max: Int,
        default: Int,
        suffix: String
    ): LinearLayout {

        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 10, 8, 10)
        }

        val value = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.DKGRAY)
        }

        val slider = SeekBar(this).apply {
            this.max = max - min
            progress = (
                prefs.getInt(key, default) - min
            ).coerceIn(0, max - min)
        }

        fun refresh(progress: Int) {
            val current = progress + min
            value.text = "$title: $current$suffix"

            prefs.edit()
                .putInt(key, current)
                .apply()
        }

        slider.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {

                override fun onProgressChanged(
                    seekBar: SeekBar?,
                    progress: Int,
                    fromUser: Boolean
                ) {
                    refresh(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}

                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            }
        )

        refresh(slider.progress)

        block.addView(value)
        block.addView(slider)
        parent.addView(block)

        return block
    }

    private fun updateStatus() {
        val enabled = prefs.getBoolean("enabled", false)

        status.text = if (enabled) {
            "Автоматизация включена"
        } else {
            "Автоматизация остановлена"
        }
    }

    private fun updateStats() {
        val right = prefs.getInt("swipeRightCount", 0)
        val left = prefs.getInt("swipeLeftCount", 0)

        stats.text = """
            Свайпы вправо: $right
            Свайпы влево: $left
            Всего: ${right + left}
        """.trimIndent()
    }

    override fun onResume() {
        super.onResume()

        if (::status.isInitialized) updateStatus()
        if (::stats.isInitialized) updateStats()
    }
}
