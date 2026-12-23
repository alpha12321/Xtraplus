package com.github.andreyasadchy.xtra.ui.player

internal val chatWidthChoices = listOf(0) + (18..35)

internal fun boundedChatPercent(value: Int): Int =
    if (value <= 0) 0 else value.coerceIn(chatWidthChoices[1], chatWidthChoices.last())

// Use spare space beside a full-height widescreen video, within readable bounds.
internal fun landscapeChatWidth(width: Int, height: Int, density: Float, percent: Int): Int {
    if (width <= 0 || height <= 0) return 0
    if (percent > 0) return width * boundedChatPercent(percent) / 100
    val cap = width * 24 / 100
    val minimum = (156 * density).toInt().coerceIn(width * chatWidthChoices[1] / 100, cap)
    return (width - height * 16 / 9).coerceIn(minimum, cap)
}
