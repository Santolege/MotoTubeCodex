package com.mototube.app.ui

import kotlinx.coroutines.*

// Owned by one UI component. All submission and delivery runs on its main scope.
internal class LatestRequest {
    private var generation = 0L
    private var job: Job? = null

    fun cancel() {
        generation++
        job?.cancel()
        job = null
    }

    fun <T> submit(scope: CoroutineScope, load: suspend () -> T, deliver: (Result<T>) -> Unit) {
        cancel()
        val token = generation
        val next = scope.launch(start = CoroutineStart.LAZY) {
            val result = try { Result.success(load()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
            ensureActive()
            if (token == generation) deliver(result)
        }
        job = next
        next.start()
    }
}
