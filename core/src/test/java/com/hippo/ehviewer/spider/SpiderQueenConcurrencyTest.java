package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryInfo;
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

        @Override
        public GalleryPageParser.Result fetchPage(String pageUrl, long gid, String galleryToken) {            pageCalls.add(pageUrl);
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
            result.otherImageUrl = "https://api.example/img.jpg";
            return result;
        }

        @Override
        public byte[] fetchImage(String imageUrl, String referer) throws Throwable {
            imageCalls.add(imageUrl);
            if (imageUrl.contains("bad")) {
                throw new IOException("bad image");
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
            if (!cancelled.getAsBoolean()) {
                commit.publish(() -> {
                    data = bytes.clone();
                    exists = true;
                });
            }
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
