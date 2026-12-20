package com.github.andreyasadchy.xtra.util

internal fun newerRelease(name: String, current: String): Boolean {
    val match = Regex("""XtraPlus-(\d+\.\d+\.\d+)(?:-release)?\.apk""", RegexOption.IGNORE_CASE)
        .matchEntire(name) ?: return false
    val next = match.groupValues[1].split('.')
    val installed = current.substringBefore('-').split('.')
    if (installed.size != 3) return false
    for (index in next.indices) {
        val a = next[index].toIntOrNull() ?: return false
        val b = installed[index].toIntOrNull() ?: return false
        if (a != b) return a > b
    }
    return false
}
