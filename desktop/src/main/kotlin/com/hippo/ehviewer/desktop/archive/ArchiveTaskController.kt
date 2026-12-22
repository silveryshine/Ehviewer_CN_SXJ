package com.hippo.ehviewer.desktop.archive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

internal enum class ArchiveRetry { RESTORE, SAVE, CLEANUP }

internal data class ArchiveStorageIssue(val message: String, val retry: ArchiveRetry? = null)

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
    private var pendingCleanup: ArchiveTask? = null
    private val issue = MutableStateFlow<ArchiveStorageIssue?>(null)
    val storageIssue = issue.asStateFlow()

    // CANCELLED is published before the worker has necessarily closed its ZIP stream.
    val canStart: Boolean
        get() {
            if (job != null || pendingCleanup != null || issue.value?.retry == ArchiveRetry.RESTORE) return false
            return when (snapshot?.status) {
                null, ArchiveTaskStatus.DONE, ArchiveTaskStatus.CANCELLED, ArchiveTaskStatus.FAILED -> true
                ArchiveTaskStatus.DOWNLOADING, ArchiveTaskStatus.EXTRACTING, ArchiveTaskStatus.PAUSED -> false
            }
        }

    // Checkpoints run on IO. Invalidate the writer before persisting a pause or cancellation.
    private var writer: ArchiveTask? = null

    @Synchronized
    fun checkpoint(worker: ArchiveTask) {
        if (worker === writer) {
            save(worker.copy(), "归档进度未保存，任务仍在继续，将在下次保存时重试")
        }
    }

    private fun save(
        task: ArchiveTask,
        message: String,
        retry: ArchiveRetry? = null,
        replacing: ArchiveTask? = null,
    ): Boolean {
        val error = store.save(task, replacing).exceptionOrNull()
        issue.value = error?.let { ArchiveStorageIssue("$message：${it.message}", retry) }
        return error == null
    }

    private fun discard(task: ArchiveTask) {
        val error = store.discard(task).exceptionOrNull()
        pendingCleanup = if (error == null) null else task
        issue.value = error?.let { ArchiveStorageIssue("归档任务清理失败：${it.message}", ArchiveRetry.CLEANUP) }
    }

    @Synchronized
    private fun stopWriter(value: ArchiveTask) {
        writer = null
        // Once the worker exits, finish() persists the final byte count or removes the record.
        save(value, "归档状态未保存，重启后可能无法恢复最新状态")
    }

    fun restore(): ArchiveTask? {
        if (job != null || pendingCleanup != null) return snapshot
        issue.value = null
        val task = try {
            store.load { retained ->
                issue.value = ArchiveStorageIssue("归档任务记录损坏，已隔离至 $retained")
            }
        } catch (e: Exception) {
            LoggerFactory.getLogger(javaClass).warn("无法读取归档任务", e)
            issue.value = ArchiveStorageIssue("无法读取归档任务。请检查文件占用和目录权限后重试：${e.message}", ArchiveRetry.RESTORE)
            null
        }
        snapshot = when (task?.status) {
            null -> null
            ArchiveTaskStatus.DOWNLOADING, ArchiveTaskStatus.EXTRACTING ->
                task.copy(status = ArchiveTaskStatus.PAUSED, message = "上次退出，已暂停").also {
                    save(it, "未能保存暂停状态", ArchiveRetry.SAVE)
                }
            ArchiveTaskStatus.PAUSED, ArchiveTaskStatus.FAILED -> task
            else -> {
                discard(task)
                null
            }
        }
        return snapshot
    }

    fun retryStorage(): ArchiveTask? {
        if (job != null) return snapshot
        when (issue.value?.retry) {
            ArchiveRetry.RESTORE -> return restore()
            ArchiveRetry.SAVE -> snapshot?.let { save(it, "归档状态未保存", ArchiveRetry.SAVE) }
            ArchiveRetry.CLEANUP -> pendingCleanup?.let(::discard)
            null -> Unit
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
        stopWriter(paused)
        update(paused)
        job?.cancel()
    }

    fun cancel() {
        if (pendingCleanup != null) return
        val current = snapshot ?: return
        if (current.status == ArchiveTaskStatus.DONE || current.status == ArchiveTaskStatus.CANCELLED) return
        resumeRequested = false
        val cancelled = current.copy(status = ArchiveTaskStatus.CANCELLED, message = "已取消", error = null)
        stopWriter(cancelled)
        // Closing the response and the file stream must precede deletion on Windows.
        val running = job
        if (running == null) discard(cancelled)
        update(cancelled)
        running?.cancel()
    }

    fun resume() {
        if (pendingCleanup != null) return
        val current = snapshot ?: return
        if (current.status != ArchiveTaskStatus.PAUSED && current.status != ArchiveTaskStatus.FAILED) return
        if (job != null) {
            resumeRequested = true
            return
        }
        val resumed = current.copy(status = ArchiveTaskStatus.DOWNLOADING, message = "继续下载归档…", error = null)
        if (save(resumed, "无法保存续传记录，请检查磁盘后再次点击继续")) launchAttempt(resumed)
    }

    fun start(task: ArchiveTask): Boolean {
        if (!canStart) return false
        // Only an explicit new download replaces a failed task. Resume reuses its partial ZIP.
        val previous = snapshot?.takeIf { it.status == ArchiveTaskStatus.FAILED }
        if (!save(task, "未能创建归档任务，请检查磁盘后重新下载", replacing = previous)) return false
        launchAttempt(task)
        return true
    }

    private fun launchAttempt(task: ArchiveTask) {
        val worker = task.copy()
        writer = worker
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
                discard(worker)
                update(worker.copy())
            }
            current.status == ArchiveTaskStatus.CANCELLED -> {
                discard(current)
                update(current)
            }
            current.status == ArchiveTaskStatus.PAUSED || failure == null -> {
                val paused = worker.copy(status = ArchiveTaskStatus.PAUSED, message = "已暂停")
                save(paused, "暂停状态未保存，重启后可能无法恢复最新进度", ArchiveRetry.SAVE)
                update(paused)
            }
            else -> {
                val failed = worker.copy(status = ArchiveTaskStatus.FAILED, message = "归档下载失败",
                    error = failure.message ?: failure.javaClass.simpleName)
                if (worker.status == ArchiveTaskStatus.EXTRACTING) {
                    discard(worker)
                } else {
                    save(failed, "归档失败状态未保存", ArchiveRetry.SAVE)
                }
                update(failed)
            }
        }
    }
}
