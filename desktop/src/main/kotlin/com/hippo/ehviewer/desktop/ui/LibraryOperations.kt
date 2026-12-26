package com.hippo.ehviewer.desktop.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("LibraryOperations")

/**
 * Writes belong to the application scope and may finish after navigation.
 * Only the initiating page can receive their result. Never cancel an earlier
 * write just because another operation was submitted.
 */
internal fun <T> CoroutineScope.launchLibraryOperation(
    operation: String,
    gid: Long,
    isCurrent: () -> Boolean,
    onFailure: (String) -> Unit,
    onSuccess: (T) -> Unit = {},
    work: () -> T,
): Job = launch(Dispatchers.IO) {
    val result = try {
        work()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        log.warn("$operation 失败 gid=$gid", error)
        withContext(Dispatchers.Swing) {
            if (isCurrent()) onFailure("${operation}失败：${error.message ?: error.javaClass.simpleName}")
        }
        return@launch
    }
    withContext(Dispatchers.Swing) {
        if (isCurrent()) onSuccess(result)
    }
}
