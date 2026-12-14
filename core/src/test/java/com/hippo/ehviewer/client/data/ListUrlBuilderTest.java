package com.hippo.ehviewer.client.data;

import com.hippo.ehviewer.client.EhConfig;
import com.hippo.ehviewer.dao.QuickSearch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ListUrlBuilderTest {

    @Test
    public void buildsSearchUrl() {
        ListUrlBuilder builder = new ListUrlBuilder();
        builder.setKeyword("test");
        builder.setCategory(EhConfig.MANGA);
        builder.setPageIndex(2);

        String url = builder.build();
        assertTrue(url.startsWith("https://e-hentai.org/"));
        assertTrue(url.contains("f_search=test"));
        assertTrue(url.contains("f_cats="));
        assertTrue(url.contains("page=2"));
    }

    @Test
    public void quickSearchRoundTrip() {
        ListUrlBuilder builder = new ListUrlBuilder();
        builder.setKeyword("artist:someone");
        builder.setCategory(EhConfig.DOUJINSHI);
        builder.setAdvanceSearch(0x1 | 0x2);
        builder.setMinRating(3);
        builder.setPageFrom(10);
        builder.setPageTo(20);

        QuickSearch quickSearch = builder.toQuickSearch();
        assertEquals("artist:someone", quickSearch.keyword);
        assertEquals(EhConfig.DOUJINSHI, quickSearch.category);
        assertEquals(3, quickSearch.minRating);
        assertEquals(10, quickSearch.pageFrom);
        assertEquals(20, quickSearch.pageTo);

        ListUrlBuilder restored = new ListUrlBuilder();
        restored.set(quickSearch);
        assertEquals("artist:someone", restored.getKeyword());
        assertEquals(EhConfig.DOUJINSHI, restored.getCategory());
        assertTrue(restored.equalsQuickSearch(quickSearch));
    }

    @Test
    public void cloneKeepsFields() {
        ListUrlBuilder builder = new ListUrlBuilder();
        builder.setKeyword("abc");
        builder.setMode(ListUrlBuilder.MODE_TAG);

        ListUrlBuilder copy = builder.clone();
        assertNotNull(copy);
        assertEquals("abc", copy.getKeyword());
        assertEquals(ListUrlBuilder.MODE_TAG, copy.getMode());
    }
}
