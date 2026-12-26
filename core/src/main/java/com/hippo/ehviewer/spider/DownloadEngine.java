package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.EhUrl;
import com.hippo.ehviewer.core.log.Logs;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;
import com.hippo.ehviewer.core.repo.Repositories;
import com.hippo.ehviewer.dao.DownloadInfo;
import com.hippo.ehviewer.dao.LibraryItem;
import java.util.function.Consumer;
import java.util.concurrent.CancellationException;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;

/**
 * 桌面下载引擎：单画廊串行排队 + 画廊内 3 线程分页下载。
 * 状态与进度写 DownloadRepository，UI 通过 Listener 或轮询刷新。
 */
public final class DownloadEngine implements AutoCloseable {

    private static final String TAG = "DownloadEngine";
    private static final int DEFAULT_PAGE_THREADS = 3;

    public interface Listener {
        void onChanged();
    }

    /** The installer stages pages, then runs its final database transaction via commit. */
    public interface PageReplacement {
        void install(DownloadInfo info, StorageRef target, Consumer<StorageRef> download,
                     Runnable checkActive, Consumer<Runnable> commit) throws Exception;
    }

    // Swapped together only while the worker is idle, under the queue lock.
    private PageReplacement mReplacement;
    private Storage mStorage;
    private final Repositories mRepositories;
    private final PageFetcher mFetcher;
    private final int mPageThreads;
    private final PageCacheReader mPageCacheReader;

    // All queue and attempt transitions are guarded by this engine's monitor.
    private final Map<Long, Task> mTasks = new HashMap<>();
    private final ArrayDeque<Long> mQueue = new ArrayDeque<>();
    private final ExecutorService mWorker;
    private boolean mRunning = true;
    private Attempt mActive;

    private volatile Listener mListener;

    public DownloadEngine(Storage storage, Repositories repositories, OkHttpClient client) {
        this(storage, repositories, new OkHttpPageFetcher(client), DEFAULT_PAGE_THREADS, null);
    }

    public DownloadEngine(Storage storage, Repositories repositories, OkHttpClient client,
                          PageCacheReader pageCacheReader) {
        this(storage, repositories, new OkHttpPageFetcher(client), DEFAULT_PAGE_THREADS, pageCacheReader);
    }

    public DownloadEngine(Storage storage, Repositories repositories, PageFetcher fetcher, int pageThreads) {
        this(storage, repositories, fetcher, pageThreads, null);
    }

    public DownloadEngine(Storage storage, Repositories repositories, PageFetcher fetcher, int pageThreads,
                          PageCacheReader pageCacheReader) {
        this(storage, repositories, fetcher, pageThreads, pageCacheReader, null);
    }

