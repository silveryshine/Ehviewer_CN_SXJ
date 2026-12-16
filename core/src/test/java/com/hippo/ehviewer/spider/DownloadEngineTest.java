package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryInfo;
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
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DownloadEngineTest {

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

    private static byte[] jpeg() {
        byte[] data = new byte[16];
        data[0] = (byte) 0xFF;
        data[1] = (byte) 0xD8;
        data[2] = (byte) 0xFF;
        return data;
    }

    private static class FakeFetcher implements PageFetcher {
        final List<String> imageCalls = Collections.synchronizedList(new ArrayList<>());

        @Override
        public GalleryPageParser.Result fetchPage(String pageUrl, long gid, String galleryToken) {
            GalleryPageParser.Result result = new GalleryPageParser.Result();
            result.imageUrl = "https://img.example/" + pageUrl.substring(pageUrl.lastIndexOf('/') + 1);
            return result;
        }

        @Override
        public com.hippo.ehviewer.client.data.GalleryDetail fetchDetail(String detailUrl) {
            return null;
        }

        @Override
        public GalleryPageApiParser.Result fetchPageApi(long gid, int index, String pToken,
                                                        String showKey, String previousPToken) {
            return new GalleryPageApiParser.Result();
        }

        @Override
        public byte[] fetchImage(String imageUrl, String referer) {
            imageCalls.add(imageUrl);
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
