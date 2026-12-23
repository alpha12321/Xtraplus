package com.github.andreyasadchy.xtra.ui.following.videos

import android.os.Bundle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.PagingData
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.XtraApp
import com.github.andreyasadchy.xtra.model.ui.Video
import com.github.andreyasadchy.xtra.ui.common.Scrollable
import com.github.andreyasadchy.xtra.ui.common.VideosAdapter
import com.github.andreyasadchy.xtra.ui.download.DownloadDialog
import com.github.andreyasadchy.xtra.ui.following.videos.FollowedVideosViewModel.Companion.FollowedVideosViewModelFactory
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.TwitchApiHelper
import com.github.andreyasadchy.xtra.util.prefs
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ContinueVodsFragment : Fragment(), Scrollable {
    private val viewModel: FollowedVideosViewModel by viewModels { FollowedVideosViewModelFactory }
    private val limit = MutableStateFlow(12)
    private val retry = MutableStateFlow(0)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val root = view as LinearLayout
        val context = requireContext()
        val prefs = context.prefs()
        val repo = (requireActivity().application as XtraApp).xtraModule.graphQLRepository
        val cardsAdapter = VideosAdapter(this, {
            DownloadDialog.newVideoInstance(
                id = it.id,
                channelId = it.channelId,
                channelLogin = it.channelLogin,
                channelName = it.channelName,
                channelImage = it.channelImage,
                gameId = it.gameId,
                gameSlug = it.gameSlug,
                gameName = it.gameName,
                title = it.title,
                thumbnail = it.thumbnail,
                createdAt = it.createdAt,
                durationSeconds = it.durationSeconds,
                type = it.type,
                animatedPreviewUrl = it.animatedPreviewURL,
            ).show(childFragmentManager, null)
        }, {
            viewModel.saveBookmark(
                requireContext().filesDir.path,
                it,
                requireContext().prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                TwitchApiHelper.getGQLHeaders(requireContext()),
                TwitchApiHelper.getHelixHeaders(requireContext()),
            )
        }, showResumeTime = true, removeResumePoint = { video ->
            video.id?.toLongOrNull()?.let { id ->
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.resume_remove)
                    .setMessage(getString(R.string.resume_remove_prompt, video.title?.takeIf { it.isNotBlank() } ?: "VOD $id"))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.resume_confirm_remove) { _, _ -> viewModel.removeResumePoint(id) }
                    .show()
            }
        })
        val list = RecyclerView(context).apply {
            id = R.id.recyclerView
            layoutManager = LinearLayoutManager(context)
            adapter = cardsAdapter
        }
        val status = TextView(context).apply { gravity = Gravity.CENTER }
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
        val more = MaterialButton(context).apply {
            setText(R.string.resume_more)
            setOnClickListener { limit.value += 12 }
        }
        val again = MaterialButton(context).apply {
            setText(R.string.resume_retry)
            setOnClickListener { retry.value++ }
        }
        val clearAll = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.resume_clear)
            isVisible = false
            setOnClickListener {
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.resume_clear_title)
                    .setMessage(R.string.resume_clear_prompt)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.resume_clear) { _, _ -> viewModel.clearResumePoints() }
                    .show()
            }
        }
        actions.addView(again)
        actions.addView(more)
        root.addView(clearAll, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END })
        val skeleton = com.github.andreyasadchy.xtra.ui.common.LoadingCards(context)
        root.addView(skeleton, LinearLayout.LayoutParams(-1, 0, 1f))
        list.isVisible = false
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(status, -1, -2)
        root.addView(actions, -1, -2)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            if (activity?.findViewById<LinearLayout>(R.id.navBarContainer)?.isVisible == false) {
                root.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            }
            insets
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch { viewModel.bookmarks.collectLatest { cardsAdapter.setBookmarksList(it) } }
                val cache = mutableMapOf<Long, Video?>()
                combine(viewModel.positions, limit, retry) { rows, count, _ ->
                    rows.filter { it.position > 0 && it.id > 0 } to count
                }.collectLatest { (rows, count) ->
                    val enabled = prefs.getBoolean(C.PLAYER_USE_VIDEO_POSITIONS, true)
                    val selected = if (enabled) rows.take(count) else emptyList()
                    clearAll.isVisible = enabled && rows.isNotEmpty()
                    cardsAdapter.setVideoPositions(selected)
                    more.isVisible = false
                    again.isVisible = false
                    status.isVisible = true
                    status.setText(R.string.resume_loading)
                    val network = prefs.getString(C.NETWORK_LIBRARY, C.OKHTTP)
                    val headers = TwitchApiHelper.getGQLHeaders(context, prefs.getBoolean(C.TOKEN_INCLUDE_TOKEN_VIDEO, true))
                    val cards = mutableListOf<Video>()
                    var failed = false
                    for (batch in selected.chunked(3)) {
                        coroutineScope {
                            batch.map { row ->
                                async {
                                    if (row.id !in cache) {
                                        val videoId = row.id.toString()
                                        try {
                                            val response = repo.loadQueryVideo(network, headers, videoId)
                                            val data = response.data
                                            if (data == null || (data.video == null && !response.errors.isNullOrEmpty())) {
                                                failed = true
                                            } else {
                                                cache[row.id] = data.video?.let {
                                                    Video(
                                                        id = videoId,
                                                        channelId = it.owner?.id,
                                                        channelLogin = it.owner?.login,
                                                        channelName = it.owner?.displayName,
                                                        channelImageURL = it.owner?.profileImageURL,
                                                        gameId = it.game?.id,
                                                        gameSlug = it.game?.slug,
                                                        gameName = it.game?.displayName,
                                                        title = it.title,
                                                        thumbnailURL = it.previewThumbnailURL,
                                                        createdAt = it.createdAt?.toString(),
                                                        durationSeconds = it.lengthSeconds,
                                                        type = it.broadcastType?.toString(),
                                                        animatedPreviewURL = it.animatedPreviewURL,
                                                    )
                                                }
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            failed = true
                                        }
                                    }
                                    cache[row.id]?.takeIf { video ->
                                        val duration = video.durationSeconds ?: 0
                                        duration <= 0 || row.position < duration * 1000L
                                    }
                                }
                            }.awaitAll().filterNotNull()
                        }.let { cards.addAll(it) }
                    }
                    cardsAdapter.submitData(viewLifecycleOwner.lifecycle, PagingData.from(cards.toList()))
                    more.isVisible = enabled && rows.size > count
                    again.isVisible = failed
                    status.isVisible = failed || cards.isEmpty()
                    status.setText(when {
                        !enabled -> R.string.resume_disabled
                        failed -> R.string.resume_failed
                        more.isVisible -> R.string.resume_older
                        else -> R.string.resume_empty
                    })
                    skeleton.setLoading(false, list, overlap = false)
                    list.isVisible = cards.isNotEmpty()
                    (status.layoutParams as LinearLayout.LayoutParams).apply {
                        weight = if (cards.isEmpty()) 1f else 0f
                        status.layoutParams = this
                    }
                }
            }
        }
    }

    override fun scrollToTop() {
        view?.findViewById<RecyclerView>(R.id.recyclerView)?.scrollToPosition(0)
    }
}
