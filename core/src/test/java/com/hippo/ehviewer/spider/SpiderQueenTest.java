package com.hippo.ehviewer.spider;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SpiderQueenTest {

    @Test
    public void detectsImageExtensions() {
        assertEquals(".jpg", SpiderQueen.detectExtension(new byte[]{(byte) 0xFF, (byte) 0xD8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0}));
        assertEquals(".png", SpiderQueen.detectExtension(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0, 0, 0, 0, 0}));
        assertEquals(".gif", SpiderQueen.detectExtension(new byte[]{'G', 'I', 'F', '8', 0, 0, 0, 0, 0, 0, 0, 0}));
        assertEquals(".webp", SpiderQueen.detectExtension(new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'}));
        assertEquals(".jpg", SpiderQueen.detectExtension(new byte[]{0, 0, 0}));
    }
}
