package com.github.andreyasadchy.xtra.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Draw only visible placeholder rows, with a single frame callback for the list. */
class LoadingCards @JvmOverloads constructor(context: Context, attrs: android.util.AttributeSet? = null) : View(context, attrs) {
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff96949e.toInt() }
    override fun onDraw(canvas: Canvas) {
        val pulse = android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()
        ink.alpha = if (pulse) 43 + (14 * kotlin.math.sin(drawingTime * .005)).toInt() else 42
        val w = width / d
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
        if (pulse && isShown && windowVisibility == VISIBLE) postInvalidateOnAnimation()
    }
}
