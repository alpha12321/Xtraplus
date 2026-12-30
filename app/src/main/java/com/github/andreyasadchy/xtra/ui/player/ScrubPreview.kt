package com.github.andreyasadchy.xtra.ui.player

import android.graphics.drawable.GradientDrawable
import android.text.format.DateUtils
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.hls.HlsMediaSource

@androidx.annotation.OptIn(UnstableApi::class)
internal class ScrubPreview(private val host: FrameLayout, private val bar: MutedTimeBar) {
    private val d = host.resources.displayMetrics.density
    private fun dp(n: Int) = (n*d).toInt()
    private val surface = TextureView(host.context)
    private val time = TextView(host.context).apply {
        gravity = Gravity.CENTER
        textSize = 12f
        setTextColor(android.graphics.Color.WHITE)
        setBackgroundColor(0xc009090c.toInt())
    }
    private val card = FrameLayout(host.context).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(0xff16161c.toInt())
        }
        clipToOutline = true
        elevation = dp(6).toFloat()
        addView(surface, FrameLayout.LayoutParams(-1,-1))
        addView(time, FrameLayout.LayoutParams(-1,dp(22),Gravity.BOTTOM))
    }
    private var preview: ExoPlayer? = null
    private var target = 0L
    private var last = -10000L
    private var duration = 1L
    private val base = IntArray(2)
    private val rail = IntArray(2)
    private val seek = Runnable {
        if (kotlin.math.abs(target-last) >= 500) {
            preview?.seekTo(target)
            last = target
        }
    }

    fun start(service: BasePlaybackService, length: Long, position: Long) {
        if (length <= 0 || service.type == BasePlaybackService.STREAM) return
        val item = (service as? ExoPlayerService)?.player?.currentMediaItem
            ?: (service.quality?.url ?: service.playlistUrl)?.let { MediaItem.fromUri(it) } ?: return
        duration = length
        val width = minOf(dp(154),host.width/2,host.height*3/4)
        if (width < dp(60)) return
        val height = width*9/16
        host.addView(card, FrameLayout.LayoutParams(width,height,Gravity.TOP or Gravity.LEFT))
        host.getLocationOnScreen(base)
        bar.getLocationOnScreen(rail)
        card.y = (rail[1]-base[1]-height-dp(42)).coerceAtLeast(dp(3)).toFloat()
        move(position)
        runCatching {
            val engine = ExoPlayer.Builder(host.context).build()
            preview = engine
            engine.volume = 0f
            engine.playWhenReady = false
            engine.trackSelectionParameters = engine.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true)
                .setForceLowestBitrate(true).build()
            engine.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            engine.setVideoTextureView(surface)
            engine.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (preview === engine) close()
                }
            })
            if (service.type == BasePlaybackService.VIDEO) {
                val source = HlsMediaSource.Factory(DefaultDataSource.Factory(host.context))
                    .setPlaylistParserFactory(ExoPlayerService.CustomHlsPlaylistParserFactory())
                    .createMediaSource(item)
                engine.setMediaSource(source,position)
            } else engine.setMediaItem(item,position)
            last = position
            engine.prepare()
        }.onFailure { close() }
    }

    fun move(position: Long) {
        if (card.parent == null) return
        target = position.coerceIn(0L,duration-1)
        val label = DateUtils.formatElapsedTime(target/1000)
        time.text = if (bar.isMutedAt(target)) host.context.getString(com.github.andreyasadchy.xtra.R.string.muted_at, label) else label
        val width = card.layoutParams.width
        val center = rail[0]-base[0]+bar.width*(target.toFloat()/duration)
        card.x = (center-width/2f).coerceIn(0f,(host.width-width).coerceAtLeast(0).toFloat())
        if (!scheduled) {
            scheduled = true
            host.postDelayed(tick,140L)
        }
    }
    private var scheduled = false
    private val tick = Runnable { scheduled = false; seek.run() }
    fun close() {
        host.removeCallbacks(tick)
        scheduled = false
        val previous = preview
        preview = null
        host.removeView(card)
        previous?.release()
    }
}
