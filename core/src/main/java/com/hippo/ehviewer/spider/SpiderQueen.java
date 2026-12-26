package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.EhUrl;
import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.data.PreviewSet;
import com.hippo.ehviewer.client.exception.Image509Exception;
import com.hippo.ehviewer.client.exception.ParseException;
import com.hippo.ehviewer.client.parser.GalleryPageApiParser;
import com.hippo.ehviewer.client.parser.GalleryPageParser;
import com.hippo.ehviewer.client.parser.GalleryPageUrlParser;
import com.hippo.ehviewer.core.log.Logs;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;
import com.hippo.ehviewer.core.util.MimeTypes;
import com.hippo.ehviewer.core.util.SparseArray;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;

/**
 * core 版 SpiderQueen（下载路径）。
 *
 * 保留 pToken 补全、页/图片请求、509、换源、重试、并发写盘与 .ehviewer 持久化；
 * 阅读解码由 Phase 4 的 reader 负责，不进入 core。
 */
public final class SpiderQueen implements AutoCloseable {

    private static final String TAG = "SpiderQueen";
    private static final Pattern P_TOKEN_PATTERN = Pattern.compile("[0-9a-f]{10}");
    private static final String[] URL_509_SUFFIX_ARRAY = {"/509.gif", "/509s.gif"};
    private static final int DEFAULT_THREADS = 3;

    public interface DownloadListener {
        default void onPageStart(int index, int total) {
        }

        default void publishPage(int index, boolean origin, StorageRef.ImageMove move) throws IOException {
            move.run();
            onPagePublished(index, origin);
        }

        default void onPagePublished(int index, boolean origin) {
        }

        default void onPageSuccess(int index, int total, StorageRef file) {
        }

        default void onPageFailure(int index, int total, Throwable error) {
        }

        default void onFinished(int success, int failed) {
        }
    }

    private final GalleryInfo mGalleryInfo;
    private final boolean mStaging;
    private final PageFetcher mFetcher;
    private final Storage mStorage;
    private final SpiderDen mSpiderDen;
    private final ExecutorService mExecutor;
    private final boolean mDownloadOriginImage;
    private final PageCacheReader mPageCacheReader;

    private final Object mLock = new Object();
    private final AtomicBoolean mTriedMultiPageViewer = new AtomicBoolean(false);
    private final AtomicBoolean mTriedDetailPages = new AtomicBoolean(false);
    private final CountDownLatch mCancelled = new CountDownLatch(1);
    private final int mThreads;

    private volatile SpiderInfo mSpiderInfo;
    private boolean mMetadataDirty;
    private final Set<Integer> mUpdatedPages = new HashSet<>();
    private volatile int mPages;

    public SpiderQueen(Storage storage, GalleryInfo galleryInfo, OkHttpClient httpClient) {
        this(storage, galleryInfo, httpClient, com.hippo.ehviewer.core.CoreSettings.getDownloadOriginImage());
    }

    public SpiderQueen(Storage storage, GalleryInfo galleryInfo, OkHttpClient httpClient, boolean originImage) {
        this(storage, galleryInfo, new OkHttpPageFetcher(httpClient), DEFAULT_THREADS, originImage, null);
    }

    public SpiderQueen(Storage storage, GalleryInfo galleryInfo, PageFetcher fetcher, int threads) {
        this(storage, galleryInfo, fetcher, threads,
                com.hippo.ehviewer.core.CoreSettings.getDownloadOriginImage(), null);
    }

    public SpiderQueen(Storage storage, GalleryInfo galleryInfo, PageFetcher fetcher, int threads,
                       boolean downloadOriginImage) {
        this(storage, galleryInfo, fetcher, threads, downloadOriginImage, null);
    }

    public SpiderQueen(Storage storage, GalleryInfo galleryInfo, PageFetcher fetcher, int threads,
                       boolean downloadOriginImage, PageCacheReader pageCacheReader) {
        this(storage, galleryInfo, fetcher, threads, downloadOriginImage, pageCacheReader, false);
    }

