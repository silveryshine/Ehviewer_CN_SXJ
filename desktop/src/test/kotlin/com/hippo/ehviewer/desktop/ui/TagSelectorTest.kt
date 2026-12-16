package com.hippo.ehviewer.desktop.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TagSelectorTest {

    @Test
    fun appendsTagWithoutDuplicates() {
        assertEquals("artist:foo", appendTagToken("", "artist:foo"))
        assertEquals("foo artist:bar", appendTagToken("foo", "artist:bar"))
        assertEquals("foo artist:bar", appendTagToken("foo artist:bar", "artist:bar"))
        assertEquals("foo artist:bar", appendTagToken(" foo   artist:bar ", "artist:bar"))
    }
}
