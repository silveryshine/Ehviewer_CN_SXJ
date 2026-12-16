package com.hippo.ehviewer.desktop.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchUrlTest {

    private fun builder() = MainViewModel::class.java // only to keep class context; not instantiated

    @Test
    fun categoryAndAdvanceParamsAreEncoded() {
        val params = AdvancedSearchParams(
            keyword = "test",
            categories = setOf(0x1),
            minRating = 3,
            pageFrom = 10,
            pageTo = 20,
            searchTitle = true,
            searchTags = false,
            searchDesc = true,
        )
        val url = buildAdvancedSearchUrl(params)
        assertTrue(url.contains("f_search="))
        assertTrue(url.contains("f_cats=1022"))
        assertTrue(url.contains("advsearch=1"))
        assertTrue(url.contains("f_sname=on"))
        assertTrue(url.contains("f_sdesc=on"))
        assertFalse(url.contains("f_stags=on"))
        assertTrue(url.contains("f_srdd=3"))
        assertTrue(url.contains("f_spf=10"))
        assertTrue(url.contains("f_spt=20"))
    }

    @Test
    fun uploaderModeUsesUploaderPath() {
        val url = buildAdvancedSearchUrl(
            AdvancedSearchParams(keyword = "artist", uploaderMode = true),
        )
        assertTrue(url.contains("/uploader/artist"))
    }
}