    SpiderQueen(Storage storage, GalleryInfo galleryInfo, PageFetcher fetcher, int threads,
                boolean downloadOriginImage, PageCacheReader pageCacheReader, boolean staging) {
        mStaging = staging;
        mGalleryInfo = galleryInfo;
        mFetcher = fetcher;
        mStorage = storage;
        mSpiderDen = new SpiderDen(storage, galleryInfo);
        mPages = galleryInfo.pages > 0 ? galleryInfo.pages : -1;
        mDownloadOriginImage = downloadOriginImage;
        mPageCacheReader = pageCacheReader;
        mThreads = Math.max(1, threads);
        mExecutor = Executors.newFixedThreadPool(mThreads, runnable -> {
            Thread thread = new Thread(runnable, "spider-queen");
            thread.setDaemon(true);
            return thread;
        });
    }

    public int getPages() {
        if (mPages > 0) {
            return mPages;
        }
        synchronized (mLock) {
            SpiderInfo info = getSpiderInfoLocked();
            return info.pages > 0 ? info.pages : mPages;
        }
    }

    public void setDetail(GalleryDetail detail) {
        synchronized (mLock) {
            int pages = detail.pages > 0 ? detail.pages : detail.SpiderInfoPages;
            if (pages > 0) mPages = pages;
            SpiderInfo info = getSpiderInfoLocked();
            if (info.pages < mPages) {
                info.pages = mPages;
            }
            SpiderInfo preview = SpiderInfo.getSpiderInfo(detail);
            if (preview != null && preview.pTokenMap != null) {
                for (var entry : preview.pTokenMap.entries()) {
                    int key = entry.getKey();
                    String value = entry.getValue();
                    if (isValidPToken(value) && key >= 0 && key < info.pages) {
                        info.pTokenMap.put(key, value);
                        mUpdatedPages.add(key);
                    }
                }
            }
            mMetadataDirty = true;
            persistLocked();
        }
    }

    void stageIn(StorageRef directory) {
        mSpiderDen.stageIn(directory);
    }

    public StorageRef downloadPage(int index) throws Throwable {
        return downloadPage(index, null);
    }

    private StorageRef downloadPage(int index, DownloadListener listener) throws Throwable {
        PageData page = fetchPage(index);
        byte[] data = page.bytes();
        if (isCancelled()) throw new IOException("Download cancelled");
        String extension = MimeTypes.extensionFromBytes(data);
        if (!mSpiderDen.prepareDownloadStorage()) {
            throw new IOException("Can't prepare download directory");
        }
        StorageRef dir = mSpiderDen.getDownloadDir();
        if (dir == null) {
            throw new IOException("Download directory is null");
        }
        StorageRef file = dir.child(SpiderDen.generateImageFilename(index, extension));
        file.writeImageAtomically(data, this::isCancelled, move -> {
            if (listener == null) move.run();
            else listener.publishPage(index, page.origin(), move);
        });
        return file;
    }

    public byte[] fetchPageBytes(int index) throws Throwable {
        return fetchPage(index).bytes();
    }

    public record PageData(byte[] bytes, boolean origin) {}

