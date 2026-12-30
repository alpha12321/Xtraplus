package com.github.andreyasadchy.xtra.ui.player

import android.content.Context
import androidx.core.content.edit
import androidx.core.net.toUri
import com.github.andreyasadchy.xtra.model.ui.CustomProxy

/** Remembers proxies that failed recently, so streams do not wait for them again. */
internal class ProxyHealth(context: Context) {
    private val prefs = context.getSharedPreferences("proxy_health", Context.MODE_PRIVATE)
    private var failures = 0

    fun host(proxy: CustomProxy?): String? = proxy?.url?.let {
        it.toUri().host ?: "https://$it".toUri().host
    }

    /** First usable proxy from [index], or the list size when the stream should load directly. */
    fun next(list: List<CustomProxy>?, index: Int): Int {
        if (list == null) return index
        if (failures >= MAX_FAILURES) return list.size
        val now = System.currentTimeMillis()
        var position = index
        while (position < list.size) {
            val failed = host(list[position])?.let { prefs.getLong(it, 0L) } ?: 0L
            if (now - failed !in 0 until RETRY_AFTER_MS) break
            position++
        }
        return position
    }

    fun failed(proxy: CustomProxy?) {
        failures++
        host(proxy)?.let { prefs.edit { putLong(it, System.currentTimeMillis()) } }
    }

    private companion object {
        const val MAX_FAILURES = 2
        const val RETRY_AFTER_MS = 30 * 60 * 1000L
    }
}
