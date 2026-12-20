package com.github.andreyasadchy.xtra.ui.player

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.edit
import com.github.andreyasadchy.xtra.databinding.PlayerSpeedBinding
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.prefs
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.slider.Slider
import kotlin.math.abs
import kotlin.math.roundToInt

class PlayerSpeedDialog : BottomSheetDialogFragment() {

    companion object {
        private const val SPEED = "speed"
        const val DEFAULT_SPEED_LIST = "0.25\n0.5\n0.75\n1.0\n1.25\n1.5\n1.75\n2.0\n2.25\n2.5\n2.75\n3.0"
        private val DEFAULT_SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f, 2.75f, 3.0f)

        fun newInstance(speed: Float?): PlayerSpeedDialog {
            return PlayerSpeedDialog().apply {
                arguments = Bundle().apply {
                    putFloat(SPEED, speed ?: 1f)
                }
            }
        }

        fun formatSpeed(speed: Float): String {
            val formatted = if (speed % 1f == 0f) {
                "${speed.toInt()}.0"
            } else {
                speed.toString().trimEnd('0').trimEnd('.')
            }
            return "${formatted}x"
        }
    }

    private var _binding: PlayerSpeedBinding? = null
    private val binding get() = _binding!!
    private var isUpdatingUi = false

    override fun onStart() {
        super.onStart()
        dialog?.window?.softenBackdrop()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = PlayerSpeedBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val behavior = BottomSheetBehavior.from(view.parent as View)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED

        val rawList = requireContext().prefs().getString(C.PLAYER_SPEED_LIST, DEFAULT_SPEED_LIST)
        val parsedSpeeds = rawList
            ?.split("\n")
            ?.mapNotNull { it.trim().toFloatOrNull() }
            ?.filter { it > 0f }
            ?.distinct()
            ?.sorted()
            .orEmpty()
        val speeds = if (parsedSpeeds.size >= 2) parsedSpeeds else DEFAULT_SPEEDS

        val currentSpeed = requireArguments().getFloat(SPEED, 1f)
        val initialIndex = speeds.indices.minByOrNull { abs(speeds[it] - currentSpeed) } ?: 0

        with(binding) {
            val chipsByIndex = mutableMapOf<Int, Chip>()
            speeds.forEachIndexed { index, speed ->
                val chip = Chip(requireContext()).apply {
                    id = View.generateViewId()
                    text = formatSpeed(speed)
                    isCheckable = true
                    isCheckedIconVisible = false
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
                formatSpeed(speeds[idx])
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
                    (parentFragment as? PlayerFragment)?.applyPlaybackSpeed(speed)
                }
            }

            speedSlider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {}

                override fun onStopTrackingTouch(slider: Slider) {
                    val idx = slider.value.roundToInt().coerceIn(0, speeds.lastIndex)
                    val speed = speeds[idx]
                    requireContext().prefs().edit { putFloat(C.PLAYER_SPEED, speed) }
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
        (parentFragment as? PlayerFragment)?.applyPlaybackSpeed(speed)
        if (persist) {
            requireContext().prefs().edit { putFloat(C.PLAYER_SPEED, speed) }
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
                speedText.text = formatSpeed(speed)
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

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