    public DownloadEngine(Storage storage, Repositories repositories, PageFetcher fetcher, int pageThreads,
                          PageCacheReader pageCacheReader, PageReplacement replacement) {
        mReplacement = replacement;
        mStorage = storage;
        mRepositories = repositories;
        mFetcher = fetcher;
        mPageThreads = Math.max(1, pageThreads);
        mPageCacheReader = pageCacheReader;
        mWorker = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "download-engine");
            thread.setDaemon(true);
            return thread;
        });
        mWorker.execute(this::workerLoop);
    }

    public synchronized void switchStorage(Storage storage, PageReplacement replacement, Runnable save) {
        if (!mRunning || mActive != null || !mQueue.isEmpty()) {
            throw new IllegalStateException("下载任务正在运行、排队或停止，请等待任务结束后再切换目录");
        }
        save.run();
        mStorage = storage;
        mReplacement = replacement;
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    public List<DownloadInfo> getAll() {
        return mRepositories.downloads().getAll();
    }

    public DownloadInfo enqueue(GalleryInfo info, String label) {
        return enqueue(info, label, com.hippo.ehviewer.core.CoreSettings.getDownloadOriginImage());
    }

    public synchronized DownloadInfo enqueue(GalleryInfo info, String label, boolean originImage) {
        return enqueue(info, label, originImage, false);
    }

    // Pause and queue under one lock. The single worker drains every old writer
    // (including a cancelled/deleted attempt) before it starts staging this task.
    public synchronized DownloadInfo redownload(GalleryInfo info, String label, boolean originImage) {
        if (mReplacement == null) throw new IllegalStateException("No page installer");
        return enqueue(info, label, originImage, true);
    }

    private DownloadInfo enqueue(GalleryInfo info, String label, boolean originImage, boolean replace) {
        if (!mRunning) throw new IllegalStateException("Download engine is closed");
        Task existing = mTasks.get(info.gid);
        if (!replace && existing != null && (existing.info.state == DownloadInfo.STATE_DOWNLOAD
                || existing.info.state == DownloadInfo.STATE_WAIT)) {
            return existing.info;
        }
        LibraryItem local = mRepositories.library() == null ? null : mRepositories.library().get(info.gid);
        if (local == null && info instanceof LibraryItem item) local = item;
        boolean downloaded = local != null && LibraryItem.SOURCE_DOWNLOAD.equals(local.sourceType);
        String fallback = downloaded ? (local.downloadDirname != null ? local.downloadDirname : local.sourcePath) : null;
        String name = mRepositories.downloads().resolveDirname(info.gid, fallback);
        if (name != null && mRepositories.downloads().getDirname(info.gid) == null) {
            mRepositories.downloads().putDirname(info.gid, name);
        }
        // Reject a conflicting mapping before cancelling an active attempt.
        if (replace) pause(info.gid);
        DownloadInfo download = mRepositories.downloads().get(info.gid);
        if (download == null) {
            download = new DownloadInfo(info.gid);
        }
        copyInfo(info, download);
        download.label = label;
        if (downloaded) {
            download.imageMode = local.imageMode;
            if (download.pages <= 0) download.pages = local.pages;
        }
        download.total = download.pages > 0 ? download.pages : download.total;
        download.replacePages = replace;
        download.requestedImageMode = originImage
                ? DownloadInfo.IMAGE_MODE_ORIGIN
                : DownloadInfo.IMAGE_MODE_NORMAL;
        download.time = System.currentTimeMillis();
        download.finished = 0;
        download.downloaded = 0;
        download.remaining = download.total;
        queue(new Task(download, originImage));
        notifyChanged();
        return download;
    }

    public DownloadInfo enqueue(GalleryDetail detail, String label) {
        return enqueue((GalleryInfo) detail, label);
    }

    /** 修改已有任务的下载标签；label=null 表示默认标签。 */
    public synchronized boolean setLabel(long gid, String label) {
        Task task = mTasks.get(gid);
        if (task != null) {
            task.info.label = label;
            persist(task);
            notifyChanged();
            return true;
        }
        DownloadInfo info = mRepositories.downloads().get(gid);
        if (info == null) {
            return false;
        }
        info.label = label;
        mRepositories.downloads().upsert(info);
        notifyChanged();
        return true;
    }

    /** Rename a label or pass null to move its items back to the default group. */
    public synchronized void replaceLabel(String oldLabel, String newLabel) {
        if (oldLabel == null || oldLabel.isBlank() || (newLabel != null && newLabel.isBlank())) {
            throw new IllegalArgumentException("标签名不能为空");
        }
        if (oldLabel.equals(newLabel)) return;
        // Keep the engine -> repository lock order. Workers cannot persist stale labels
        // between the database commit and the corresponding change to live tasks.
        mRepositories.downloads().replaceLabel(oldLabel, newLabel);
        for (Task task : mTasks.values()) {
            if (oldLabel.equals(task.info.label)) task.info.label = newLabel;
        }
        notifyChanged();
    }

    public synchronized void resumePending() {
        if (!mRunning) return;
        List<DownloadInfo> pending = new ArrayList<>();
        for (DownloadInfo info : mRepositories.downloads().getAll()) {
            if (info.state == DownloadInfo.STATE_WAIT || info.state == DownloadInfo.STATE_DOWNLOAD) {
                pending.add(info);
            }
        }
        pending.sort(Comparator
                .comparingInt((DownloadInfo info) -> info.queueOrder)
                .thenComparingLong(info -> info.time));
        for (DownloadInfo info : pending) {
            if (!mTasks.containsKey(info.gid)) queue(new Task(info, isOriginTask(info)));
        }
        notifyChanged();
    }

    public List<Long> getQueueOrder() {
        synchronized (this) {
            return new ArrayList<>(mQueue);
        }
    }

    public boolean moveUp(long gid) {
        synchronized (this) {
            int index = new ArrayList<>(mQueue).indexOf(gid);
            return index > 0 && moveToIndex(gid, index - 1);
        }
    }

    public boolean moveDown(long gid) {
        synchronized (this) {
            List<Long> list = new ArrayList<>(mQueue);
            int index = list.indexOf(gid);
            return index >= 0 && index < list.size() - 1 && moveToIndex(gid, index + 1);
        }
    }

    public boolean moveToTop(long gid) {
        return moveToIndex(gid, 0);
    }

    public boolean moveToBottom(long gid) {
        synchronized (this) {
            return moveToIndex(gid, mQueue.size() - 1);
        }
    }

    private boolean moveToIndex(long gid, int target) {
        synchronized (this) {
            List<Long> list = new ArrayList<>(mQueue);
            int old = list.indexOf(gid);
            if (old < 0) {
                return false;
            }
            int destination = Math.max(0, Math.min(list.size() - 1, target));
            if (destination == old) {
                return false;
            }
            list.remove(old);
            list.add(destination, gid);
            mQueue.clear();
            mQueue.addAll(list);
            for (int i = 0; i < list.size(); i++) {
                Task task = mTasks.get(list.get(i));
                if (task != null) {
                    task.info.queueOrder = i;
                    mRepositories.downloads().upsert(task.info);
                }
            }
        }
        notifyChanged();
        return true;
    }

    public synchronized void pause(long gid) {
        if (!mRunning) return;
        Task task = mTasks.get(gid);
        if (task == null || (task.info.state != DownloadInfo.STATE_WAIT
                && task.info.state != DownloadInfo.STATE_DOWNLOAD)) return;
        mQueue.remove(gid);
        if (mActive != null && mActive.task == task) mActive.cancel();
        task.info.state = DownloadInfo.STATE_PAUSED;
        task.info.speed = 0;
        persist(task);
        notifyChanged();
    }

    /**
     * Pause and drain the current attempt, including page writers. Call off the UI
     * and worker threads. A timeout or concurrent resume is not permission to replace files.
     */
    public boolean pauseAndAwait(long gid, long timeout, TimeUnit unit) throws InterruptedException {
        Attempt active;
        synchronized (this) {
            pause(gid);
            active = mActive;
        }
        if (active != null && active.task.info.gid == gid && !active.stopped.await(timeout, unit)) {
            return false;
        }
        synchronized (this) {
            return !mQueue.contains(gid) && (mActive == null || mActive.task.info.gid != gid);
        }
    }

    public synchronized void resume(long gid) {
        if (!mRunning) return;
        Task task = mTasks.get(gid);
        if (task == null) {
            DownloadInfo info = mRepositories.downloads().get(gid);
            if (info == null) return;
            task = new Task(info, isOriginTask(info));
        } else if (task.info.state == DownloadInfo.STATE_WAIT || task.info.state == DownloadInfo.STATE_DOWNLOAD) {
            return;
        }
        queue(task);
        notifyChanged();
    }

    public synchronized void delete(long gid) {
        mRepositories.downloads().delete(gid);
        detachDeletedTask(gid);
    }

    /** Only the library removal action should delete the library row as well. */
    public synchronized void removeFromLibrary(long gid) {
        // Same lock order as persist(): commit before removing or cancelling in-memory tasks.
        mRepositories.downloads().deleteWithLibrary(gid);
        detachDeletedTask(gid);
    }

    private void detachDeletedTask(long gid) {
        mTasks.remove(gid);
        if (mActive != null && mActive.task.info.gid == gid) mActive.cancel();
        mQueue.remove(gid);
        notifyChanged();
    }

    // Called under the engine monitor. Removing an entry can leave gaps in persisted
    // queueOrder, so append after the actual tail, not at queue.size().
    private void queue(Task task) {
        DownloadInfo info = task.info;
        info.state = DownloadInfo.STATE_WAIT;
        info.finishTime = 0;
        info.speed = 0;
        info.queueOrder = mQueue.isEmpty() ? 0 : mTasks.get(mQueue.getLast()).info.queueOrder + 1;
        mRepositories.downloads().upsert(info);
        mTasks.put(info.gid, task);
        mQueue.addLast(info.gid);
        notifyAll();
    }

    private void workerLoop() {
        while (true) {
            Attempt attempt;
            synchronized (this) {
                while (mRunning && mQueue.isEmpty()) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                if (!mRunning) return;
                // Dequeue, publish the attempt and change state atomically with respect to reorder/pause.
                Task task = mTasks.get(mQueue.removeFirst());
                if (task == null || task.info.state != DownloadInfo.STATE_WAIT) continue;
                DownloadInfo info = task.info;
                info.state = DownloadInfo.STATE_DOWNLOAD;
                info.requestedImageMode = task.originImage ? DownloadInfo.IMAGE_MODE_ORIGIN : DownloadInfo.IMAGE_MODE_NORMAL;
                info.queueOrder = -1;
                info.finished = 0;
                info.downloaded = 0;
                info.total = Math.max(info.total, info.pages);
                attempt = new Attempt(task);
                mActive = attempt;
            }
            runTask(attempt);
        }
    }

    private boolean isCurrent(Attempt attempt) {
        return mRunning && mActive == attempt && !attempt.queen.isCancelled()
                && mTasks.get(attempt.task.info.gid) == attempt.task;
    }

    private void runTask(Attempt attempt) {
        Task task = attempt.task;
        DownloadInfo info = task.info;
        SpiderQueen queen = attempt.queen;
        long start = System.currentTimeMillis();
        boolean completed = false;
        try {
            synchronized (this) {
                if (!isCurrent(attempt)) return;
                persist(task);
            }
            notifyChanged();
            if (queen.isCancelled()) return;
            if (info.pages <= 0) {
                int pages = queen.getPages();
                if (pages <= 0 && !queen.isCancelled()) {
                    GalleryDetail detail = attempt.fetcher.fetchDetail(EhUrl.getGalleryDetailUrl(info.gid, info.token));
                    if (queen.isCancelled()) return;
                    if (detail != null && detail.pages > 0) {
                        pages = detail.pages;
                        queen.setDetail(detail);
                    }
                }
                if (pages > 0) {
                    synchronized (this) {
                        if (!isCurrent(attempt)) return;
                        info.pages = pages;
                        info.total = Math.max(info.total, pages);
                        persist(task);
                    }
                    notifyChanged();
                }
            }
            if (queen.isCancelled()) return;
            SpiderQueen.DownloadListener listener = new SpiderQueen.DownloadListener() {
                @Override
                public void publishPage(int index, boolean origin, StorageRef.ImageMove move) throws IOException {
                    if (info.replacePages) {
                        // Staged files become visible only through commitReplacement.
                        move.run();
                        return;
                    }
                    synchronized (DownloadEngine.this) {
                        if (!isCurrent(attempt)) throw new CancellationException();
                        move.run();
                        recordPublishedMode(attempt, origin);
                    }
                }

                @Override
                public void onPageSuccess(int index, int total, StorageRef file) {
                    synchronized (DownloadEngine.this) {
                        if (!isCurrent(attempt)) return;
                        info.total = total;
                        info.finished = ++info.downloaded;
                        info.remaining = Math.max(0, total - info.downloaded);
                        info.speed = speed(info.downloaded, start);
                        persistThrottled(task);
                    }
                    notifyChanged();
                }

                @Override
                public void onPageFailure(int index, int total, Throwable error) {
                    Logs.w(TAG, "Page failed: " + index, error);
                }
            };
            if (info.replacePages) {
                if (mReplacement == null || info.pages <= 0) throw new IllegalStateException("Cannot replace pages");
                StorageRef target = SpiderDen.getGalleryDownloadDir(mStorage, info);
                mReplacement.install(info, target, staged -> {
                    queen.stageIn(staged);
                    queen.downloadAll(listener);
                }, () -> {
                    if (queen.isCancelled()) throw new CancellationException();
                }, transaction -> commitReplacement(attempt, transaction));
            } else {
                // Missing all pages is a fresh download, even if metadata still names an old mode.
                StorageRef dir = SpiderDen.getExistingGalleryDownloadDir(mStorage, info);
                if (dir != null && dir.isDirectory()) {
                    for (int i = 0; i < info.pages; i++) {
                        if (queen.isCancelled()) return;
                        if (SpiderDen.findImageFile(dir, i) != null) {
                            attempt.hasPages = true;
                            break;
                        }
                    }
                }
                queen.downloadAll(listener);
            }
            completed = true;
        } catch (Throwable e) {
            if (!queen.isCancelled()) Logs.e(TAG, "Download failed: " + info.gid, e);
        } finally {
            synchronized (this) {
                try {
                    if (isCurrent(attempt) && !attempt.committed) {
                        boolean success = completed && info.pages > 0 && info.downloaded == info.pages;
                        finish(info, success);
                        persist(task);
                    }
                } finally {
                    attempt.cancel();
                    mActive = null;
                    attempt.stopped.countDown();
                }
            }
            notifyChanged();
        }
    }

    // The engine lock spans the rename and mode update so pause/delete cannot split them.
    private void recordPublishedMode(Attempt attempt, boolean origin) {
        Task task = attempt.task;
        DownloadInfo info = task.info;
        int mode = origin ? DownloadInfo.IMAGE_MODE_ORIGIN : DownloadInfo.IMAGE_MODE_NORMAL;
        if (attempt.hasPages && info.imageMode != mode) mode = DownloadInfo.IMAGE_MODE_MIXED;
        attempt.hasPages = true;
        if (mode == info.imageMode) return;
        info.imageMode = mode;
        persist(task);
        LibraryItem item = mRepositories.library() == null ? null : mRepositories.library().get(info.gid);
        if (item != null && LibraryItem.SOURCE_DOWNLOAD.equals(item.sourceType)) {
            item.imageMode = mode;
            mRepositories.library().upsert(item);
        }
    }

    // Keep the engine -> repository lock order. Pause/delete can win until this point.
    private synchronized void commitReplacement(Attempt attempt, Runnable transaction) {
        if (!isCurrent(attempt)) throw new CancellationException();
        DownloadInfo info = attempt.task.info;
        if (info.downloaded != info.pages) throw new IllegalStateException("Incomplete replacement");
        int previous = info.imageMode;
        info.imageMode = info.requestedImageMode;
        info.replacePages = false;
        finish(info, true);
        try {
            transaction.run();
            attempt.committed = true;
        } finally {
            if (!attempt.committed) {
                info.imageMode = previous;
                info.replacePages = true;
                info.state = DownloadInfo.STATE_DOWNLOAD;
                info.finishTime = 0;
            }
        }
    }

    private static void finish(DownloadInfo info, boolean success) {
        info.state = success ? DownloadInfo.STATE_FINISH : DownloadInfo.STATE_FAILED;
        info.finishTime = success ? System.currentTimeMillis() : 0;
        info.remaining = Math.max(0, info.total - info.downloaded);
        info.speed = 0;
    }

    private synchronized void persist(Task task) {
        // A cancelled worker may finish after deletion or replacement of its gid.
        // Hold the same lock as delete through the repository write.
        if (mTasks.get(task.info.gid) != task) {
            return;
        }
        mRepositories.downloads().upsert(task.info);
        task.lastPersist = System.currentTimeMillis();
    }

    private synchronized void persistThrottled(Task task) {
        long now = System.currentTimeMillis();
        if (now - task.lastPersist >= 500) {
            persist(task);
        }
    }

    private static long speed(int pages, long start) {
        long seconds = Math.max(1, (System.currentTimeMillis() - start) / 1000);
        return pages * 1000L / seconds;
    }

    private void notifyChanged() {
        Listener listener = mListener;
        if (listener != null) {
            try {
                listener.onChanged();
            } catch (Throwable e) {
                Logs.w(TAG, "Download listener failed", e);
            }
        }
    }

    private static boolean isOriginTask(DownloadInfo info) {
        if (info.requestedImageMode != DownloadInfo.IMAGE_MODE_UNKNOWN) {
            return info.requestedImageMode == DownloadInfo.IMAGE_MODE_ORIGIN;
        }
        if (info.imageMode == DownloadInfo.IMAGE_MODE_ORIGIN) {
            return true;
        }
        if (info.imageMode == DownloadInfo.IMAGE_MODE_NORMAL) {
            return false;
        }
        return com.hippo.ehviewer.core.CoreSettings.getDownloadOriginImage();
    }

    private static void copyInfo(GalleryInfo from, DownloadInfo to) {
        to.gid = from.gid;
        to.token = from.token;
        to.title = from.title;
        to.titleJpn = from.titleJpn;
        to.thumb = from.thumb;
        to.category = from.category;
        to.posted = from.posted;
        to.uploader = from.uploader;
        to.rating = from.rating;
        to.simpleLanguage = from.simpleLanguage;
        to.pages = from.pages;
        to.total = Math.max(to.total, from.pages);
    }

    @Override
    public synchronized void close() {
        if (!mRunning) return;
        mRunning = false;
        mListener = null;
        mQueue.clear();
        notifyAll();
        mWorker.shutdown();
        if (mActive != null) {
            mActive.cancel();
            Task task = mActive.task;
            if (task.info.state == DownloadInfo.STATE_DOWNLOAD && mTasks.get(task.info.gid) == task) {
                task.info.state = DownloadInfo.STATE_WAIT;
                task.info.speed = 0;
                persist(task);
            }
        }
    }

    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return mWorker.awaitTermination(timeout, unit);
    }

    /** A resume creates a new attempt. The previous attempt's cancellation cannot be reset. */
    private final class Attempt {
        final Task task;
        final ScopedHttpCalls calls;
        final PageFetcher fetcher;
        final SpiderQueen queen;
        final CountDownLatch stopped = new CountDownLatch(1);
        boolean hasPages;
        boolean committed;

        Attempt(Task task) {
            this.task = task;
            calls = mFetcher instanceof OkHttpPageFetcher http ? http.newCallScope() : null;
            fetcher = calls == null ? mFetcher : new OkHttpPageFetcher(calls.getClient());
            queen = new SpiderQueen(mStorage, task.info, fetcher, mPageThreads, task.originImage,
                    mPageCacheReader, task.info.replacePages);
        }

        void cancel() {
            queen.cancel();
            if (calls != null) calls.close();
        }
    }

    private static final class Task {
        final DownloadInfo info;
        final boolean originImage;
        long lastPersist;

        Task(DownloadInfo info, boolean originImage) {
            this.info = info;
            this.originImage = originImage;
        }
    }
}
