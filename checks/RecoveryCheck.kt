package com.github.andreyasadchy.xtra.ui.chat

import kotlinx.coroutines.*

fun main() = runBlocking {
    val sessions = mutableListOf<CompletableJob>()
    var current: CompletableJob? = null
    val controller = LiveChatRecovery(this, { _, name ->
        check(name == "live" && current == null)
        Job().also { sessions += it; current = it }
    }, {
        val old = current
        current = null
        // Cleanup deliberately completes after the next connection opens.
        if (old != null) launch { delay(600); old.cancel() }
    })
    controller.start("1", "live")
    check(sessions.isEmpty())
    controller.network("wifi")
    repeat(8) { controller.network("wifi"); controller.start("1", "live") }
    delay(500)
    check(sessions.size == 1)
    controller.lost("wifi")
    check(current == null)
    controller.network("wifi")
    delay(700)
    check(sessions.size == 2 && current!!.isActive)
    controller.network("cell")
    controller.lost("wifi")
    delay(750)
    check(sessions.size == 3 && current!!.isActive)
    current!!.complete()
    delay(1200)
    check(sessions.size == 4)
    controller.stop()
    controller.start("1", "live")
    delay(800)
    check(sessions.size == 5 && current!!.isActive)
    controller.network(null)
    controller.network("wifi")
    controller.network(null)
    delay(550)
    check(sessions.size == 5 && current == null)
    controller.network("cell")
    controller.stop()
    controller.network(null)
    controller.network("wifi")
    delay(600)
    check(!controller.wanted && sessions.size == 5 && current == null)
    println("PASS offline start, duplicate events, same route return, handoff, retry, delayed cleanup, rapid resume, flapping and manual stop")
}
