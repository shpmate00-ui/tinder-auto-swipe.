package com.example.tinderautoswipe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val status = TextView(this).apply {
            textSize = 16f
            text = "Правило:\n• «Недавно активный» — вправо\n• «Новый пользователь» — вправо\n• Других надписей нет — влево\n• Если экран не распознан — пауза"
            setPadding(24, 24, 24, 24)
        }
        val start = Button(this).apply {
            text = "Запустить"
            setOnClickListener {
                prefs.edit().putBoolean("enabled", true).apply()
                status.text = "Автоматизация включена. Открой Tinder.\n\nЕсли сервис ещё не включён, активируй его в настройках специальных возможностей."
            }
        }
        val pause = Button(this).apply {
            text = "Пауза / остановить"
            setOnClickListener {
                prefs.edit().putBoolean("enabled", false).apply()
                status.text = "Пауза включена. Свайпы остановлены."
            }
        }
        val accessibility = Button(this).apply {
            text = "Включить службу специальных возможностей"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(20, 20, 20, 20)
            addView(status)
            addView(start)
            addView(pause)
            addView(accessibility)
        }
        setContentView(layout)
    }
}
