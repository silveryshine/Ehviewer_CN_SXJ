package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.parser.GalleryPageApiParser;
import com.hippo.ehviewer.client.parser.GalleryPageParser;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;
import com.hippo.ehviewer.core.repo.BlackListRepository;
import com.hippo.ehviewer.core.repo.BookmarkRepository;
import com.hippo.ehviewer.core.repo.DownloadRepository;
import com.hippo.ehviewer.core.repo.FavoriteRepository;
import com.hippo.ehviewer.core.repo.FilterRepository;
import com.hippo.ehviewer.core.repo.HistoryRepository;
import com.hippo.ehviewer.core.repo.LibraryRepository;
import com.hippo.ehviewer.core.repo.QuickSearchRepository;
import com.hippo.ehviewer.core.repo.Repositories;
import com.hippo.ehviewer.core.repo.TagCacheRepository;
import com.hippo.ehviewer.dao.DownloadInfo;
import com.hippo.ehviewer.dao.DownloadLabel;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DownloadEngineTest {

    @Test(timeout = 10000)
    public void queueIsUniqueAcrossPauseResumeEnqueueAndRestore() throws Exception {
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        BlockingFetcher fetcher = new BlockingFetcher();
        try (DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1)) {
            engine.enqueue(gallery(1L, "active"), null);
            assertTrue(fetcher.started.await(5, TimeUnit.SECONDS));
            engine.enqueue(gallery(2L, "B"), null);
            engine.enqueue(gallery(3L, "C"), null);
            engine.pause(2L);
            assertEquals(List.of(3L), engine.getQueueOrder());
            engine.resume(2L);
            engine.resume(2L);
            engine.resume(1L);
            engine.enqueue(gallery(2L, "B"), null);
            engine.resumePending();
            assertEquals(DownloadInfo.STATE_DOWNLOAD, downloads.get(1L).state);
            assertEquals(List.of(3L, 2L), engine.getQueueOrder());
            assertTrue(downloads.get(3L).queueOrder < downloads.get(2L).queueOrder);
            assertTrue(engine.moveUp(2L));
            assertEquals(List.of(2L, 3L), engine.getQueueOrder());
            assertTrue(downloads.get(2L).queueOrder < downloads.get(3L).queueOrder);
            CountDownLatch finished = new CountDownLatch(1);
            List<Long> order = new ArrayList<>();
            engine.setListener(() -> {
                for (long gid : List.of(2L, 3L)) {
                    if (downloads.get(gid).state == DownloadInfo.STATE_FINISH && !order.contains(gid)) order.add(gid);
                }
                if (order.size() == 2) finished.countDown();
            });
            fetcher.release.countDown();
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            assertEquals(List.of(2L, 3L), order);
            assertEquals(3, fetcher.imageCalls.size());
        } finally {
            fetcher.release.countDown();
        }
    }

    @Test
    public void deletedDownloadStaysDeletedAfterWorkerExits() throws Exception {
        checkDeletedDownload(false);
    }

    @Test(timeout = 10000)
    public void pauseAndCloseDrainFinalPageBeforeReportingStopped() throws Exception {
        for (boolean close : List.of(false, true)) {
            TestStorage storage = new TestStorage();
            GalleryInfo info = gallery(42L, "final page");
            TestRef file = (TestRef) SpiderDen.getGalleryDownloadDir(storage, info).child("00000001.jpg");
            CountDownLatch writing = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            file.beforePublish = () -> {
                writing.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            };
            FakeDownloadRepository downloads = new FakeDownloadRepository();
            DownloadEngine engine = new DownloadEngine(storage, new FakeRepositories(downloads), new FakeFetcher(), 1);
            try {
                engine.enqueue(info, null);
                assertTrue(writing.await(5, TimeUnit.SECONDS));
                if (close) {
                    engine.close();
                    assertFalse(engine.awaitTermination(0, TimeUnit.SECONDS));
                } else {
                    assertFalse(engine.pauseAndAwait(info.gid, 0, TimeUnit.SECONDS));
                }
                release.countDown();
                if (close) {
                    assertTrue(engine.awaitTermination(5, TimeUnit.SECONDS));
                    assertEquals(DownloadInfo.STATE_WAIT, downloads.get(info.gid).state);
                } else {
                    assertTrue(engine.pauseAndAwait(info.gid, 5, TimeUnit.SECONDS));
                    assertEquals(DownloadInfo.STATE_PAUSED, downloads.get(info.gid).state);
                }
                assertFalse(file.exists());
                assertEquals(0, downloads.get(info.gid).downloaded);
            } finally {
                release.countDown();
                engine.close();
            }
        }
    }

    @Test(timeout = 10000)
    public void rapidResumeDoesNotReviveCancelledAttempt() throws Exception {
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        BlockingFetcher fetcher = new BlockingFetcher();
        CountDownLatch finished = new CountDownLatch(1);
        try (DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1)) {
            engine.enqueue(gallery(42L, "active"), null);
            assertTrue(fetcher.started.await(5, TimeUnit.SECONDS));
            engine.enqueue(gallery(43L, "next"), null);
            for (int i = 0; i < 10; i++) {
                engine.pause(42L);
                engine.resume(42L);
            }
            assertEquals(List.of(43L, 42L), engine.getQueueOrder());
            CountDownLatch observedWaiting = new CountDownLatch(1);
            engine.setListener(() -> {
                if (downloads.get(43L).state == DownloadInfo.STATE_DOWNLOAD
                        && downloads.get(42L).state == DownloadInfo.STATE_WAIT) observedWaiting.countDown();
                if (downloads.get(42L).state == DownloadInfo.STATE_FINISH) finished.countDown();
            });
            fetcher.release.countDown();
            assertTrue(observedWaiting.await(5, TimeUnit.SECONDS));
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            assertEquals(3, fetcher.imageCalls.size());
            assertEquals(1, downloads.get(42L).downloaded);
            assertTrue(engine.getQueueOrder().isEmpty());
        } finally {
            fetcher.release.countDown();
        }
    }

    @Test(timeout = 10000)
    public void pauseCancelsActualOkHttpCallAndWaitsForExit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Call> active = new AtomicReference<>();
        // Intercept before any network access. Hold the request after cancel to test the drain boundary.
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            active.set(chain.call());
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("simulated network exit");
        }).build();
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        try (DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), client)) {
            engine.enqueue(gallery(42L, "network"), null);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertFalse(engine.pauseAndAwait(42L, 0, TimeUnit.SECONDS));
            assertTrue(active.get().isCanceled());
            release.countDown();
            assertTrue(engine.pauseAndAwait(42L, 5, TimeUnit.SECONDS));
            assertEquals(DownloadInfo.STATE_PAUSED, downloads.get(42L).state);
        } finally {
            release.countDown();
        }
    }

    @Test(timeout = 10000)
    public void closeAndRestartRestoresActiveBeforeReorderedQueueAndSkipsPaused() throws Exception {
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        FakeRepositories repos = new FakeRepositories(downloads);
        BlockingFetcher first = new BlockingFetcher();
        DownloadEngine engine = new DownloadEngine(new TestStorage(), repos, first, 1);
        try {
            engine.enqueue(gallery(1L, "active"), null);
            assertTrue(first.started.await(5, TimeUnit.SECONDS));
            engine.enqueue(gallery(2L, "second"), null);
            engine.enqueue(gallery(3L, "third"), null);
            engine.enqueue(gallery(4L, "paused"), null);
            assertTrue(engine.moveUp(3L));
            engine.pause(4L);
        } finally {
            engine.close();
            first.release.countDown();
        }
        assertTrue(engine.awaitTermination(5, TimeUnit.SECONDS));
        BlockingFetcher second = new BlockingFetcher();
        try (DownloadEngine restored = new DownloadEngine(new TestStorage(), repos, second, 1)) {
            restored.resumePending();
            assertTrue(second.started.await(5, TimeUnit.SECONDS));
            assertEquals(DownloadInfo.STATE_DOWNLOAD, downloads.get(1L).state);
            assertEquals(DownloadInfo.STATE_PAUSED, downloads.get(4L).state);
            assertEquals(List.of(3L, 2L), restored.getQueueOrder());
        } finally {
            second.release.countDown();
        }
    }

    @Test
    public void deletedWorkerCannotOverwriteReplacementWithSameGid() throws Exception {
        checkDeletedDownload(true);
    }

    private void checkDeletedDownload(boolean replace) throws Exception {
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        BlockingFetcher fetcher = new BlockingFetcher();
        CountDownLatch nextFinished = new CountDownLatch(1);
        AtomicReference<DownloadInfo> afterDelete = new AtomicReference<>();
        try (DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1)) {
            engine.setListener(() -> {
                DownloadInfo next = downloads.get(88L);
                if (next != null && next.state == DownloadInfo.STATE_FINISH && nextFinished.getCount() > 0) {
                    afterDelete.set(downloads.get(87L));
                    nextFinished.countDown();
                }
            });
            engine.enqueue(gallery(87L, "old"), "old", false);
            assertTrue(fetcher.started.await(5, TimeUnit.SECONDS));
            engine.delete(87L);
            assertNull(downloads.get(87L));
            // This task runs after the old worker exits but before any replacement.
            engine.enqueue(gallery(88L, "next"), null);
            if (replace) engine.enqueue(gallery(87L, "new"), "new", true);
            fetcher.release.countDown();
            assertTrue(nextFinished.await(5, TimeUnit.SECONDS));
            if (replace) {
                assertEquals("new", afterDelete.get().label);
                assertEquals(DownloadInfo.IMAGE_MODE_ORIGIN, afterDelete.get().requestedImageMode);
                assertEquals(DownloadInfo.IMAGE_MODE_UNKNOWN, afterDelete.get().imageMode);
            } else {
                assertNull(afterDelete.get());
            }
        } finally {
            fetcher.release.countDown();
        }
    }

    @Test
    public void fetchesDetailBeforeDownloadingWhenPageCountIsUnknown() throws Exception {
        GalleryInfo info = new GalleryInfo();
        info.gid = 84L;
        info.token = "detail-token";
        info.title = "unknown page count";
        info.pages = 0;

        FakeDownloadRepository downloads = new FakeDownloadRepository();
        FakeFetcher fetcher = new FakeFetcher();
        fetcher.detailPages = 2;
        DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 2);
        engine.enqueue(info, "test");

        DownloadInfo state = null;
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            state = downloads.get(84L);
            if (state != null && state.state == DownloadInfo.STATE_FINISH) {
                break;
            }
            Thread.sleep(50);
        }
        engine.close();

        assertEquals(DownloadInfo.STATE_FINISH, state.state);
        assertEquals(2, state.pages);
        assertEquals(2, state.downloaded);
        assertTrue("finishTime should be set on completion", state.finishTime > 0);
    }

    @Test
    public void doesNotMarkZeroPageTaskAsFinished() throws Exception {
        GalleryInfo info = new GalleryInfo();
        info.gid = 85L;
        info.token = "missing-pages-token";
        info.title = "no pages";
        info.pages = 0;

        FakeDownloadRepository downloads = new FakeDownloadRepository();
        DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), new FakeFetcher(), 1);
        engine.enqueue(info, "test");

        DownloadInfo state = null;
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            state = downloads.get(85L);
            if (state != null && state.state == DownloadInfo.STATE_FAILED) {
                break;
            }
            Thread.sleep(50);
        }
        engine.close();

        assertEquals(DownloadInfo.STATE_FAILED, state.state);
        assertEquals(0, state.downloaded);
        assertEquals(0, state.finishTime);
    }

    @Test
    public void nullLabelRemainsDefaultLabel() throws Exception {
        GalleryInfo info = gallery(88L, "default label");
        info.pages = 1;
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        FakeFetcher fetcher = new FakeFetcher();
        DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1);
        try {
            DownloadInfo queued = engine.enqueue(info, null);
            assertEquals(null, queued.label);
            long deadline = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < deadline &&
                    downloads.get(88L).state != DownloadInfo.STATE_FINISH) {
                Thread.sleep(50);
            }
            assertEquals(DownloadInfo.STATE_FINISH, downloads.get(88L).state);
            assertEquals(null, downloads.get(88L).label);
            assertTrue(downloads.get(88L).finishTime > 0);
        } finally {
            engine.close();
        }
    }

    @Test
    public void resetsFailureCounterWhenResumingCompletedRetry() throws Exception {
        GalleryInfo info = new GalleryInfo();
        info.gid = 86L;
        info.token = "retry-token";
        info.title = "retry after failure";
        info.pages = 2;

        FakeDownloadRepository downloads = new FakeDownloadRepository();
        FakeFetcher fetcher = new FakeFetcher();
        fetcher.failImages = true;
        DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1);
        engine.enqueue(info, "test");

        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline &&
                (downloads.get(86L) == null || downloads.get(86L).state != DownloadInfo.STATE_FAILED)) {
            Thread.sleep(50);
        }
        assertEquals(DownloadInfo.STATE_FAILED, downloads.get(86L).state);
        assertEquals(0, downloads.get(86L).finishTime);

        fetcher.failImages = false;
        engine.resume(86L);
        while (System.currentTimeMillis() < deadline &&
                (downloads.get(86L) == null || downloads.get(86L).state != DownloadInfo.STATE_FINISH)) {
            Thread.sleep(50);
        }
        DownloadInfo state = downloads.get(86L);
        engine.close();

        assertEquals(DownloadInfo.STATE_FINISH, state.state);
        assertEquals(2, state.downloaded);
        assertEquals(2, state.finished);
        assertTrue(state.finishTime > 0);
    }

    @Test
    public void pauseIsVisibleAndCanBeResumed() throws Exception {
        GalleryInfo info = gallery(87L, "pause and resume");
        info.pages = 2;
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        BlockingFetcher fetcher = new BlockingFetcher();
        DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1);
        try {
            engine.enqueue(info, "test");
            assertTrue(fetcher.started.await(5, TimeUnit.SECONDS));

            engine.pause(87L);
            assertEquals(DownloadInfo.STATE_PAUSED, downloads.get(87L).state);

            fetcher.release.countDown();
            engine.resume(87L);
            long deadline = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < deadline &&
                    downloads.get(87L).state != DownloadInfo.STATE_FINISH) {
                Thread.sleep(50);
            }
            assertEquals(
                    "state=" + downloads.get(87L).state
                            + ", downloaded=" + downloads.get(87L).downloaded
                            + ", pages=" + downloads.get(87L).pages,
                    DownloadInfo.STATE_FINISH,
                    downloads.get(87L).state);
            assertEquals(2, downloads.get(87L).downloaded);
        } finally {
            fetcher.release.countDown();
            engine.close();
        }
    }

    @Test
    public void downloadsQueuedGalleryAndWritesFinishState() throws Exception {
        GalleryInfo info = new GalleryInfo();
        info.gid = 42L;
        info.token = "abcdef1234";
        info.title = "engine test";
        info.pages = 2;

        TestStorage storage = new TestStorage();
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        FakeRepositories repositories = new FakeRepositories(downloads);
        FakeFetcher fetcher = new FakeFetcher();

        DownloadEngine engine = new DownloadEngine(storage, repositories, fetcher, 2);
        engine.enqueue(info, "test");

        DownloadInfo state = null;
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            state = downloads.get(42L);
            if (state != null && state.state == DownloadInfo.STATE_FINISH) {
                break;
            }
            Thread.sleep(50);
        }
        engine.close();

        assertEquals(DownloadInfo.STATE_FINISH, state.state);
        assertEquals(2, state.downloaded);
        assertEquals(2, state.finished);
        assertEquals(0, state.remaining);
        assertTrue(fetcher.imageCalls.size() >= 2);
    }

    @Test
    public void deleteClearsAllQueueEntriesAndIgnoresLateActions() throws Exception {
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        BlockingFetcher fetcher = new BlockingFetcher();
        try (DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1)) {
            engine.enqueue(gallery(1L, "active"), null);
            assertTrue(fetcher.started.await(5, TimeUnit.SECONDS));
            engine.enqueue(gallery(2L, "waiting"), null);
            engine.pause(2L);
            engine.resume(2L);
            engine.enqueue(gallery(3L, "keep"), null);
            engine.delete(2L);
            engine.resume(2L);
            org.junit.Assert.assertFalse(engine.setLabel(2L, "late"));
            assertNull(downloads.get(2L));
            assertEquals(List.of(3L), engine.getQueueOrder());
        } finally {
            fetcher.release.countDown();
        }
    }

    @Test
    public void reordersWaitingQueue() throws Exception {
        GalleryInfo first = gallery(1L, "first");
        GalleryInfo second = gallery(2L, "second");
        GalleryInfo third = gallery(3L, "third");

        FakeDownloadRepository downloads = new FakeDownloadRepository();
        BlockingFetcher fetcher = new BlockingFetcher();
        DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1);
        try {
            engine.enqueue(first, "test");
            assertTrue(fetcher.started.await(5, TimeUnit.SECONDS));
            engine.enqueue(second, "test");
            engine.enqueue(third, "test");

            assertEquals(List.of(2L, 3L), engine.getQueueOrder());
            assertTrue(engine.moveToTop(3L));
            assertEquals(List.of(3L, 2L), engine.getQueueOrder());
            assertTrue(engine.moveDown(3L));
            assertEquals(List.of(2L, 3L), engine.getQueueOrder());
            assertTrue(engine.moveToBottom(2L));
            assertEquals(List.of(3L, 2L), engine.getQueueOrder());
        } finally {
            fetcher.release.countDown();
            engine.close();
        }
    }

    @Test
    public void setLabelUpdatesWaitingTask() throws Exception {
        GalleryInfo first = gallery(11L, "first");
        GalleryInfo second = gallery(12L, "second");
        FakeDownloadRepository downloads = new FakeDownloadRepository();
        BlockingFetcher fetcher = new BlockingFetcher();
        DownloadEngine engine = new DownloadEngine(
                new TestStorage(), new FakeRepositories(downloads), fetcher, 1);
        try {
            engine.enqueue(first, "default");
            assertTrue(fetcher.started.await(5, TimeUnit.SECONDS));
            engine.enqueue(second, "default");
            assertTrue(engine.setLabel(12L, "画师A"));
            assertEquals("画师A", downloads.get(12L).label);
            assertTrue(engine.setLabel(12L, null));
            assertEquals(null, downloads.get(12L).label);
        } finally {
            fetcher.release.countDown();
            engine.close();
        }
    }

    private static GalleryInfo gallery(long gid, String title) {
        GalleryInfo info = new GalleryInfo();
        info.gid = gid;
        info.token = "token" + gid;
        info.title = title;
        info.pages = 1;
        return info;
    }

    private static class BlockingFetcher extends FakeFetcher {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        @Override
        public byte[] fetchImage(String imageUrl, String referer) {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return super.fetchImage(imageUrl, referer);
        }
    }

    private static byte[] jpeg() {
        byte[] data = new byte[16];
        data[0] = (byte) 0xFF;
        data[1] = (byte) 0xD8;
        data[2] = (byte) 0xFF;
        return data;
    }

    private static class FakeFetcher implements PageFetcher {
        final List<String> imageCalls = Collections.synchronizedList(new ArrayList<>());
        int detailPages = 0;
        volatile boolean failImages = false;

        @Override
        public GalleryPageParser.Result fetchPage(String pageUrl, long gid, String galleryToken) {
            GalleryPageParser.Result result = new GalleryPageParser.Result();
            result.imageUrl = "https://img.example/" + pageUrl.substring(pageUrl.lastIndexOf('/') + 1);
            return result;
        }

        @Override
        public GalleryDetail fetchDetail(String detailUrl) {
            if (detailPages <= 0) {
                return null;
            }
            GalleryDetail detail = new GalleryDetail();
            detail.pages = detailPages;
            detail.title = "fetched detail";
            return detail;
        }

        @Override
        public GalleryPageApiParser.Result fetchPageApi(long gid, int index, String pToken,
                                                        String showKey, String previousPToken) {
            return new GalleryPageApiParser.Result();
        }

        @Override
        public byte[] fetchImage(String imageUrl, String referer) {
            imageCalls.add(imageUrl);
            if (failImages) {
                throw new RuntimeException("simulated image failure");
            }
            return jpeg();
        }

        @Override
        public List<String> fetchPTokens(String url, String referer) {
            return List.of("0000000000", "1111111111");
        }
    }

    private static class FakeRepositories implements Repositories {
        private final DownloadRepository downloads;

        FakeRepositories(DownloadRepository downloads) {
            this.downloads = downloads;
        }

        @Override
        public DownloadRepository downloads() {
            return downloads;
        }

        @Override
        public HistoryRepository history() {
            return null;
        }

        @Override
        public BlackListRepository blackList() {
            return null;
        }

        @Override
        public FavoriteRepository localFavorites() {
            return null;
        }

        @Override
        public FilterRepository filters() {
            return null;
        }

        @Override
        public QuickSearchRepository quickSearch() {
            return null;
        }

        @Override
        public BookmarkRepository bookmarks() {
            return null;
        }

        @Override
        public TagCacheRepository tagCache() {
            return null;
        }

        @Override
        public LibraryRepository library() {
            return null;
        }
    }

    private static class FakeDownloadRepository implements DownloadRepository {
        private final Map<Long, DownloadInfo> items = new ConcurrentHashMap<>();
        private final Map<Long, String> dirnames = new ConcurrentHashMap<>();

        @Override
        public List<DownloadInfo> getAll() {
            return new ArrayList<>(items.values());
        }

        @Override
        public DownloadInfo get(long gid) {
            return items.get(gid);
        }

        @Override
        public void upsert(DownloadInfo info) {
            items.put(info.gid, info);
        }

        @Override
        public void delete(long gid) {
            items.remove(gid);
        }

        @Override
        public void deleteWithLibrary(long gid) {
            delete(gid);
        }

        @Override
        public List<DownloadLabel> getLabels() {
            return Collections.emptyList();
        }

        @Override
        public void upsertLabel(DownloadLabel label) {
        }

        @Override
        public void deleteLabel(String label) {
        }

        @Override
        public void replaceLabel(String oldLabel, String newLabel) {
            for (DownloadInfo info : items.values()) {
                if (oldLabel.equals(info.label)) info.label = newLabel;
            }
        }

        @Override
        public String getDirname(long gid) {
            return dirnames.get(gid);
        }

        @Override
        public Map<Long, String> getDirnames() {
            return new LinkedHashMap<>(dirnames);
        }

        @Override
        public void putDirname(long gid, String dirname) {
            dirnames.put(gid, dirname);
        }
    }

    private static class TestStorage implements Storage {
        private final TestRef root = new TestRef("root", true);
        private final TestRef download = root.child("download", true);

        @Override
        public StorageRef resolve(String path) {
            return root;
        }

        @Override
        public StorageRef downloadDir() {
            return download;
        }

        @Override
        public boolean ensureDirectory(StorageRef dir) {
            return true;
        }
    }

    private static class TestRef implements StorageRef {
        Runnable beforePublish = () -> {};
        private final String name;
        private final boolean directory;
        private final Map<String, TestRef> children = new LinkedHashMap<>();
        private byte[] data = new byte[0];
        private boolean exists;

        TestRef(String name, boolean directory) {
            this.name = name;
            this.directory = directory;
            this.exists = directory;
        }

        TestRef child(String name, boolean dir) {
            TestRef ref = children.get(name);
            if (ref == null) {
                ref = new TestRef(name, dir);
                if (!dir) {
                    ref.exists = false;
                }
                children.put(name, ref);
            }
            return ref;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public boolean exists() {
            return exists;
        }

        @Override
        public boolean isDirectory() {
            return directory;
        }

        @Override
        public long size() {
            return data.length;
        }

        @Override
        public StorageRef child(String name) {
            return child(name, false);
        }

        @Override
        public StorageRef[] children() {
            return children.values().toArray(new StorageRef[0]);
        }

        @Override
        public InputStream openInputStream() {
            return new java.io.ByteArrayInputStream(data);
        }

        @Override
        public boolean isCompleteImage() {
            return exists && data.length > 0;
        }

        @Override
        public void writeImageAtomically(byte[] bytes, java.util.function.BooleanSupplier cancelled,
                                         ImageCommit commit) throws java.io.IOException {
            beforePublish.run();
            if (!cancelled.getAsBoolean()) {
                commit.publish(() -> {
                    data = bytes.clone();
                    exists = true;
                });
            }
        }

        @Override
        public void writeMetadataAtomically(MetadataWriter writer) throws IOException {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            writer.write(buffer);
            data = buffer.toByteArray();
            exists = true;
        }

        @Override
        public OutputStream openOutputStream() {
            return new ByteArrayOutputStream() {
                @Override
                public void close() {
                    data = toByteArray();
                    exists = true;
                }
            };
        }

        @Override
        public boolean delete() {
            exists = false;
            return true;
        }
    }
}