    public PageData fetchPage(int index) throws Throwable {
        checkCancelled();
        if (!mStaging && mPageCacheReader != null) {
            byte[] cached = mPageCacheReader.get(mGalleryInfo.gid, index, mDownloadOriginImage);
            if (cached != null && cached.length > 0) {
                return new PageData(cached, mDownloadOriginImage);
            }
        }
        String pToken = ensurePToken(index);
        String baseUrl = EhUrl.getPageUrl(mGalleryInfo.gid, index, pToken);
        String pageUrl = baseUrl;

        Set<String> usedKeys = new LinkedHashSet<>();
        List<Exception> failures = new ArrayList<>();
        for (int round = 0; round < 3; round++) {
            checkCancelled();
            GalleryPageParser.Result result = mFetcher.fetchPage(pageUrl, mGalleryInfo.gid, mGalleryInfo.token);
            checkCancelled();
            if (is509(result.imageUrl)) {
                throw new Image509Exception();
            }

            Set<String> candidates = new LinkedHashSet<>();
            if (mDownloadOriginImage) {
                addCandidate(candidates, result.originImageUrl);
                addCandidate(candidates, result.imageUrl);
            } else {
                addCandidate(candidates, result.imageUrl);
                addCandidate(candidates, result.originImageUrl);
            }
            PageData bytes = tryCandidates(candidates, pageUrl, index, result.originImageUrl, failures);
            if (bytes != null) {
                return bytes;
            }

            // Keep the last round available for API fallback, even if HTML offers another key.
            if (round < 2 && newKey(usedKeys, result.skipHathKey)) {
                pageUrl = appendNl(baseUrl, result.skipHathKey);
                continue;
            }

            if (result.showKey != null) {
                String previousPToken = index > 0 ? safePToken(index - 1) : null;
                checkCancelled();
                GalleryPageApiParser.Result api = mFetcher.fetchPageApi(
                        mGalleryInfo.gid, index, pToken, result.showKey, previousPToken);
                checkCancelled();
                if (is509(api.imageUrl)) {
                    throw new Image509Exception();
                }
                candidates.clear();
                if (mDownloadOriginImage) {
                    addCandidate(candidates, api.originImageUrl);
                    addCandidate(candidates, api.imageUrl);
                } else {
                    addCandidate(candidates, api.imageUrl);
                    addCandidate(candidates, api.originImageUrl);
                }
                addCandidate(candidates, api.otherImageUrl);
                bytes = tryCandidates(candidates, pageUrl, index, api.originImageUrl, failures);
                if (bytes != null) {
                    return bytes;
                }
                if (round < 2 && newKey(usedKeys, api.skipHathKey)) {
                    pageUrl = appendNl(baseUrl, api.skipHathKey);
                    continue;
                }
            }
            break;
        }

        checkCancelled();
        if (!failures.isEmpty()) throw failures.get(failures.size() - 1);
        throw new ParseException("Can't get image for page " + index, null);
    }

    private void checkCancelled() {
        if (isCancelled()) throw new java.util.concurrent.CancellationException("Spider closed");
    }

    private PageData tryCandidates(Set<String> candidates, String referer, int index, String originUrl,
                                   List<Exception> failures) throws Throwable {
        for (String candidate : candidates) {
            checkCancelled();
            boolean origin = candidate.equals(originUrl);
            if (mStaging && origin != mDownloadOriginImage) continue;
            try {
                byte[] bytes = mFetcher.fetchImage(candidate, referer);
                checkCancelled();
                if (bytes != null) return new PageData(bytes, origin);
            } catch (Image509Exception | java.util.concurrent.CancellationException | InterruptedException e) {
                throw e;
            } catch (Exception e) {
                checkCancelled();
                failures.add(e);
                Logs.w(TAG, "Image candidate failed for page " + index, e);
            }
        }
        return null;
    }

