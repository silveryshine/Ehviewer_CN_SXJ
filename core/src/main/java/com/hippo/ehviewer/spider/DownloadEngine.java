package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.EhUrl;
import com.hippo.ehviewer.core.log.Logs;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;
import com.hippo.ehviewer.core.repo.DownloadRepository;
import com.hippo.ehviewer.core.repo.Repositories;
import com.hippo.ehviewer.dao.DownloadInfo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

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

    private final Storage mStorage;
    private final Repositories mRepositories;
    private final PageFetcher mFetcher;
    private final int mPageThreads;
    private final PageCacheReader mPageCacheReader;

    private final ConcurrentHashMap<Long, Task> mTasks = new ConcurrentHashMap<>();
    private final LinkedBlockingDeque<Long> mQueue = new LinkedBlockingDeque<>();
    private final ExecutorService mWorker;
    private final AtomicBoolean mRunning = new AtomicBoolean(true);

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
        Task existing = mTasks.get(info.gid);
        if (existing != null && existing.info.state == DownloadInfo.STATE_DOWNLOAD) {
            return existing.info;
        }
        DownloadInfo download = mRepositories.downloads().get(info.gid);
        if (download == null) {
            download = new DownloadInfo(info.gid);
        }
        copyInfo(info, download);
        download.label = label;
        download.imageMode = originImage
                ? DownloadInfo.IMAGE_MODE_ORIGIN
                : DownloadInfo.IMAGE_MODE_NORMAL;
        download.state = DownloadInfo.STATE_WAIT;
        download.time = System.currentTimeMillis();
        download.finishTime = 0;
        download.finished = 0;
        download.downloaded = 0;
        download.remaining = download.total;
        download.speed = 0;
        download.queueOrder = mQueue.size();
        mRepositories.downloads().upsert(download);

        Task task = new Task(download, originImage);
        mTasks.put(info.gid, task);
        mQueue.offer(info.gid);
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

    public synchronized void resumePending() {
        List<DownloadInfo> pending = new ArrayList<>();
        for (DownloadInfo info : mRepositories.downloads().getAll()) {
            if (info.state == DownloadInfo.STATE_WAIT || info.state == DownloadInfo.STATE_DOWNLOAD) {
                pending.add(info);
            }
        }
        pending.sort(Comparator
                .comparingInt((DownloadInfo info) -> info.queueOrder)
                .thenComparingLong(info -> info.time));
        int order = 0;
        for (DownloadInfo info : pending) {
            info.state = DownloadInfo.STATE_WAIT;
            info.finishTime = 0;
            info.queueOrder = order++;
            mRepositories.downloads().upsert(info);
            mTasks.put(info.gid, new Task(info, isOriginTask(info)));
            mQueue.offer(info.gid);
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
        Task task = mTasks.get(gid);
        if (task == null) {
            return;
        }
        task.stop = true;
        task.paused = true;
        if (task.queen != null) {
            task.queen.cancel();
        }
        task.info.state = DownloadInfo.STATE_PAUSED;
        mRepositories.downloads().upsert(task.info);
        notifyChanged();
    }

    public synchronized void resume(long gid) {
        Task task = mTasks.get(gid);
        if (task == null) {
            DownloadInfo info = mRepositories.downloads().get(gid);
            if (info == null) {
                return;
            }
            task = new Task(info, isOriginTask(info));
            mTasks.put(gid, task);
        }
        task.stop = false;
        task.paused = false;
        task.info.state = DownloadInfo.STATE_WAIT;
        task.info.finishTime = 0;
        mRepositories.downloads().upsert(task.info);
        mQueue.offer(gid);
        notifyChanged();
    }

    public synchronized void delete(long gid) {
        Task task = mTasks.remove(gid);
        if (task != null) {
            task.stop = true;
            SpiderQueen queen = task.queen;
            if (queen != null) {
                queen.cancel();
            }
        }
        mQueue.removeIf(id -> id == gid);
        mRepositories.downloads().delete(gid);
        notifyChanged();
    }

    private void workerLoop() {
        while (mRunning.get()) {
            Long gid;
            try {
                gid = mQueue.poll(1, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (gid == null) {
                continue;
            }
            Task task = startTask(gid);
            if (task != null) {
                runTask(task);
            }
        }
    }

    private synchronized Task startTask(long gid) {
        Task task = mTasks.get(gid);
        if (task == null || task.info.state != DownloadInfo.STATE_WAIT || task.stop) {
            return null;
        }
        task.failed.set(0);
        task.downloaded.set(0);
        task.info.state = DownloadInfo.STATE_DOWNLOAD;
        task.info.finished = 0;
        task.info.downloaded = 0;
        task.info.finishTime = 0;
        task.info.total = Math.max(task.info.total, task.info.pages);
        // Publish the worker before deletion can cancel this task.
        task.queen = new SpiderQueen(
                mStorage, task.info, mFetcher, mPageThreads, task.originImage, mPageCacheReader);
        task.info.imageMode = task.originImage
                ? DownloadInfo.IMAGE_MODE_ORIGIN
                : DownloadInfo.IMAGE_MODE_NORMAL;
        persist(task);
        return task;
    }

    private void runTask(Task task) {
        notifyChanged();
        long start = System.currentTimeMillis();
        try {
            if (task.stop) return;
            if (task.info.pages <= 0) {
                int knownPages = task.queen.getPages();
                if (knownPages > 0) {
                    task.info.pages = knownPages;
                    task.info.total = Math.max(task.info.total, knownPages);
                } else {
                    try {
                        GalleryDetail detail = mFetcher.fetchDetail(
                                EhUrl.getGalleryDetailUrl(task.info.gid, task.info.token));
                        if (detail != null && detail.pages > 0) {
                            task.info.pages = detail.pages;
                            task.info.total = Math.max(task.info.total, detail.pages);
                            task.queen.setDetail(detail);
                            persist(task);
                            notifyChanged();
                        }
                    } catch (Throwable e) {
                        Logs.w(TAG, "Can't fetch gallery detail for page count: " + task.info.gid, e);
                    }
                }
            }
            if (task.stop) return;
            task.queen.downloadAll(new SpiderQueen.DownloadListener() {
                @Override
                public void onPageSuccess(int index, int total, StorageRef file) {
                    task.info.total = total;
                    task.info.downloaded = task.downloaded.incrementAndGet();
                    task.info.finished = task.info.downloaded;
                    task.info.remaining = Math.max(0, total - task.info.downloaded);
                    task.info.speed = speed(task.info.downloaded, start);
                    persistThrottled(task);
                    notifyChanged();
                }

                @Override
                public void onPageFailure(int index, int total, Throwable error) {
                    task.failed.incrementAndGet();
                    Logs.w(TAG, "Page failed: " + index, error);
                }

                @Override
                public void onFinished(int success, int failedCount) {
                    task.info.downloaded = success;
                    task.info.finished = success;
                    task.info.remaining = Math.max(0, task.info.total - success);
                }
            });
            if (task.stop) {
                task.info.state = task.paused
                        ? DownloadInfo.STATE_PAUSED
                        : DownloadInfo.STATE_WAIT;
            } else if (task.info.pages <= 0 && task.downloaded.get() == 0) {
                task.info.state = DownloadInfo.STATE_FAILED;
            } else if (task.failed.get() > 0) {
                task.info.state = DownloadInfo.STATE_FAILED;
            } else if (task.info.pages > 0 && task.downloaded.get() < task.info.pages) {
                // The task was resumed while the previous pause was still
                // unwinding. Its new queue entry will run it again.
                task.info.state = DownloadInfo.STATE_WAIT;
            } else {
                task.info.state = DownloadInfo.STATE_FINISH;
                task.info.finishTime = System.currentTimeMillis();
                task.info.remaining = 0;
                task.info.speed = 0;
            }
        } catch (Throwable e) {
            Logs.e(TAG, "Download failed: " + task.info.gid, e);
            task.info.finishTime = 0;
            if (task.paused) {
                task.info.state = DownloadInfo.STATE_PAUSED;
            } else if (task.stop) {
                task.info.state = DownloadInfo.STATE_WAIT;
            } else {
                task.info.state = DownloadInfo.STATE_FAILED;
            }
        } finally {
            task.queen.close();
            task.queen = null;
            persist(task);
            notifyChanged();
        }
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
    public void close() {
        mRunning.set(false);
        mWorker.shutdownNow();
        for (Task task : mTasks.values()) {
            task.stop = true;
            if (!task.paused && task.info.state == DownloadInfo.STATE_DOWNLOAD) {
                task.info.state = DownloadInfo.STATE_WAIT;
            }
            if (task.queen != null) {
                task.queen.cancel();
            }
        }
        mQueue.clear();
    }

    private static final class Task {
        final DownloadInfo info;
        final boolean originImage;
        final AtomicInteger downloaded = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        volatile SpiderQueen queen;
        volatile boolean stop;
        volatile boolean paused;
        volatile long lastPersist;

        Task(DownloadInfo info, boolean originImage) {
            this.info = info;
            this.originImage = originImage;
        }
    }
}
