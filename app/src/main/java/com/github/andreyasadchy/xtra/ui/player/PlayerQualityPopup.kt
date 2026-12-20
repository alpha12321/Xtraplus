package com.github.andreyasadchy.xtra.ui.player

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.PopupPlayerQualityBinding
import com.google.android.material.color.MaterialColors
import kotlin.math.roundToInt

/**
 * Anchored resolution / quality popover that opens directly below the quality button.
 */
class PlayerQualityPopup(
    private val context: Context,
    items: List<String>,
    checkedIndex: Int,
    private val onQualitySelected: (Int) -> Unit,
) {
    private val binding = PopupPlayerQualityBinding.inflate(LayoutInflater.from(context))
    private val popupWindow: PopupWindow

    init {
        val density = context.resources.displayMetrics.density
        val padH = (14 * density).roundToInt()
        val padV = (11 * density).roundToInt()
        val itemMarginV = (3 * density).roundToInt()

        val primaryColor = MaterialColors.getColor(
            binding.root,
            androidx.appcompat.R.attr.colorPrimary,
            Color.WHITE,
        )
        val defaultTextColor = MaterialColors.getColor(
            binding.root,
            com.google.android.material.R.attr.colorOnSurface,
            Color.WHITE,
        )

        items.forEachIndexed { index, label ->
            val isSelected = index == checkedIndex
            val row = TextView(context).apply {
                text = if (isSelected) "●  $label" else label
                textSize = 14.5f
                setTextColor(if (isSelected) primaryColor else defaultTextColor)
                setTypeface(typeface, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, padV, padH, padV)
                setBackgroundResource(R.drawable.bg_settings_item_card)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = itemMarginV
                    bottomMargin = itemMarginV
                }
                setOnClickListener {
                    dismiss()
                    onQualitySelected(index)
                }
            }
            binding.qualityList.addView(row)
        }

        val popupWidthPx = (240 * density).roundToInt().coerceAtMost(
            context.resources.displayMetrics.widthPixels - (24 * density).roundToInt()
        )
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
        val marginPx = (12 * density).roundToInt()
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
}
