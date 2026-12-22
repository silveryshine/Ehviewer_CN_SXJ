package com.hippo.ehviewer.desktop.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

/** Start, cancel and publish on the UI thread. Blocking work can outlive cancellation. */
internal class LatestRequest(private val scope: CoroutineScope) {
    private var job: Job? = null
    @Volatile
    var generation = 0L
        private set

    fun cancel() {
        generation++
        job?.cancel()
        job = null
    }

    /** Children launched by publish (e.g. a file scan) are cancelled with this request. */
    fun <T> start(fetch: suspend () -> T, publish: CoroutineScope.(Result<T>) -> Unit) {
        cancel()
        val ticket = generation
        job = scope.launch(Dispatchers.Swing) {
            val result = try {
                Result.success(withContext(Dispatchers.IO) { fetch() })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
            if (ticket == generation) publish(result)
        }
    }
}

internal fun ListUiState.beginLoad(title: String, append: Boolean): ListUiState =
    if (append) copy(loading = true, error = null) else ListUiState(title = title, loading = true)
