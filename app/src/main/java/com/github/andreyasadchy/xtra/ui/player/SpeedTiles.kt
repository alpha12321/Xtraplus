package com.github.andreyasadchy.xtra.ui.player

internal data class SpeedTile(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}

internal fun speedTiles(width: Float, height: Float, anchorY: Float, count: Int, anchorX: Float = width / 2): List<SpeedTile> {
    if (count < 1 || width < 32 || height < 32) return emptyList()
    val available = width - 16f
    val maxCols = (available / 54f).toInt().coerceAtLeast(1)
    val rows = (count + maxCols - 1) / maxCols
    val cols = (count + rows - 1) / rows
    val cellWidth = minOf(available / cols, if (rows == 1) 76f else 96f)
    val bottom = (anchorY - 27f).coerceIn(minOf(height-6f, 6f + rows*18f), height-6f)
    val cellHeight = minOf((bottom - 5f) / rows, if (rows == 1) 56f else 64f)
    val y = bottom - cellHeight * rows
    return List(count) { i ->
        val row = i / cols
        val n = minOf(cols, count - row * cols)
        val start = if (anchorX >= width/2) anchorX - (n-.5f)*cellWidth else anchorX - cellWidth/2
        val x = start.coerceIn(8f, maxOf(8f,width-8f-n*cellWidth)) + (i % cols) * cellWidth
        val top = y + row * cellHeight
        SpeedTile(x+2, top+2, x+cellWidth-2, top+cellHeight-2)
    }
}
