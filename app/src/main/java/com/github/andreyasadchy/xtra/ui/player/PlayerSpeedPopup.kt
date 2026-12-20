package com.github.andreyasadchy.xtra.ui.player

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import androidx.core.content.edit
import com.github.andreyasadchy.xtra.databinding.PopupPlayerSpeedBinding
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.prefs
import com.google.android.material.chip.Chip
import com.google.android.material.slider.Slider
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Anchored YouTube-style playback speed popover that opens directly below the speed button.
 */
class PlayerSpeedPopup(
    private val context: Context,
    currentSpeed: Float,
    private val onSpeedChanged: (Float) -> Unit,
) {
    private val binding = PopupPlayerSpeedBinding.inflate(LayoutInflater.from(context))
    private val popupWindow: PopupWindow
    private var isUpdatingUi = false

    init {
        val rawList = context.prefs().getString(C.PLAYER_SPEED_LIST, PlayerSpeedDialog.DEFAULT_SPEED_LIST)
        val parsedSpeeds = rawList
            ?.split("\n")
            ?.mapNotNull { it.trim().toFloatOrNull() }
            ?.filter { it > 0f }
            ?.distinct()
            ?.sorted()
            .orEmpty()
        val speeds = if (parsedSpeeds.size >= 2) {
            parsedSpeeds
        } else {
            listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f, 2.75f, 3.0f)
        }

        val initialIndex = speeds.indices.minByOrNull { abs(speeds[it] - currentSpeed) } ?: 0
        val chipsByIndex = mutableMapOf<Int, Chip>()

        with(binding) {
            speeds.forEachIndexed { index, speed ->
                val chip = Chip(context).apply {
                    id = View.generateViewId()
                    text = PlayerSpeedDialog.formatSpeed(speed)
                    isCheckable = true
                    isCheckedIconVisible = false
                    setEnsureMinTouchTargetSize(false)
                    setOnClickListener {
                        selectIndex(speeds, index, chipsByIndex, persist = true)
                    }
                }
                chipsByIndex[index] = chip
                speedChips.addView(chip)
            }

            speedSlider.valueFrom = 0f
            speedSlider.valueTo = (speeds.size - 1).toFloat()
            speedSlider.stepSize = 1f
            speedSlider.setLabelFormatter { value ->
                val idx = value.roundToInt().coerceIn(0, speeds.lastIndex)
                PlayerSpeedDialog.formatSpeed(speeds[idx])
            }

            speedText.setOnClickListener {
                val normalIndex = speeds.indices.minByOrNull { abs(speeds[it] - 1f) } ?: 0
                selectIndex(speeds, normalIndex, chipsByIndex, persist = true)
            }

            speedDecrease.setOnClickListener {
                val currentIdx = speedSlider.value.roundToInt()
                if (currentIdx > 0) {
                    selectIndex(speeds, currentIdx - 1, chipsByIndex, persist = true)
                }
            }

            speedIncrease.setOnClickListener {
                val currentIdx = speedSlider.value.roundToInt()
                if (currentIdx < speeds.lastIndex) {
                    selectIndex(speeds, currentIdx + 1, chipsByIndex, persist = true)
                }
            }

            speedSlider.addOnChangeListener { _, value, fromUser ->
                if (fromUser && !isUpdatingUi) {
                    val idx = value.roundToInt().coerceIn(0, speeds.lastIndex)
                    val speed = speeds[idx]
                    updateUi(speeds, idx, chipsByIndex)
                    onSpeedChanged(speed)
                }
            }

            speedSlider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {}

                override fun onStopTrackingTouch(slider: Slider) {
                    val idx = slider.value.roundToInt().coerceIn(0, speeds.lastIndex)
                    val speed = speeds[idx]
                    context.prefs().edit { putFloat(C.PLAYER_SPEED, speed) }
                }
            })

            updateUi(speeds, initialIndex, chipsByIndex)
            speedChipsScroll.post {
                chipsByIndex[initialIndex]?.let { chip ->
                    val scrollX = (chip.left - (speedChipsScroll.width - chip.width) / 2).coerceAtLeast(0)
                    speedChipsScroll.scrollTo(scrollX, 0)
                }
            }
        }

        val density = context.resources.displayMetrics.density
        val fullWidthPx = context.resources.displayMetrics.widthPixels - (16 * density).roundToInt()
        val popupWidthPx = fullWidthPx.coerceAtMost((460 * density).roundToInt())
        popupWindow = PopupWindow(
            binding.root,
            popupWidthPx,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            enterTransition = android.transition.TransitionSet().apply {
                addTransition(android.transition.Fade())
                addTransition(android.transition.Slide(android.view.Gravity.TOP))
                duration = 150L
            }
            exitTransition = android.transition.Fade().apply { duration = 100L }
            isOutsideTouchable = true
            elevation = 14f * density
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
    }

    fun showBelow(anchor: View) {
        val density = context.resources.displayMetrics.density
        val marginPx = (8 * density).roundToInt()
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val screenWidth = context.resources.displayMetrics.widthPixels
        val desiredLeft = loc[0] + anchor.width / 2 - popupWindow.width / 2
        val clampedLeft = desiredLeft.coerceIn(marginPx, (screenWidth - popupWindow.width - marginPx).coerceAtLeast(marginPx))
        val xOff = clampedLeft - loc[0]
        val yOff = (6 * density).roundToInt()
        popupWindow.showAsDropDown(anchor, xOff, yOff)
    }

    fun dismiss() {
        if (popupWindow.isShowing) {
            popupWindow.dismiss()
        }
    }

    private fun selectIndex(
        speeds: List<Float>,
        index: Int,
        chipsByIndex: Map<Int, Chip>,
        persist: Boolean,
    ) {
        val clamped = index.coerceIn(0, speeds.lastIndex)
        val speed = speeds[clamped]
        updateUi(speeds, clamped, chipsByIndex)
        onSpeedChanged(speed)
        if (persist) {
            context.prefs().edit { putFloat(C.PLAYER_SPEED, speed) }
        }
    }

    private fun updateUi(
        speeds: List<Float>,
        index: Int,
        chipsByIndex: Map<Int, Chip>,
    ) {
        isUpdatingUi = true
        try {
            with(binding) {
                val speed = speeds[index]
                speedText.text = PlayerSpeedDialog.formatSpeed(speed)
                if (speedSlider.value.roundToInt() != index) {
                    speedSlider.value = index.toFloat()
                }
                speedDecrease.isEnabled = index > 0
                speedIncrease.isEnabled = index < speeds.lastIndex
                chipsByIndex[index]?.let { chip ->
                    if (!chip.isChecked) {
                        chip.isChecked = true
                    }
                    val scrollX = (chip.left - (speedChipsScroll.width - chip.width) / 2).coerceAtLeast(0)
                    speedChipsScroll.smoothScrollTo(scrollX, 0)
                }
            }
        } finally {
            isUpdatingUi = false
        }
    }
}
