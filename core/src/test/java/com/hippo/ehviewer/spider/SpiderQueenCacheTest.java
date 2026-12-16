package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.parser.GalleryPageApiParser;
import com.hippo.ehviewer.client.parser.GalleryPageParser;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class SpiderQueenCacheTest {

    @Test
    public void cachedPageIsUsedWithoutNetwork() throws Throwable {
        GalleryInfo info = new GalleryInfo();
        info.gid = 99L;
        info.token = "abcdef1234";
        info.pages = 1;

        byte[] cached = new byte[]{1, 2, 3, 4};
        PageCacheReader reader = (gid, index, origin) -> index == 0 ? cached : null;
        SpiderQueen queen = new SpiderQueen(null, info, new PageFetcher() {
            @Override
            public GalleryPageParser.Result fetchPage(String pageUrl, long gid, String galleryToken) {
                fail("network page fetch should not be used on cache hit");
                return null;
            }

            @Override
            public com.hippo.ehviewer.client.data.GalleryDetail fetchDetail(String detailUrl) {
                fail("network detail fetch should not be used on cache hit");
                return null;
            }

            @Override
            public GalleryPageApiParser.Result fetchPageApi(long gid, int index, String pToken,
                                                            String showKey, String previousPToken) {
                fail("network api fetch should not be used on cache hit");
                return null;
            }

            @Override
            public byte[] fetchImage(String imageUrl, String referer) {
                fail("network image fetch should not be used on cache hit");
                return null;
            }

            @Override
            public List<String> fetchPTokens(String url, String referer) {
                fail("network MPV fetch should not be used on cache hit");
                return null;
            }
        }, 1, false, reader);

        assertEquals(4, queen.fetchPageBytes(0).length);
        queen.close();
    }
}
