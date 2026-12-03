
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
    private lateinit var zoneStatus: TextView
    private lateinit var stats: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        val scroll = ScrollView(this)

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
        }

        zoneStatus = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.DKGRAY)
            setPadding(8, 12, 8, 12)
        }

        stats = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.BLACK)
            setPadding(12, 12, 12, 12)
        }

        content.addView(title)
        content.addView(status)

        content.addView(makeButton("ЗАПУСТИТЬ") {
            prefs.edit().putBoolean("enabled", true).apply()
            updateStatus()
        })

        content.addView(makeButton("ПАУЗА / ОСТАНОВИТЬ") {
            prefs.edit().putBoolean("enabled", false).apply()
            updateStatus()
        })

        content.addView(makeButton("ВЫБРАТЬ ЗОНУ ПОИСКА") {
            prefs.edit()
                .putBoolean("selectionRequested", true)
                .apply()

            zoneStatus.text =
                "Переключись на нужный экран. Нарисуй прямоугольник пальцем."
        })

        content.addView(makeButton("СБРОСИТЬ ВЫБРАННУЮ ЗОНУ") {
            prefs.edit()
                .remove("zoneLeft")
                .remove("zoneTop")
                .remove("zoneRight")
                .remove("zoneBottom")
                .putBoolean("zoneSelected", false)
                .apply()

            updateZoneStatus()
        })

        content.addView(makeButton("СЛУЖБА СПЕЦИАЛЬНЫХ ВОЗМОЖНОСТЕЙ") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        content.addView(sectionTitle("НАСТРОЙКИ АНАЛИЗА"))

        content.addView(addSlider(
            "Чувствительность белого цвета",
            "sensitivity", 0, 100, 50, "%"
        ))

        content.addView(addSlider(
            "Размер области поиска",
            "searchArea", 0, 100, 50, "%"
        ))

        content.addView(addSlider(
            "Допуск смещения области",
            "shiftTolerance", 0, 100, 50, "%"
        ))

        content.addView(addSlider(
            "Длительность свайпа",
            "swipeDuration", 100, 1000, 350, " мс"
        ))

        content.addView(addSlider(
            "Задержка между свайпами",
            "intervalMs", 1000, 5000, 1000, " мс"
        ))

        content.addView(sectionTitle("ВЫБРАННАЯ ЗОНА"))
        content.addView(zoneStatus)

        content.addView(sectionTitle("СТАТИСТИКА"))
        content.addView(stats)

        content.addView(makeButton("СБРОСИТЬ СТАТИСТИКУ") {
            prefs.edit()
                .putInt("swipeRightCount", 0)
                .putInt("swipeLeftCount", 0)
                .apply()
            updateStats()
        })

        scroll.addView(content)
        setContentView(scroll)

        updateStatus()
        updateZoneStatus()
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
            setOnClickListener { action() }
        }
    }

    private fun addSlider(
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
            progress = (prefs.getInt(key, default) - min)
                .coerceIn(0, max - min)
        }

        fun refresh(progress: Int) {
            val current = progress + min
            value.text = "$title: $current$suffix"
            prefs.edit().putInt(key, current).apply()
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

        return block
    }

    private fun updateStatus() {
        status.text = if (prefs.getBoolean("enabled", false)) {
            "Автоматизация включена"
        } else {
            "Автоматизация остановлена"
        }
    }

    private fun updateZoneStatus() {
        zoneStatus.text = if (prefs.getBoolean("zoneSelected", false)) {
            "Зона поиска сохранена"
        } else {
            "Зона ещё не выбрана. Нажми «Выбрать зону поиска»."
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
        if (::zoneStatus.isInitialized) updateZoneStatus()
        if (::stats.isInitialized) updateStats()
    }
}
