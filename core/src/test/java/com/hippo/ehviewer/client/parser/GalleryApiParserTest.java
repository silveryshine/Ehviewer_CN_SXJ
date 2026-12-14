package com.hippo.ehviewer.client.parser;

import com.hippo.ehviewer.client.data.GalleryInfo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class GalleryApiParserTest {

    @Test
    public void fillsExistingGalleryInfoFromGdata() throws Exception {
        String body = "{\"gmetadata\":[{"
                + "\"gid\":123456,"
                + "\"token\":\"abc123\","
                + "\"title\":\"Test &amp; Title\","
                + "\"title_jpn\":\"テスト\","
                + "\"category\":\"Misc\","
                + "\"thumb\":\"https://ehgt.org/t/123.jpg\","
                + "\"uploader\":\"tester\","
                + "\"posted\":\"1700000000\","
                + "\"rating\":\"4.5\","
                + "\"tags\":[\"language:chinese\",\"artist:someone\"],"
                + "\"filecount\":\"12\","
                + "\"filesize\":1024,"
                + "\"expunged\":false,"
                + "\"torrentcount\":0"
                + "}]}";

        List<GalleryInfo> list = new ArrayList<>();
        GalleryInfo seed = new GalleryInfo();
        seed.gid = 123456L;
        seed.token = "abc123";
        list.add(seed);

        GalleryApiParser.parse(body, list);

        GalleryInfo info = list.get(0);
        assertEquals("Test & Title", info.title);
        assertEquals("テスト", info.titleJpn);
        assertEquals(0x1, info.category);
        assertEquals(12, info.pages);
        assertEquals("tester", info.uploader);
        assertEquals(4.5f, info.rating, 0.001f);
        assertEquals("ZH", info.simpleLanguage);
        assertEquals(2, info.simpleTags.length);
        assertNotNull(info.thumb);
    }
}
