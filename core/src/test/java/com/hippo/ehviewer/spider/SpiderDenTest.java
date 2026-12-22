package com.hippo.ehviewer.spider;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SpiderDenTest {

    @Test
    public void formatsImageFilenames() {
        assertEquals("00000001.jpg", SpiderDen.generateImageFilename(0, ".jpg"));
        assertEquals("00000042.png", SpiderDen.generateImageFilename(41, ".png"));
    }

    @Test
    public void fixesExtensions() {
        assertEquals(".jpg", SpiderDen.fixExtension(".JPG"));
        assertEquals(".webp", SpiderDen.fixExtension(".webp"));
        assertEquals(".jpg", SpiderDen.fixExtension(".exe"));
        assertEquals(".jpg", SpiderDen.fixExtension(null));
    }

    @Test
    public void cleansWindowsNamesWithoutSplittingCharacters() {
        assertEquals("42-a_b_c", SpiderDen.sanitizeFilename("42-a\0b\u001fc. . "));
        assertEquals("unknown", SpiderDen.sanitizeFilename("..."));
        assertEquals("_con.txt", SpiderDen.sanitizeFilename("con.txt"));
        String name = SpiderDen.sanitizeFilename("42-" + "画廊🚀".repeat(200));
        assertTrue(name.startsWith("42-画廊🚀"));
        assertTrue(name.length() <= 120);
        assertTrue(name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 255);
        assertTrue(!Character.isHighSurrogate(name.charAt(name.length() - 1)));
    }

    @Test
    public void sanitizesDirectoryNames() {
        assertEquals("1-title", SpiderDen.sanitizeFilename("1-title"));
        assertEquals("1-title_", SpiderDen.sanitizeFilename("1-title/"));
        assertEquals("unknown", SpiderDen.sanitizeFilename("///"));
    }
}
