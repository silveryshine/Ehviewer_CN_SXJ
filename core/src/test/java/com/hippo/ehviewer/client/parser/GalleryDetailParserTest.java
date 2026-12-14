package com.hippo.ehviewer.client.parser;

import com.hippo.ehviewer.client.exception.OffensiveException;

import org.junit.Test;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class GalleryDetailParserTest {

    @Test
    public void offensiveWarningRaisesOffensiveException() {
        String body = "<html><body>"
                + "<h1>Content Warning</h1>"
                + "<p>This gallery has been flagged as <strong>Offensive For Everyone</strong>. "
                + "Due to its content, it should not be viewed by anyone.</p>"
                + "</body></html>";
        try {
            GalleryDetailParser.parse(body);
            fail("Expected OffensiveException");
        } catch (OffensiveException expected) {
            assertTrue(true);
        } catch (Exception e) {
            fail("Expected OffensiveException but got " + e);
        }
    }

    @Test
    public void unavailableWarningRaisesGalleryUnavailable() {
        String body = "<html><body><p>This gallery is unavailable</p></body></html>";
        try {
            GalleryDetailParser.parse(body);
            fail("Expected GalleryUnavailableException");
        } catch (Exception e) {
            assertTrue(e.getClass().getSimpleName().contains("GalleryUnavailable"));
        }
    }
}
