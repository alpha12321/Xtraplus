package com.github.andreyasadchy.xtra.ui.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** All state changes run on the view model's main dispatcher. Null route means offline. */
internal class LiveChatRecovery(
    private val scope: CoroutineScope,
    private val open: (String?, String) -> Job?,
    private val close: () -> Unit,
) {
    private var route: Any? = null
    private var channel: Pair<String?, String>? = null
    private var pending: Job? = null
    private var reader: Job? = null
    private var failures = 0
    val wanted get() = channel != null

    fun start(id: String?, login: String) {
        val next = id to login
        if (channel == next && (reader?.isActive == true || pending?.isActive == true)) return
        stop()
        channel = next
        if (route != null) connect()
    }

    fun lost(previous: Any) {
        if (route == previous) network(null)
    }

    fun network(next: Any?) {
        if (route == next) return
        route = next
        if (!wanted) return
        retire()
        failures = 0
        if (next != null) schedule(400L)
    }

    private fun connect() {
        val target = channel ?: return
        if (route == null) return
        val job = open(target.first, target.second)
        reader = job
        val startedAt = System.nanoTime()
        job?.invokeOnCompletion {
            scope.launch {
                if (reader !== job || !wanted || route == null) return@launch
                if (System.nanoTime() - startedAt > 60_000_000_000L) failures = 0
                retire()
                retry()
            }
        } ?: retry()
    }

    private fun retry() {
        schedule((1000L shl failures).coerceAtMost(30000L))
        failures = (failures + 1).coerceAtMost(5)
    }

    private fun schedule(wait: Long) {
        pending?.cancel()
        pending = scope.launch {
            delay(wait)
            pending = null
            connect()
        }
    }

    private fun retire() {
        pending?.cancel()
        pending = null
        // Invalidate completion callbacks before cancelling the old connection.
        reader = null
        close()
    }

    fun stop() {
        channel = null
        failures = 0
        retire()
    }
}
