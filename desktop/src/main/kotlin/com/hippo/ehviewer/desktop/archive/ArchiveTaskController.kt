package com.hippo.ehviewer.desktop.archive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/** Commands and UI updates run on Swing. Each attempt owns its mutable worker object. */
internal class ArchiveTaskController(
    private val scope: CoroutineScope,
    private val store: ArchiveTaskStore,
    private val download: suspend (ArchiveTask) -> Unit,
    private val onUpdate: (ArchiveTask) -> Unit,
) {
    private var job: Job? = null
    private var resumeRequested = false
    private var snapshot: ArchiveTask? = null

    // CANCELLED is published before the worker has necessarily closed its ZIP stream.
    val canStart: Boolean
        get() = job == null && when (snapshot?.status) {
            null, ArchiveTaskStatus.DONE, ArchiveTaskStatus.CANCELLED, ArchiveTaskStatus.FAILED -> true
            ArchiveTaskStatus.DOWNLOADING, ArchiveTaskStatus.EXTRACTING, ArchiveTaskStatus.PAUSED -> false
        }

    // Checkpoints run on IO. Invalidate the writer before persisting a pause or cancellation.
    private var writer: ArchiveTask? = null

    @Synchronized
    fun checkpoint(worker: ArchiveTask) {
        if (worker === writer) store.save(worker.copy())
    }

    @Synchronized
    private fun changeWriter(worker: ArchiveTask?, value: ArchiveTask) {
        writer = worker
        store.save(value)
    }

    fun restore(): ArchiveTask? {
        val task = try {
            store.load()
        } catch (e: Exception) {
            LoggerFactory.getLogger(javaClass).warn("无法读取归档任务", e)
            return null
        } ?: return null
        snapshot = when (task.status) {
            ArchiveTaskStatus.DOWNLOADING, ArchiveTaskStatus.EXTRACTING ->
                task.copy(status = ArchiveTaskStatus.PAUSED, message = "上次退出，已暂停").also(store::save)
            ArchiveTaskStatus.PAUSED, ArchiveTaskStatus.FAILED -> task
            else -> {
                store.discard(task)
                null
            }
        }
        return snapshot
    }

    private fun update(value: ArchiveTask) {
        snapshot = value
        onUpdate(value)
    }

    suspend fun publish(worker: ArchiveTask) {
        val value = worker.copy()
        withContext(Dispatchers.Swing) {
            if (worker === writer) update(value)
        }
    }

    fun pause() {
        val current = snapshot ?: return
        if (current.status != ArchiveTaskStatus.DOWNLOADING) return
        val paused = current.copy(status = ArchiveTaskStatus.PAUSED, message = "已暂停")
        changeWriter(null, paused)
        update(paused)
        job?.cancel()
    }

    fun cancel() {
        val current = snapshot ?: return
        if (current.status == ArchiveTaskStatus.DONE || current.status == ArchiveTaskStatus.CANCELLED) return
        resumeRequested = false
        val cancelled = current.copy(status = ArchiveTaskStatus.CANCELLED, message = "已取消", error = null)
        changeWriter(null, cancelled)
        update(cancelled)
        // Closing the response and the file stream must precede deletion on Windows.
        val running = job
        if (running == null) store.discard(cancelled) else running.cancel()
    }

    fun resume() {
        val current = snapshot ?: return
        if (current.status != ArchiveTaskStatus.PAUSED && current.status != ArchiveTaskStatus.FAILED) return
        if (job != null) {
            resumeRequested = true
            return
        }
        launchAttempt(current.copy(status = ArchiveTaskStatus.DOWNLOADING, message = "继续下载归档…", error = null))
    }

    fun start(task: ArchiveTask): Boolean {
        if (!canStart) return false
        // Only an explicit new download replaces a failed task. Resume reuses its partial ZIP.
        snapshot?.takeIf { it.status == ArchiveTaskStatus.FAILED }?.let(store::discard)
        launchAttempt(task)
        return true
    }

    private fun launchAttempt(task: ArchiveTask) {
        val worker = task.copy()
        changeWriter(worker, task)
        update(task)
        // Enter try/finally before returning to the UI, even for an immediate cancel.
        job = scope.launch(Dispatchers.Swing, start = CoroutineStart.UNDISPATCHED) {
            var failure: Throwable? = null
            try {
                withContext(Dispatchers.IO) { download(worker) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            } finally {
                job = null
                finish(worker, failure)
                if (resumeRequested) {
                    resumeRequested = false
                    resume()
                }
            }
        }
    }

    @Synchronized
    private fun finish(worker: ArchiveTask, failure: Throwable?) {
        writer = null
        val current = checkNotNull(snapshot)
        when {
            // A cancellation racing with a successful install cannot undo the commit.
            worker.status == ArchiveTaskStatus.DONE -> {
                store.discard(worker)
                update(worker.copy())
            }
            current.status == ArchiveTaskStatus.CANCELLED -> {
                store.discard(current)
                update(current)
            }
            current.status == ArchiveTaskStatus.PAUSED || failure == null -> {
                val paused = worker.copy(status = ArchiveTaskStatus.PAUSED, message = "已暂停")
                store.save(paused)
                update(paused)
            }
            else -> {
                val failed = worker.copy(status = ArchiveTaskStatus.FAILED, message = "归档下载失败",
                    error = failure.message ?: failure.javaClass.simpleName)
                if (worker.status == ArchiveTaskStatus.EXTRACTING) store.discard(worker) else store.save(failed)
                update(failed)
            }
        }
    }
}
