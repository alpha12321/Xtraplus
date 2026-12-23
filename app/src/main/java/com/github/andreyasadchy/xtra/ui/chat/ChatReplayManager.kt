package com.github.andreyasadchy.xtra.ui.chat

import com.github.andreyasadchy.xtra.model.chat.Badge
import com.github.andreyasadchy.xtra.model.chat.ChatMessage
import com.github.andreyasadchy.xtra.model.chat.TwitchEmote
import com.github.andreyasadchy.xtra.model.chat.VideoChatMessage
import com.github.andreyasadchy.xtra.repository.GraphQLRepository
import com.github.andreyasadchy.xtra.util.C
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class ChatReplayManager(
    private val networkLibrary: String?,
    private val gqlHeaders: Map<String, String>,
    private val graphQLRepository: GraphQLRepository,
    private val json: Json,
    private val enableIntegrity: Boolean,
    private val videoId: String,
    private val createdAt: Long?,
    private val startTime: Long,
    private val getCurrentPosition: () -> Long?,
    private val getCurrentSpeed: () -> Float?,
    private val coroutineScope: CoroutineScope,
    private val listener: Listener,
) {
    private var cursor: String? = null
    private val list = mutableListOf<VideoChatMessage>()
    private var started = false
    private var isLoading = false
    private var useOffsetSeconds = false
    private var loadJob: Job? = null
    private var messageJob: Job? = null
    private var lastCheckedPosition = 0L
    private var playbackSpeed: Float? = null
    var isActive = true

    private var retryDelay = 1000L
    private var retry: Job? = null

    fun ensureRunning() {
        if (!isActive) return
        if (!started) start()
        else if (!isLoading && messageJob?.isActive != true && retry?.isActive != true) recover()
    }

    fun recover() {
        if (!isActive) return
        retry?.cancel()
        loadJob?.cancel()
        messageJob?.cancel()
        started = false
        cursor = null
        isLoading = false
        start()
    }

    private fun retryLater() {
        isLoading = false
        if (!isActive || retry?.isActive == true) return
        retry = coroutineScope.launch {
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(15000L)
            retry = null
            recover()
        }
    }

    fun start() {
        if (isActive && !started) {
            started = true
            val currentPosition = getCurrentPosition() ?: 0
            lastCheckedPosition = currentPosition
            playbackSpeed = getCurrentSpeed()
            list.clear()
            coroutineScope.launch {
                listener.clearMessages()
            }
            load(currentPosition + startTime)
        }
    }

    fun stop() {
        retry?.cancel()
        loadJob?.cancel()
        messageJob?.cancel()
        isActive = false
    }

    private fun load(position: Long? = null) {
        if (!isActive) return
        val requestedCursor = if (position == null) cursor else null
        isLoading = true
        // Both repository requests dispatch to IO. Keep queue mutations on Main.
        loadJob = coroutineScope.launch {
            try {
                val response = if (position != null) {
                    withTimeoutOrNull(12000L) { graphQLRepository.loadQueryVideoComments(networkLibrary, gqlHeaders, videoId, offset = position.div(1000).toInt()) } ?: error("Chat request timed out")
                } else {
                    withTimeoutOrNull(12000L) { graphQLRepository.loadQueryVideoComments(networkLibrary, gqlHeaders, videoId, cursor = cursor) } ?: error("Chat request timed out")
                }
                if (enableIntegrity) {
                    response.errors?.find { it.message == C.FAILED_INTEGRITY_CHECK }?.let {
                        listener.getIntegrityToken()
                        retryLater()
                        isLoading = false
                        return@launch
                    }
                }
                val comments = response.data!!.video!!.comments!!
                val messages = comments.edges!!.mapNotNull { comment ->
                    comment?.node.let { item ->
                        item?.message?.let { message ->
                            val chatMessage = StringBuilder()
                            val emotes = message.fragments?.mapNotNull { fragment ->
                                fragment?.text?.let { text ->
                                    fragment.emote?.emoteID?.let { id ->
                                        TwitchEmote(
                                            id = id,
                                            begin = chatMessage.codePointCount(0, chatMessage.length),
                                            end = chatMessage.codePointCount(0, chatMessage.length) + text.lastIndex
                                        )
                                    }.also { chatMessage.append(text) }
                                }
                            }
                            val badges = message.userBadges?.mapNotNull { badge ->
                                badge?.setID?.let { setId ->
                                    badge.version?.let { version ->
                                        Badge(
                                            setId = setId,
                                            version = version,
                                        )
                                    }
                                }
                            }
                            VideoChatMessage(
                                id = item.id,
                                offsetSeconds = item.contentOffsetSeconds,
                                createdAt = item.createdAt?.toString(),
                                userId = item.commenter?.id,
                                userLogin = item.commenter?.login,
                                userName = item.commenter?.displayName,
                                message = chatMessage.toString(),
                                color = message.userColor,
                                emotes = emotes,
                                badges = badges,
                                fullMsg = null
                            )
                        }
                    }
                }
                // VideoComment createdAt is wrong on highlights
                useOffsetSeconds = if (createdAt != null) {
                    val first = messages.firstOrNull()
                    val last = messages.lastOrNull()
                    if (first != last && first?.createdAt != null && last?.createdAt != null) {
                        if (first.offsetSeconds == null || last.offsetSeconds == null || first.offsetSeconds != last.offsetSeconds) {
                            val firstCreatedAt = Instant.parseOrNull(first.createdAt)?.epochSeconds?.takeIf { it > 0 }
                            val lastCreatedAt = Instant.parseOrNull(last.createdAt)?.epochSeconds?.takeIf { it > 0 }
                            firstCreatedAt == null || lastCreatedAt == null || firstCreatedAt == lastCreatedAt
                        } else true
                    } else true
                } else true
                messageJob?.cancel()
                retryDelay = 1000L
                list.addAll(messages)
                cursor = if (comments.pageInfo?.hasNextPage != false) comments.edges.lastOrNull()?.cursor?.toString() else null
                if (cursor == requestedCursor) cursor = null
                isLoading = false
                startJob()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                try {
                    val response = if (position != null) {
                        withTimeoutOrNull(12000L) { graphQLRepository.loadVideoMessages(networkLibrary, gqlHeaders, videoId, offset = position.div(1000).toInt()) } ?: error("Chat request timed out")
                    } else {
                        withTimeoutOrNull(12000L) { graphQLRepository.loadVideoMessages(networkLibrary, gqlHeaders, videoId, cursor = cursor) } ?: error("Chat request timed out")
                    }
                    if (enableIntegrity) {
                        response.errors?.find { it.message == C.FAILED_INTEGRITY_CHECK }?.let {
                            listener.getIntegrityToken()
                            retryLater()
                            isLoading = false
                            return@launch
                        }
                    }
                    val comments = response.data!!.video.comments
                    val messages = comments.edges.mapNotNull { comment ->
                        comment.node.let { item ->
                            item.message?.let { message ->
                                val chatMessage = StringBuilder()
                                val emotes = message.fragments?.mapNotNull { fragment ->
                                    fragment.text?.let { text ->
                                        fragment.emote?.emoteID?.let { id ->
                                            TwitchEmote(
                                                id = id,
                                                begin = chatMessage.codePointCount(0, chatMessage.length),
                                                end = chatMessage.codePointCount(0, chatMessage.length) + text.lastIndex
                                            )
                                        }.also { chatMessage.append(text) }
                                    }
                                }
                                val badges = message.userBadges?.mapNotNull { badge ->
                                    badge.setID?.let { setId ->
                                        badge.version?.let { version ->
                                            Badge(
                                                setId = setId,
                                                version = version,
                                            )
                                        }
                                    }
                                }
                                VideoChatMessage(
                                    id = item.id,
                                    offsetSeconds = item.contentOffsetSeconds,
                                    createdAt = item.createdAt,
                                    userId = item.commenter?.id,
                                    userLogin = item.commenter?.login,
                                    userName = item.commenter?.displayName,
                                    message = chatMessage.toString(),
                                    color = message.userColor,
                                    emotes = emotes,
                                    badges = badges,
                                    fullMsg = json.encodeToString(item)
                                )
                            }
                        }
                    }
                    useOffsetSeconds = if (createdAt != null) {
                        val first = messages.firstOrNull()
                        val last = messages.lastOrNull()
                        if (first != last && first?.createdAt != null && last?.createdAt != null) {
                            if (first.offsetSeconds == null || last.offsetSeconds == null || first.offsetSeconds != last.offsetSeconds) {
                                val firstCreatedAt = Instant.parseOrNull(first.createdAt)?.epochSeconds?.takeIf { it > 0 }
                                val lastCreatedAt = Instant.parseOrNull(last.createdAt)?.epochSeconds?.takeIf { it > 0 }
                                firstCreatedAt == null || lastCreatedAt == null || firstCreatedAt == lastCreatedAt
                            } else true
                        } else true
                    } else true
                    messageJob?.cancel()
                    retryDelay = 1000L
                    list.addAll(messages)
                    cursor = if (comments.pageInfo?.hasNextPage != false) comments.edges.lastOrNull()?.cursor else null
                    if (cursor == requestedCursor) cursor = null
                    isLoading = false
                    startJob()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    retryLater()
                }
            }
        }
    }

    private fun startJob() {
        messageJob = coroutineScope.launch {
            while (isActive && this@ChatReplayManager.isActive) {
                val message = list.firstOrNull() ?: break
                val messageOffset = if (!useOffsetSeconds && createdAt != null && !message.createdAt.isNullOrBlank()) {
                    Instant.parseOrNull(message.createdAt)?.toEpochMilliseconds()?.takeIf { ms -> ms > 0 }?.minus(createdAt)
                } else {
                    null
                } ?: message.offsetSeconds?.times(1000L)
                if (messageOffset != null) {
                    var currentPosition: Long
                    while (
                        (getCurrentPosition() ?: 0).let { position ->
                            lastCheckedPosition = position
                            currentPosition = position + startTime
                            currentPosition < messageOffset
                        }
                    ) {
                        val timeLeft = (messageOffset - currentPosition).div(playbackSpeed ?: 1f).toLong()
                        val delay = max(timeLeft, 1) // ExoPlayer getCurrentPosition freezes the app if it's called too rapidly
                        delay(delay.milliseconds)
                    }
                    if (!isActive || !this@ChatReplayManager.isActive) {
                        break
                    }
                    listener.onChatMessage(
                        ChatMessage(
                            type = ChatMessage.USER_MESSAGE,
                            id = message.id,
                            userId = message.userId,
                            userLogin = message.userLogin,
                            userName = message.userName,
                            message = message.message,
                            color = message.color,
                            emotes = message.emotes,
                            badges = message.badges,
                            bits = 0,
                            fullMsg = message.fullMsg
                        )
                    )
                    if (list.size <= 25 && !cursor.isNullOrBlank() && !isLoading) {
                        load()
                    }
                } else {
                    if (!isActive || !this@ChatReplayManager.isActive) {
                        break
                    }
                }
                list.remove(message)
            }
            if (isActive && list.isEmpty() && !isLoading && !cursor.isNullOrBlank()) load()
        }
    }

    fun updatePosition(position: Long) {
        if (isActive && started && lastCheckedPosition != position) {
            if (position - lastCheckedPosition !in 0..20000) {
                retry?.cancel()
                loadJob?.cancel()
                messageJob?.cancel()
                list.clear()
                coroutineScope.launch {
                    listener.clearMessages()
                }
                load(position + startTime)
            } else {
                messageJob?.cancel()
                startJob()
            }
            lastCheckedPosition = position
        }
    }

    fun updateSpeed(speed: Float) {
        if (isActive && started && playbackSpeed != speed) {
            playbackSpeed = speed
            messageJob?.cancel()
            startJob()
        }
    }

    interface Listener {
        suspend fun onChatMessage(message: ChatMessage) {}
        suspend fun clearMessages() {}
        suspend fun getIntegrityToken() {}
    }
}