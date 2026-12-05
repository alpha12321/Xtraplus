package com.github.andreyasadchy.xtra.ui.chat

import android.view.Choreographer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max

/**
 * Vsync-locked smooth auto-scroll controller for live Twitch chat.
 *
 * Instead of snapping abruptly on every incoming message with [RecyclerView.scrollToPosition],
 * this controller uses exponential damping synced to [Choreographer] frames (60/90/120Hz).
 * Single messages glide smoothly into view, while bursts of messages smoothly accelerate
 * without stuttering or resetting velocity.
 */
class SmoothChatScrollController(
    private val recyclerView: RecyclerView,
    private val smoothEnabled: Boolean,
    private val onScrollDownVisibilityChanged: (Boolean) -> Unit,
    private val onUserScrollStateChanged: ((Int) -> Unit)? = null,
) {

    private val choreographer: Choreographer = Choreographer.getInstance()
    private val minStepPx: Int = max(1, (recyclerView.resources.displayMetrics.density * 1.5f).toInt())

    private var isAutoScrollEnabled = true
    private var isUserDragging = false
    private var isProgrammaticScroll = false
    private var isFrameLoopRunning = false
    private var lastFrameTimeNanos = 0L
    private var pendingLayoutFrames = 0

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isFrameLoopRunning || !isAutoScrollEnabled || isUserDragging || !recyclerView.isAttachedToWindow) {
                stopFrameLoop()
                return
            }

            val dtSeconds = if (lastFrameTimeNanos == 0L) {
                DEFAULT_FRAME_DT_SECONDS
            } else {
                ((frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000.0).coerceIn(0.001, 0.05)
            }
            lastFrameTimeNanos = frameTimeNanos

            if (!recyclerView.canScrollVertically(1)) {
                if (pendingLayoutFrames > 0) {
                    pendingLayoutFrames--
                    choreographer.postFrameCallback(this)
                } else {
                    stopFrameLoop()
                }
                return
            }

            pendingLayoutFrames = 0

            val range = recyclerView.computeVerticalScrollRange()
            val extent = recyclerView.computeVerticalScrollExtent()
            val offset = recyclerView.computeVerticalScrollOffset()
            val remaining = (range - extent - offset).coerceAtLeast(0)

            val maxSmoothDistance = (recyclerView.height * MAX_SMOOTH_VIEWPORT_MULTIPLIER).toInt()
            if (maxSmoothDistance > 0 && remaining > maxSmoothDistance) {
                val itemCount = recyclerView.adapter?.itemCount ?: 0
                if (itemCount > 0) {
                    scrollInstant(itemCount - 1)
                }
                stopFrameLoop()
                return
            }

            val step = if (remaining > 0) {
                val factor = 1.0 - exp(-DAMPING_RATE * dtSeconds)
                max(minStepPx, ceil(remaining * factor).toInt()).coerceAtMost(remaining)
            } else {
                // Fallback when variable item heights make estimated remaining <= 0
                // while RecyclerView can still scroll a few pixels down.
                minStepPx
            }

            isProgrammaticScroll = true
            try {
                recyclerView.scrollBy(0, step)
            } finally {
                isProgrammaticScroll = false
            }

            if (recyclerView.canScrollVertically(1)) {
                choreographer.postFrameCallback(this)
            } else {
                stopFrameLoop()
            }
        }
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            super.onScrollStateChanged(recyclerView, newState)
            when (newState) {
                RecyclerView.SCROLL_STATE_DRAGGING -> {
                    isUserDragging = true
                    stopFrameLoop()
                    onUserScrollStateChanged?.invoke(newState)
                }
                RecyclerView.SCROLL_STATE_IDLE -> {
                    isUserDragging = false
                    val atBottom = !recyclerView.canScrollVertically(1)
                    isAutoScrollEnabled = atBottom
                    onScrollDownVisibilityChanged(!atBottom)
                    onUserScrollStateChanged?.invoke(newState)
                }
                RecyclerView.SCROLL_STATE_SETTLING -> {
                    onUserScrollStateChanged?.invoke(newState)
                }
            }
        }

        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            super.onScrolled(recyclerView, dx, dy)
            if (isProgrammaticScroll) return

            if (dy < 0) {
                // User scrolled upward to read older messages: pause auto-scroll immediately.
                isAutoScrollEnabled = false
                stopFrameLoop()
                onScrollDownVisibilityChanged(true)
            } else if (dy > 0 && !recyclerView.canScrollVertically(1)) {
                // User reached the bottom again: resume auto-scroll.
                isAutoScrollEnabled = true
                onScrollDownVisibilityChanged(false)
            }
        }
    }

    init {
        recyclerView.addOnScrollListener(scrollListener)
    }

    fun onNewMessage(lastIndex: Int) {
        if (lastIndex < 0 || !isAutoScrollEnabled || isUserDragging) return
        if (!smoothEnabled || recyclerView.height == 0) {
            scrollInstant(lastIndex)
            return
        }
        pendingLayoutFrames = 2
        startFrameLoop()
    }

    fun onMessagesLoaded(lastIndex: Int) {
        if (lastIndex < 0 || !isAutoScrollEnabled || isUserDragging) return
        scrollInstant(lastIndex)
    }

    fun scrollToBottom(lastIndex: Int, smooth: Boolean = true) {
        if (lastIndex < 0) return
        isAutoScrollEnabled = true
        isUserDragging = false
        onScrollDownVisibilityChanged(false)

        if (!smooth || !smoothEnabled || recyclerView.height == 0) {
            stopFrameLoop()
            scrollInstant(lastIndex)
            return
        }

        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager
        val lastVisible = layoutManager?.findLastVisibleItemPosition() ?: RecyclerView.NO_POSITION
        if (lastVisible != RecyclerView.NO_POSITION && lastIndex - lastVisible > MAX_SMOOTH_JUMP_ITEMS) {
            scrollInstant((lastIndex - SMOOTH_TAIL_ITEMS).coerceAtLeast(0))
        }
        pendingLayoutFrames = 2
        startFrameLoop()
    }

    fun detach() {
        stopFrameLoop()
        recyclerView.removeOnScrollListener(scrollListener)
    }

    private fun scrollInstant(position: Int) {
        isProgrammaticScroll = true
        try {
            recyclerView.scrollToPosition(position)
        } finally {
            isProgrammaticScroll = false
        }
    }

    private fun startFrameLoop() {
        if (isFrameLoopRunning) return
        isFrameLoopRunning = true
        lastFrameTimeNanos = 0L
        choreographer.postFrameCallback(frameCallback)
    }

    private fun stopFrameLoop() {
        if (!isFrameLoopRunning) return
        isFrameLoopRunning = false
        lastFrameTimeNanos = 0L
        pendingLayoutFrames = 0
        choreographer.removeFrameCallback(frameCallback)
    }

    companion object {
        // Exponential damping rate (~90% settled in ~190ms, frame-rate independent)
        private const val DAMPING_RATE = 12.0
        private const val DEFAULT_FRAME_DT_SECONDS = 1.0 / 60.0
        private const val MAX_SMOOTH_VIEWPORT_MULTIPLIER = 2.5f
        private const val MAX_SMOOTH_JUMP_ITEMS = 25
        private const val SMOOTH_TAIL_ITEMS = 8
    }
}
