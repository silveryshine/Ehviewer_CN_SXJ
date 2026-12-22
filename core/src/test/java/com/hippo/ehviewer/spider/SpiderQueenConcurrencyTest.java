package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.data.LargePreviewSet;
import com.hippo.ehviewer.client.exception.Image509Exception;
import com.hippo.ehviewer.client.parser.GalleryPageApiParser;
import com.hippo.ehviewer.client.parser.GalleryPageParser;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;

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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class SpiderQueenConcurrencyTest {

    @Test(timeout = 5000)
    public void cancellationBeforeSubmissionCannotBeReset() {
        FakeFetcher fetcher = new FakeFetcher();
        try (SpiderQueen queen = new SpiderQueen(new MemoryStorage(), info(10), fetcher, 2)) {
            queen.cancel();
            queen.downloadAll(new SpiderQueen.DownloadListener() {});
            assertTrue(fetcher.pageCalls.isEmpty());
        }
    }

    @Test(timeout = 5000)
    public void cancellingOnFirstPageDoesNotWaitForUnsubmittedPages() {
        AtomicInteger started = new AtomicInteger();
        try (SpiderQueen queen = new SpiderQueen(new MemoryStorage(), info(10000), new FakeFetcher(), 1)) {
            queen.downloadAll(new SpiderQueen.DownloadListener() {
                @Override
                public void onPageStart(int index, int total) {
                    started.incrementAndGet();
                    queen.cancel();
                }
            });
            assertEquals(1, started.get());
        }
    }

    @Test
    public void downloadsPagesConcurrently() {
        GalleryInfo info = info(6);
        MemoryStorage storage = new MemoryStorage();
        FakeFetcher fetcher = new FakeFetcher();
        fetcher.pTokens.addAll(List.of("0000000000", "1111111111", "2222222222",
                "3333333333", "4444444444", "5555555555"));
        SpiderQueen queen = new SpiderQueen(storage, info, fetcher, 3);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        queen.downloadAll(new SpiderQueen.DownloadListener() {
            @Override
            public void onPageSuccess(int index, int total, StorageRef file) {
                success.incrementAndGet();
            }

            @Override
            public void onPageFailure(int index, int total, Throwable error) {
                failed.incrementAndGet();
            }
        });
        queen.close();

        assertEquals(6, success.get());
        assertEquals(0, failed.get());
        assertTrue("expected parallel image fetches, max=" + fetcher.maxActive.get(), fetcher.maxActive.get() >= 2);
    }

    @Test
    public void reloadsSourceWithSkipHathKey() throws Throwable {
        GalleryInfo info = info(1);
        MemoryStorage storage = new MemoryStorage();
        FakeFetcher fetcher = new FakeFetcher();
        fetcher.pTokens.add("0000000000");
        fetcher.sourceReload = true;
        SpiderQueen queen = new SpiderQueen(storage, info, fetcher, 1);
        byte[] bytes = queen.fetchPageBytes(0);
        queen.close();

        assertTrue(bytes.length > 0);
        assertEquals(2, fetcher.pageCalls.size());
        assertTrue(fetcher.pageCalls.get(1).contains("nl=nlkey"));
    }

    @Test
    public void fallsBackToApiImageUrl() throws Throwable {
        GalleryInfo info = info(1);
        MemoryStorage storage = new MemoryStorage();
        FakeFetcher fetcher = new FakeFetcher();
        fetcher.pTokens.add("0000000000");
        fetcher.apiFallback = true;
        SpiderQueen queen = new SpiderQueen(storage, info, fetcher, 1);
        byte[] bytes = queen.fetchPageBytes(0);
        queen.close();

        assertTrue(bytes.length > 0);
        assertTrue(fetcher.imageCalls.contains("https://api.example/img.jpg"));
    }

    @Test
    public void missingGalleryDirectoryReportsFailureAndRetriesPendingTokens() throws IOException {
        class OfflineStorage extends MemoryStorage {
            boolean offline = true;
            final MemoryRef root = new MemoryRef("download", true) {
                @Override public StorageRef child(String name) {
                    return offline ? null : super.child(name);
                }
            };
            @Override public StorageRef downloadDir() { return root; }
        }
        OfflineStorage storage = new OfflineStorage();
        GalleryInfo gallery = info(1);
        SpiderDen den = new SpiderDen(storage, gallery);
        SpiderInfo snapshot = new SpiderInfo();
        snapshot.gid = gallery.gid;
        snapshot.token = gallery.token;
        snapshot.pages = gallery.pages;
        assertThrows(IOException.class, () -> snapshot.writeNewSpiderInfoToLocal(den));

        GalleryDetail detail = preview(0, "2222222222");
        detail.pages = detail.SpiderInfoPages = 1;
        try (SpiderQueen queen = new SpiderQueen(storage, gallery, new FakeFetcher(), 1)) {
            queen.setDetail(detail);
            storage.offline = false;
            queen.downloadAll(new SpiderQueen.DownloadListener() {});
        }
        SpiderInfo saved = SpiderInfo.read(den.getDownloadDir().child(SpiderInfo.SPIDER_INFO_FILENAME));
        assertEquals("2222222222", saved.pTokenMap.get(0));
    }

    @Test
    public void olderSessionPreservesAddedPagesTokensAndProgress() throws IOException {
        MemoryStorage storage = new MemoryStorage();
        GalleryInfo gallery = info(2);
        try (SpiderQueen older = new SpiderQueen(storage, gallery, new FakeFetcher(), 1);
             SpiderQueen newer = new SpiderQueen(storage, info(3), new FakeFetcher(), 1)) {
            older.setDetail(preview(0, "1111111111"));
            GalleryDetail expanded = preview(2, "3333333333");
            expanded.pages = expanded.SpiderInfoPages = 3;
            newer.setDetail(expanded);
            StorageRef file = new SpiderDen(storage, gallery).getDownloadDir().child(SpiderInfo.SPIDER_INFO_FILENAME);
            SpiderInfo.saveProgress(file, info(3), 2);
            older.setDetail(preview(1, "2222222222"));
            SpiderInfo saved = SpiderInfo.read(file);
            assertEquals(3, saved.pages);
            assertEquals(2, saved.startPage);
            assertEquals("1111111111", saved.pTokenMap.get(0));
            assertEquals("2222222222", saved.pTokenMap.get(1));
            assertEquals("3333333333", saved.pTokenMap.get(2));
        }
    }

    @Test
    public void concurrentPreviewsOnlyReplaceTheirOwnTokens() throws IOException {
        GalleryInfo gallery = info(2);
        MemoryStorage storage = new MemoryStorage();
        SpiderDen den = new SpiderDen(storage, gallery);
        SpiderInfo saved = new SpiderInfo();
        saved.gid = gallery.gid;
        saved.token = gallery.token;
        saved.pages = 2;
        saved.pTokenMap = new com.hippo.ehviewer.core.util.SparseArray<>();
        saved.pTokenMap.put(0, "0000000000");
        saved.pTokenMap.put(1, "1111111111");
        saved.writeNewSpiderInfoToLocal(den);
        try (SpiderQueen first = new SpiderQueen(storage, gallery, new FakeFetcher(), 1);
             SpiderQueen second = new SpiderQueen(storage, gallery, new FakeFetcher(), 1)) {
            first.setDetail(preview(0, "2222222222"));
            second.setDetail(preview(1, "3333333333"));
            first.setDetail(preview(0, "4444444444"));
        }
        SpiderInfo result = SpiderInfo.read(den.getDownloadDir().child(SpiderInfo.SPIDER_INFO_FILENAME));
        assertEquals("4444444444", result.pTokenMap.get(0));
        assertEquals("3333333333", result.pTokenMap.get(1));
    }

    private static GalleryDetail preview(int index, String token) {
        GalleryDetail detail = new GalleryDetail();
        detail.gid = 123456L;
        detail.token = "abcdef1234";
        detail.SpiderInfoPages = detail.pages = 2;
        LargePreviewSet previews = new LargePreviewSet();
        previews.addItem(index, "cover", "https://e-hentai.org/s/" + token + "/123456-" + (index + 1));
        detail.SpiderInfoPreviewSet = previews;
        return detail;
    }

    @Test
    public void partialPreviewKeepsOtherTokensAcrossRestart() throws Throwable {
        GalleryInfo gallery = info(2);
        MemoryStorage storage = new MemoryStorage();
        SpiderDen den = new SpiderDen(storage, gallery);
        SpiderInfo saved = new SpiderInfo();
        saved.gid = gallery.gid;
        saved.token = gallery.token;
        saved.startPage = 1;
        saved.pages = 2;
        saved.pTokenMap = new com.hippo.ehviewer.core.util.SparseArray<>();
        saved.pTokenMap.put(0, "0000000000");
        saved.pTokenMap.put(1, "1111111111");
        saved.writeNewSpiderInfoToLocal(den);
        FakeFetcher fetcher = new FakeFetcher();
        try (SpiderQueen queen = new SpiderQueen(storage, gallery, fetcher, 1)) {
            queen.setDetail(preview(0, "2222222222"));
        }
        SpiderInfo reopened = SpiderInfo.read(den.getDownloadDir().child(SpiderInfo.SPIDER_INFO_FILENAME));
        assertEquals(1, reopened.startPage);
        assertEquals("2222222222", reopened.pTokenMap.get(0));
        assertEquals("1111111111", reopened.pTokenMap.get(1));
        try (SpiderQueen queen = new SpiderQueen(storage, gallery, fetcher, 1)) {
            queen.fetchPageBytes(1);
        }
        assertEquals(0, fetcher.mpvCalls);
        assertTrue(fetcher.pageCalls.get(0).contains("/1111111111/"));
    }

    @Test
    public void apiReloadUsesOneEncodedKeyPerRequest() throws Throwable {
        FakeFetcher fetcher = new FakeFetcher();
        fetcher.pTokens.add("0000000000");
        fetcher.apiFallback = true;
        fetcher.reloadKeys = List.of("a+b&c", "second");
        try (SpiderQueen queen = new SpiderQueen(new MemoryStorage(), info(1), fetcher, 1)) {
            queen.fetchPageBytes(0);
        }
        String base = fetcher.pageCalls.get(0);
        assertEquals(List.of(base, base + "?nl=a%2Bb%26c", base + "?nl=second"), fetcher.pageCalls);
    }

    @Test
    public void duplicateAndDistinctKeysStopWithActualFailure() {
        for (List<String> keys : List.of(List.of("a", "a"), List.of("a", "b", "c", "d"))) {
            FakeFetcher fetcher = new FakeFetcher();
            fetcher.pTokens.add("0000000000");
            fetcher.apiFallback = true;
            fetcher.reloadKeys = keys;
            try (SpiderQueen queen = new SpiderQueen(new MemoryStorage(), info(1), fetcher, 1)) {
                assertSame(fetcher.failure, assertThrows(IOException.class, () -> queen.fetchPageBytes(0)));
            }
            assertEquals(Math.min(3, keys.size()), fetcher.pageCalls.size());
        }
    }

    @Test
    public void cancellationAnd509StopBeforeChangingSource() {
        for (Exception error : List.of(new java.util.concurrent.CancellationException(), new Image509Exception())) {
            FakeFetcher fetcher = new FakeFetcher();
            fetcher.pTokens.add("0000000000");
            fetcher.sourceReload = true;
            fetcher.failure = error;
            try (SpiderQueen queen = new SpiderQueen(new MemoryStorage(), info(1), fetcher, 1)) {
                assertSame(error, assertThrows(Exception.class, () -> queen.fetchPageBytes(0)));
                assertEquals(1, fetcher.pageCalls.size());
            }
        }
    }

    private static GalleryInfo info(int pages) {
        GalleryInfo info = new GalleryInfo();
        info.gid = 123456L;
        info.token = "abcdef1234";
        info.title = "test";
        info.pages = pages;
        return info;
    }

    private static byte[] jpeg() {
        byte[] data = new byte[16];
        data[0] = (byte) 0xFF;
        data[1] = (byte) 0xD8;
        data[2] = (byte) 0xFF;
        return data;
    }

    private static class FakeFetcher implements PageFetcher {
        final List<String> pTokens = new ArrayList<>();
        final List<String> pageCalls = Collections.synchronizedList(new ArrayList<>());
        final List<String> imageCalls = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger maxActive = new AtomicInteger();
        volatile boolean sourceReload;
        volatile boolean apiFallback;
        int mpvCalls;
        Exception failure = new IOException("bad image");
        List<String> reloadKeys = List.of();

        @Override
        public GalleryPageParser.Result fetchPage(String pageUrl, long gid, String galleryToken) {
            pageCalls.add(pageUrl);
            GalleryPageParser.Result result = new GalleryPageParser.Result();
            if (sourceReload) {
                if (pageCalls.size() == 1) {
                    result.imageUrl = "https://img.example/bad.jpg";
                    result.skipHathKey = "nlkey";
                } else {
                    result.imageUrl = "https://img.example/good.jpg";
                }
            } else if (apiFallback) {
                result.showKey = "showkey";
            } else {
                String pToken = pageUrl.substring(pageUrl.lastIndexOf('/') + 1);
                result.imageUrl = "https://img.example/" + pToken + ".jpg";
            }
            return result;
        }

        @Override
        public com.hippo.ehviewer.client.data.GalleryDetail fetchDetail(String detailUrl) {
            return null;
        }

        @Override
        public GalleryPageApiParser.Result fetchPageApi(long gid, int index, String pToken,
                                                        String showKey, String previousPToken) {
            GalleryPageApiParser.Result result = new GalleryPageApiParser.Result();
            if (pageCalls.size() <= reloadKeys.size()) {
                result.imageUrl = "https://api.example/bad.jpg";
                result.skipHathKey = reloadKeys.get(pageCalls.size() - 1);
                return result;
            }
            result.otherImageUrl = "https://api.example/img.jpg";
            return result;
        }

        @Override
        public byte[] fetchImage(String imageUrl, String referer) throws Throwable {
            imageCalls.add(imageUrl);
            if (imageUrl.contains("bad")) {
                throw failure;
            }
            int now = active.incrementAndGet();
            maxActive.accumulateAndGet(now, Math::max);
            try {
                Thread.sleep(40);
                return jpeg();
            } finally {
                active.decrementAndGet();
            }
        }

        @Override
        public List<String> fetchPTokens(String url, String referer) {
            mpvCalls++;
            return new ArrayList<>(pTokens);
        }
    }

    private static class MemoryStorage implements Storage {
        private final MemoryRef root = new MemoryRef("root", true);
        private final MemoryRef download = root.child("download", true);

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

    private static class MemoryRef implements StorageRef {
        private final String name;
        private final boolean directory;
        private final Map<String, MemoryRef> children = new LinkedHashMap<>();
        private byte[] data = new byte[0];
        private boolean exists;

        MemoryRef(String name, boolean directory) {
            this.name = name;
            this.directory = directory;
            this.exists = directory;
        }

        MemoryRef child(String name, boolean dir) {
            MemoryRef ref = children.get(name);
            if (ref == null) {
                ref = new MemoryRef(name, dir);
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
            return directory || !children.isEmpty();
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
