package com.github.andreyasadchy.xtra.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Draw only visible placeholder rows, with a single frame callback for the list. */
class LoadingCards @JvmOverloads constructor(context: Context, attrs: android.util.AttributeSet? = null) : View(context, attrs) {
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sweep = android.graphics.Matrix()
    private var shimmer: android.graphics.LinearGradient? = null
    private var leaving = false

    /** Show the placeholder while loading, then hand over to [content]. */
    fun setLoading(loading: Boolean, content: View, overlap: Boolean = true) {
        val showing = visibility == VISIBLE && !leaving
        if (loading == showing) return
        animate().cancel()
        alpha = 1f
        leaving = false
        if (loading) {
            visibility = VISIBLE
            return
        }
        content.revealContent()
        if (overlap && motionEnabled(context)) {
            leaving = true
            animate().alpha(0f).setDuration(140L).withEndAction {
                leaving = false
                visibility = GONE
                alpha = 1f
            }.start()
        } else visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        val moving = motionEnabled(context)
        val w = width / d
        if (moving) {
            val gradient = shimmer ?: android.graphics.LinearGradient(0f, 0f, 220f, 60f,
                intArrayOf(0x2a96949e, 0x5296949e, 0x2a96949e), null, android.graphics.Shader.TileMode.CLAMP).also { shimmer = it }
            sweep.setTranslate(-260f + (w + 320f) * ((drawingTime % 1300L) / 1300f), 0f)
            gradient.setLocalMatrix(sweep)
            ink.color = 0xff000000.toInt()
            ink.shader = gradient
        } else {
            ink.shader = null
            ink.color = 0x2a96949e
        }
        canvas.save()
        canvas.scale(d,d)
        var y = 14f
        while (y < height / d) {
            canvas.drawRoundRect(12f,y,126f,y+68f,10f,10f,ink)
            canvas.drawRoundRect(140f,y+6,w-22,y+20,6f,6f,ink)
            canvas.drawRoundRect(140f,y+33,w*.68f+35,y+43,5f,5f,ink)
            canvas.drawRoundRect(140f,y+54,199f,y+62,4f,4f,ink)
            y += 92f
        }
        canvas.restore()
        if (moving && isShown && windowVisibility == VISIBLE) postInvalidateOnAnimation()
    }
}
