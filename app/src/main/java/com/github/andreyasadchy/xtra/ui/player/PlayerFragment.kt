package com.github.andreyasadchy.xtra.ui.player

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.util.Rational
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.RoundedCorner
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.trackPipAnimationHintView
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.TimeBar
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.databinding.FragmentPlayerBinding
import com.github.andreyasadchy.xtra.model.VideoQuality
import com.github.andreyasadchy.xtra.model.ui.Video
import com.github.andreyasadchy.xtra.ui.channel.ChannelPagerFragmentDirections
import com.github.andreyasadchy.xtra.ui.chat.ChatFragment
import com.github.andreyasadchy.xtra.ui.common.BaseNetworkFragment
import com.github.andreyasadchy.xtra.ui.common.IntegrityDialog
import com.github.andreyasadchy.xtra.ui.common.PanelMotion
import com.github.andreyasadchy.xtra.ui.common.RadioButtonDialogFragment
import com.github.andreyasadchy.xtra.ui.download.DownloadDialog
import com.github.andreyasadchy.xtra.ui.game.GameMediaFragmentDirections
import com.github.andreyasadchy.xtra.ui.game.GamePagerFragmentDirections
import com.github.andreyasadchy.xtra.ui.main.MainActivity
import com.github.andreyasadchy.xtra.ui.player.PlayerViewModel.Companion.PlayerViewModelFactory
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.TwitchApiHelper
import com.github.andreyasadchy.xtra.util.getAlertDialogBuilder
import com.github.andreyasadchy.xtra.util.isKeyboardShown
import com.github.andreyasadchy.xtra.util.prefs
import com.github.andreyasadchy.xtra.util.tokenPrefs
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.color.MaterialColors
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

@OptIn(UnstableApi::class)
abstract class PlayerFragment : BaseNetworkFragment(), RadioButtonDialogFragment.OnSortOptionChanged, IntegrityDialog.Listener {

    private var _binding: FragmentPlayerBinding? = null
    protected val binding get() = _binding!!
    protected val viewModel: PlayerViewModel by viewModels { PlayerViewModelFactory }
    protected var chatFragment: ChatFragment? = null
    protected open val playbackService: BasePlaybackService? = null
    protected var started = false

    private var isPortrait = false
    protected var isMaximized = true
    private var isChatOpen = true
    private var isKeyboardShown = false
    private var scrubPreview: ScrubPreview? = null
    private var gestures: PlaybackGestures? = null
    private var dragPercent: Int? = null
    private var activeSpeedPopup: PlayerSpeedPopup? = null
    private var activeQualityPopup: PlayerQualityPopup? = null
    private var resizeMode = 0
    private var chatWidthLandscape = 0

    private var activePointerId = -1
    private var lastX = 0f
    private var lastY = 0f
    private var velocityTracker: VelocityTracker? = null
    private var isTap = false
    private var tapEventTime = 0L
    private var startTranslationX = 0f
    private var startTranslationY = 0f
    private var statusBarSwipe = false
    private var chatStatusBarSwipe = false
    private var isAnimating = false
    private var isClosing = false
    private var panel: PanelMotion? = null
    private var minimizeWhenShown = false
    private var backTarget: MiniPlace? = null

    private class MiniPlace(val x: Float, val y: Float, val scaleX: Float, val scaleY: Float)

    protected var useController = true
    protected var controllerAutoHide = true
    private var controllerHideOnTouch = true
    private val controllerHideAction = Runnable { if (view != null) hideController() }
    private var controllerIsAnimating = false
    private var controllerAnimation: ViewPropertyAnimator? = null
    private var backgroundColor: Int? = null
    private var backgroundVisible = false

    private val settleCurve = android.animation.TimeInterpolator { t ->
        // Critically damped step response normalized to reach the exact endpoint.
        val a = t * 7.0
        ((1.0 - (1.0 + a) * kotlin.math.exp(-a)) / (1.0 - 8.0 * kotlin.math.exp(-7.0))).toFloat()
    }
    private val backPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackStarted(backEvent: androidx.activity.BackEventCompat) {
            backTarget = if (view != null && isMaximized && !isAnimating) miniPlace() else null
        }

