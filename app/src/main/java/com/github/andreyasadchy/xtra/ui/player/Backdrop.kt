package com.github.andreyasadchy.xtra.ui.player

import android.view.Window
import android.view.WindowManager

internal fun Window.softenBackdrop() {
    if (android.os.Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled) {
        addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        attributes = attributes.apply {
            setBlurBehindRadius((8 * context.resources.displayMetrics.density).toInt())
            dimAmount = .35f
        }
    }
}
