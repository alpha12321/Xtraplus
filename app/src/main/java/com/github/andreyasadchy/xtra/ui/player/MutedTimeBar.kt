package com.github.andreyasadchy.xtra.ui.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.TimeBar
import kotlin.math.max
import kotlin.math.min

/** Seek bar that marks the parts of a VOD Twitch has muted. */
@androidx.annotation.OptIn(UnstableApi::class)
class MutedTimeBar(context: Context, attrs: AttributeSet?) : DefaultTimeBar(context, attrs) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffff3b3b.toInt() }
    private var ranges: List<LongRange> = emptyList()
    private var source: HlsMediaPlaylist? = null
    private var total = 0L
    private var current = 0L

    init {
        addListener(object : TimeBar.OnScrubListener {
            override fun onScrubStart(timeBar: TimeBar, position: Long) { current = position }
            override fun onScrubMove(timeBar: TimeBar, position: Long) { current = position }
            override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) { current = position }
        })
    }

    override fun setPosition(position: Long) {
        current = position
        super.setPosition(position)
    }

    override fun setDuration(duration: Long) {
        total = duration
        super.setDuration(duration)
    }

    fun setPlaylist(playlist: HlsMediaPlaylist?) {
        if (playlist === source) return
        source = playlist
        val found = mutableListOf<LongRange>()
        playlist?.segments?.forEach { segment ->
            if (segment.url.substringBefore('?').contains("-muted")) {
                val start = segment.relativeStartTimeUs / 1000
                val end = start + segment.durationUs / 1000
                val last = found.lastOrNull()
                if (last != null && start - last.last <= 500) found[found.lastIndex] = last.first..end
                else found.add(start..end)
            }
        }
        ranges = found
        invalidate()
    }

    fun isMutedAt(position: Long) = ranges.any { position in it }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (ranges.isEmpty() || total <= 0) return
        // Same inset as the parent class: half of its largest handle, 18dp.
        val inset = 9f * density
        val left = paddingLeft + inset
        val width = this.width - paddingRight - inset - left
        if (width <= 0) return
        val half = 1.75f * density
        val centre = height / 2f
        val handle = left + width * (current.toFloat() / total).coerceIn(0f, 1f)
        val handleRadius = (if (isPressed) 9f else 7f) * density
        ranges.forEach { range ->
            val start = left + width * (range.first.toFloat() / total).coerceIn(0f, 1f)
            // Keep very short sections visible.
            val end = max(start + 2f * density, left + width * (range.last.toFloat() / total).coerceIn(0f, 1f))
            // Leave the handle on top.
            val before = min(end, handle - handleRadius)
            val after = max(start, handle + handleRadius)
            if (before > start) canvas.drawRect(start, centre - half, before, centre + half, paint)
            if (end > after) canvas.drawRect(after, centre - half, end, centre + half, paint)
        }
    }
}
