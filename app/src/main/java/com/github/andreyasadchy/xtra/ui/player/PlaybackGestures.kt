package com.github.andreyasadchy.xtra.ui.player

import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import com.github.andreyasadchy.xtra.util.prefs
import kotlin.math.abs


internal object SpeedSteps {
    const val defaults = "1, 1.25, 1.5, 2"
    fun parse(raw: String): List<Float>? {
        val tokens = raw.trim().split(Regex("[,;\\s]+"))
        if (tokens.size !in 2..12) return null
        val steps = tokens.map { token ->
            token.toFloatOrNull()?.takeIf { it in .25f..3f } ?: return null
        }
        return steps.takeIf { it.distinct().size == it.size }
    }
    fun read(p: SharedPreferences) =
        parse(p.getString("player_speed_list", defaults) ?: defaults) ?: parse(defaults)!!
}

internal class PlaybackGestures(private val host: FrameLayout, private val player: PlayerFragment) {
    private val density = host.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop
    private val label = TextView(host.context).apply {
        gravity = Gravity.CENTER
        textSize = 15f
        setTextColor(Color.WHITE)
        setPadding((14*density).toInt(), (9*density).toInt(), (14*density).toInt(), (9*density).toInt())
        background = GradientDrawable().apply { cornerRadius = 20*density; setColor(0xe622202b.toInt()) }
        visibility = View.GONE
    }
    init {
        host.addView(label, FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply {
            topMargin = (56*density).toInt()
        })
    }
    private var old: Float? = null
    private var x = 0f
    private var y = 0f
    private var speeds = listOf<Float>()
    private var selected = -1
    private var initial = 0
    private var button = false
    private var pending = false
    private val hide = Runnable { label.visibility = View.GONE }
    private fun show(text: CharSequence) {
        host.removeCallbacks(hide)
        label.text = text
        label.visibility = View.VISIBLE
        host.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    private val origin = IntArray(2)
    private var boxes = emptyList<SpeedTile>()
    private val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val tiles = object : android.graphics.drawable.Drawable() {
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: android.graphics.ColorFilter?) {}
        @Suppress("DEPRECATION")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        override fun draw(canvas: android.graphics.Canvas) {
            canvas.save()
            canvas.scale(density, density)
            boxes.forEachIndexed { i, b ->
                val picked = i == selected
                ink.style = android.graphics.Paint.Style.FILL
                ink.color = if (picked) 0xffd3c0ff.toInt() else 0xf517171e.toInt()
                canvas.drawRoundRect(b.left,b.top,b.right,b.bottom,14f,14f,ink)
                ink.style = android.graphics.Paint.Style.STROKE
                ink.strokeWidth = if (picked || i == initial) 2f else 1f
                ink.color = if (picked) Color.WHITE else if (i == initial) 0xffc7a4ff.toInt() else 0x60ffffff.toInt()
                canvas.drawRoundRect(b.left,b.top,b.right,b.bottom,14f,14f,ink)
                ink.style = android.graphics.Paint.Style.FILL
                ink.color = if (picked) 0xff1c102e.toInt() else Color.WHITE
                val text = speeds[i].toString().removeSuffix(".0") + "×"
                ink.textSize = minOf(if (b.right-b.left >= 60) 19f else 16f, (b.bottom-b.top)*.48f)
                ink.textSize *= minOf(1f, (b.right-b.left-6)/ink.measureText(text))
                canvas.drawText(text,(b.left+b.right)/2,(b.top+b.bottom-ink.ascent()-ink.descent())/2,ink)
            }
            canvas.restore()
        }
    }
    private fun openTiles() {
        pending = false
        host.getLocationOnScreen(origin)
        val anchor = host.findViewById<View>(com.github.andreyasadchy.xtra.R.id.speed)
        val xy = IntArray(2)
        anchor.getLocationOnScreen(xy)
        boxes = speedTiles(host.width/density, host.height/density,
            (xy[1]+anchor.height/2f-origin[1])/density, speeds.size,
            (xy[0]+anchor.width/2f-origin[0])/density)
        tiles.setBounds(0,0,host.width,host.height)
        host.overlay.add(tiles)
        host.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
    private fun track(e: MotionEvent) {
        host.getLocationOnScreen(origin)
        val px = (e.rawX-origin[0])/density
        val py = (e.rawY-origin[1])/density
        val hit = boxes.indexOfFirst { it.contains(px,py) }
        if (hit != selected) {
            selected = hit
            tiles.invalidateSelf()
            if (hit >= 0) host.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    private val hold = Runnable {
        pending = false
        if (!host.isAttachedToWindow) return@Runnable
        if (button) openTiles()
        else {
            val current = player.getCurrentSpeed() ?: return@Runnable
            if (runCatching { player.setPlaybackSpeed(2f) }.isSuccess) {
                old = current
                show("▶▶  2×")
            }
        }
    }
    fun begin(e: MotionEvent, speedButton: Boolean) {
        cancel()
        x = e.rawX
        y = e.rawY
        button = speedButton
        if (button) {
            speeds = SpeedSteps.read(host.context.prefs())
            val current = player.getCurrentSpeed() ?: 1f
            initial = speeds.indices.minByOrNull { abs(speeds[it]-current) } ?: 0
        }
        pending = true
        host.postDelayed(hold, 320)
    }
    fun cycle() {
        val steps = SpeedSteps.read(host.context.prefs())
        val current = player.getCurrentSpeed() ?: 1f
        commit(steps[(steps.indexOfFirst { abs(it - current) < .001f } + 1) % steps.size])
    }
    private fun commit(speed: Float) {
        player.applyPlaybackSpeed(speed)
        show(PlayerSpeedDialog.formatSpeed(speed))
        host.postDelayed(hide, 750)
    }
    fun consume(e: MotionEvent): Boolean {
        val active = button || old != null
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - x
                val dy = e.rawY - y
                if (button && (boxes.isNotEmpty() || abs(dx)>slop || abs(dy)>slop)) {
                    host.removeCallbacks(hold)
                    if (boxes.isEmpty()) openTiles()
                    track(e)
                } else if (pending && (abs(dx)>slop || abs(dy)>slop)) {
                    cancel()
                }
            }
            MotionEvent.ACTION_UP -> {
                val quickTap = pending
                if (button && !quickTap) track(e)
                val index = selected
                val wasButton = button
                cancel()
                if (wasButton) {
                    if (index >= 0) commit(speeds[index]) else if (quickTap) cycle()
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancel()
        }
        return active
    }
    fun cancel() {
        host.removeCallbacks(hold)
        host.removeCallbacks(hide)
        pending = false
        host.overlay.remove(tiles)
        boxes = emptyList()
        button = false
        selected = -1
        label.visibility = View.GONE
        old?.let { runCatching { player.setPlaybackSpeed(it) } }
        old = null
    }
}
