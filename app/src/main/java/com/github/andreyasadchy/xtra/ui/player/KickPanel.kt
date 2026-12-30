package com.github.andreyasadchy.xtra.ui.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.andreyasadchy.xtra.R

/** Kick's own web player or video page, shown in place of the Twitch picture. */
internal class KickPanel(
    private val host: FrameLayout,
    private val channel: String,
    private val live: Boolean,
    hint: String?,
    private val onBack: () -> Unit,
    private val onChange: () -> Unit,
) {
    private val context: Context = host.context
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    private var web: WebView? = null
    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.BLACK)
        elevation = 10f * density
        isClickable = true
    }

    init {
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(3), dp(6), dp(3))
        }
        bar.addView(chip(context.getString(R.string.kick_back)) { onBack() })
        bar.addView(TextView(context).apply {
            text = hint ?: context.getString(R.string.kick_channel, channel)
            setTextColor(0xffe6e6ea.toInt())
            textSize = 12f
            maxLines = 2
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
        })
        bar.addView(chip(context.getString(R.string.kick_change)) { onChange() })
        root.addView(bar)
    }

    private fun chip(label: String, action: () -> Unit) = TextView(context).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 13f
        gravity = Gravity.CENTER
        minHeight = dp(34)
        setPadding(dp(14), 0, dp(14), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(17).toFloat()
            setColor(0xff2a2a32.toInt())
        }
        stateListAnimator = android.animation.AnimatorInflater.loadStateListAnimator(context, R.animator.soft_press)
        setOnClickListener { action() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun open(): Boolean {
        val view = try {
            WebView(context)
        } catch (e: Exception) {
            // Android System WebView is missing or being updated.
            return false
        }
        web = view
        view.setBackgroundColor(Color.BLACK)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
        }
        view.webChromeClient = WebChromeClient()
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame || isKick(request.url)) return false
                if (request.url.scheme == "https" && request.hasGesture()) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                }
                return true
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                host.post { onBack() }
                return true
            }
        }
        root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        host.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.revealPanel()
        view.loadUrl(if (live) "https://player.kick.com/$channel?autoplay=true" else "https://kick.com/$channel/videos")
        return true
    }

    private fun View.revealPanel() {
        alpha = 0f
        animate().alpha(1f).setDuration(180L).start()
    }

    private fun isKick(uri: Uri) = uri.scheme == "https" && uri.host?.let { it == "kick.com" || it.endsWith(".kick.com") } == true

    fun goBack(): Boolean {
        val view = web ?: return false
        if (live || !view.canGoBack()) return false
        view.goBack()
        return true
    }

    fun pause() = web?.onPause() ?: Unit

    fun resume() = web?.onResume() ?: Unit

    fun close() {
        host.removeView(root)
        web?.apply {
            stopLoading()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        web = null
    }

    companion object {
        /** Accepts a channel name or a kick.com link. */
        fun channelFrom(text: String): String? = text.trim()
            .replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^(www\\.|player\\.)?kick\\.com/", RegexOption.IGNORE_CASE), "")
            .substringBefore('/').substringBefore('?').removePrefix("@")
            .takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,40}")) }?.lowercase()
    }
}
