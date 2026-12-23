package com.github.andreyasadchy.xtra.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Animatable
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.github.andreyasadchy.xtra.R
import kotlin.math.abs

/** False when the user removed animations in Android settings. */
fun motionEnabled(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 26) {
    ValueAnimator.areAnimatorsEnabled()
} else {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
}

/** Moves and scales one view with springs that can be caught, redirected and thrown. */
class PanelMotion(private val view: View) {
    private class Axis(val animation: SpringAnimation, var target: Float)

    private val density = view.resources.displayMetrics.density
    private val x = axis(DynamicAnimation.TRANSLATION_X, 0f)
    private val y = axis(DynamicAnimation.TRANSLATION_Y, 0f)
    private val scaleX = axis(DynamicAnimation.SCALE_X, 1f)
    private val scaleY = axis(DynamicAnimation.SCALE_Y, 1f)
    private val axes = listOf(x, y, scaleX, scaleY)
    private var onArrive: (() -> Unit)? = null
    // Off unless enabled with: adb shell setprop log.tag.XtraMotion DEBUG
    private val trace = android.util.Log.isLoggable("XtraMotion", android.util.Log.DEBUG)

    val isRunning get() = axes.any { it.animation.isRunning }

    private fun axis(property: DynamicAnimation.ViewProperty, rest: Float) = Axis(
        SpringAnimation(view, property).apply {
            spring = SpringForce(rest).setDampingRatio(0.9f).setStiffness(700f)
            addUpdateListener { _, _, _ ->
                if (trace) log("at")
                checkArrival()
            }
        }, rest)

    /** [onArrive] runs once, as soon as the panel is visually in place. It does not run after [cancel]. */
    fun animateTo(toX: Float, toY: Float, toScaleX: Float, toScaleY: Float,
        velocityX: Float? = null, velocityY: Float? = null, onArrive: (() -> Unit)? = null) {
        x.target = toX
        y.target = toY
        scaleX.target = toScaleX
        scaleY.target = toScaleY
        this.onArrive = onArrive
        if (trace) log("to ${toX.toInt()},${toY.toInt()},$toScaleX speed ${velocityX?.toInt()},${velocityY?.toInt()} from")
        if (!motionEnabled(view.context)) {
            finish()
            return
        }
        launch(x, velocityX)
        launch(y, velocityY)
        launch(scaleX, null)
        launch(scaleY, null)
    }

    private fun log(event: String) {
        android.util.Log.println(android.util.Log.DEBUG, "XtraMotion", "$event x=${view.translationX.toInt()} y=${view.translationY.toInt()} scale=${"%.3f".format(java.util.Locale.ROOT, view.scaleX)} size=${view.width}x${view.height}")
    }

    private fun launch(axis: Axis, velocity: Float?) {
        val animation = axis.animation
        if (velocity != null) animation.cancel()
        if (!animation.isRunning) {
            val limit = 2600f * density
            animation.setStartVelocity((velocity ?: 0f).coerceIn(-limit, limit))
        }
        animation.animateToFinalPosition(axis.target)
    }

    private fun checkArrival() {
        val done = onArrive ?: return
        if (abs(view.translationX - x.target) < 5f * density && abs(view.translationY - y.target) < 5f * density &&
            abs(view.scaleX - scaleX.target) < 0.008f && abs(view.scaleY - scaleY.target) < 0.008f) {
            onArrive = null
            if (trace) log("arrived")
            done()
        }
    }

    fun note(text: () -> String) {
        if (trace) log(text())
    }

    /** Stop where the panel is now. */
    fun cancel() {
        if (trace && isRunning) log("caught")
        onArrive = null
        axes.forEach { it.animation.cancel() }
    }

    /** Jump to the end of the current move. */
    fun finish() {
        axes.forEach { it.animation.cancel() }
        view.translationX = x.target
        view.translationY = y.target
        view.scaleX = scaleX.target
        view.scaleY = scaleY.target
        onArrive?.let {
            onArrive = null
            it()
        }
    }
}

/** Drives [update] from 0 to 1 on a spring. */
fun springProgress(update: (Float) -> Unit, end: () -> Unit) {
    SpringAnimation(FloatValueHolder(0f)).apply {
        spring = SpringForce(1f).setDampingRatio(0.95f).setStiffness(520f)
        minimumVisibleChange = 0.002f
        addUpdateListener { _, value, _ -> update(value) }
        addEndListener { _, _, _, _ -> end() }
        start()
    }
}

/** A small springy pop for a selected icon. */
fun View.springPop() {
    if (!motionEnabled(context)) return
    listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y).forEach { property ->
        SpringAnimation(this, property).apply {
            spring = SpringForce(1f).setDampingRatio(0.62f).setStiffness(600f)
            setStartValue(0.82f)
            start()
        }
    }
}

/** Fade new content in under a loading placeholder that has just finished. */
fun View.revealContent() {
    if (!motionEnabled(context)) return
    animate().cancel()
    alpha = 0f
    translationY = 10f * resources.displayMetrics.density
    animate().alpha(1f).translationY(0f).setDuration(260L)
        .setInterpolator(android.view.animation.AnimationUtils.loadInterpolator(context, R.interpolator.glide_in)).start()
}

/** Show play or pause, morphing only when the state really changes on screen. */
fun ImageView.showPlayIcon(play: Boolean) {
    val previous = getTag(R.id.playPause) as? Boolean
    if (previous == play) return
    setTag(R.id.playPause, play)
    if (previous == null || !isShown || !motionEnabled(context)) {
        setImageResource(if (play) R.drawable.ic_morph_play else R.drawable.ic_morph_pause)
    } else {
        setImageResource(if (play) R.drawable.avd_to_play else R.drawable.avd_to_pause)
        (drawable as? Animatable)?.start()
    }
}
