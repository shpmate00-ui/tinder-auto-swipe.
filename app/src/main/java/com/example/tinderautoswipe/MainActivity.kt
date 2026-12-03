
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

    return block
}