    public void downloadAll(DownloadListener listener) {
        int total = isCancelled() ? 0 : getPages();
        if (total <= 0) {
            listener.onFinished(0, 0);
            return;
        }
        int workers = Math.min(total, mThreads);
        CountDownLatch finished = new CountDownLatch(workers);
        AtomicInteger next = new AtomicInteger();
        AtomicInteger success = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();

        // Submit only one loop per page thread. Admission and shutdown share a lock
        // independent of mLock, which may be held during a blocking token request.
        for (int i = 0; i < workers; i++) {
            synchronized (mExecutor) {
                if (isCancelled()) {
                    finished.countDown();
                    continue;
                }
                mExecutor.execute(() -> {
                    try {
                        while (!isCancelled()) {
                            int page = next.getAndIncrement();
                            if (page >= total) break;
                            downloadOne(page, total, listener, success, failed);
                        }
                    } finally {
                        finished.countDown();
                    }
                });
            }
        }

        // Even when interrupted, never signal completion while a writer can still publish.
        boolean interrupted = false;
        while (finished.getCount() != 0) {
            try {
                finished.await();
            } catch (InterruptedException e) {
                interrupted = true;
                cancel();
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        listener.onFinished(success.get(), failed.get());
    }

    private void downloadOne(int page, int total, DownloadListener listener,
                             AtomicInteger success, AtomicInteger failed) {
        StorageRef existing;
        try {
            existing = SpiderDen.findImageFile(mSpiderDen.getDownloadDir(), page);
        } catch (Exception failure) {
            if (!isCancelled()) {
                failed.incrementAndGet();
                listener.onPageFailure(page, total, failure);
            }
            return;
        }
        if (isCancelled()) return;
        if (existing != null) {
            success.incrementAndGet();
            listener.onPageSuccess(page, total, existing);
            return;
        }
        listener.onPageStart(page, total);
        Throwable lastError = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (isCancelled()) {
                return;
            }
            try {
                StorageRef file = downloadPage(page, listener);
                if (isCancelled()) return;
                success.incrementAndGet();
                lastError = null;
                listener.onPageSuccess(page, total, file);
                break;
            } catch (Image509Exception e) {
                lastError = e;
                if (attempt < 2) {
                    try {
                        if (mCancelled.await(3L * (attempt + 1), TimeUnit.SECONDS)) return;
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        cancel();
                        return;
                    }
                }
            } catch (Throwable e) {
                lastError = e;
                break;
            }
        }
        if (isCancelled()) return;
        if (lastError != null) {
            failed.incrementAndGet();
            listener.onPageFailure(page, total, lastError);
        }
        persist();
    }

    boolean isCancelled() {
        return mCancelled.getCount() == 0;
    }

    public void cancel() {
        synchronized (mExecutor) {
            if (isCancelled()) return;
            mCancelled.countDown();
            // Accepted loops must run their finally blocks, including those not started yet.
            mExecutor.shutdown();
        }
    }

    private String ensurePToken(int index) throws ParseException {
        synchronized (mLock) {
            checkCancelled();
            SpiderInfo info = getSpiderInfoLocked();
            String pToken = info.pTokenMap.get(index);
            if (isValidPToken(pToken)) {
                return pToken;
            }

            if (mTriedMultiPageViewer.compareAndSet(false, true)) {
                try {
                    String url = EhUrl.getGalleryMultiPageViewerUrl(mGalleryInfo.gid, mGalleryInfo.token);
                    String referer = EhUrl.getGalleryDetailUrl(mGalleryInfo.gid, mGalleryInfo.token);
                    List<String> pTokenList = mFetcher.fetchPTokens(url, referer);
                    for (int i = 0; i < pTokenList.size(); i++) {
                        String token = pTokenList.get(i);
                        if (isValidPToken(token) && !isValidPToken(info.pTokenMap.get(i))) {
                            info.pTokenMap.put(i, token);
                            mUpdatedPages.add(i);
                        }
                    }
                    if (info.pages <= 0 && mPages > 0) {
                        info.pages = mPages;
                    }
                    mMetadataDirty = true;
                    persistLocked();
                } catch (Throwable e) {
                    Logs.w(TAG, "Can't get pToken from multi page viewer", e);
                }
            }

            pToken = info.pTokenMap.get(index);
            if (isValidPToken(pToken)) {
                return pToken;
            }

            // MPV 不可用（例如返回 eeenope）时，用详情页分页的 20 张预览补 pToken。
            checkCancelled();
            if (mTriedDetailPages.compareAndSet(false, true)) {
                fillFromDetailPages(info);
                pToken = info.pTokenMap.get(index);
                if (isValidPToken(pToken)) {
                    return pToken;
                }
            }
        }
        throw new ParseException("No pToken for page " + index, null);
    }

    private void fillFromDetailPages(SpiderInfo info) {
        int pages = info.pages > 0 ? info.pages : mPages;
        if (pages <= 0) {
            return;
        }
        int maxPage = Math.min(100, (pages + 19) / 20 + 1);
        for (int page = 0; page <= maxPage; page++) {
            checkCancelled();
            try {
                GalleryDetail detail = mFetcher.fetchDetail(
                        EhUrl.getGalleryDetailUrl(mGalleryInfo.gid, mGalleryInfo.token, page, false));
                if (detail == null) {
                    break;
                }
                int before = info.pTokenMap.size();
                mergePreview(info, detail.SpiderInfoPreviewSet);
                mergePreview(info, detail.previewSet);
                if (info.pTokenMap.size() == before && page > 0) {
                    break;
                }
            } catch (Throwable e) {
                Logs.w(TAG, "Can't fill pToken from detail page " + page, e);
                break;
            }
        }
        mMetadataDirty = true;
        persistLocked();
    }

    private void mergePreview(SpiderInfo info, PreviewSet previewSet) {
        if (previewSet == null) {
            return;
        }
        for (int i = 0; i < previewSet.size(); i++) {
            GalleryPageUrlParser.Result result = GalleryPageUrlParser.parse(previewSet.getPageUrlAt(i));
            if (result != null && result.gid == info.gid && result.page < info.pages && isValidPToken(result.pToken)) {
                info.pTokenMap.put(result.page, result.pToken);
                mUpdatedPages.add(result.page);
            }
        }
    }

    private String safePToken(int index) {
        try {
            return ensurePToken(index);
        } catch (Throwable e) {
            return null;
        }
    }

    private SpiderInfo getSpiderInfoLocked() {
        if (mSpiderInfo != null) {
            return mSpiderInfo;
        }
        SpiderInfo info = SpiderInfo.getSpiderInfo(mGalleryInfo, mStorage);
        if (info == null) {
            info = new SpiderInfo();
            info.gid = mGalleryInfo.gid;
            info.token = mGalleryInfo.token;
            info.pages = mPages;
            info.pTokenMap = new SparseArray<>(Math.max(mPages, 0));
        }
        if (mPages > 0 && info.pages < mPages) {
            info.pages = mPages;
            mMetadataDirty = true;
        }
        if (info.pTokenMap == null) {
            info.pTokenMap = new SparseArray<>(0);
        }
        mSpiderInfo = info;
        return info;
    }

    private void persist() {
        synchronized (mLock) {
            persistLocked();
        }
    }

    private void persistLocked() {
        if (!mStaging && !isCancelled() && mMetadataDirty && mSpiderInfo != null && mStorage != null) {
            try {
                mSpiderInfo.writeNewSpiderInfoToLocal(mSpiderDen, mUpdatedPages);
                mUpdatedPages.clear();
                mMetadataDirty = false;
            } catch (IOException | IllegalStateException | SecurityException e) {
                // Metadata is optional. Keep dirty tokens for the next save, without
                // dropping a worker or retrying an already published image.
                Logs.w(TAG, "Failed to save .ehviewer for gallery " + mGalleryInfo.gid, e);
            }
        }
    }

    private static void addCandidate(Set<String> candidates, String url) {
        if (url != null && !url.isEmpty()) {
            candidates.add(url);
        }
    }

    private static boolean newKey(Set<String> used, String key) {
        return key != null && !key.isBlank() && used.add(key);
    }

    private static String appendNl(String url, String skipHathKey) {
        return url + (url.contains("?") ? "&" : "?") + "nl=" + URLEncoder.encode(skipHathKey, StandardCharsets.UTF_8);
    }

    private static boolean isValidPToken(String token) {
        return token != null && P_TOKEN_PATTERN.matcher(token).matches();
    }

    private static boolean is509(String url) {
        if (url == null) {
            return false;
        }
        for (String suffix : URL_509_SUFFIX_ARRAY) {
            if (url.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    static String detectExtension(byte[] data) {
        return MimeTypes.extensionFromBytes(data);
    }

    public String getImageFilename(int index) {
        return String.format(Locale.US, "%08d", index + 1);
    }

    @Override
    public void close() {
        cancel();
    }
}
