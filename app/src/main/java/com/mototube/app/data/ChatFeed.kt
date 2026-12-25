package com.mototube.app.data

import com.mototube.app.stream.Evidence
import kotlinx.coroutines.*

enum class ChatState(val label: String) {
    CONNECTING("Подключение чата…"), LIVE("Чат YouTube Live"),
    RETRY("Восстановление чата…"), UNAVAILABLE("Чат недоступен"),
    WAITING("Ожидание эфира"), ENDED("Эфир завершён")
}

class ChatFeed(
    private val token: suspend () -> String?,
    private val fetch: suspend (String) -> YouTubeApi.LiveChatPage,
    private val evidence: suspend () -> Evidence,
    private val wait: suspend (Long) -> Unit = { delay(it) }
) {
    constructor(api: YouTubeApi, id: String) : this(
        { api.freshChatToken(id) }, { api.fetchLiveChat(it) }, { api.broadcastEvidence(id) }
    )

    suspend fun collect(initial: String?, state: (ChatState) -> Unit,
                        batch: (List<LiveChatMessage>, Boolean) -> Unit) {
        var cursor = initial
        var history = true
        var failures = 0
        var last: ChatState? = null
        fun status(value: ChatState) {
            if (value != last) state(value)
            last = value
        }
        status(ChatState.CONNECTING)
        while (currentCoroutineContext().isActive) {
            var unavailable = false
            val page = try {
                val next = cursor ?: token()
                if (next.isNullOrBlank()) {
                    unavailable = true
                    null
                } else fetch(next)
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { null }
            currentCoroutineContext().ensureActive()
            if (page != null) {
                if (page.messages.isNotEmpty()) batch(page.messages, history)
                cursor = page.nextContinuation?.takeIf { it.isNotBlank() }
                if (cursor != null) {
                    history = false
                    failures = 0
                    status(ChatState.LIVE)
                    wait(page.pollDelayMs)
                    continue
                }
            }
            cursor = null
            history = true // a refreshed token can replay the previous chat history
            failures = minOf(failures + 1, 5)
            status(ChatState.RETRY)
            if (unavailable || page != null || failures >= 2) {
                val result = try { evidence() } catch (e: CancellationException) { throw e }
                             catch (_: Exception) { Evidence.UNKNOWN }
                currentCoroutineContext().ensureActive()
                when (result) {
                    Evidence.ENDED -> { status(ChatState.ENDED); return }
                    Evidence.WAITING -> status(ChatState.WAITING)
                    Evidence.LIVE -> if (unavailable) status(ChatState.UNAVAILABLE)
                    else -> Unit
                }
            }
            wait(if (unavailable) 30000L else minOf(30000L, 1000L shl failures))
        }
    }
}
