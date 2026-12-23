package com.github.andreyasadchy.xtra.ui.chat

import android.os.SystemClock
import android.view.Choreographer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max

/**
 * Vsync-locked batched smooth auto-scroll controller for live Twitch chat.
 *
 * - Step mode jumps immediately. In slow chats, other modes glide without waiting.
 * - In busy chats, smooth modes hold still for a reading pause (adaptive or 300 ms) while
 *   incoming messages queue up, then performs one crisp, smooth glide to bring
 *   the batch into view and settles cleanly again.
 */
class SmoothChatScrollController(
    private val recyclerView: RecyclerView,
    initialMode: String,
    private val onScrollDownVisibilityChanged: (Boolean) -> Unit,
    private val onUserScrollStateChanged: ((Int) -> Unit)? = null,
) {

    private var mode = ""
    private val smoothEnabled get() = mode != "step"
    private var lastArrival = 0L
    private var intervalMs = 200.0
    private var fraction = 0.0

    fun setMotion(value: String) {
        if (value == mode) return
        val pending = isFrameLoopRunning || isBatchScheduled
        cancelPendingBatch()
        stopFrameLoop()
        mode = value
        lastArrival = 0L
        lastGlideEndTimeMs = 0L
        intervalMs = 200.0
        recyclerView.itemAnimator = if (!smoothEnabled) null else {
            val classic = mode == "classic"
            ChatItemAnimator(recyclerView.resources.displayMetrics.density * (if (classic) 10f else 5f)).apply {
                if (!classic) {
                    addDuration = 120L
                    moveDuration = 120L
                }
            }
        }
        if (pending && isAutoScrollEnabled && !isUserDragging) {
            onMessagesLoaded((recyclerView.adapter?.itemCount ?: 0) - 1)
        }
    }

    private val choreographer: Choreographer = Choreographer.getInstance()
    private val minStepPx: Int = max(1, (recyclerView.resources.displayMetrics.density * 1.5f).toInt())

    private var isAutoScrollEnabled = true
    private var isUserDragging = false
    private var isProgrammaticScroll = false
    private var isFrameLoopRunning = false
    private var isBatchScheduled = false
    private var lastFrameTimeNanos = 0L
    private var lastGlideEndTimeMs = 0L
    private var pendingLayoutFrames = 0

    private val batchScrollRunnable = Runnable {
        isBatchScheduled = false
        if (isAutoScrollEnabled && !isUserDragging && recyclerView.isAttachedToWindow) {
            pendingLayoutFrames = 2
            startFrameLoop()
        }
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isFrameLoopRunning || !isAutoScrollEnabled || isUserDragging || !recyclerView.isAttachedToWindow) {
                stopFrameLoop()
                return
            }

            val dtSeconds = if (lastFrameTimeNanos == 0L) {
                recyclerView.display?.refreshRate?.takeIf { it in 24f..360f }?.let { 1.0 / it }
                    ?: DEFAULT_FRAME_DT_SECONDS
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

            val step = if (mode == "adaptive" && remaining > 0) {
                // Carry fractional pixels across frames so a higher refresh rate does not speed up the tail.
                val exact = remaining * (1 - exp(-21.0 * dtSeconds)) + fraction
                fraction = exact - exact.toInt()
                if (remaining <= minStepPx) remaining else exact.toInt().coerceAtMost(remaining)
            } else if (remaining > 0) {
                val factor = 1.0 - exp(-DAMPING_RATE * dtSeconds)
                max(minStepPx, ceil(remaining * factor).toInt()).coerceAtMost(remaining)
            } else {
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
                    cancelPendingBatch()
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
                isAutoScrollEnabled = false
                cancelPendingBatch()
                stopFrameLoop()
                onScrollDownVisibilityChanged(true)
            } else if (dy > 0 && !recyclerView.canScrollVertically(1)) {
                isAutoScrollEnabled = true
                onScrollDownVisibilityChanged(false)
            }
        }
    }

    init {
        recyclerView.addOnScrollListener(scrollListener)
        setMotion(initialMode)
    }

    fun onNewMessage(lastIndex: Int) {
        if (lastIndex < 0 || !isAutoScrollEnabled || isUserDragging) return
        if (!smoothEnabled || recyclerView.height == 0) {
            scrollInstant(lastIndex)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (lastArrival != 0L) {
            intervalMs = intervalMs * 0.7 + (now - lastArrival).coerceIn(0L, 250L) * 0.3
        }
        lastArrival = now
        if (isFrameLoopRunning || isBatchScheduled) return
        val pause = if (mode == "classic") BATCH_PAUSE_MS else adaptivePause(intervalMs)
        val elapsedSinceLastGlide = now - lastGlideEndTimeMs
        if (elapsedSinceLastGlide >= pause) {
            pendingLayoutFrames = 2
            startFrameLoop()
        } else {
            isBatchScheduled = true
            recyclerView.postDelayed(batchScrollRunnable, pause - elapsedSinceLastGlide)
        }
    }

    fun onMessagesLoaded(lastIndex: Int) {
        if (lastIndex < 0 || !isAutoScrollEnabled || isUserDragging) return
        cancelPendingBatch()
        scrollInstant(lastIndex)
    }

    fun scrollToBottom(lastIndex: Int, smooth: Boolean = true) {
        if (lastIndex < 0) return
        isAutoScrollEnabled = true
        isUserDragging = false
        cancelPendingBatch()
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
        cancelPendingBatch()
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
        fraction = 0.0
        isFrameLoopRunning = true
        lastFrameTimeNanos = 0L
        choreographer.postFrameCallback(frameCallback)
    }

    private fun stopFrameLoop() {
        if (!isFrameLoopRunning) return
        isFrameLoopRunning = false
        lastFrameTimeNanos = 0L
        pendingLayoutFrames = 0
        lastGlideEndTimeMs = SystemClock.uptimeMillis()
        choreographer.removeFrameCallback(frameCallback)
    }

    private fun cancelPendingBatch() {
        if (!isBatchScheduled) return
        isBatchScheduled = false
        recyclerView.removeCallbacks(batchScrollRunnable)
    }

    companion object {
        // Brief reading pause between smooth glides in busy chats
        private const val BATCH_PAUSE_MS = 300L
        // Snappy exponential damping (~90% settled in ~145ms, frame-rate independent)
        private const val DAMPING_RATE = 16.0
        private const val DEFAULT_FRAME_DT_SECONDS = 1.0 / 60.0
        private const val MAX_SMOOTH_VIEWPORT_MULTIPLIER = 2.5f
        private const val MAX_SMOOTH_JUMP_ITEMS = 25
        private const val SMOOTH_TAIL_ITEMS = 8
    }
}
