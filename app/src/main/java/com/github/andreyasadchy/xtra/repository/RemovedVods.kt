package com.github.andreyasadchy.xtra.repository

/** Tracks VODs removed from Continue VODs while still open. Callers hold the repository position lock. */
internal class RemovedVods {
    private val blocked = mutableSetOf<Long>()
    private var open: Long? = null

    fun opened(id: Long) {
        open = id
        blocked.remove(id)
    }

    fun canSave(id: Long) = id !in blocked

    fun removed(id: Long) {
        blocked.add(id)
    }

    fun removedAll() {
        open?.let { blocked.add(it) }
    }
}
