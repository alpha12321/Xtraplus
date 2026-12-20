package com.github.andreyasadchy.xtra.ui.chat

// Preserve longer still periods for reading when messages arrive in bursts.
internal fun adaptivePause(intervalMs: Double): Long =
    (180.0 - intervalMs * 0.5).toLong().coerceIn(80L, 180L)
