package com.github.andreyasadchy.xtra.ui.chat
fun main() {
    check(adaptivePause(0.0) == 180L)
    check(adaptivePause(100.0) == 130L)
    check(adaptivePause(200.0) == 80L)
    for(i in 0..1000) {
        val x = adaptivePause(i.toDouble())
        check(x in 80L..180L && x >= adaptivePause(i + 1.0))
    }
    println("Adaptive bounds, monotonicity and reference intervals passed")
}
