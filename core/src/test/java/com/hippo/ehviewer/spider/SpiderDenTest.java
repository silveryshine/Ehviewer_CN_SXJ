package com.hippo.ehviewer.spider;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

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
    public void sanitizesDirectoryNames() {
        assertEquals("1-title", SpiderDen.sanitizeFilename("1-title"));
        assertEquals("1-title_", SpiderDen.sanitizeFilename("1-title/"));
        assertEquals("unknown", SpiderDen.sanitizeFilename("///"));
    }
}
