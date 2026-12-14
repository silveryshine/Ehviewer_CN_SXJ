package com.hippo.ehviewer.client.parser;

import com.hippo.ehviewer.client.data.ListUrlBuilder;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class GalleryListUrlParserTest {

    @Test
    public void parsesTagUrl() {
        ListUrlBuilder builder = GalleryListUrlParser.parse("https://e-hentai.org/tag/language:chinese");
        assertNotNull(builder);
        assertEquals(ListUrlBuilder.MODE_TAG, builder.getMode());
        assertEquals("language:chinese", builder.getKeyword());
    }

    @Test
    public void parsesUploaderUrl() {
        ListUrlBuilder builder = GalleryListUrlParser.parse("https://e-hentai.org/uploader/someone");
        assertNotNull(builder);
        assertEquals(ListUrlBuilder.MODE_UPLOADER, builder.getMode());
        assertEquals("someone", builder.getKeyword());
    }

    @Test
    public void parsesSearchQuery() {
        ListUrlBuilder builder = GalleryListUrlParser.parse("https://e-hentai.org/?f_search=test");
        assertNotNull(builder);
        assertEquals("test", builder.getKeyword());
    }

    @Test
    public void rejectsOtherHosts() {
        assertNull(GalleryListUrlParser.parse("https://example.com/tag/foo"));
        assertNull(GalleryListUrlParser.parse("not a url"));
    }
}