        // Preview the start of the real path to the mini player, so letting go simply continues it.
        override fun handleOnBackProgressed(backEvent: androidx.activity.BackEventCompat) {
            val target = backTarget ?: return
            val sliding = _binding?.slidingLayout ?: return
            if (!isMaximized || isAnimating) return
            panel?.cancel()
            val amount = (1f - (1f - backEvent.progress) * (1f - backEvent.progress)) * .24f
            sliding.scaleX = 1f - (1f - target.scaleX) * amount
            sliding.scaleY = 1f - (1f - target.scaleY) * amount
            sliding.translationX = target.x * amount
            sliding.translationY = target.y * amount
            if (backgroundVisible && amount > .01f) disableBackground()
        }
        override fun handleOnBackCancelled() {
            if (backTarget == null) return
            backTarget = null
            settleToTop()
        }
        override fun handleOnBackPressed() {
            backTarget = null
            minimize()
        }
    }

    private var kickPanel: KickPanel? = null
    private var resumeAfterKick = false
    private val kickBackCallback = object : androidx.activity.OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (kickPanel?.goBack() != true) closeKick(true)
        }
    }

    private fun kickKey() = playbackService?.let { it.channelId ?: it.channelLogin }?.let { "kick_channel_$it" }

    private fun openKick() {
        val key = kickKey() ?: return
        val channel = requireContext().prefs().getString(key, null)
        if (channel == null) {
            linkKick()
            return
        }
        val service = playbackService ?: return
        val live = service.type == BasePlaybackService.STREAM
        val hint = if (live) null else {
            val date = (service.videoCreatedAt ?: service.createdAt)?.let { Instant.parseOrNull(it)?.toEpochMilliseconds() }
                ?.let { DateUtils.formatDateTime(requireContext(), it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL) }
            date?.let { getString(R.string.kick_find, it, DateUtils.formatElapsedTime((getCurrentPosition() ?: 0L) / 1000)) }
        }
        kickPanel?.close()
        val panel = KickPanel(if (live) binding.playerLayout else binding.slidingLayout, channel, live, hint, { closeKick(true) }, { linkKick() })
        if (!panel.open()) {
            android.widget.Toast.makeText(requireContext(), R.string.kick_unavailable, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (kickPanel == null) {
            resumeAfterKick = isPlaying()
            if (resumeAfterKick) playPause()
            requireActivity().onBackPressedDispatcher.addCallback(this, kickBackCallback)
        }
        kickPanel = panel
    }

    /** Return to the Twitch picture. A live stream returns to the live edge. */
    private fun closeKick(resume: Boolean) {
        val panel = kickPanel ?: return
        kickPanel = null
        kickBackCallback.remove()
        panel.close()
        if (resume && resumeAfterKick && view != null) {
            if (playbackService?.type == BasePlaybackService.STREAM) seekToLivePosition()
            if (!isPlaying()) playPause()
        }
        resumeAfterKick = false
    }

    private fun linkKick() {
        val key = kickKey() ?: return
        val context = requireContext()
        val space = (20 * resources.displayMetrics.density).toInt()
        val input = android.widget.EditText(context).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setText(context.prefs().getString(key, null) ?: playbackService?.channelLogin)
            setSelection(text.length)
        }
        val frame = android.widget.FrameLayout(context).apply {
            setPadding(space, 0, space, 0)
            addView(input)
        }
        context.getAlertDialogBuilder()
            .setTitle(R.string.kick_link_title)
            .setMessage(R.string.kick_link_message)
            .setView(frame)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val channel = KickPanel.channelFrom(input.text.toString())
                if (view == null) return@setPositiveButton
                if (channel == null) {
                    android.widget.Toast.makeText(context, R.string.kick_invalid, android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    context.prefs().edit { putString(key, channel) }
                    openKick()
                }
            }
            .show()
    }

    private fun settleToTop(velocity: Float? = null) {
        panel?.animateTo(0f, 0f, 1f, 1f, velocityY = velocity) {
            if (view != null && isMaximized) enableBackground()
        }
    }

    /** Resting place of the mini player for the current window. */
    private fun miniPlace(): MiniPlace = with(binding) {
        val (minimizedScaleX, minimizedScaleY) = getScaleValues()
        val windowInsets = ViewCompat.getRootWindowInsets(requireView())
        val insets = windowInsets?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val keyboardInsets = windowInsets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom?.let { if (it > 0) it - (insets?.bottom ?: 0) else it } ?: 0
        val scaledXDiff = (slidingLayout.width * (1f - minimizedScaleX)) / 2
        val scaledYDiff = (slidingLayout.height * (1f - minimizedScaleY)) / 2
        val navBarHeight = requireView().rootView.findViewById<LinearLayout>(R.id.navBarContainer)?.height?.takeIf { it > 0 }?.let { it - keyboardInsets } ?: (insets?.bottom ?: 0)
        val playerWidth = if (isPortrait) {
            playerLayout.width
        } else {
            slidingLayout.width - getHorizontalInsets(windowInsets)
        }
        val newX = slidingLayout.width - (insets?.right ?: 0) - (playerWidth * minimizedScaleX) - (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20F, resources.displayMetrics) * minimizedScaleX)
        val newY = slidingLayout.height - navBarHeight - (playerLayout.height * minimizedScaleY) - (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 30F, resources.displayMetrics) * minimizedScaleY)
        MiniPlace(0f - scaledXDiff - ((insets?.left ?: 0) * minimizedScaleX) + newX,
            0f - scaledYDiff - ((insets?.top ?: 0) * minimizedScaleY) + newY, minimizedScaleX, minimizedScaleY)
    }

    open fun getCurrentPosition(): Long? = null
    /** False while the media is still loading, when the position reads 0 instead of the resume point. */
    open fun isReplayReady(): Boolean = (getCurrentPosition() ?: 0L) > 0L
    open fun getCurrentSpeed(): Float? = null
    open fun getCurrentVolume(): Float? = null
    open fun getTotalDuration(): Long? = null
    open fun playPause() {}
    open fun isPlaying(): Boolean = false
    open fun rewind() {}
    open fun fastForward() {}
    open fun seek(position: Long) {}
    open fun seekToLivePosition() {}
    open fun setPlaybackSpeed(speed: Float) {}
    open fun changeVolume(volume: Float) {}
    open fun updateProgress() {}
    open fun restartPlayer() {}
    open fun toggleAudioCompressor() {}
    open fun setSubtitlesButton() {}
    open fun toggleSubtitles(enabled: Boolean) {}
    open fun getUnavailableQualities(): List<VideoQuality> = emptyList()
    open fun showPlaylistTags(mediaPlaylist: Boolean) {}
    open fun changeQuality(selectedQuality: VideoQuality?) {}

    private var qualityBeforeDrop: String? = null
    private var recoveryJob: kotlinx.coroutines.Job? = null
    protected fun rememberQuality() {
        recoveryJob?.cancel()
        qualityBeforeDrop = playbackService?.quality?.name?.takeUnless {
            it == VideoQuality.CHAT_ONLY_QUALITY || it == VideoQuality.AUDIO_ONLY_QUALITY
        }
    }

    protected fun recoverQuality() {
        val target = qualityBeforeDrop ?: return
        qualityBeforeDrop = null
        val service = playbackService ?: return
        if (!requireContext().prefs().getBoolean("return_quality", true)) return
        recoveryJob = viewLifecycleOwner.lifecycleScope.launch {
            var stable = 0
            var last = runCatching { getCurrentPosition() }.getOrNull()
            repeat(90) {
                delay(1000L)
                if (service !== playbackService) return@launch
                val current = runCatching { getCurrentPosition() }.getOrNull()
                val delta = (current ?: 0) - (last ?: 0)
                last = current
                stable = if (delta in 100L..4500L) stable + 1 else 0
                if (stable >= 6 && isResumed) {
                    val match = service.qualities?.firstOrNull { it.name == target }
                    if (match != null) {
                        recoveryJob = null
                        if (this@PlayerFragment is ExoPlayerFragment || service.quality?.name != target)
                            changeQuality(match)
                        return@launch
                    }
                }
            }
        }
    }

    protected fun cancelQualityRecovery() {
        recoveryJob?.cancel()
        qualityBeforeDrop = null
    }
    open fun startAudioOnly() {}
    open fun close(deleteStates: Boolean = true) {}
    open fun retry(item: String) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        if (arguments?.getBoolean(KEY_OFFLINE) == true) {
            enableNetworkCheck = false
        }
        super.onCreate(savedInstanceState)
        isPortrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        requireActivity().onBackPressedDispatcher.addCallback(this, backPressedCallback)
        WindowCompat.getInsetsController(
            requireActivity().window,
            requireActivity().window.decorView
        ).systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentPlayerBinding.inflate(inflater, container, false)
        return binding.root
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        isAnimating = false
        isClosing = false
        panel = PanelMotion(binding.slidingLayout)
        if (minimizeWhenShown) {
            minimizeWhenShown = false
            view.post { if (_binding != null) minimize(null) }
        }
        with(binding) {
            viewLifecycleOwner.lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    viewModel.integrity.collect {
                        (requireActivity() as? MainActivity)?.getNewIntegrityToken(it, childFragmentManager)
                    }
                }
            }
            val ignoreCutouts = requireContext().prefs().getBoolean(C.UI_DRAW_BEHIND_CUTOUTS, false)
            val cornerPadding = requireContext().prefs().getBoolean(C.PLAYER_ROUNDED_CORNER_PADDING, false)
            ViewCompat.setOnApplyWindowInsetsListener(view) { _, windowInsets ->
                val insets = if (!isPortrait && ignoreCutouts) {
                    windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
                } else {
                    windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout())
                }
                if (isPortrait) {
                    slidingLayout.updatePadding(left = 0, top = insets.top, right = 0)
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && cornerPadding) {
                        val rootWindowInsets = view.rootView.rootWindowInsets
                        val topLeft = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
                        val topRight = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)
                        val bottomLeft = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
                        val bottomRight = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)
                        val leftRadius = max(topLeft?.radius ?: 0, bottomLeft?.radius ?: 0)
                        val rightRadius = max(topRight?.radius ?: 0, bottomRight?.radius ?: 0)
                        if (ignoreCutouts) {
                            slidingLayout.updatePadding(left = leftRadius, top = 0, right = rightRadius)
                        } else {
                            val cutoutInsets = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
                            slidingLayout.updatePadding(left = max(cutoutInsets.left, leftRadius), top = 0, right = max(cutoutInsets.right, rightRadius))
                        }
                    } else {
                        if (ignoreCutouts) {
                            slidingLayout.updatePadding(left = 0, top = 0, right = 0)
                        } else {
                            val cutoutInsets = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
                            slidingLayout.updatePadding(left = cutoutInsets.left, top = 0, right = cutoutInsets.right)
                        }
                    }
                }
                chatLayout.updatePadding(bottom = insets.bottom)
                WindowInsetsCompat.CONSUMED
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && requireActivity().packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                viewLifecycleOwner.lifecycleScope.launch {
                    repeatOnLifecycle(Lifecycle.State.STARTED) {
                        requireActivity().trackPipAnimationHintView(playerLayout)
                    }
                }
            }
            if (requireContext().prefs().getBoolean(C.PLAYER_KEEP_SCREEN_ON_WHEN_PAUSED, false)) {
                view.keepScreenOn = true
            }
            if (isMaximized) {
                enableBackground()
            } else {
                disableBackground()
            }
            isChatOpen = requireContext().prefs().getBoolean(C.KEY_CHAT_OPENED, true) && !requireContext().prefs().getBoolean(C.CHAT_DISABLE, false)
            val metrics = resources.displayMetrics
            val prefsForWidth = requireContext().prefs()
            chatWidthLandscape = landscapeChatWidth(maxOf(metrics.widthPixels, metrics.heightPixels),
                minOf(metrics.widthPixels, metrics.heightPixels), metrics.density,
                prefsForWidth.getInt(C.LANDSCAPE_CHAT_PERCENT, 0))
            slidingLayout.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                applyLandscapeChatWidth()
            }
            resizeMode = requireContext().prefs().getInt(C.ASPECT_RATIO_LANDSCAPE, AspectRatioFrameLayout.RESIZE_MODE_FIT)
            aspectRatioFrameLayout.setAspectRatio(16f / 9f)
            initLayout()
            changePlayerMode()
            val viewConfiguration = ViewConfiguration.get(requireContext())
            val touchSlop = viewConfiguration.scaledTouchSlop
            val touchSlopRange = -touchSlop.toFloat()..touchSlop.toFloat()
            val longPressTimeout = ViewConfiguration.getLongPressTimeout()
            val moveFreely = requireContext().prefs().getBoolean(C.PLAYER_MOVE_FREELY, false)
            val doubleTap = requireContext().prefs().getBoolean(C.PLAYER_DOUBLE_TAP, true) && !requireContext().prefs().getBoolean(C.CHAT_DISABLE, false)
            val controllerTapDetector = GestureDetector(
                requireContext(),
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onSingleTapUp(e: MotionEvent): Boolean {
                        return if (!doubleTap || isPortrait) {
                            val visible = playerControls.root.isVisible
                            if (visible) {
                                if (controllerHideOnTouch) {
                                    hideController()
                                }
                            } else {
                                showController()
                            }
                            if (!visible) {
                                updateProgress()
                            }
                            true
                        } else {
                            false
                        }
                    }

                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                        return if (doubleTap && !isPortrait) {
                            val visible = playerControls.root.isVisible
                            if (visible) {
                                if (controllerHideOnTouch) {
                                    hideController()
                                }
                            } else {
                                showController()
                            }
                            if (!visible) {
                                updateProgress()
                            }
                            true
                        } else {
                            false
                        }
                    }

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        return if (doubleTap && !isPortrait && isMaximized) {
                            if (chatLayout.isVisible) {
                                hideChat()
                            } else {
                                showChat()
                            }
                            true
                        } else {
                            false
                        }
                    }
                }
            )

            fun trackPosition(event: MotionEvent) {
                val sample = MotionEvent.obtain(event.downTime, event.eventTime, event.action,
                    slidingLayout.translationX, slidingLayout.translationY, event.metaState)
                try { velocityTracker?.addMovement(sample) } finally { sample.recycle() }
            }
            var dragTime = 0L
            var dragY = 0f
            var speedY = 0f
            fun downAction(event: MotionEvent) {
                dragTime = event.eventTime
                dragY = event.rawY
                speedY = 0f
                if (isMaximized && (slidingLayout.scaleX != 1f || slidingLayout.scaleY != 1f)) {
                    if (panel?.isRunning == true) panel?.finish()
                } else {
                    panel?.cancel()
                }
                isTap = true
                tapEventTime = event.eventTime
                if (isMaximized) {
                    if (playerControls.root.isVisible) {
                        playerControls.root.dispatchTouchEvent(event)
                    } else {
                        controllerTapDetector.onTouchEvent(event)
                    }
                } else {
                    velocityTracker?.clear()
                    if (velocityTracker == null) {
                        velocityTracker = VelocityTracker.obtain()
                    }
                    trackPosition(event)
                    startTranslationX = slidingLayout.translationX
                    startTranslationY = slidingLayout.translationY
                }
            }

            fun upAction(event: MotionEvent) {
                if (isMaximized) {
                    if (playerControls.progressBar.isPressed) {
                        playerControls.root.dispatchTouchEvent(event)
                    } else {
                        if (slidingLayout.translationY in touchSlopRange) {
                            if (playerControls.root.isVisible) {
                                playerControls.root.dispatchTouchEvent(event)
                            } else {
                                controllerTapDetector.onTouchEvent(event)
                            }
                        }
                        val minimizeThreshold = slidingLayout.height / 5
                        val fling = if (event.eventTime - dragTime < 90L) speedY / resources.displayMetrics.density else 0f
                        if (event.actionMasked == MotionEvent.ACTION_CANCEL || fling < -900f ||
                            (slidingLayout.translationY < minimizeThreshold && (fling < 950f || slidingLayout.translationY < touchSlop * 3))) {
                            settleToTop(speedY.takeIf { fling != 0f })
                        } else {
                            minimize(speedY.takeIf { fling != 0f })
                        }
                    }
                } else {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val xVelocity = velocityTracker?.xVelocity ?: 0f
                    val yVelocity = velocityTracker?.yVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null
                    when {
                        xVelocity > 1500 -> {
                            isAnimating = true
                            isClosing = true
                            panel?.animateTo(slidingLayout.translationX + slidingLayout.width, slidingLayout.translationY,
                                slidingLayout.scaleX, slidingLayout.scaleY, velocityX = xVelocity)
                            close()
                            (activity as? MainActivity)?.closePlayer()
                        }
                        xVelocity < -1500 -> {
                            isAnimating = true
                            isClosing = true
                            panel?.animateTo(slidingLayout.translationX - slidingLayout.width, slidingLayout.translationY,
                                slidingLayout.scaleX, slidingLayout.scaleY, velocityX = xVelocity)
                            close()
                            (activity as? MainActivity)?.closePlayer()
                        }
                        else -> {
                            if (isTap && (event.eventTime - tapEventTime) < longPressTimeout) {
                                maximize()
                            } else {
                                val place = miniPlace()
                                if (moveFreely) {
                                    val windowInsets = ViewCompat.getRootWindowInsets(requireView())
                                    val insets = windowInsets?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                                    val scaledXDiff = (slidingLayout.width * (1f - place.scaleX)) / 2
                                    val scaledYDiff = (slidingLayout.height * (1f - place.scaleY)) / 2
                                    val minX = 0f - scaledXDiff - ((insets?.left ?: 0) * place.scaleX) + (insets?.left ?: 0)
                                    val minY = 0f - scaledYDiff - ((insets?.top ?: 0) * place.scaleY) + (insets?.top ?: 0)
                                    val maxX = 0f - scaledXDiff - ((insets?.left ?: 0) * place.scaleX) + slidingLayout.width - (playerLayout.width * place.scaleX) - (insets?.right ?: 0)
                                    val maxY = 0f - scaledYDiff - ((insets?.top ?: 0) * place.scaleY) + slidingLayout.height - (playerLayout.height * place.scaleY) - (insets?.bottom ?: 0)
                                    // Carry a throw a little further, but keep the player on screen.
                                    panel?.animateTo(
                                        min(max(slidingLayout.translationX + xVelocity * .08f, minX), max(minX, maxX)),
                                        min(max(slidingLayout.translationY + yVelocity * .08f, minY), max(minY, maxY)),
                                        place.scaleX, place.scaleY, xVelocity, yVelocity)
                                } else {
                                    panel?.animateTo(place.x, place.y, place.scaleX, place.scaleY, velocityX = xVelocity)
                                }
                            }
                        }
                    }
                }
            }

            val control = PlaybackGestures(playerLayout, this@PlayerFragment)
            gestures = control
            val speedOrigin = IntArray(2)
            dragView.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN && !isAnimating && isMaximized &&
                    playbackService != null && playbackService?.type != BasePlaybackService.STREAM) {
                    val button = playerControls.speed
                    if (button.isShown) {
                        button.getLocationOnScreen(speedOrigin)
                        if (event.rawX - speedOrigin[0] in 0f..button.width.toFloat() &&
                            event.rawY - speedOrigin[1] in 0f..button.height.toFloat()) {
                            playerControls.root.removeCallbacks(controllerHideAction)
                            control.begin(event, true)
                            return@setOnTouchListener true
                        }
                    }
                    if (!playerControls.root.isVisible && prefsForWidth.getBoolean("hold_boost", true)) {
                        control.begin(event, false)
                    }
                } else if (control.consume(event)) {
                    if (event.actionMasked == MotionEvent.ACTION_UP && playerControls.root.isVisible)
                        showController(force = true)
                    return@setOnTouchListener true
                }
                // The shrinking player can be caught in mid-air.
                if (event.actionMasked == MotionEvent.ACTION_DOWN && isAnimating && !isClosing && !isMaximized && panel?.isRunning == true) {
                    panel?.cancel()
                    isAnimating = false
                }
                if (!isAnimating) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            activePointerId = event.getPointerId(0)
                            val x = event.x
                            val y = event.y
                            lastX = x * slidingLayout.scaleX
                            lastY = y * slidingLayout.scaleY
                            statusBarSwipe = !isPortrait && y <= 100
                            downAction(event)
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            if (activePointerId == -1) {
                                val pointerIndex = event.actionIndex
                                val pointerId = event.getPointerId(pointerIndex)
                                val x = event.getX(pointerIndex)
                                val y = event.getY(pointerIndex)
                                if (x in 0f..playerLayout.width.toFloat() && y in 0f..playerLayout.height.toFloat()) {
                                    activePointerId = pointerId
                                    lastX = x * slidingLayout.scaleX
                                    lastY = y * slidingLayout.scaleY
                                    statusBarSwipe = !isPortrait && y <= 100
                                    downAction(event)
                                }
                            }
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (isMaximized) {
                                playerControls.root.dispatchTouchEvent(event)
                                if (!playerControls.progressBar.isPressed && !statusBarSwipe && activePointerId != -1) {
                                    val pointerIndex = event.findPointerIndex(activePointerId)
                                    if (pointerIndex != -1) {
                                        val y = event.getY(pointerIndex)
                                        val elapsed = event.eventTime - dragTime
                                        if (elapsed > 0L) {
                                            speedY = .45f * speedY + .55f * (event.rawY - dragY) * 1000f / elapsed
                                            dragTime = event.eventTime
                                            dragY = event.rawY
                                        }
                                        val translationY = y - lastY
                                        if (slidingLayout.translationY + translationY < 0) {
                                            slidingLayout.translationY = 0f
                                            lastY = y
                                        } else {
                                            slidingLayout.translationY += translationY
                                            lastY = y - translationY
                                        }
                                        if (slidingLayout.translationY < touchSlop) {
                                            if (!backgroundVisible) {
                                                enableBackground()
                                            }
                                        } else {
                                            if (backgroundVisible) {
                                                disableBackground()
                                            }
                                        }
                                    }
                                }
                            } else {
                                if (activePointerId != -1) {
                                    val pointerIndex = event.findPointerIndex(activePointerId)
                                    if (pointerIndex != -1) {
                                        val x = event.getX(pointerIndex) * slidingLayout.scaleX
                                        val y = event.getY(pointerIndex) * slidingLayout.scaleY
                                        val translationX = x - lastX
                                        val translationY = y - lastY
                                        slidingLayout.translationX += translationX
                                        if (moveFreely) {
                                            slidingLayout.translationY += translationY
                                        }
                                        lastX = x - translationX
                                        lastY = y - translationY
                                        trackPosition(event)
                                        if (isTap && ((startTranslationX - slidingLayout.translationX) !in touchSlopRange || (startTranslationY - slidingLayout.translationY) !in touchSlopRange)) {
                                            isTap = false
                                        }
                                    }
                                }
                            }
                        }
                        MotionEvent.ACTION_POINTER_UP -> {
                            val pointerIndex = event.actionIndex
                            val pointerId = event.getPointerId(pointerIndex)
                            if (pointerId == activePointerId) {
                                var newId = -1
                                for (i in 0 until event.pointerCount) {
                                    val id = event.getPointerId(i)
                                    if (id != activePointerId) {
                                        val x = event.getX(i)
                                        val y = event.getY(i)
                                        if (x in 0f..playerLayout.width.toFloat() && y in 0f..playerLayout.height.toFloat()) {
                                            newId = id
                                            lastX = x * slidingLayout.scaleX
                                            lastY = y * slidingLayout.scaleY
                                            break
                                        }
                                    }
                                }
                                if (newId == -1) {
                                    upAction(event)
                                }
                                activePointerId = newId
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> upAction(event)
                    }
                }
                true
            }
            val grip = View(requireContext()).apply {
                contentDescription = getString(R.string.divider_help)
                fun handle(active: Boolean): android.graphics.drawable.Drawable {
                    val d = metrics.density
                    val side = ((if (active) 10 else 12)*d).toInt()
                    return android.graphics.drawable.InsetDrawable(
                        android.graphics.drawable.GradientDrawable().apply {
                            cornerRadius = 9*d
                            setStroke((1.5f*d).toInt().coerceAtLeast(1), if (active) 0xffdedee4.toInt() else 0x65ffffff)
                            setColor(if (active) 0xff08080a.toInt() else 0x99000000.toInt())
                        }, side, (9*d).toInt(), side, (9*d).toInt())
                }
                background = android.graphics.drawable.StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), handle(true))
                    addState(intArrayOf(), handle(false))
                }
            }
            chatLayout.addView(grip, android.widget.RelativeLayout.LayoutParams(
                (34*metrics.density).toInt(), (112*metrics.density).toInt()).apply {
                addRule(android.widget.RelativeLayout.ALIGN_PARENT_START)
                addRule(android.widget.RelativeLayout.CENTER_VERTICAL)
            })
            chatLayout.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                grip.isVisible = !isPortrait && isMaximized && useController && !isKeyboardShown
            }
            grip.isVisible = !isPortrait && isMaximized
            var downX = 0f
            var downWidth = 0
            var downFingerY = 0f
            var resizing = false
            var scrolling = false
            grip.setOnTouchListener { v, e ->
                fun forward(action: Int) {
                    val copy = MotionEvent.obtain(e)
                    copy.offsetLocation(v.left.toFloat(), v.top.toFloat())
                    copy.action = action
                    try { chatLinearLayout.dispatchTouchEvent(copy) } finally { copy.recycle() }
                }
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX
                        downFingerY = e.rawY
                        downWidth = chatWidthLandscape
                        scrolling = false
                        resizing = false
                        forward(MotionEvent.ACTION_DOWN)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = kotlin.math.abs(e.rawX-downX)
                        val dy = kotlin.math.abs(e.rawY-downFingerY)
                        if (!resizing && !scrolling && maxOf(dx,dy) > touchSlop) {
                            resizing = dx > dy * 1.5f
                            scrolling = !resizing
                            if (resizing) {
                                forward(MotionEvent.ACTION_CANCEL)
                                v.isPressed = true
                                v.parent.requestDisallowInterceptTouchEvent(true)
                                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            }
                        }
                        if (!resizing) {
                            forward(MotionEvent.ACTION_MOVE)
                            return@setOnTouchListener true
                        }
                        val total = slidingLayout.width - slidingLayout.paddingLeft - slidingLayout.paddingRight
                        val delta = (downX - e.rawX) * (if (v.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1)
                        if (total > 0 && (dragPercent != null || kotlin.math.abs(delta) > touchSlop)) {
                            dragPercent = Math.round(100f * (downWidth + delta) / total).coerceIn(18,35)
                            applyLandscapeChatWidth()
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (!resizing) {
                            forward(e.actionMasked)
                            return@setOnTouchListener true
                        }
                        v.isPressed = false
                        resizing = false
                        if (e.actionMasked == MotionEvent.ACTION_UP) dragPercent?.let { value ->
                            prefsForWidth.edit { putInt(C.LANDSCAPE_CHAT_PERCENT, value) }
                        }
                        dragPercent = null
                        applyLandscapeChatWidth()
                        v.parent.requestDisallowInterceptTouchEvent(false)
                    }
                }
                true
            }
            chatTouchView.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        chatStatusBarSwipe = !isPortrait && event.y <= 100
                        chatLinearLayout.dispatchTouchEvent(event)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (chatStatusBarSwipe) {
                            val cancel = MotionEvent.obtain(event)
                            cancel.action = MotionEvent.ACTION_CANCEL
                            try { chatLinearLayout.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                        } else {
                            chatLinearLayout.dispatchTouchEvent(event)
                        }
                    }
                    else -> chatLinearLayout.dispatchTouchEvent(event)
                }
                true
            }
            with(playerControls) {
                root.setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN && isMaximized &&
                        playbackService != null && playbackService?.type != BasePlaybackService.STREAM &&
                        prefsForWidth.getBoolean("hold_boost", true)) control.begin(event, false)
                    controllerTapDetector.onTouchEvent(event)
                }
                playPause.setOnClickListener {
                    showController(force = true)
                    playPause()
                }
                rewind.text = (requireContext().prefs().getString(C.PLAYER_REWIND, "10")?.toLongOrNull() ?: 10).toString()
                rewind.setOnClickListener {
                    showController(force = true)
                    rewind()
                }
                fastForward.text = (requireContext().prefs().getString(C.PLAYER_FORWARD, "10")?.toLongOrNull() ?: 10).toString()
                fastForward.setOnClickListener {
                    showController(force = true)
                    fastForward()
                }
                progressBar.addListener(
                    object : TimeBar.OnScrubListener {
                        override fun onScrubStart(timeBar: TimeBar, position: Long) {
                            scrubPreview?.close()
                            playbackService?.let { service ->
                                val length = getTotalDuration()?.takeIf { it > 0 }
                                    ?: service.durationSeconds?.times(1000L) ?: 0L
                                scrubPreview = ScrubPreview(binding.playerLayout, binding.playerControls.progressBar)
                                    .also { it.start(service, length, position) }
                            }
                            binding.playerControls.progressBar.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            binding.playerControls.progressBar.animate().scaleY(1.22f).setDuration(100L).start()
                            binding.playerControls.position.text = DateUtils.formatElapsedTime(position / 1000)
                            binding.playerControls.root.removeCallbacks(controllerHideAction)
                        }

                        override fun onScrubMove(timeBar: TimeBar, position: Long) {
                            scrubPreview?.move(position)
                            binding.playerControls.position.text = DateUtils.formatElapsedTime(position / 1000)
                        }

                        override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                            scrubPreview?.close()
                            scrubPreview = null
                            binding.playerControls.progressBar.animate().scaleY(1f).setDuration(140L).start()
                            if (!canceled) {
                                seek(position)
                            } else {
                                if (controllerAutoHide && controllerHideOnTouch) {
                                    binding.playerControls.root.postDelayed(controllerHideAction, 3000)
                                }
                            }
                        }
                    }
                )
                position.text = DateUtils.formatElapsedTime(0)
                duration.text = DateUtils.formatElapsedTime(0)
                subtitleView.setUserDefaultStyle()
                subtitleView.setUserDefaultTextSize()
            }
        }
    }

    fun start() {
        with(binding) {
            viewLifecycleOwner.lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    playbackService?.integrity?.collect {
                        (requireActivity() as? MainActivity)?.getNewIntegrityToken(it, childFragmentManager)
                    }
                }
            }
            if (playbackService?.type != BasePlaybackService.OFFLINE_VIDEO) {
                viewModel.isFollowingChannel(
                    requireContext().tokenPrefs().getString(C.USER_ID, null),
                    playbackService?.channelId,
                    playbackService?.channelLogin,
                    requireContext().prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0,
                    requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                    TwitchApiHelper.getGQLHeaders(requireContext(), true),
                    TwitchApiHelper.getHelixHeaders(requireContext()),
                )
                when (playbackService?.type) {
                    BasePlaybackService.STREAM -> {
                        playbackService?.channelLogin?.let {
                            viewModel.loadStreamInfo(
                                channelId = playbackService?.channelId,
                                channelLogin = it,
                                viewerCount = playbackService?.viewerCount,
                                loop = requireContext().prefs().getBoolean(C.CHAT_DISABLE, false) || !requireContext().prefs().getBoolean(C.CHAT_PUB_SUB_ENABLED, true),
                                networkLibrary = requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                                helixHeaders = TwitchApiHelper.getHelixHeaders(requireContext()),
                                gqlHeaders = TwitchApiHelper.getGQLHeaders(requireContext()),
                                enableIntegrity = requireContext().prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                            )
                        }
                    }
                    BasePlaybackService.VIDEO -> {
                        val videoId = playbackService?.videoId
                        if (!videoId.isNullOrBlank() && (requireContext().prefs().getBoolean(C.PLAYER_GAMES_BUTTON, true) || requireContext().prefs().getBoolean(C.PLAYER_MENU_GAMES, false))) {
                            viewModel.loadGamesList(
                                videoId,
                                requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                                TwitchApiHelper.getGQLHeaders(requireContext()),
                                requireContext().prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                            )
                        }
                    }
                }
            }
            if (playbackService?.restoreQuality == true) {
                playbackService?.restoreQuality = false
                changeQuality(playbackService?.previousQuality)
            }
            with(playerControls) {
                val channelLogin = playbackService?.channelLogin
                val channelName = playbackService?.channelName
                val displayName = if (channelLogin != null && !channelLogin.equals(channelName, true)) {
                    when (requireContext().prefs().getString(C.UI_NAME_DISPLAY, "0")) {
                        "0" -> "${channelName}(${channelLogin})"
                        "1" -> channelName
                        else -> channelLogin
                    }
                } else {
                    channelName
                }
                if (requireContext().prefs().getBoolean(C.PLAYER_CHANNEL, true)) {
                    channel.visibility = View.VISIBLE
                    channel.text = displayName
                    channel.setOnClickListener {
                        findNavController().navigate(
                            ChannelPagerFragmentDirections.actionGlobalChannelPagerFragment(
                                channelId = playbackService?.channelId,
                                channelLogin = playbackService?.channelLogin,
                                channelName = playbackService?.channelName,
                            )
                        )
                        minimize()
                    }
                }
                val titleText = playbackService?.title
                if (!titleText.isNullOrBlank() && requireContext().prefs().getBoolean(C.PLAYER_TITLE, true)) {
                    title.visibility = View.VISIBLE
                    title.text = titleText
                }
                val gameName = playbackService?.gameName
                if (!gameName.isNullOrBlank() && requireContext().prefs().getBoolean(C.PLAYER_CATEGORY, true)) {
                    category.visibility = View.VISIBLE
                    category.text = gameName
                    category.setOnClickListener {
                        findNavController().navigate(
                            if (requireContext().prefs().getBoolean(C.UI_GAME_PAGER, true)) {
                                GamePagerFragmentDirections.actionGlobalGamePagerFragment(
                                    gameId = playbackService?.gameId,
                                    gameSlug = playbackService?.gameSlug,
                                    gameName = gameName
                                )
                            } else {
                                GameMediaFragmentDirections.actionGlobalGameMediaFragment(
                                    gameId = playbackService?.gameId,
                                    gameSlug = playbackService?.gameSlug,
                                    gameName = gameName
                                )
                            }
                        )
                        minimize()
                    }
                }
                if (requireContext().prefs().getBoolean(C.PLAYER_MINIMIZE, true)) {
                    minimize.visibility = View.VISIBLE
                    minimize.setOnClickListener { minimize() }
                }
                if (requireContext().prefs().getBoolean(C.PLAYER_VOLUME_BUTTON, true)) {
                    volume.visibility = View.VISIBLE
                    volume.setOnClickListener {
                        showController(force = true)
                        showVolumeDialog()
                    }
                }
                if (requireContext().prefs().getBoolean(C.PLAYER_SETTINGS, true)) {
                    quality.visibility = View.VISIBLE
                    quality.setOnClickListener { anchor ->
                        showController(force = true)
                        showQualityDialog(anchor)
                    }
                }
                if (requireContext().prefs().getBoolean(C.PLAYER_MODE, false)) {
                    audioOnly.visibility = View.VISIBLE
                    audioOnly.setOnClickListener {
                        showController(force = true)
                        if (playbackService?.quality?.name == VideoQuality.AUDIO_ONLY_QUALITY) {
                            changeQuality(playbackService?.previousQuality)
                        } else {
                            changeQuality(playbackService?.qualities?.find { it.name == VideoQuality.AUDIO_ONLY_QUALITY })
                        }
                        changePlayerMode()
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && requireContext().prefs().getBoolean(C.PLAYER_AUDIO_COMPRESSOR_BUTTON, true)) {
                    audioCompressor.visibility = View.VISIBLE
                    if (requireContext().prefs().getBoolean(C.PLAYER_AUDIO_COMPRESSOR, false)) {
                        audioCompressor.setImageResource(R.drawable.baseline_audio_compressor_on_24dp)
                    } else {
                        audioCompressor.setImageResource(R.drawable.baseline_audio_compressor_off_24dp)
                    }
                    audioCompressor.setOnClickListener {
                        showController(force = true)
                        toggleAudioCompressor()
                    }
                }
                if (requireContext().prefs().getBoolean(C.PLAYER_MENU, true)) {
                    menu.visibility = View.VISIBLE
                    menu.setOnClickListener {
                        showController(force = true)
                        PlayerSettingsDialog.newInstance(
                            type = playbackService?.type,
                            speedText = getCurrentSpeed()?.let { speed ->
                                PlayerSpeedDialog.formatSpeed(speed)
                            },
                            vodGames = !viewModel.gamesList.value.isNullOrEmpty()
                        ).show(childFragmentManager, "closeOnPip")
                    }
                }
                if (playbackService?.type == BasePlaybackService.STREAM) {
                    if (!requireContext().tokenPrefs().getString(C.USERNAME, null).isNullOrBlank() &&
                        (!TwitchApiHelper.getGQLHeaders(requireContext(), true)[C.HEADER_TOKEN].isNullOrBlank() ||
                                !TwitchApiHelper.getHelixHeaders(requireContext())[C.HEADER_TOKEN].isNullOrBlank())
                    ) {
                        if (requireContext().prefs().getBoolean(C.PLAYER_CHAT_BAR_TOGGLE, false) && !requireContext().prefs().getBoolean(C.CHAT_DISABLE, false)) {
                            toggleChatInput.visibility = View.VISIBLE
                            toggleChatInput.setOnClickListener {
                                showController(force = true)
                                toggleChatBar()
                            }
                        }
                        slidingLayout.viewTreeObserver.addOnGlobalLayoutListener {
                            if (slidingLayout.isKeyboardShown) {
                                if (!isKeyboardShown) {
                                    isKeyboardShown = true
                                    if (!isPortrait) {
                                        chatLayout.updateLayoutParams { width = (slidingLayout.width / 1.8f).toInt() }
                                        showStatusBar()
                                    }
                                }
                            } else {
                                if (isKeyboardShown) {
                                    isKeyboardShown = false
                                    chatLayout.clearFocus()
                                    if (!isPortrait) {
                                        chatLayout.updateLayoutParams { width = chatWidthLandscape }
                                        if (isMaximized) {
                                            hideStatusBar()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    viewLifecycleOwner.lifecycleScope.launch {
                        repeatOnLifecycle(Lifecycle.State.STARTED) {
                            viewModel.stream.collectLatest { stream ->
                                if (stream != null) {
                                    stream.id?.let {
                                        playbackService?.streamId = it
                                        chatFragment?.updateStreamId(it)
                                    }
                                    if (requireContext().prefs().getBoolean(C.CHAT_DISABLE, false) ||
                                        !requireContext().prefs().getBoolean(C.CHAT_PUB_SUB_ENABLED, true) ||
                                        viewersText.text.isNullOrBlank()
                                    ) {
                                        updateViewerCount(stream.viewerCount)
                                    }
                                    if (requireContext().prefs().getBoolean(C.CHAT_DISABLE, false) ||
                                        !requireContext().prefs().getBoolean(C.CHAT_PUB_SUB_ENABLED, true) ||
                                        title.text.isNullOrBlank() ||
                                        category.text.isNullOrBlank()
                                    ) {
                                        updateStreamInfo(stream.title, stream.gameId, stream.gameSlug, stream.gameName)
                                    }
                                    if (requireContext().prefs().getBoolean(C.PLAYER_SHOW_UPTIME, true) &&
                                        !uptimeLayout.isVisible
                                    ) {
                                        stream.createdAt?.let { date ->
                                            Instant.parseOrNull(date)?.toEpochMilliseconds()?.takeIf { ms -> ms > 0 }?.let { createdAt ->
                                                updateUptime(createdAt)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    viewLifecycleOwner.lifecycleScope.launch {
                        repeatOnLifecycle(Lifecycle.State.STARTED) {
                            viewModel.unlistedVideoQualities.collectLatest { qualities ->
                                if (qualities != null) {
                                    if (qualities.isNotBlank()) {
                                        (requireActivity() as MainActivity).startVideo(Video(), 0, qualities = qualities)
                                    } else {
                                        Toast.makeText(requireContext(), R.string.video_not_found, Toast.LENGTH_SHORT).show()
                                    }
                                    viewModel.unlistedVideoQualities.value = null
                                }
                            }
                        }
                    }
                    setupKickButton()
                    if (requireContext().prefs().getBoolean(C.PLAYER_RESTART, true)) {
                        restart.visibility = View.VISIBLE
                        restart.setOnClickListener {
                            showController(force = true)
                            restartPlayer()
                        }
                    }
                    if (requireContext().prefs().getBoolean(C.PLAYER_SEEK_LIVE, false)) {
                        seekLive.visibility = View.VISIBLE
                        seekLive.setOnClickListener {
                            showController(force = true)
                            seekToLivePosition()
                        }
                    }
                    if (requireContext().prefs().getBoolean(C.PLAYER_VIEWER_LIST, false)) {
                        viewersLayout.setOnClickListener {
                            showController(force = true)
                            openViewerList()
                        }
                    }
                    if (requireContext().prefs().getBoolean(C.PLAYER_SHOW_UPTIME, true)) {
                        playbackService?.createdAt?.let {
                            Instant.parseOrNull(it)?.toEpochMilliseconds()?.takeIf { ms -> ms > 0 }?.let { createdAt ->
                                updateUptime(createdAt)
                            }
                        }
                    }
                    rewind.visibility = View.GONE
                    fastForward.visibility = View.GONE
                    position.visibility = View.GONE
                    progressBar.visibility = View.GONE
                    duration.visibility = View.GONE
                    updateStreamInfo(
                        playbackService?.title,
                        playbackService?.gameId,
                        playbackService?.gameSlug,
                        playbackService?.gameName
                    )
                    updateViewerCount(playbackService?.viewerCount)
                } else {
                    if (playbackService?.type == BasePlaybackService.VIDEO) setupKickButton()
                    if (requireContext().prefs().getBoolean(C.PLAYER_SPEED_BUTTON, true)) {
                        speed.visibility = View.VISIBLE
                        speed.setOnClickListener {
                            showController(force = true)
                            gestures?.cycle()
                        }
                    }
                }
                if (playbackService?.type == BasePlaybackService.VIDEO) {
                    if (requireContext().prefs().getBoolean(C.PLAYER_MENU_BOOKMARK, true)) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            repeatOnLifecycle(Lifecycle.State.STARTED) {
                                viewModel.isBookmarked.collectLatest {
                                    if (it != null) {
                                        (childFragmentManager.findFragmentByTag("closeOnPip") as? PlayerSettingsDialog?)?.setBookmarkText(it)
                                        viewModel.isBookmarked.value = null
                                    }
                                }
                            }
                        }
                    }
                    if (!playbackService?.videoId.isNullOrBlank() && (requireContext().prefs().getBoolean(C.PLAYER_GAMES_BUTTON, true) || requireContext().prefs().getBoolean(C.PLAYER_MENU_GAMES, false))) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            repeatOnLifecycle(Lifecycle.State.STARTED) {
                                viewModel.gamesList.collectLatest { list ->
                                    if (!list.isNullOrEmpty()) {
                                        if (requireContext().prefs().getBoolean(C.PLAYER_GAMES_BUTTON, true)) {
                                            vodGames.visibility = View.VISIBLE
                                            vodGames.setOnClickListener {
                                                showController(force = true)
                                                showVodGames()
                                            }
                                        }
                                        (childFragmentManager.findFragmentByTag("closeOnPip") as? PlayerSettingsDialog?)?.setVodGames()
                                    }
                                }
                            }
                        }
                    }
                }
                if (playbackService?.type == BasePlaybackService.CLIP) {
                    val videoId = playbackService?.videoId
                    if (!videoId.isNullOrBlank()) {
                        binding.watchVideo.visibility = View.VISIBLE
                        binding.watchVideo.setOnClickListener {
                            viewLifecycleOwner.lifecycleScope.launch {
                                val offset = playbackService?.videoOffsetSeconds?.let {
                                    (it * 1000) + (getCurrentPosition() ?: 0)
                                } ?: 0
                                (requireActivity() as MainActivity).startVideo(
                                    Video(
                                        id = videoId,
                                        channelId = playbackService?.channelId,
                                        channelLogin = playbackService?.channelLogin,
                                        channelName = playbackService?.channelName,
                                        channelImageURL = playbackService?.channelImage,
                                        createdAt = playbackService?.videoCreatedAt,
                                        animatedPreviewURL = playbackService?.videoAnimatedPreviewURL,
                                    ),
                                    offset,
                                    true
                                )
                            }
                        }
                    }
                } else {
                    if (requireContext().prefs().getBoolean(C.PLAYER_SLEEP, false)) {
                        sleepTimer.visibility = View.VISIBLE
                        sleepTimer.setOnClickListener {
                            showController(force = true)
                            showSleepTimerDialog()
                        }
                    }
                }
                if (playbackService?.type != BasePlaybackService.OFFLINE_VIDEO) {
                    if (playbackService?.loaded == true) {
                        quality.isEnabled = true
                        quality.setColorFilter(Color.WHITE)
                        download.isEnabled = true
                        download.setColorFilter(Color.WHITE)
                        audioOnly.isEnabled = true
                        audioOnly.setColorFilter(Color.WHITE)
                        setQualityText()
                    } else {
                        quality.isEnabled = false
                        quality.setColorFilter(Color.GRAY)
                        download.isEnabled = false
                        download.setColorFilter(Color.GRAY)
                        audioOnly.isEnabled = false
                        audioOnly.setColorFilter(Color.GRAY)
                    }
                    if (requireContext().prefs().getBoolean(C.PLAYER_DOWNLOAD, false)) {
                        download.visibility = View.VISIBLE
                        download.setOnClickListener {
                            showController(force = true)
                            showDownloadDialog()
                        }
                    }
                    val setting = requireContext().prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0
                    if (requireContext().prefs().getBoolean(C.PLAYER_FOLLOW, false) && (setting == 0 || setting == 1)) {
                        follow.visibility = View.VISIBLE
                        follow.setOnClickListener {
                            showController(force = true)
                            viewModel.isFollowing.value?.let {
                                if (it) {
                                    requireContext().getAlertDialogBuilder()
                                        .setMessage(getString(R.string.unfollow_channel, displayName))
                                        .setNegativeButton(getString(R.string.no), null)
                                        .setPositiveButton(getString(R.string.yes)) { _, _ ->
                                            viewModel.deleteFollowChannel(
                                                requireContext().tokenPrefs().getString(C.USER_ID, null),
                                                playbackService?.channelId,
                                                setting,
                                                requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                                                TwitchApiHelper.getGQLHeaders(requireContext(), true),
                                                requireContext().prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                                            )
                                        }
                                        .show()
                                } else {
                                    viewModel.saveFollowChannel(
                                        requireContext().tokenPrefs().getString(C.USER_ID, null),
                                        playbackService?.channelId,
                                        playbackService?.channelLogin,
                                        playbackService?.channelName,
                                        setting,
                                        requireContext().prefs().getBoolean(C.LIVE_NOTIFICATIONS_ENABLED, false),
                                        !requireContext().prefs().getBoolean(C.UI_ACTIVATE_NOTIFICATIONS_WHEN_FOLLOWING, true),
                                        playbackService?.createdAt,
                                        requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                                        TwitchApiHelper.getGQLHeaders(requireContext(), true),
                                        requireContext().prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                                    )
                                }
                            }
                        }
                        viewLifecycleOwner.lifecycleScope.launch {
                            repeatOnLifecycle(Lifecycle.State.STARTED) {
                                viewModel.isFollowing.collectLatest {
                                    if (it != null) {
                                        if (it) {
                                            follow.setImageResource(R.drawable.baseline_favorite_black_24)
                                        } else {
                                            follow.setImageResource(R.drawable.baseline_favorite_border_black_24)
                                        }
                                    }
                                }
                            }
                        }
                        viewLifecycleOwner.lifecycleScope.launch {
                            repeatOnLifecycle(Lifecycle.State.STARTED) {
                                viewModel.follow.collectLatest { pair ->
                                    if (pair != null) {
                                        val following = pair.first
                                        val errorMessage = pair.second
                                        if (!errorMessage.isNullOrBlank()) {
                                            Toast.makeText(requireContext(), errorMessage, Toast.LENGTH_SHORT).show()
                                        } else {
                                            if (following) {
                                                Toast.makeText(requireContext(), getString(R.string.now_following, displayName), Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(requireContext(), getString(R.string.unfollowed, displayName), Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        viewModel.follow.value = null
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val currentChatFragment = (childFragmentManager.findFragmentById(R.id.chatFragmentContainer) as? ChatFragment)
            if (currentChatFragment != null) {
                chatFragment = currentChatFragment
            } else {
                val fragment = when (playbackService?.type) {
                    BasePlaybackService.STREAM -> ChatFragment.newInstance(
                        playbackService?.channelId,
                        playbackService?.channelLogin,
                        playbackService?.channelName,
                        playbackService?.streamId,
                    )
                    BasePlaybackService.VIDEO -> ChatFragment.newInstance(
                        playbackService?.channelId,
                        playbackService?.channelLogin,
                        playbackService?.videoId,
                        playbackService?.createdAt,
                        0,
                    )
                    BasePlaybackService.CLIP -> ChatFragment.newInstance(
                        playbackService?.channelId,
                        playbackService?.channelLogin,
                        playbackService?.videoId,
                        playbackService?.videoCreatedAt,
                        playbackService?.videoOffsetSeconds.takeIf { it != -1 },
                    )
                    BasePlaybackService.OFFLINE_VIDEO -> ChatFragment.newLocalInstance(
                        playbackService?.channelId,
                        playbackService?.channelLogin,
                        playbackService?.videoCreatedAt ?: playbackService?.createdAt?.takeIf { playbackService?.clipId == null },
                        playbackService?.chatUrl,
                    )
                    else -> null
                }
                if (fragment != null) {
                    childFragmentManager.beginTransaction().replace(R.id.chatFragmentContainer, fragment).commit()
                }
                chatFragment = fragment
            }
        }
    }

    private fun initLayout() {
        with(binding) {
            if (isPortrait) {
                requireActivity().window.decorView.setOnSystemUiVisibilityChangeListener(null)
                showStatusBar()
                playerLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                    height = ViewGroup.LayoutParams.MATCH_PARENT
                    marginEnd = 0
                }
                chatLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                    height = ViewGroup.LayoutParams.MATCH_PARENT
                    gravity = Gravity.BOTTOM
                }
                if (isMaximized) {
                    chatLayout.visibility = View.VISIBLE
                } else {
                    chatLayout.visibility = View.GONE
                    val (minimizedScaleX, minimizedScaleY) = getScaleValues()
                    slidingLayout.scaleX = minimizedScaleX
                    slidingLayout.scaleY = minimizedScaleY
                    slidingLayout.doOnPreDraw {
                        val (minimizedScaleX, minimizedScaleY) = getScaleValues()
                        val windowInsets = ViewCompat.getRootWindowInsets(requireView())
                        val insets = windowInsets?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                        val keyboardInsets = windowInsets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom?.let { if (it > 0) it - (insets?.bottom ?: 0) else it } ?: 0
                        val playerHeight = (slidingLayout.width / (16f / 9f)).toInt()
                        val scaledXDiff = (slidingLayout.width * (1f - minimizedScaleX)) / 2
                        val scaledYDiff = (slidingLayout.height * (1f - minimizedScaleY)) / 2
                        val navBarHeight = requireView().rootView.findViewById<LinearLayout>(R.id.navBarContainer)?.height?.takeIf { it > 0 }?.let { it - keyboardInsets } ?: (insets?.bottom ?: 0)
                        val newX = slidingLayout.width - (insets?.right ?: 0) - (slidingLayout.width * minimizedScaleX) - (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20F, resources.displayMetrics) * minimizedScaleX)
                        val newY = slidingLayout.height - navBarHeight - (playerHeight * minimizedScaleY) - (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 30F, resources.displayMetrics) * minimizedScaleY)
                        slidingLayout.translationX = 0f - scaledXDiff - ((insets?.left ?: 0) * minimizedScaleX) + newX
                        slidingLayout.translationY = 0f - scaledYDiff - ((insets?.top ?: 0) * minimizedScaleY) + newY
                    }
                }
                aspectRatioFrameLayout.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                playerLayout.isPortrait = true
                chatLayout.isPortrait = true
                with(playerControls) {
                    if (requireContext().prefs().getBoolean(C.PLAYER_FULLSCREEN, true)) {
                        fullscreen.visibility = View.VISIBLE
                        fullscreen.setImageResource(R.drawable.baseline_fullscreen_black_24)
                        fullscreen.setOnClickListener {
                            showController(force = true)
                            requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                    }
                    aspectRatio.visibility = View.GONE
                    toggleChat.visibility = View.GONE
                }
            } else {
                requireActivity().window.decorView.setOnSystemUiVisibilityChangeListener {
                    if (!isKeyboardShown && isMaximized && activity != null) {
                        hideStatusBar()
                    }
                }
                if (isMaximized) {
                    hideStatusBar()
                    val chatWidth = if (isChatOpen) chatWidthLandscape else 0
                    playerLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                        width = ViewGroup.LayoutParams.MATCH_PARENT
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                        marginEnd = chatWidth
                    }
                    chatLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                        width = chatWidthLandscape
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                        gravity = Gravity.END
                    }
                    if (isChatOpen) {
                        chatLayout.visibility = View.VISIBLE
                        if (requireView().findViewById<Button>(R.id.btnDown)?.isVisible == false) {
                            requireView().findViewById<RecyclerView>(R.id.recyclerView)?.let { recyclerView ->
                                recyclerView.adapter?.itemCount?.let { recyclerView.scrollToPosition(it - 1) }
                            }
                        }
                    } else {
                        chatLayout.visibility = View.GONE
                    }
                } else {
                    showStatusBar()
                    playerLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                        width = ViewGroup.LayoutParams.MATCH_PARENT
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                        marginEnd = 0
                    }
                    chatLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                        width = chatWidthLandscape
                        height = ViewGroup.LayoutParams.MATCH_PARENT
                        gravity = Gravity.END
                    }
                    chatLayout.visibility = View.GONE
                    val (minimizedScaleX, minimizedScaleY) = getScaleValues()
                    slidingLayout.scaleX = minimizedScaleX
                    slidingLayout.scaleY = minimizedScaleY
                    slidingLayout.doOnPreDraw {
                        val (minimizedScaleX, minimizedScaleY) = getScaleValues()
                        val windowInsets = ViewCompat.getRootWindowInsets(requireView())
                        val insets = windowInsets?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                        val keyboardInsets = windowInsets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom?.let { if (it > 0) it - (insets?.bottom ?: 0) else it } ?: 0
                        val playerWidth = slidingLayout.width - getHorizontalInsets(windowInsets)
                        val scaledXDiff = (slidingLayout.width * (1f - minimizedScaleX)) / 2
                        val scaledYDiff = (slidingLayout.height * (1f - minimizedScaleY)) / 2
                        val navBarHeight = requireView().rootView.findViewById<LinearLayout>(R.id.navBarContainer)?.height?.takeIf { it > 0 }?.let { it - keyboardInsets } ?: (insets?.bottom ?: 0)
                        val newX = slidingLayout.width - (insets?.right ?: 0) - (playerWidth * minimizedScaleX) - (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20F, resources.displayMetrics) * minimizedScaleX)
                        val newY = slidingLayout.height - navBarHeight - (slidingLayout.height * minimizedScaleY) - (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 30F, resources.displayMetrics) * minimizedScaleY)
                        slidingLayout.translationX = 0f - scaledXDiff - ((insets?.left ?: 0) * minimizedScaleX) + newX
                        slidingLayout.translationY = 0f - scaledYDiff - ((insets?.top ?: 0) * minimizedScaleY) + newY
                    }
                }
                aspectRatioFrameLayout.resizeMode = if (isMaximized && isChatOpen) AspectRatioFrameLayout.RESIZE_MODE_FIT else resizeMode
                playerLayout.isPortrait = false
                chatLayout.isPortrait = false
                with(playerControls) {
                    if (requireContext().prefs().getBoolean(C.PLAYER_FULLSCREEN, true)) {
                        fullscreen.visibility = View.VISIBLE
                        fullscreen.setImageResource(R.drawable.baseline_fullscreen_exit_black_24)
                        fullscreen.setOnClickListener {
                            showController(force = true)
                            requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                        }
                    }
                    if (requireContext().prefs().getBoolean(C.PLAYER_ASPECT, true)) {
                        aspectRatio.visibility = View.VISIBLE
                        aspectRatio.setOnClickListener {
                            showController(force = true)
                            setResizeMode()
                        }
                    }
                    if (requireContext().prefs().getBoolean(C.PLAYER_CHAT_TOGGLE, true) && !requireContext().prefs().getBoolean(C.CHAT_DISABLE, false)) {
                        toggleChat.visibility = View.VISIBLE
                        if (isChatOpen) {
                            toggleChat.setImageResource(R.drawable.baseline_speaker_notes_off_black_24)
                            toggleChat.setOnClickListener {
                                showController(force = true)
                                hideChat()
                            }
                        } else {
                            toggleChat.setImageResource(R.drawable.baseline_speaker_notes_black_24)
                            toggleChat.setOnClickListener {
                                showController(force = true)
                                showChat()
                            }
                        }
                    }
                }
            }
        }
    }

    fun setResizeMode() {
        if (!isPortrait && isChatOpen) {
            // Allow cropping beside chat, but never distort the video or overwrite full-screen preferences.
            val frame = binding.aspectRatioFrameLayout
            frame.resizeMode = if (frame.resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT)
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            return
        }
        resizeMode = (resizeMode + 1).let { if (it < 5) it else 0 }
        binding.aspectRatioFrameLayout.resizeMode = resizeMode
        requireContext().prefs().edit { putInt(C.ASPECT_RATIO_LANDSCAPE, resizeMode) }
    }

    fun showSleepTimerDialog() {
        if (requireContext().prefs().getBoolean(C.SLEEP_TIMER_USE_TIME_PICKER, false)) {
            if (((activity as? MainActivity)?.getSleepTimerTimeLeft() ?: 0) > 0L) {
                requireContext().getAlertDialogBuilder()
                    .setMessage(getString(R.string.stop_sleep_timer_message))
                    .setPositiveButton(getString(R.string.yes)) { _, _ ->
                        onSleepTimerChanged(-1L, 0, 0, requireContext().prefs().getBoolean(C.SLEEP_TIMER_LOCK, false))
                    }
                    .setNegativeButton(getString(R.string.no), null)
                    .show()
            } else {
                val savedValue = requireContext().prefs().getInt(C.SLEEP_TIMER_TIME, 15)
                val picker = MaterialTimePicker.Builder()
                    .setTimeFormat(if (DateFormat.is24HourFormat(requireContext())) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
                    .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                    .setHour(savedValue / 60)
                    .setMinute(savedValue % 60)
                    .build()
                picker.addOnPositiveButtonClickListener {
                    val minutes = TwitchApiHelper.getMinutesLeft(picker.hour, picker.minute)
                    onSleepTimerChanged(minutes * 60_000L, minutes / 60, minutes % 60, requireContext().prefs().getBoolean(C.SLEEP_TIMER_LOCK, false))
                    requireContext().prefs().edit {
                        putInt(C.SLEEP_TIMER_TIME, picker.hour * 60 + picker.minute)
                    }
                }
                picker.show(childFragmentManager, null)
            }
        } else {
            SleepTimerDialog.newInstance((activity as? MainActivity)?.getSleepTimerTimeLeft() ?: 0).show(childFragmentManager, null)
        }
    }

    fun getQualities(): List<Pair<String, VideoQuality>>? {
        val qualities = playbackService?.qualities
        return if (!qualities.isNullOrEmpty()) {
            val hideCodecs = qualities.all {
                val codec = it.codecs?.substringBefore('.')
                codec == "avc1" || codec == "mp4a" || codec.isNullOrBlank()
            }
            qualities.map { quality ->
                when (quality.name) {
                    VideoQuality.AUTO_QUALITY -> getString(R.string.auto)
                    VideoQuality.SOURCE_QUALITY -> getString(R.string.source)
                    VideoQuality.AUDIO_ONLY_QUALITY -> getString(R.string.audio_only)
                    VideoQuality.CHAT_ONLY_QUALITY -> getString(R.string.chat_only)
                    else -> {
                        val frameRate = quality.name?.substringAfter("p", "")?.takeWhile { it.isDigit() }?.toIntOrNull()
                        val qualityName = if (frameRate != null && frameRate <= 30) {
                            quality.name.substring(0, quality.name.indexOf('p') + 1)
                        } else {
                            quality.name.toString()
                        }
                        if (hideCodecs) {
                            qualityName
                        } else {
                            val codec = quality.codecs?.substringBefore('.')
                            val codecName = when {
                                codec == "av01" -> "AV1"
                                codec == "hev1" || codec == "hvc1" -> "H.265"
                                codec == "avc1" || codec.isNullOrBlank() -> "H.264"
                                else -> codec
                            }
                            "$qualityName $codecName"
                        }
                    }
                } to quality
            }
        } else null
    }

    fun showQualityDialog(anchor: View? = null) {
        val qualities = getQualities()
        if (!qualities.isNullOrEmpty()) {
            val labels = qualities.map { it.first }
            val checkedIndex = qualities.indexOf(qualities.find { it.second.name == playbackService?.quality?.name && it.second.url == playbackService?.quality?.url })
            val targetAnchor = anchor ?: binding.playerControls.quality.takeIf { it.isVisible }
            if (targetAnchor != null) {
                activeSpeedPopup?.dismiss()
                activeQualityPopup?.dismiss()
                activeQualityPopup = PlayerQualityPopup(
                    context = requireContext(),
                    items = labels,
                    checkedIndex = checkedIndex,
                    onQualitySelected = { index ->
                        val selected = qualities.getOrNull(index)?.second
                        changeQuality(selected)
                        changePlayerMode()
                        setQualityText()
                    },
                ).also { it.showBelow(targetAnchor) }
            } else {
                RadioButtonDialogFragment.newInstance(
                    REQUEST_CODE_QUALITY,
                    labels,
                    qualities.map { it.second.name.toString() }.toTypedArray(),
                    qualities.map { it.second.url.toString() }.toTypedArray(),
                    checkedIndex
                ).show(childFragmentManager, "closeOnPip")
            }
        }
    }

    fun cycleSpeed() { gestures?.cycle() }

    fun showSpeedDialog(anchor: View? = null) {
        val speed = getCurrentSpeed()
        if (speed != null) {
            val targetAnchor = anchor ?: binding.playerControls.speed.takeIf { it.isVisible }
            if (targetAnchor != null) {
                activeQualityPopup?.dismiss()
                activeSpeedPopup?.dismiss()
                activeSpeedPopup = PlayerSpeedPopup(
                    context = requireContext(),
                    currentSpeed = speed,
                    onSpeedChanged = { newSpeed ->
                        applyPlaybackSpeed(newSpeed)
                    },
                ).also { it.showBelow(targetAnchor) }
            } else {
                PlayerSpeedDialog.newInstance(speed).show(childFragmentManager, "closeOnPip")
            }
        }
    }

    fun applyPlaybackSpeed(speed: Float) {
        setPlaybackSpeed(speed)
        requireContext().prefs().edit { putFloat(C.PLAYER_SPEED, speed) }
        (childFragmentManager.findFragmentByTag("closeOnPip") as? PlayerSettingsDialog?)?.setSpeed(
            PlayerSpeedDialog.formatSpeed(speed)
        )
    }

    fun showVolumeDialog() {
        PlayerVolumeDialog.newInstance(getCurrentVolume()).show(childFragmentManager, "closeOnPip")
    }

    fun getTranslateAllMessages(): Boolean? {
        return if (!playbackService?.channelId.isNullOrBlank()) {
            chatFragment?.getTranslateAllMessages()
        } else null
    }

    fun saveTranslatedChannel() {
        playbackService?.channelId?.let {
            chatFragment?.saveTranslatedChannel(it)
        }
    }

    fun deleteTranslatedChannel() {
        playbackService?.channelId?.let {
            chatFragment?.deleteTranslatedChannel(it)
        }
    }

    fun toggleChatBar() {
        with(binding) {
            requireView().findViewById<LinearLayout>(R.id.messageView)?.let {
                if (it.isVisible) {
                    (requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(chatLayout.windowToken, 0)
                    chatLayout.clearFocus()
                    if (playbackService?.type == BasePlaybackService.STREAM && chatFragment?.emoteMenuIsVisible() == true) {
                        chatFragment?.toggleEmoteMenu(false)
                    }
                    it.visibility = View.GONE
                    requireContext().prefs().edit { putBoolean(C.KEY_CHAT_BAR_VISIBLE, false) }
                } else {
                    it.visibility = View.VISIBLE
                    requireContext().prefs().edit { putBoolean(C.KEY_CHAT_BAR_VISIBLE, true) }
                }
            }
        }
    }

    fun hideChat() {
        isChatOpen = false
        hideChatLayout()
        if (requireContext().prefs().getBoolean(C.PLAYER_CHAT_TOGGLE, true)) {
            binding.playerControls.toggleChat.apply {
                visibility = View.VISIBLE
                setImageResource(R.drawable.baseline_speaker_notes_black_24)
                setOnClickListener {
                    showController(force = true)
                    showChat()
                }
            }
        }
        requireContext().prefs().edit { putBoolean(C.KEY_CHAT_OPENED, false) }
    }

    fun showChat() {
        isChatOpen = true
        showChatLayout()
        if (requireContext().prefs().getBoolean(C.PLAYER_CHAT_TOGGLE, true)) {
            binding.playerControls.toggleChat.apply {
                visibility = View.VISIBLE
                setImageResource(R.drawable.baseline_speaker_notes_off_black_24)
                setOnClickListener {
                    showController(force = true)
                    hideChat()
                }
            }
        }
        requireContext().prefs().edit { putBoolean(C.KEY_CHAT_OPENED, true) }
        if (requireView().findViewById<Button>(R.id.btnDown)?.isVisible == false) {
            requireView().findViewById<RecyclerView>(R.id.recyclerView)?.let { recyclerView ->
                recyclerView.adapter?.itemCount?.let { recyclerView.scrollToPosition(it - 1) }
            }
        }
    }

    private fun hideChatLayout() {
        with(binding) {
            aspectRatioFrameLayout.resizeMode = if (isPortrait) AspectRatioFrameLayout.RESIZE_MODE_FIT else resizeMode
            aspectRatioFrameLayout.requestLayout()
            playerLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
                marginEnd = 0
            }
            (requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(chatLayout.windowToken, 0)
            chatLayout.clearFocus()
            chatLayout.visibility = View.GONE
        }
    }

    private fun showChatLayout() {
        with(binding) {
            aspectRatioFrameLayout.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            aspectRatioFrameLayout.requestLayout()
            playerLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
                marginEnd = chatWidthLandscape
            }
            chatLayout.updateLayoutParams<FrameLayout.LayoutParams> {
                width = chatWidthLandscape
                height = ViewGroup.LayoutParams.MATCH_PARENT
                gravity = Gravity.END
            }
            chatLayout.visibility = View.VISIBLE
        }
    }

    fun setQualityText() {
        (childFragmentManager.findFragmentByTag("closeOnPip") as? PlayerSettingsDialog?)?.let { dialog ->
            val label = getQualities()?.find { it.second == playbackService?.quality }?.first
            dialog.setQuality(label)
        }
    }

    fun updateViewerCount(viewerCount: Int?) {
        with(binding.playerControls) {
            if (viewerCount != null) {
                viewersText.text = TwitchApiHelper.formatCount(viewerCount, requireContext().prefs().getBoolean(C.UI_TRUNCATE_VIEW_COUNT, true))
                if (requireContext().prefs().getBoolean(C.PLAYER_VIEWER_ICON, true)) {
                    viewersIcon.visibility = View.VISIBLE
                }
            } else {
                viewersText.text = null
                viewersIcon.visibility = View.GONE
            }
        }
    }

    fun updateLiveStatus(live: Boolean, serverTime: Long?, channelLogin: String?) {
        if (channelLogin == playbackService?.channelLogin) {
            if (live) {
                restartPlayer()
            }
            updateUptime(serverTime?.times(1000))
        }
    }

    private fun updateUptime(uptimeMs: Long?) {
        with(binding.playerControls) {
            uptimeTimer.stop()
            if (uptimeMs != null && requireContext().prefs().getBoolean(C.PLAYER_SHOW_UPTIME, true)) {
                uptimeLayout.visibility = View.VISIBLE
                uptimeTimer.base = SystemClock.elapsedRealtime() + uptimeMs - System.currentTimeMillis()
                uptimeTimer.start()
                if (requireContext().prefs().getBoolean(C.PLAYER_VIEWER_ICON, true)) {
                    uptimeIcon.visibility = View.VISIBLE
                } else {
                    uptimeIcon.visibility = View.GONE
                }
            } else {
                uptimeLayout.visibility = View.GONE
            }
        }
    }

    fun updateStreamInfo(title: String?, gameId: String?, gameSlug: String?, gameName: String?) {
        playbackService?.title = title
        playbackService?.gameId = gameId
        playbackService?.gameSlug = gameSlug
        playbackService?.gameName = gameName
        binding.playerControls.title.apply {
            if (!title.isNullOrBlank() && requireContext().prefs().getBoolean(C.PLAYER_TITLE, true)) {
                text = title.trim()
                visibility = View.VISIBLE
            } else {
                text = null
                visibility = View.GONE
            }
        }
        binding.playerControls.category.apply {
            if (!gameName.isNullOrBlank() && requireContext().prefs().getBoolean(C.PLAYER_CATEGORY, true)) {
                text = gameName
                visibility = View.VISIBLE
                setOnClickListener {
                    findNavController().navigate(
                        if (requireContext().prefs().getBoolean(C.UI_GAME_PAGER, true)) {
                            GamePagerFragmentDirections.actionGlobalGamePagerFragment(
                                gameId = gameId,
                                gameSlug = gameSlug,
                                gameName = gameName
                            )
                        } else {
                            GameMediaFragmentDirections.actionGlobalGameMediaFragment(
                                gameId = gameId,
                                gameSlug = gameSlug,
                                gameName = gameName
                            )
                        }
                    )
                    minimize()
                }
            } else {
                text = null
                visibility = View.GONE
            }
        }
    }

    fun openViewerList() {
        playbackService?.channelLogin?.let { login ->
            PlayerViewerListDialog.newInstance(login).show(childFragmentManager, "closeOnPip")
        }
    }

    fun showVodGames() {
        viewModel.gamesList.value?.let {
            PlayerGamesDialog.newInstance(it).show(childFragmentManager, "closeOnPip")
        }
    }

    fun checkBookmark() {
        playbackService?.videoId?.let { viewModel.checkBookmark(it) }
    }

    fun saveBookmark() {
        viewModel.saveBookmark(
            filesDir = requireContext().filesDir.path,
            networkLibrary = requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
            helixHeaders = TwitchApiHelper.getHelixHeaders(requireContext()),
            gqlHeaders = TwitchApiHelper.getGQLHeaders(requireContext()),
            videoId = playbackService?.videoId,
            title = playbackService?.title,
            uploadDate = playbackService?.createdAt,
            durationSeconds = playbackService?.durationSeconds,
            type = playbackService?.videoType,
            animatedPreviewUrl = playbackService?.videoAnimatedPreviewURL,
            channelId = playbackService?.channelId,
            channelLogin = playbackService?.channelLogin,
            channelName = playbackService?.channelName,
            channelImage = playbackService?.channelImage,
            thumbnail = playbackService?.thumbnail,
            gameId = playbackService?.gameId,
            gameSlug = playbackService?.gameSlug,
            gameName = playbackService?.gameName,
        )
    }

    fun openTwitchVod() {
        val id = playbackService?.videoId?.toLongOrNull() ?: return
        val seconds = (getCurrentPosition() ?: 0L).coerceAtLeast(0L) / 1000L
        val time = "${seconds / 3600}h${seconds / 60 % 60}m${seconds % 60}s"
        val link = "https://www.twitch.tv/videos/$id?t=$time"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, link.toUri()).setPackage("tv.twitch.android.app"))
        } catch (_: android.content.ActivityNotFoundException) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT,link)
            },null))
        }
    }

    fun share() {
        when (playbackService?.type) {
            BasePlaybackService.STREAM -> {
                playbackService?.channelLogin?.let { channelLogin ->
                    startActivity(Intent.createChooser(Intent().apply {
                        action = Intent.ACTION_SEND
                        putExtra(Intent.EXTRA_TEXT, "https://twitch.tv/${channelLogin}")
                        playbackService?.channelName?.let {
                            putExtra(Intent.EXTRA_TITLE, it)
                        }
                        type = "text/plain"
                    }, null))
                }
            }
            BasePlaybackService.VIDEO -> {
                playbackService?.videoId?.let { videoId ->
                    val position = getCurrentPosition()?.let { position ->
                        val totalSeconds = position / 1000
                        val hours = (totalSeconds / 3600).let { if (it < 10) "0$it" else "$it" }
                        val minutes = ((totalSeconds % 3600) / 60).let { if (it < 10) "0$it" else "$it" }
                        val seconds = (totalSeconds % 60).let { if (it < 10) "0$it" else "$it" }
                        "?t=${hours}h${minutes}m${seconds}s"
                    } ?: ""
                    startActivity(Intent.createChooser(Intent().apply {
                        action = Intent.ACTION_SEND
                        putExtra(Intent.EXTRA_TEXT, "https://twitch.tv/videos/${videoId}${position}")
                        playbackService?.title?.let {
                            putExtra(Intent.EXTRA_TITLE, it)
                        }
                        type = "text/plain"
                    }, null))
                }
            }
            BasePlaybackService.CLIP -> {
                playbackService?.clipId?.let { clipId ->
                    playbackService?.channelLogin?.let { channelLogin ->
                        startActivity(Intent.createChooser(Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, "https://twitch.tv/${channelLogin}/clip/${clipId}")
                            playbackService?.title?.let {
                                putExtra(Intent.EXTRA_TITLE, it)
                            }
                            type = "text/plain"
                        }, null))
                    }
                }
            }
            BasePlaybackService.OFFLINE_VIDEO -> {
                playbackService?.quality?.url?.let { videoUrl ->
                    val uri = if (videoUrl.endsWith(".m3u8")) {
                        videoUrl.substringBefore("%2F").toUri()
                    } else {
                        videoUrl.toUri()
                    }
                    startActivity(Intent.createChooser(Intent().apply {
                        action = Intent.ACTION_SEND
                        setDataAndType(uri, requireContext().contentResolver.getType(uri))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                        playbackService?.title?.let {
                            putExtra(Intent.EXTRA_TITLE, it)
                        }
                    }, null))
                }
            }
        }
    }

    fun changePlayerMode() {
        with(binding) {
            if (canEnterPictureInPicture()) {
                if (!controllerHideOnTouch && !controllerIsAnimating && controllerAutoHide && !binding.playerControls.progressBar.isPressed) {
                    playerControls.root.postDelayed(controllerHideAction, 3000)
                }
                controllerHideOnTouch = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    requireActivity().packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
                    requireContext().prefs().getBoolean(C.PLAYER_PICTURE_IN_PICTURE, true)
                ) {
                    requireActivity().setPictureInPictureParams(
                        PictureInPictureParams.Builder().apply {
                            setAutoEnterEnabled(true)
                            setAspectRatio(if (shouldShowChatInPip()) Rational(9, 16) else Rational(16, 9))
                        }.build()
                    )
                }
            } else {
                controllerHideOnTouch = false
                showController(force = true)
                updateProgress()
                requireView().keepScreenOn = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    requireActivity().packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
                ) {
                    requireActivity().setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
                }
            }
        }
    }

    /** Top and bottom controls slide with the fade. */
    private fun placeControls() {
        val controls = _binding?.playerControls ?: return
        val offset = (1f - controls.root.alpha) * 14f * resources.displayMetrics.density
        controls.topLeftLayout.translationY = -offset
        controls.topRightLayout.translationY = -offset
        controls.bottomLeftLayout.translationY = offset
        controls.bottomRightLayout.translationY = offset
        controls.streamInfoLayout.translationY = offset
        controls.bottomLayout.translationY = offset
        controls.position.translationY = offset
        controls.duration.translationY = offset
    }

    protected fun showController(show: Boolean = true, force: Boolean = false) {
        if (!controllerIsAnimating) {
            if (!binding.playerControls.root.isVisible) {
                binding.playerControls.root.removeCallbacks(controllerHideAction)
                if (show) {
                    controllerAnimation = binding.playerControls.root.animate().apply {
                        alpha(1f)
                        setInterpolator(settleCurve).setDuration(220L)
                        setUpdateListener { placeControls() }
                        setListener(
                            object : AnimatorListenerAdapter() {
                                override fun onAnimationStart(animation: Animator) {
                                    controllerIsAnimating = true
                                    if (view != null) {
                                        binding.playerControls.root.visibility = View.VISIBLE
                                    }
                                }

                                override fun onAnimationEnd(animation: Animator) {
                                    controllerIsAnimating = false
                                    setListener(null)
                                    if (view != null && controllerAutoHide && controllerHideOnTouch && !binding.playerControls.progressBar.isPressed) {
                                        binding.playerControls.root.postDelayed(controllerHideAction, 3000)
                                    }
                                }
                            }
                        )
                        start()
                    }
                }
            } else {
                binding.playerControls.root.removeCallbacks(controllerHideAction)
                if (controllerAutoHide && controllerHideOnTouch && !binding.playerControls.progressBar.isPressed) {
                    binding.playerControls.root.postDelayed(controllerHideAction, 3000)
                }
            }
        } else {
            if (force) {
                controllerAnimation?.cancel()
                binding.playerControls.root.removeCallbacks(controllerHideAction)
                binding.playerControls.root.alpha = 1f
                placeControls()
                binding.playerControls.root.visibility = View.VISIBLE
                if (controllerAutoHide && controllerHideOnTouch && !binding.playerControls.progressBar.isPressed) {
                    binding.playerControls.root.postDelayed(controllerHideAction, 3000)
                }
            }
        }
    }

    private fun hideController(force: Boolean = false) {
        if (controllerIsAnimating && !force && binding.playerControls.root.alpha > 0f) {
            controllerAnimation?.setListener(null)?.cancel()
            controllerIsAnimating = false
            binding.playerControls.root.removeCallbacks(controllerHideAction)
        }
        if (!controllerIsAnimating && binding.playerControls.root.isVisible) {
            controllerAnimation = binding.playerControls.root.animate().apply {
                alpha(0f)
                setInterpolator(settleCurve).setDuration(170L)
                setUpdateListener { placeControls() }
                setListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationStart(animation: Animator) {
                            controllerIsAnimating = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            controllerIsAnimating = false
                            setListener(null)
                            if (view != null) {
                                binding.playerControls.root.visibility = View.GONE
                            }
                        }
                    }
                )
                start()
            }
        } else {
            if (force) {
                controllerAnimation?.cancel()
                binding.playerControls.root.alpha = 0f
                binding.playerControls.root.visibility = View.GONE
            }
        }
    }

    private fun showStatusBar() {
        if (isAdded) {
            WindowCompat.getInsetsController(
                requireActivity().window,
                requireActivity().window.decorView
            ).show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun hideStatusBar() {
        if (isAdded) {
            WindowCompat.getInsetsController(
                requireActivity().window,
                requireActivity().window.decorView
            ).hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun enableBackground() {
        backgroundVisible = true
        binding.playerBackground.setBackgroundColor(
            if (isPortrait) {
                backgroundColor ?: MaterialColors.getColor(binding.playerBackground, com.google.android.material.R.attr.colorSurface).also { backgroundColor = it }
            } else {
                Color.BLACK
            }
        )
        binding.playerBackground.isClickable = true
    }

    private fun disableBackground() {
        backgroundVisible = false
        binding.playerBackground.setBackgroundColor(Color.TRANSPARENT)
        binding.playerBackground.isClickable = false
    }

    private fun getHorizontalInsets(windowInsets: WindowInsetsCompat?): Int {
        return if (windowInsets != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && requireContext().prefs().getBoolean(C.PLAYER_ROUNDED_CORNER_PADDING, false)) {
                val rootWindowInsets = requireView().rootWindowInsets
                val topLeft = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
                val topRight = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)
                val bottomLeft = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
                val bottomRight = rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)
                val leftRadius = max(topLeft?.radius ?: 0, bottomLeft?.radius ?: 0)
                val rightRadius = max(topRight?.radius ?: 0, bottomRight?.radius ?: 0)
                if (requireContext().prefs().getBoolean(C.UI_DRAW_BEHIND_CUTOUTS, false)) {
                    leftRadius + rightRadius
                } else {
                    val cutoutInsets = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
                    max(cutoutInsets.left, leftRadius) + max(cutoutInsets.right, rightRadius)
                }
            } else {
                if (requireContext().prefs().getBoolean(C.UI_DRAW_BEHIND_CUTOUTS, false)) {
                    0
                } else {
                    val cutoutInsets = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
                    cutoutInsets.left + cutoutInsets.right
                }
            }
        } else 0
    }

    private fun getScaleValues(): Pair<Float, Float> {
        return if (isPortrait) {
            0.5f to 0.5f
        } else {
            0.3f to 0.325f
        }
    }

    fun getIsPortrait() = isPortrait

    fun applyLandscapeChatWidth() {
        if (isPortrait || isKeyboardShown || !isMaximized || !useController || view == null) return
        with(binding) {
            val panel = slidingLayout
            val available = panel.width - panel.paddingLeft - panel.paddingRight
            val height = panel.height - panel.paddingTop - panel.paddingBottom
            val percent = dragPercent ?: panel.context.prefs().getInt(C.LANDSCAPE_CHAT_PERCENT, 0)
            val next = landscapeChatWidth(available, height, resources.displayMetrics.density, percent)
            if (next <= 0 || next == chatWidthLandscape) return
            chatWidthLandscape = next
            chatLayout.updateLayoutParams { width = next }
            if (isChatOpen && chatLayout.isVisible) {
                playerLayout.updateLayoutParams<FrameLayout.LayoutParams> { marginEnd = next }
            }
        }
    }

    fun applyChatMotion() = chatFragment?.recoverAfterMotionChange()

    fun reloadEmotes() = chatFragment?.reloadEmotes()

    fun isActive() = chatFragment?.isActive()

    fun disconnect() = chatFragment?.disconnect()

    fun reconnect() = chatFragment?.reconnect()

    fun secondViewIsHidden() = _binding?.chatLayout?.isVisible == false && isMaximized

    fun canEnterPictureInPicture(): Boolean {
        val quality = playbackService?.quality
        return quality?.name != VideoQuality.AUDIO_ONLY_QUALITY &&  quality?.name != VideoQuality.CHAT_ONLY_QUALITY
    }

    private fun shouldShowChatInPip(): Boolean {
        val prefs = requireContext().prefs()
        return prefs.getBoolean(C.PLAYER_PIP_CHAT, true) && !prefs.getBoolean(C.CHAT_DISABLE, false)
    }

    protected fun setPipActions(playing: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            requireActivity().packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            requireContext().prefs().getBoolean(C.PLAYER_PICTURE_IN_PICTURE, true)
        ) {
            requireActivity().setPictureInPictureParams(
                PictureInPictureParams.Builder().apply {
                    setAspectRatio(if (shouldShowChatInPip()) Rational(9, 16) else Rational(16, 9))
                    setActions(listOf(
                        RemoteAction(
                            Icon.createWithResource(requireContext(), R.drawable.baseline_audiotrack_black_24),
                            getString(R.string.audio_only),
                            getString(R.string.audio_only),
                            PendingIntent.getBroadcast(
                                requireContext(),
                                REQUEST_CODE_AUDIO_ONLY,
                                Intent(MainActivity.INTENT_START_AUDIO_ONLY).setPackage(requireContext().packageName),
                                PendingIntent.FLAG_IMMUTABLE
                            )
                        ),
                        if (playing) {
                            RemoteAction(
                                Icon.createWithResource(requireContext(), R.drawable.baseline_pause_black_48),
                                getString(R.string.pause),
                                getString(R.string.pause),
                                PendingIntent.getBroadcast(
                                    requireContext(),
                                    REQUEST_CODE_PLAY_PAUSE,
                                    Intent(MainActivity.INTENT_PLAY_PAUSE_PLAYER).setPackage(requireContext().packageName),
                                    PendingIntent.FLAG_IMMUTABLE
                                )
                            )
                        } else {
                            RemoteAction(
                                Icon.createWithResource(requireContext(), R.drawable.baseline_play_arrow_black_48),
                                getString(R.string.resume),
                                getString(R.string.resume),
                                PendingIntent.getBroadcast(
                                    requireContext(),
                                    REQUEST_CODE_PLAY_PAUSE,
                                    Intent(MainActivity.INTENT_PLAY_PAUSE_PLAYER).setPackage(requireContext().packageName),
                                    PendingIntent.FLAG_IMMUTABLE
                                )
                            )
                        }
                    ))
                }.build()
            )
        }
    }

    override fun onResume() {
        super.onResume()
        applyLandscapeChatWidth()
        val isInPIPMode = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> requireActivity().isInPictureInPictureMode
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> !useController && isMaximized
            else -> false
        }
        if (isInPIPMode) {
            if (shouldShowChatInPip()) {
                binding.playerLayout.isPortrait = true
                binding.chatLayout.isPortrait = true
                binding.chatLayout.visibility = View.VISIBLE
                chatFragment?.setPipMode(true)
            } else if (isPortrait) {
                binding.chatLayout.visibility = View.GONE
            } else {
                hideChatLayout()
            }
            useController = false
        }
    }

    override fun initialize() {
        if (!started && playbackService?.started == true) {
            started = true
            start()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (panel?.isRunning == true && !isClosing) panel?.finish()
        with(binding) {
            isPortrait = newConfig.orientation == Configuration.ORIENTATION_PORTRAIT
            if (isMaximized) {
                enableBackground()
            } else {
                disableBackground()
            }
            val isInPIPMode = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> requireActivity().isInPictureInPictureMode
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> !useController && isMaximized
                else -> false
            }
            if (!isInPIPMode) {
                (requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(chatLayout.windowToken, 0)
                chatLayout.clearFocus()
                initLayout()
            }
            (childFragmentManager.findFragmentByTag("closeOnPip") as? PlayerSettingsDialog?)?.dismiss()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        with(binding) {
            if (isInPictureInPictureMode) {
                closeKick(true)
                if (panel?.isRunning == true) panel?.finish()
                if (!isMaximized) {
                    isMaximized = true
                    requireActivity().onBackPressedDispatcher.addCallback(this@PlayerFragment, backPressedCallback)
                    if (playbackService?.type == BasePlaybackService.STREAM && chatFragment?.emoteMenuIsVisible() == true) {
                        chatFragment?.toggleBackPressedCallback(true)
                    }
                    slidingLayout.translationX = 0f
                    slidingLayout.translationY = 0f
                    slidingLayout.scaleX = 1f
                    slidingLayout.scaleY = 1f
                }
                if (shouldShowChatInPip()) {
                    playerLayout.isPortrait = true
                    chatLayout.isPortrait = true
                    chatLayout.visibility = View.VISIBLE
                    chatFragment?.setPipMode(true)
                } else if (isPortrait) {
                    chatLayout.visibility = View.GONE
                } else {
                    hideChatLayout()
                }
                useController = false
                controllerAnimation?.cancel()
                binding.playerControls.root.alpha = 0f
                binding.playerControls.root.visibility = View.GONE
                activeSpeedPopup?.dismiss()
                activeQualityPopup?.dismiss()
                // player dialog
                (childFragmentManager.findFragmentByTag("closeOnPip") as? BottomSheetDialogFragment)?.dismiss()
                // player chat message dialog
                (chatFragment?.childFragmentManager?.findFragmentByTag("messageDialog") as? BottomSheetDialogFragment)?.dismiss()
                (chatFragment?.childFragmentManager?.findFragmentByTag("replyDialog") as? BottomSheetDialogFragment)?.dismiss()
                (chatFragment?.childFragmentManager?.findFragmentByTag("imageDialog") as? BottomSheetDialogFragment)?.dismiss()
            } else {
                useController = true
                chatFragment?.setPipMode(false)
                initLayout()
            }
        }
    }

    override fun onPause() {
        scrubPreview?.close()
        scrubPreview = null
        gestures?.cancel()
        dragPercent = null
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        kickPanel?.resume()
    }

    override fun onStop() {
        gestures?.cancel()
        kickPanel?.pause()
        super.onStop()
        binding.playerControls.root.removeCallbacks(controllerHideAction)
    }

    private fun setupKickButton() {
        if (!requireContext().prefs().getBoolean("player_kick", true) || kickKey() == null) return
        with(binding.playerControls.kick) {
            visibility = View.VISIBLE
            setOnClickListener { openKick() }
            setOnLongClickListener {
                linkKick()
                true
            }
        }
    }

    fun minimize() {
        // A link can ask for this while a restored player has no view yet.
        if (_binding == null) minimizeWhenShown = true else minimize(null)
    }

    private fun minimize(velocity: Float?) {
        gestures?.cancel()
        closeKick(true)
        with(binding) {
            isMaximized = false
            if (playbackService?.type == BasePlaybackService.STREAM && chatFragment?.emoteMenuIsVisible() == true) {
                chatFragment?.toggleBackPressedCallback(false)
            }
            backPressedCallback.remove()
            useController = false
            hideController(true)
            fun animate() {
                // Maximized or closed again before this layout pass.
                if (view == null || isMaximized || isClosing) return
                val place = miniPlace()
                isAnimating = true
                disableBackground()
                panel?.animateTo(place.x, place.y, place.scaleX, place.scaleY, velocityY = velocity) {
                    isAnimating = false
                    activePointerId = -1
                }
            }
            if (isPortrait) {
                chatLayout.visibility = View.GONE
                slidingLayout.doOnLayout {
                    animate()
                }
            } else {
                showStatusBar()
                hideChatLayout()
                slidingLayout.doOnPreDraw {
                    animate()
                }
                val activity = requireActivity()
                activity.lifecycleScope.launch {
                    delay(500.milliseconds)
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                }
            }
        }
    }

    fun maximize() {
        with(binding) {
            isMaximized = true
            requireActivity().onBackPressedDispatcher.addCallback(this@PlayerFragment, backPressedCallback)
            if (playbackService?.type == BasePlaybackService.STREAM && chatFragment?.emoteMenuIsVisible() == true) {
                chatFragment?.toggleBackPressedCallback(true)
            }
            useController = true
            if (!controllerHideOnTouch) {
                showController(force = true)
                updateProgress()
            }
            if (isPortrait) {
                chatLayout.visibility = View.VISIBLE
            } else {
                hideStatusBar()
                if (isChatOpen) {
                    showChatLayout()
                }
            }
            isAnimating = true
            panel?.animateTo(0f, 0f, 1f, 1f) {
                isAnimating = false
                if (view != null) {
                    enableBackground()
                }
                activePointerId = -1
            }
        }
    }

    fun findUnlistedVideo() {
        val unavailableQualities = getUnavailableQualities()
        val qualities = if (unavailableQualities.isNotEmpty()) {
            mutableListOf<VideoQuality>().apply {
                playbackService?.qualities?.filter { !it.url.isNullOrBlank() }?.let { addAll(it) }
                addAll(unavailableQualities)
            }
                .sortedByDescending { it.bitrate }
                .sortedByDescending { it.frameRate }
                .sortedByDescending { it.resolution }
                .toMutableList().apply {
                    find { it.name?.startsWith("audio", true) == true }?.let { audio ->
                        remove(audio)
                        add(audio)
                    }
                }
        } else {
            playbackService?.qualities?.filter { !it.url.isNullOrBlank() }
        }
        viewModel.findUnlistedVideo(
            requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
            qualities,
            playbackService?.streamId,
            playbackService?.channelLogin,
            playbackService?.createdAt,
        )
    }

    fun showDownloadDialog() {
        if (playbackService?.loaded == true) {
            when (playbackService?.type) {
                BasePlaybackService.STREAM -> {
                    val qualities = playbackService?.qualities?.filter { !it.url.isNullOrBlank() }
                    DownloadDialog.newStreamInstance(
                        id = playbackService?.streamId,
                        channelId = playbackService?.channelId,
                        channelLogin = playbackService?.channelLogin,
                        channelName = playbackService?.channelName,
                        channelImage = playbackService?.channelImage,
                        gameId = playbackService?.gameId,
                        gameSlug = playbackService?.gameSlug,
                        gameName = playbackService?.gameName,
                        title = playbackService?.title,
                        thumbnail = playbackService?.thumbnail,
                        createdAt = playbackService?.createdAt,
                        qualityNames = qualities?.map { it.name.toString() }?.toTypedArray(),
                        qualityResolutions = qualities?.map { it.resolution.toString() }?.toTypedArray(),
                        qualityFrameRates = qualities?.map { it.frameRate.toString() }?.toTypedArray(),
                        qualityBitrates = qualities?.map { it.bitrate.toString() }?.toTypedArray(),
                        qualityCodecs = qualities?.map { it.codecs.toString() }?.toTypedArray(),
                        qualityUrls = qualities?.map { it.url.toString() }?.toTypedArray(),
                    ).show(childFragmentManager, null)
                }
                BasePlaybackService.VIDEO -> {
                    val qualities = playbackService?.qualities?.filter { !it.url.isNullOrBlank() }
                    DownloadDialog.newVideoInstance(
                        id = playbackService?.videoId,
                        channelId = playbackService?.channelId,
                        channelLogin = playbackService?.channelLogin,
                        channelName = playbackService?.channelName,
                        channelImage = playbackService?.channelImage,
                        gameId = playbackService?.gameId,
                        gameSlug = playbackService?.gameSlug,
                        gameName = playbackService?.gameName,
                        title = playbackService?.title,
                        thumbnail = playbackService?.thumbnail,
                        createdAt = playbackService?.createdAt,
                        durationSeconds = playbackService?.durationSeconds,
                        type = playbackService?.videoType,
                        animatedPreviewUrl = playbackService?.videoAnimatedPreviewURL,
                        totalDuration = getTotalDuration(),
                        currentPosition = getCurrentPosition(),
                        qualityNames = qualities?.map { it.name.toString() }?.toTypedArray(),
                        qualityResolutions = qualities?.map { it.resolution.toString() }?.toTypedArray(),
                        qualityFrameRates = qualities?.map { it.frameRate.toString() }?.toTypedArray(),
                        qualityBitrates = qualities?.map { it.bitrate.toString() }?.toTypedArray(),
                        qualityCodecs = qualities?.map { it.codecs.toString() }?.toTypedArray(),
                        qualityUrls = qualities?.map { it.url.toString() }?.toTypedArray(),
                    ).show(childFragmentManager, null)
                }
                BasePlaybackService.CLIP -> {
                    val qualities = playbackService?.qualities?.filter { !it.url.isNullOrBlank() }
                    DownloadDialog.newClipInstance(
                        id = playbackService?.clipId,
                        channelId = playbackService?.channelId,
                        channelLogin = playbackService?.channelLogin,
                        channelName = playbackService?.channelName,
                        channelImage = playbackService?.channelImage,
                        gameId = playbackService?.gameId,
                        gameSlug = playbackService?.gameSlug,
                        gameName = playbackService?.gameName,
                        title = playbackService?.title,
                        thumbnail = playbackService?.thumbnail,
                        createdAt = playbackService?.createdAt,
                        durationSeconds = playbackService?.durationSeconds,
                        videoId = playbackService?.videoId,
                        videoOffsetSeconds = playbackService?.videoOffsetSeconds,
                        videoCreatedAt = playbackService?.videoCreatedAt,
                        qualityNames = qualities?.map { it.name.toString() }?.toTypedArray(),
                        qualityResolutions = qualities?.map { it.resolution.toString() }?.toTypedArray(),
                        qualityFrameRates = qualities?.map { it.frameRate.toString() }?.toTypedArray(),
                        qualityBitrates = qualities?.map { it.bitrate.toString() }?.toTypedArray(),
                        qualityCodecs = qualities?.map { it.codecs.toString() }?.toTypedArray(),
                        qualityUrls = qualities?.map { it.url.toString() }?.toTypedArray(),
                    ).show(childFragmentManager, null)
                }
            }
        }
    }

    fun onSleepTimerChanged(durationMs: Long, hours: Int, minutes: Int, lockScreen: Boolean) {
        if (durationMs > 0L) {
            Toast.makeText(
                requireContext(),
                when {
                    hours == 0 -> getString(
                        R.string.playback_will_stop,
                        resources.getQuantityString(R.plurals.minutes, minutes, minutes)
                    )
                    minutes == 0 -> getString(
                        R.string.playback_will_stop,
                        resources.getQuantityString(R.plurals.hours, hours, hours)
                    )
                    else -> getString(
                        R.string.playback_will_stop_hours_minutes,
                        resources.getQuantityString(R.plurals.hours, hours, hours),
                        resources.getQuantityString(R.plurals.minutes, minutes, minutes)
                    )
                },
                Toast.LENGTH_LONG
            ).show()
        } else if (((activity as? MainActivity)?.getSleepTimerTimeLeft() ?: 0) > 0L) {
            Toast.makeText(requireContext(), R.string.timer_canceled, Toast.LENGTH_LONG).show()
        }
        if (lockScreen != requireContext().prefs().getBoolean(C.SLEEP_TIMER_LOCK, false)) {
            requireContext().prefs().edit { putBoolean(C.SLEEP_TIMER_LOCK, lockScreen) }
        }
        (activity as? MainActivity)?.setSleepTimer(durationMs)
    }

    override fun onChange(requestCode: Int, index: Int, text: CharSequence, tag: String?, tag2: String?) {
        when (requestCode) {
            REQUEST_CODE_QUALITY -> {
                changeQuality(playbackService?.qualities?.find { it.name == tag && it.url == tag2 })
                changePlayerMode()
                setQualityText()
            }
            REQUEST_CODE_SPEED -> {
                requireContext().prefs().getString(C.PLAYER_SPEED_LIST, PlayerSpeedDialog.DEFAULT_SPEED_LIST)?.split("\n")?.let { speeds ->
                    speeds.getOrNull(index)?.toFloatOrNull()?.let { speed ->
                        setPlaybackSpeed(speed)
                        requireContext().prefs().edit { putFloat(C.PLAYER_SPEED, speed) }
                        (childFragmentManager.findFragmentByTag("closeOnPip") as? PlayerSettingsDialog?)?.setSpeed(speed.toString())
                    }
                }
            }
        }
    }

    override fun onIntegrityTokenLoaded(callback: String?) {
        when (callback) {
            "refreshStream" -> {
                retry(callback)
                viewModel.isFollowingChannel(
                    requireContext().tokenPrefs().getString(C.USER_ID, null),
                    playbackService?.channelId,
                    playbackService?.channelLogin,
                    requireContext().prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0,
                    requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                    TwitchApiHelper.getGQLHeaders(requireContext(), true),
                    TwitchApiHelper.getHelixHeaders(requireContext()),
                )
            }
            "refreshVideo" -> {
                retry(callback)
                val videoId = playbackService?.videoId
                viewModel.isFollowingChannel(
                    requireContext().tokenPrefs().getString(C.USER_ID, null),
                    playbackService?.channelId,
                    playbackService?.channelLogin,
                    requireContext().prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0,
                    requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                    TwitchApiHelper.getGQLHeaders(requireContext(), true),
                    TwitchApiHelper.getHelixHeaders(requireContext()),
                )
                if (!videoId.isNullOrBlank() && (requireContext().prefs().getBoolean(C.PLAYER_GAMES_BUTTON, true) || requireContext().prefs().getBoolean(C.PLAYER_MENU_GAMES, false))) {
                    viewModel.loadGamesList(
                        videoId,
                        requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                        TwitchApiHelper.getGQLHeaders(requireContext()),
                        requireContext().prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                    )
                }
            }
            "refreshClip" -> {
                retry(callback)
                viewModel.isFollowingChannel(
                    requireContext().tokenPrefs().getString(C.USER_ID, null),
                    playbackService?.channelId,
                    playbackService?.channelLogin,
                    requireContext().prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0,
                    requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                    TwitchApiHelper.getGQLHeaders(requireContext(), true),
                    TwitchApiHelper.getHelixHeaders(requireContext()),
                )
            }
            "follow" -> {
                viewModel.saveFollowChannel(
                    requireContext().tokenPrefs().getString(C.USER_ID, null),
                    playbackService?.channelId,
                    playbackService?.channelLogin,
                    playbackService?.channelName,
                    requireContext().prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0,
                    requireContext().prefs().getBoolean(C.LIVE_NOTIFICATIONS_ENABLED, false),
                    !requireContext().prefs().getBoolean(C.UI_ACTIVATE_NOTIFICATIONS_WHEN_FOLLOWING, true),
                    playbackService?.createdAt,
                    requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                    TwitchApiHelper.getGQLHeaders(requireContext(), true),
                    requireContext().prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                )
            }
            "unfollow" -> {
                viewModel.deleteFollowChannel(
                    requireContext().tokenPrefs().getString(C.USER_ID, null),
                    playbackService?.channelId,
                    requireContext().prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0,
                    requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                    TwitchApiHelper.getGQLHeaders(requireContext(), true),
                    requireContext().prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                )
            }
        }
    }

    override fun onDestroyView() {
        closeKick(false)
        panel?.cancel()
        panel = null
        scrubPreview?.close()
        scrubPreview = null
        gestures?.cancel()
        gestures = null
        velocityTracker?.recycle()
        velocityTracker = null
        activeSpeedPopup?.dismiss()
        activeSpeedPopup = null
        activeQualityPopup?.dismiss()
        activeQualityPopup = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val REQUEST_CODE_QUALITY = 0
        private const val REQUEST_CODE_SPEED = 1
        private const val REQUEST_CODE_AUDIO_ONLY = 2
        private const val REQUEST_CODE_PLAY_PAUSE = 3
        const val KEY_OFFLINE = "offline"
    }
}
